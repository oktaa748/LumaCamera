package com.luma.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import java.io.Closeable
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Native Camera2 preview/still-capture engine used during the Luma backend migration.
 *
 * The UI remains on the existing stable branch until preview, still capture and video
 * recording have all moved together. This engine owns its camera thread and never
 * exposes CameraX types.
 */
class Camera2Engine(
    context: Context,
    private val listener: Listener
) : Closeable {

    interface Listener {
        fun onCameraOpened(cameraId: String, characteristics: CameraCharacteristics)
        fun onPreviewSizeChosen(size: Size)
        fun onPreviewReady()
        fun onCameraError(message: String)
        fun onJpegCaptured(bytes: ByteArray)
        fun onVideoRecordingStarted(output: File)
        fun onVideoRecordingFinished(output: File?, error: String?)
    }

    data class CameraOption(
        val id: String,
        val facing: Int,
        val focalLengthsMm: List<Float>,
        val physicalIds: Set<String>,
        val maxDigitalZoom: Float,
        val supportsVideoStabilization: Boolean
    )

    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val thread = HandlerThread("Luma-Camera2").apply { start() }
    private val handler = Handler(thread.looper)
    private val closed = AtomicBoolean(false)

    @Volatile private var device: CameraDevice? = null
    @Volatile private var session: CameraCaptureSession? = null
    @Volatile private var previewSurface: Surface? = null
    @Volatile private var imageReader: ImageReader? = null
    @Volatile private var characteristics: CameraCharacteristics? = null
    @Volatile private var repeatingBuilder: CaptureRequest.Builder? = null
    @Volatile private var sensorRect: Rect? = null
    @Volatile private var currentZoom = 1f
    @Volatile private var torchEnabled = false
    @Volatile private var photoFlashMode = 0 // 0=off, 1=auto, 2=always
    @Volatile private var exposureCompensation = 0
    @Volatile private var stabilizationEnabled = false
    @Volatile private var mediaRecorder: MediaRecorder? = null
    @Volatile private var recordingFile: File? = null
    @Volatile private var recording = false

    fun availableCameras(): List<CameraOption> = manager.cameraIdList.mapNotNull { id ->
        runCatching {
            val c = manager.getCameraCharacteristics(id)
            val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
            val logical = android.os.Build.VERSION.SDK_INT >= 28 &&
                caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
            CameraOption(
                id = id,
                facing = c.get(CameraCharacteristics.LENS_FACING)
                    ?: CameraCharacteristics.LENS_FACING_EXTERNAL,
                focalLengthsMm = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                    ?.toList().orEmpty(),
                physicalIds = if (logical && android.os.Build.VERSION.SDK_INT >= 28)
                    c.physicalCameraIds.toSet() else emptySet(),
                maxDigitalZoom = (c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)
                    ?: 1f).coerceAtLeast(1f),
                supportsVideoStabilization = c.get(
                    CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES
                )?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true
            )
        }.getOrNull()
    }

    @SuppressLint("MissingPermission")
    fun open(surfaceTexture: SurfaceTexture, width: Int, height: Int, facing: Int) {
        if (closed.get()) return
        handler.post {
            try {
                closeCameraOnThread()
                // Prefer the logical back camera when the device exposes one. This lets
                // Camera2/HAL manage its physical wide/ultrawide/tele modules through zoom ratio.
                val candidates = manager.cameraIdList.mapNotNull { id ->
                    runCatching { id to manager.getCameraCharacteristics(id) }.getOrNull()
                }.filter { (_, info) ->
                    info.get(CameraCharacteristics.LENS_FACING) == facing
                }
                val selected = candidates.maxByOrNull { (_, info) ->
                    val caps = info.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                        ?: intArrayOf()
                    val logical = android.os.Build.VERSION.SDK_INT >= 28 &&
                        caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
                    val level = info.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
                    (if (logical) 100 else 0) +
                        when (level) {
                            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> 30
                            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> 20
                            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> 10
                            else -> 0
                        }
                } ?: throw IllegalStateException("Requested camera facing is unavailable")
                val selectedId = selected.first
                val c = selected.second
                characteristics = c
                sensorRect = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
                val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    ?: throw IllegalStateException("Camera has no stream configuration map")
                val sizes = map.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
                val sensorOrientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
                val rotated = sensorOrientation == 90 || sensorOrientation == 270
                val chosen = choosePreviewSize(
                    sizes,
                    if (rotated) height else width,
                    if (rotated) width else height
                )
                listener.onPreviewSizeChosen(chosen)
                surfaceTexture.setDefaultBufferSize(chosen.width, chosen.height)
                val preview = Surface(surfaceTexture)
                previewSurface = preview

                val jpegSizes = map.getOutputSizes(android.graphics.ImageFormat.JPEG)?.toList().orEmpty()
                // Avoid pairing the maximum sensor-resolution JPEG stream with the live
                // preview stream. Some camera HALs reject that combination or become unstable.
                // Keep full-resolution capture available up to a practical 12 MP stream.
                val jpeg = jpegSizes
                    .filter { it.width.toLong() * it.height.toLong() <= 12_000_000L }
                    .maxByOrNull { it.width.toLong() * it.height }
                    ?: jpegSizes.minByOrNull {
                        kotlin.math.abs(it.width.toLong() * it.height - 12_000_000L)
                    }
                    ?: Size(1920, 1080)
                val reader = ImageReader.newInstance(jpeg.width, jpeg.height,
                    android.graphics.ImageFormat.JPEG, 3)
                imageReader = reader
                reader.setOnImageAvailableListener({ source ->
                    val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                    val bytes = try {
                        val buffer = image.planes[0].buffer
                        ByteArray(buffer.remaining()).also { buffer.get(it) }
                    } finally {
                        image.close()
                    }
                    listener.onJpegCaptured(bytes)
                }, handler)

                manager.openCamera(selectedId, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (closed.get()) {
                            camera.close()
                            return
                        }
                        device = camera
                        listener.onCameraOpened(selectedId, c)
                        createPreviewSession(camera, preview, reader)
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        if (device === camera) device = null
                        listener.onCameraError("Camera disconnected")
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        if (device === camera) device = null
                        listener.onCameraError("Camera2 error: $error")
                    }
                }, handler)
            } catch (t: Throwable) {
                listener.onCameraError(t.message ?: t.javaClass.simpleName)
            }
        }
    }

    private fun createPreviewSession(
        camera: CameraDevice,
        preview: Surface,
        reader: ImageReader
    ) {
        try {
            if (!preview.isValid) error("Preview surface is invalid")
            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(preview)
                set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                set(CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            }
            repeatingBuilder = builder
            camera.createCaptureSession(
                listOf(preview, reader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(configured: CameraCaptureSession) {
                        if (device !== camera) {
                            configured.close()
                            return
                        }
                        try {
                            session = configured
                            if (!applyRepeatingRequest {
                                    if (device === camera && session === configured) {
                                        listener.onPreviewReady()
                                    }
                                }) {
                                runCatching { configured.close() }
                                session = null
                                return
                            }
                        } catch (t: Throwable) {
                            runCatching { configured.close() }
                            listener.onCameraError(
                                "Preview activation failed: ${t.javaClass.simpleName}: ${t.message ?: "unknown"}"
                            )
                        }
                    }

                    override fun onConfigureFailed(failed: CameraCaptureSession) {
                        failed.close()
                        listener.onCameraError("Camera2 session configuration failed")
                    }
                },
                handler
            )
        } catch (t: Throwable) {
            listener.onCameraError(
                "Preview session failed: ${t.javaClass.simpleName}: ${t.message ?: "unknown"}"
            )
        }
    }

    /** Release camera hardware while keeping the engine thread reusable for resume. */
    fun pauseCamera() {
        if (recording) stopRecording()
        handler.post { closeCameraOnThread() }
    }

    fun captureStill() {
        handler.post {
            val camera = device ?: return@post listener.onCameraError("Camera is not ready")
            val activeSession = session ?: return@post listener.onCameraError("Capture session is not ready")
            val reader = imageReader ?: return@post
            try {
                val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                    addTarget(reader.surface)
                    set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                    set(CaptureRequest.CONTROL_AF_MODE,
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    set(CaptureRequest.CONTROL_AE_MODE, when (photoFlashMode) {
                        1 -> CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH
                        2 -> CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                        else -> CaptureRequest.CONTROL_AE_MODE_ON
                    })
                    set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF)
                    set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation())
                    applyCommonControls(this)
                }.build()
                activeSession.capture(request, object : CameraCaptureSession.CaptureCallback() {}, handler)
            } catch (t: Throwable) {
                listener.onCameraError("Still capture failed: ${t.message}")
            }
        }
    }


    fun startRecording(output: File, withAudio: Boolean = true, targetHeight: Int = 1080) {
        handler.post {
            val camera = device ?: return@post listener.onCameraError("Camera is not ready")
            if (recording) return@post
            try {
                val c = characteristics ?: error("Camera characteristics unavailable")
                val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    ?: error("Stream configuration unavailable")
                val sizes = map.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
                val maxLongEdge = if (targetHeight <= 720) 1280 else 1920
                val size = sizes.filter { max(it.width, it.height) <= maxLongEdge }
                    .maxByOrNull { it.width.toLong() * it.height }
                    ?: sizes.minByOrNull { abs(max(it.width, it.height) - maxLongEdge) }
                    ?: Size(1280, 720)
                val recorder = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(appContext)
                    else {
                        @Suppress("DEPRECATION")
                        MediaRecorder()
                    }
                mediaRecorder = recorder
                recordingFile = output
                output.parentFile?.mkdirs()
                recorder.apply {
                    if (withAudio) setAudioSource(MediaRecorder.AudioSource.MIC)
                    setVideoSource(MediaRecorder.VideoSource.SURFACE)
                    setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    setOutputFile(output.absolutePath)
                    setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                    setVideoEncodingBitRate(if (targetHeight <= 720) 6500000 else 12000000)
                    setVideoFrameRate(30)
                    setVideoSize(size.width, size.height)
                    if (withAudio) {
                        setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                        setAudioEncodingBitRate(128000)
                        setAudioSamplingRate(44100)
                    }
                    setOrientationHint(jpegOrientation())
                    prepare()
                }
                val recorderSurface = recorder.surface
                val preview = previewSurface ?: error("Preview surface unavailable")
                val reader = imageReader ?: error("Image reader unavailable")
                // During recording only preview + encoder surfaces are active. Keeping the JPEG
                // reader in this session can exceed the device's supported stream combination.
                camera.createCaptureSession(
                    listOf(preview, recorderSurface),
                    object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(configured: CameraCaptureSession) {
                            if (device !== camera) {
                                configured.close()
                                runCatching { recorder.reset(); recorder.release() }
                                return
                            }
                            try {
                                session?.close()
                                session = configured
                                val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                                    addTarget(preview)
                                    addTarget(recorderSurface)
                                    set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                                    set(CaptureRequest.CONTROL_AF_MODE,
                                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                                    applyCommonControls(this)
                                }
                                // Keep the active encoder target when torch/exposure controls
                                // update the repeating request during a recording.
                                repeatingBuilder = request
                                configured.setRepeatingRequest(request.build(), null, handler)
                                recorder.start()
                                recording = true
                                listener.onVideoRecordingStarted(output)
                            } catch (t: Throwable) {
                                recording = false
                                runCatching { configured.close() }
                                runCatching { recorder.reset(); recorder.release() }
                                mediaRecorder = null
                                listener.onVideoRecordingFinished(null, "Recorder start failed")
                                createPreviewSession(camera, preview, reader)
                            }
                        }
                        override fun onConfigureFailed(failed: CameraCaptureSession) {
                            failed.close()
                            runCatching { recorder.reset(); recorder.release() }
                            mediaRecorder = null
                            recordingFile = null
                            listener.onVideoRecordingFinished(null, "Recording session configuration failed")
                            // Restore the normal preview/capture session after a rejected
                            // encoder stream combination instead of leaving the camera idle.
                            if (device === camera) createPreviewSession(camera, preview, reader)
                        }
                    },
                    handler
                )
            } catch (t: Throwable) {
                runCatching { mediaRecorder?.reset(); mediaRecorder?.release() }
                mediaRecorder = null
                recordingFile = null
                listener.onVideoRecordingFinished(null, t.message ?: "Recorder setup failed")
            }
        }
    }

    fun stopRecording() {
        handler.post {
            if (!recording) return@post
            val recorder = mediaRecorder
            val file = recordingFile
            recording = false
            val camera = device
            val preview = previewSurface
            val reader = imageReader
            try {
                // Stop camera requests before finalizing the encoder so the MP4
                // receives a clean end-of-stream on devices with stricter HALs.
                runCatching { session?.stopRepeating() }
                runCatching { session?.abortCaptures() }
                runCatching { session?.close() }
                session = null
                recorder?.stop()
                recorder?.reset()
                recorder?.release()
                mediaRecorder = null
                recordingFile = null
                if (camera != null && preview != null && reader != null) {
                    createPreviewSession(camera, preview, reader)
                }
                listener.onVideoRecordingFinished(file, null)
            } catch (t: Throwable) {
                runCatching { recorder?.reset(); recorder?.release() }
                mediaRecorder = null
                recordingFile = null
                file?.delete()
                if (camera != null && preview != null && reader != null) {
                    createPreviewSession(camera, preview, reader)
                }
                listener.onVideoRecordingFinished(null, t.message ?: "Recording stop failed")
            }
        }
    }

    fun setZoom(ratio: Float) {
        val c = characteristics
        val range = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            c?.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        } else null
        currentZoom = if (range != null) ratio.coerceIn(range.lower, range.upper)
            else ratio.coerceAtLeast(1f)
        handler.post { applyRepeatingRequest() }
    }

    fun setTorch(enabled: Boolean) {
        torchEnabled = enabled
        handler.post { applyRepeatingRequest() }
    }

    fun setPhotoFlashMode(mode: Int) {
        photoFlashMode = mode.coerceIn(0, 2)
    }

    fun setExposureCompensation(value: Int) {
        exposureCompensation = value
        handler.post { applyRepeatingRequest() }
    }

    fun setVideoStabilization(enabled: Boolean) {
        stabilizationEnabled = enabled
        handler.post { applyRepeatingRequest() }
    }

    fun focusAt(normalizedX: Float, normalizedY: Float) {
        handler.post {
            val camera = device ?: return@post
            val activeSession = session ?: return@post
            val builder = repeatingBuilder ?: return@post
            try {
                val rect = sensorRect ?: return@post
                val x = (rect.left + normalizedX.coerceIn(0f, 1f) * rect.width()).toInt()
                val y = (rect.top + normalizedY.coerceIn(0f, 1f) * rect.height()).toInt()
                val half = (min(rect.width(), rect.height()) / 12).coerceAtLeast(1)
                val left = (x - half).coerceIn(rect.left, rect.right - 2)
                val top = (y - half).coerceIn(rect.top, rect.bottom - 2)
                val region = android.hardware.camera2.params.MeteringRectangle(
                    Rect(left, top, min(left + half * 2, rect.right),
                        min(top + half * 2, rect.bottom)),
                    android.hardware.camera2.params.MeteringRectangle.METERING_WEIGHT_MAX
                )
                val maxAfRegions = characteristics?.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
                val maxAeRegions = characteristics?.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
                if (maxAfRegions > 0) builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(region))
                if (maxAeRegions > 0) builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
                if (maxAfRegions > 0) {
                    builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
                    activeSession.capture(builder.build(), null, handler)
                    builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
                }
                activeSession.setRepeatingRequest(builder.build(), null, handler)
            } catch (t: Throwable) {
                listener.onCameraError("Focus failed: ${t.javaClass.simpleName}: ${t.message ?: "unknown"}")
            }
        }
    }

    private fun applyRepeatingRequest(onFirstCapture: (() -> Unit)? = null): Boolean {
        val activeSession = session ?: return false
        val builder = repeatingBuilder ?: return false
        return try {
            applyCommonControls(builder)
            if (onFirstCapture == null) {
                activeSession.setRepeatingRequest(builder.build(), null, handler)
            } else {
                var firstCaptureDelivered = false
                activeSession.setRepeatingRequest(
                    builder.build(),
                    object : CameraCaptureSession.CaptureCallback() {
                        override fun onCaptureCompleted(
                            session: CameraCaptureSession,
                            request: CaptureRequest,
                            result: android.hardware.camera2.TotalCaptureResult
                        ) {
                            if (!firstCaptureDelivered) {
                                firstCaptureDelivered = true
                                onFirstCapture()
                            }
                        }

                        override fun onCaptureFailed(
                            session: CameraCaptureSession,
                            request: CaptureRequest,
                            failure: android.hardware.camera2.CaptureFailure
                        ) {
                            listener.onCameraError(
                                "Preview capture failed: reason=${failure.reason}"
                            )
                        }
                    },
                    handler
                )
            }
            true
        } catch (t: Throwable) {
            listener.onCameraError(
                "Preview request failed: ${t.javaClass.simpleName}: ${t.message ?: "unknown"}"
            )
            false
        }
    }

    private fun applyCommonControls(builder: CaptureRequest.Builder) {
        val c = characteristics ?: return
        val active = sensorRect
        if (active != null) {
            val range = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            } else null
            if (range != null) {
                // A logical multi-camera may expose values below 1x for its ultrawide module.
                builder.set(CaptureRequest.CONTROL_ZOOM_RATIO,
                    currentZoom.coerceIn(range.lower, range.upper))
            } else {
                val maxZoom = (c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f)
                    .coerceAtLeast(1f)
                val zoom = currentZoom.coerceIn(1f, maxZoom)
                val cropWidth = (active.width() / zoom).toInt()
                val cropHeight = (active.height() / zoom).toInt()
                val left = active.centerX() - cropWidth / 2
                val top = active.centerY() - cropHeight / 2
                builder.set(CaptureRequest.SCALER_CROP_REGION,
                    Rect(left, top, left + cropWidth, top + cropHeight))
            }
        }
        val range = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        if (range != null) {
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,
                exposureCompensation.coerceIn(range.lower, range.upper))
        }
        val flashAvailable = c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        builder.set(CaptureRequest.FLASH_MODE,
            if (torchEnabled && flashAvailable) CaptureRequest.FLASH_MODE_TORCH
            else CaptureRequest.FLASH_MODE_OFF)
        // Use electronic video stabilization when the active camera advertises it.
        // Optical stabilization is enabled independently when the lens exposes OIS.
        // Devices without either capability are left on the explicit OFF/default path.
        val stabModes = c.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
            ?: intArrayOf()
        builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
            if (stabilizationEnabled && stabModes.contains(
                    CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
                )) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
            else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        val opticalModes = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
            ?: intArrayOf()
        if (opticalModes.isNotEmpty()) {
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                if (stabilizationEnabled && opticalModes.contains(
                        CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                    )) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF)
        }
    }

    private fun displayRotationDegrees(): Int {
        val rotation = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            appContext.display?.rotation ?: Surface.ROTATION_0
        } else {
            @Suppress("DEPRECATION")
            (appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
        }
        return when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
    }

    private fun jpegOrientation(): Int {
        val sensor = characteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val device = displayRotationDegrees()
        val front = characteristics?.get(CameraCharacteristics.LENS_FACING) ==
            CameraCharacteristics.LENS_FACING_FRONT
        return if (front) (sensor - device + 360) % 360 else (sensor + device) % 360
    }

    private fun choosePreviewSize(sizes: List<Size>, width: Int, height: Int): Size {
        if (sizes.isEmpty()) return Size(max(width, 640), max(height, 480))
        val targetRatio = width.toFloat() / max(1, height)
        return sizes.filter { it.width <= 1920 && it.height <= 1920 }
            .minByOrNull {
                abs(it.width.toFloat() / it.height - targetRatio) * 1000f +
                    abs(it.width - width) + abs(it.height - height)
            } ?: sizes.minByOrNull { abs(it.width - width) + abs(it.height - height) }!!
    }

    private fun closeCameraOnThread() {
        recording = false
        runCatching { mediaRecorder?.stop() }
        runCatching { mediaRecorder?.reset(); mediaRecorder?.release() }
        mediaRecorder = null
        recordingFile = null
        try { session?.stopRepeating() } catch (_: Exception) {}
        try { session?.close() } catch (_: Exception) {}
        session = null
        try { device?.close() } catch (_: Exception) {}
        device = null
        try { imageReader?.close() } catch (_: Exception) {}
        imageReader = null
        try { previewSurface?.release() } catch (_: Exception) {}
        previewSurface = null
        repeatingBuilder = null
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        handler.post {
            closeCameraOnThread()
            thread.quitSafely()
        }
    }
}
