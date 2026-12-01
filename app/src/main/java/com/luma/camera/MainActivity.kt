package com.luma.camera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageFormat
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.YuvImage
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore

import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts

import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val LumaBlack = Color(0xFF08090B)
private val LumaGold = Color(0xFFD9B64D)
private val LumaDarkText = Color(0xFF20232A)
private val IosYellow = Color(0xFFFFD60A)

private const val LIVE_FPS = 15

private fun stamp(): String =
    SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())

private fun zl(z: Float): String =
    if (abs(z - Math.round(z)) < .05f) "${Math.round(z)}"
    else String.format(Locale.US, "%.1f", z).removePrefix("0")

// ───────────────────────── Liquid glass ─────────────────────────

private val LocalGlass = compositionLocalOf { true }

@Composable
private fun Modifier.liquidGlass(
    shape: Shape,
    dark: Float = .20f,
    light: Float = 1f
): Modifier {
    if (!LocalGlass.current) {
        // mode non-glass: solid gelap, tanpa efek kilau
        return this.clip(shape)
            .background(Color(0xE61C1C1E))
            .border(1.dp, Color.White.copy(.12f), shape)
    }
    return this
        .clip(shape)
        .background(Color.Black.copy(alpha = dark))
        .background(
            Brush.verticalGradient(
                listOf(Color.White.copy(.26f * light), Color.White.copy(.07f * light))
            )
        )
        .drawBehind {
            drawRect(
                Brush.radialGradient(
                    listOf(Color.White.copy(.28f * light), Color.Transparent),
                    center = Offset(size.width * .22f, 0f),
                    radius = size.maxDimension * .9f
                )
            )
        }
        .border(
            1.dp,
            Brush.linearGradient(
                listOf(Color.White.copy(.70f), Color.White.copy(.10f), Color.White.copy(.35f))
            ),
            shape
        )
}

@Composable
private fun Modifier.bounceClick(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(
        if (pressed) .88f else 1f,
        spring(dampingRatio = .5f, stiffness = 600f),
        label = "press"
    )
    return this
        .graphicsLayer { scaleX = sc; scaleY = sc }
        .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick)
}

// ───────────────────────── Model ─────────────────────────

private enum class ShootMode(val title: String) {
    CINEMATIC("CINEMATIC"), VIDEO("VIDEO"), PHOTO("PHOTO")
}

private enum class FlashMode(val label: String) {
    OFF("OFF"), AUTO("AUTO"), ON("ON")
}

private val APERTURES = listOf(1.4f, 2.8f, 5.6f)

private enum class PhotoFilter(val title: String, val matrix: FloatArray) {
    ORIGINAL("Original", floatArrayOf(
        1f,0f,0f,0f,0f, 0f,1f,0f,0f,0f, 0f,0f,1f,0f,0f, 0f,0f,0f,1f,0f
    )),
    VIVID("Vivid", floatArrayOf(
        1.18f,0f,0f,0f,0f, 0f,1.18f,0f,0f,0f, 0f,0f,1.18f,0f,0f, 0f,0f,0f,1f,0f
    )),
    WARM("Warm", floatArrayOf(
        1.12f,0f,0f,0f,8f, 0f,1.02f,0f,0f,2f, 0f,0f,0.88f,0f,-5f, 0f,0f,0f,1f,0f
    )),
    COOL("Cool", floatArrayOf(
        .9f,0f,0f,0f,-3f, 0f,1.02f,0f,0f,0f, 0f,0f,1.15f,0f,8f, 0f,0f,0f,1f,0f
    )),
    MONO("Mono", floatArrayOf(
        .30f,.59f,.11f,0f,0f, .30f,.59f,.11f,0f,0f, .30f,.59f,.11f,0f,0f, 0f,0f,0f,1f,0f
    ))
}

// ───────────────────────── Lensa ─────────────────────────

/** factor = zoom relatif terhadap kamera utama. parentId != null → lensa fisik di dalam logical camera. */
private data class LensInfo(
    val id: String,
    val factor: Float,
    val maxZoom: Float,
    val parentId: String? = null
)

private data class LensPlan(val lenses: List<LensInfo>, val stops: List<Float>)

@OptIn(ExperimentalCamera2Interop::class)
private fun camId(info: CameraInfo): String? = try {
    Camera2CameraInfo.from(info).cameraId
} catch (_: Exception) {
    null
}

private fun eqFocal(ch: CameraCharacteristics): Float? {
    val f = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return null
    val s = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return null
    val d = Math.hypot(s.width.toDouble(), s.height.toDouble()).toFloat()
    return if (d > 0f) f * 43.27f / d else null
}

private fun megapixels(ch: CameraCharacteristics): Float {
    val px = ch.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE) ?: return 0f
    return px.width * px.height / 1_000_000f
}

@OptIn(ExperimentalCamera2Interop::class)
private fun buildSelector(facing: Int, lens: LensInfo?): CameraSelector {
    val b = CameraSelector.Builder().requireLensFacing(facing)
    if (lens != null && facing == CameraSelector.LENS_FACING_BACK) {
        val filterId = lens.parentId ?: lens.id
        b.addCameraFilter { infos -> infos.filter { camId(it) == filterId } }
        if (lens.parentId != null) {
            // CameraX 1.4+: pilih lensa fisik di dalam logical camera (lewat refleksi agar aman di versi lama)
            try {
                b.javaClass.getMethod("setPhysicalCameraId", String::class.java).invoke(b, lens.id)
            } catch (_: Throwable) {
            }
        }
    }
    return b.build()
}

/**
 * Menyusun daftar lensa dan "stop" zoom berdasarkan kemampuan perangkat:
 * - logical camera: lensa ultrawide/tele diambil dari ID fisik; yang terjangkau lewat zoom ratio
 *   hanya jadi tombol zoom, yang tidak terjangkau dibuka sebagai lensa fisik (CameraX 1.4+).
 * - kamera terpisah (non-logical): tiap ID jadi lensa sendiri.
 */
@OptIn(ExperimentalCamera2Interop::class)
private fun detectLensPlan(context: Context, provider: ProcessCameraProvider): LensPlan {
    val empty = LensPlan(emptyList(), emptyList())
    return try {
        val mgr = context.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
        val infos = provider.availableCameraInfos
        val mainInfo = CameraSelector.DEFAULT_BACK_CAMERA.filter(infos).firstOrNull() ?: return empty
        val mainId = camId(mainInfo) ?: return empty
        val mainCh = mgr.getCameraCharacteristics(mainId)
        val mainEq = eqFocal(mainCh) ?: return empty
        val zs = mainInfo.zoomState.value
        val mainMin = zs?.minZoomRatio ?: 1f
        val mainMax = zs?.maxZoomRatio ?: 1f

        val lenses = mutableListOf(LensInfo(mainId, 1f, mainMax))
        val stops = sortedSetOf(1f)
        val canPhysical = CameraSelector.Builder::class.java.methods.any { it.name == "setPhysicalCameraId" }
        val phys = if (Build.VERSION.SDK_INT >= 28) mainCh.physicalCameraIds.toList() else emptyList()

        if (phys.size >= 2) {
            for (pid in phys) {
                val ch = try {
                    mgr.getCameraCharacteristics(pid)
                } catch (_: Exception) {
                    continue
                }
                val eq = eqFocal(ch) ?: continue
                val f = eq / mainEq
                if (f in .85f..1.4f || megapixels(ch) < 5f) continue
                val snapped = Math.round(f * 10f) / 10f
                stops.add(snapped)
                // ultrawide yang TIDAK terjangkau lewat zoom ratio logical camera → buka lensa fisiknya
                if (f < 1f && mainMin > snapped * 1.05f && canPhysical &&
                    lenses.none { abs(it.factor - snapped) < .15f }
                ) {
                    lenses.add(LensInfo(pid, snapped, 5f, mainId))
                }
            }
        } else {
            for (info in infos) {
                val id = camId(info) ?: continue
                if (id == mainId) continue
                val ch = try {
                    mgr.getCameraCharacteristics(id)
                } catch (_: Exception) {
                    continue
                }
                if (ch.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) continue
                val eq = eqFocal(ch) ?: continue
                val f = eq / mainEq
                if (f in .85f..1.4f || megapixels(ch) < 5f) continue
                val snapped = Math.round(f * 10f) / 10f
                if (lenses.none { abs(it.factor - snapped) < .15f }) {
                    lenses.add(LensInfo(id, snapped, info.zoomState.value?.maxZoomRatio ?: 1f))
                    stops.add(snapped)
                }
            }
        }
        LensPlan(lenses.sortedBy { it.factor }, stops.toList())
    } catch (_: Exception) {
        empty
    }
}

/** Pilih lensa untuk zoom z, dengan hysteresis supaya tidak bolak-balik di batas. */
private fun pickLens(lenses: List<LensInfo>, z: Float, cur: LensInfo): LensInfo {
    var best = lenses.first()
    for (l in lenses) if (z >= l.factor - .001f) best = l
    if (best.factor < cur.factor && z > cur.factor - .08f) return cur
    return best
}

private fun dumpCameras(context: Context): String {
    val sb = StringBuilder()
    try {
        val mgr = context.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
        for (id in mgr.cameraIdList) {
            val ch = mgr.getCameraCharacteristics(id)
            val face = when (ch.get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_BACK -> "BACK"
                CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
                else -> "EXT"
            }
            val zr = if (Build.VERSION.SDK_INT >= 30) ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) else null
            val phys = if (Build.VERSION.SDK_INT >= 28) ch.physicalCameraIds.toList() else emptyList()
            val eq = eqFocal(ch)?.let { String.format(Locale.US, "%.0fmm", it) } ?: "?"
            sb.appendLine(
                "id $id · $face · $eq · zoom ${zr?.lower ?: "-"}–${zr?.upper ?: "-"} · " +
                    "fisik ${if (phys.isEmpty()) "-" else phys.joinToString(",")}"
            )
            for (p in phys) {
                try {
                    val pc = mgr.getCameraCharacteristics(p)
                    val peq = eqFocal(pc)?.let { String.format(Locale.US, "%.0fmm", it) } ?: "?"
                    sb.appendLine("   ↳ $p: $peq · ${String.format(Locale.US, "%.0f", megapixels(pc))}MP")
                } catch (_: Exception) {
                    sb.appendLine("   ↳ $p: tidak bisa dibaca aplikasi")
                }
            }
        }
    } catch (e: Exception) {
        sb.appendLine("gagal membaca kamera: ${e.javaClass.simpleName}")
    }
    return sb.toString()
}

// ───────────────────────── Stabilizer & kualitas video ─────────────────────────

/** (OIS didukung, EIS didukung) */
@OptIn(ExperimentalCamera2Interop::class)
private fun stabSupport(camera: Camera): Pair<Boolean, Boolean> = try {
    val c2 = Camera2CameraInfo.from(camera.cameraInfo)
    val ois = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
        ?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true
    val eis = c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
        ?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true
    ois to eis
} catch (_: Exception) {
    false to false
}

@OptIn(ExperimentalCamera2Interop::class)
private fun applyStabilization(camera: Camera, ois: Boolean, eis: Boolean) {
    try {
        val b = CaptureRequestOptions.Builder()
        b.setCaptureRequestOption(
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
            if (ois) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
            else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF
        )
        b.setCaptureRequestOption(
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
            if (eis) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
            else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
        )
        Camera2CameraControl.from(camera.cameraControl).setCaptureRequestOptions(b.build())
    } catch (_: Exception) {
    }
}

private fun qualityLabel(q: Quality): String? = when (q) {
    Quality.UHD -> "4K"
    Quality.FHD -> "1080p"
    Quality.HD -> "720p"
    Quality.SD -> "480p"
    else -> null
}

private fun qualityOf(label: String): Quality = when (label) {
    "4K" -> Quality.UHD
    "720p" -> Quality.HD
    "480p" -> Quality.SD
    else -> Quality.FHD
}

// ───────────────────────── Motion Photo (sebelum + sesudah shutter) ─────────────────────────

/** Buffer cincin berisi ±5 detik frame (JPEG kecil, ~15 fps) dari ImageAnalysis. */
private class FrameRing {
    class Frame(val tNs: Long, val jpeg: ByteArray)

    private val frames = ArrayDeque<Frame>()
    @Volatile var w = 0
    @Volatile var h = 0
    @Volatile var rotation = 0
    private var lastNs = 0L

    fun onFrame(img: ImageProxy) {
        val now = System.nanoTime()
        if (now - lastNs < 1_000_000_000L / LIVE_FPS - 4_000_000L) return
        lastNs = now
        try {
            val nv21 = yuvToNv21(img)
            val out = ByteArrayOutputStream(90_000)
            YuvImage(nv21, ImageFormat.NV21, img.width, img.height, null)
                .compressToJpeg(Rect(0, 0, img.width, img.height), 70, out)
            w = img.width
            h = img.height
            rotation = img.imageInfo.rotationDegrees
            synchronized(frames) {
                frames.addLast(Frame(now, out.toByteArray()))
                while (frames.isNotEmpty() && now - frames.first().tNs > 5_000_000_000L) frames.removeFirst()
            }
        } catch (_: Exception) {
        }
    }

    fun count(): Int = synchronized(frames) { frames.size }

    fun snapshot(fromNs: Long, toNs: Long): List<Frame> =
        synchronized(frames) { frames.filter { it.tNs in fromNs..toNs } }
}

private fun yuvToNv21(img: ImageProxy): ByteArray {
    val w = img.width
    val h = img.height
    val out = ByteArray(w * h * 3 / 2)
    val yP = img.planes[0]
    val uP = img.planes[1]
    val vP = img.planes[2]
    val yB = yP.buffer
    val uB = uP.buffer
    val vB = vP.buffer
    var pos = 0
    for (r in 0 until h) {
        yB.position(r * yP.rowStride)
        yB.get(out, pos, w)
        pos += w
    }
    for (r in 0 until h / 2) {
        for (c in 0 until w / 2) {
            out[pos++] = vB.get(r * vP.rowStride + c * vP.pixelStride)
            out[pos++] = uB.get(r * uP.rowStride + c * uP.pixelStride)
        }
    }
    return out
}

private fun fillYuv(image: android.media.Image, bmp: Bitmap) {
    val w = bmp.width
    val h = bmp.height
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    val yP = image.planes[0]
    val uP = image.planes[1]
    val vP = image.planes[2]
    val yB = yP.buffer
    val uB = uP.buffer
    val vB = vP.buffer
    for (y in 0 until h) {
        for (x in 0 until w) {
            val c = px[y * w + x]
            val r = (c shr 16) and 255
            val g = (c shr 8) and 255
            val b = c and 255
            yB.put(y * yP.rowStride + x * yP.pixelStride,
                (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).coerceIn(0, 255).toByte())
            if (y % 2 == 0 && x % 2 == 0) {
                val ci = y / 2
                val cj = x / 2
                uB.put(ci * uP.rowStride + cj * uP.pixelStride,
                    (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte())
                vB.put(ci * vP.rowStride + cj * vP.pixelStride,
                    (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128).coerceIn(0, 255).toByte())
            }
        }
    }
}

private fun encodeFramesToMp4(
    frames: List<FrameRing.Frame>, w: Int, h: Int, rotation: Int, out: File
): Boolean {
    var codec: MediaCodec? = null
    var muxer: MediaMuxer? = null
    var started = false
    try {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 5_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, LIVE_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec = enc
        enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        val mux = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        muxer = mux
        mux.setOrientationHint(rotation)

        val info = MediaCodec.BufferInfo()
        val frameUs = 1_000_000L / LIVE_FPS
        var track = -1
        var idx = 0
        var inDone = false
        var outDone = false
        while (!outDone) {
            if (!inDone) {
                val ii = enc.dequeueInputBuffer(10_000)
                if (ii >= 0) {
                    if (idx >= frames.size) {
                        enc.queueInputBuffer(ii, 0, 0, idx * frameUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inDone = true
                    } else {
                        val jpg = frames[idx].jpeg
                        val bmp = BitmapFactory.decodeByteArray(jpg, 0, jpg.size)
                        val img = enc.getInputImage(ii)
                        if (bmp != null && img != null && bmp.width == w && bmp.height == h) fillYuv(img, bmp)
                        bmp?.recycle()
                        enc.queueInputBuffer(ii, 0, w * h * 3 / 2, idx * frameUs, 0)
                        idx++
                    }
                }
            }
            val oi = enc.dequeueOutputBuffer(info, 10_000)
            if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = mux.addTrack(enc.outputFormat)
                mux.start()
                started = true
            } else if (oi >= 0) {
                val buf = enc.getOutputBuffer(oi)
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                if (buf != null && info.size > 0 && started) {
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    mux.writeSampleData(track, buf, info)
                }
                enc.releaseOutputBuffer(oi, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
            }
        }
        return started
    } catch (_: Exception) {
        return false
    } finally {
        try { codec?.stop() } catch (_: Exception) {}
        try { codec?.release() } catch (_: Exception) {}
        try { if (started) muxer?.stop() } catch (_: Exception) {}
        try { muxer?.release() } catch (_: Exception) {}
    }
}

/** JPEG + XMP (Google Motion Photo / MicroVideo) + MP4 ditempel di akhir file. */
private fun buildMotionPhoto(jpeg: ByteArray, mp4: ByteArray, presentationUs: Long): ByteArray {
    val xmp = """<?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" xmlns:GCamera="http://ns.google.com/photos/1.0/camera/" xmlns:Container="http://ns.google.com/photos/1.0/container/" xmlns:Item="http://ns.google.com/photos/1.0/container/item/" GCamera:MotionPhoto="1" GCamera:MotionPhotoVersion="1" GCamera:MotionPhotoPresentationTimestampUs="$presentationUs" GCamera:MicroVideo="1" GCamera:MicroVideoVersion="1" GCamera:MicroVideoOffset="${mp4.size}" GCamera:MicroVideoPresentationTimestampUs="$presentationUs"><Container:Directory><rdf:Seq><rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/></rdf:li><rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="${mp4.size}" Item:Padding="0"/></rdf:li></rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>
<?xpacket end="w"?>"""
    val header = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1)
    val xmpBytes = xmp.toByteArray(Charsets.UTF_8)
    val segLen = 2 + header.size + xmpBytes.size

    // sisipkan setelah segmen APP0 / APP1(Exif) di awal file
    var at = 2
    while (at + 4 < jpeg.size && (jpeg[at].toInt() and 0xFF) == 0xFF) {
        val marker = jpeg[at + 1].toInt() and 0xFF
        if (marker != 0xE0 && marker != 0xE1) break
        val len = ((jpeg[at + 2].toInt() and 0xFF) shl 8) or (jpeg[at + 3].toInt() and 0xFF)
        at += 2 + len
    }

    val out = ByteArrayOutputStream(jpeg.size + mp4.size + segLen + 4)
    out.write(jpeg, 0, at)
    out.write(0xFF)
    out.write(0xE1)
    out.write((segLen shr 8) and 0xFF)
    out.write(segLen and 0xFF)
    out.write(header)
    out.write(xmpBytes)
    out.write(jpeg, at, jpeg.size - at)
    out.write(mp4)
    return out.toByteArray()
}

// ───────────────────────── Cinematic (blur kedalaman ala titik fokus) ─────────────────────────

/** Blur latar di luar elips fokus. fx/fy = titik fokus (0..1), ap = indeks bukaan. */
private fun cinematicBlur(src: Bitmap, fx: Float, fy: Float, ap: Int): Bitmap {
    val w = src.width
    val h = src.height
    val sw = max(2, w / 18)
    val sh = max(2, h / 18)
    val tiny = Bitmap.createScaledBitmap(src, sw, sh, true)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = AndroidCanvas(out)
    val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    c.drawBitmap(tiny, null, Rect(0, 0, w, h), smooth)
    tiny.recycle()

    val layer = c.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), null)
    c.drawBitmap(src, 0f, 0f, null)
    val r = min(w, h) * (0.26f + 0.12f * ap)
    val mask = Paint().apply {
        shader = RadialGradient(
            fx * w, fy * h, r * 1.7f,
            intArrayOf(android.graphics.Color.BLACK, android.graphics.Color.BLACK, android.graphics.Color.TRANSPARENT),
            floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP
        )
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), mask)
    c.restoreToCount(layer)
    return out
}

private data class LumaConfig(
    val name: String = "LUMA Natural",
    val hdrEnabled: Boolean = true,
    val hdrStrength: Float = 0.5f,
    val noiseReduction: Float = 0.5f,
    val sharpening: Float = 0.3f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val nightModeEnabled: Boolean = false,
    val nightStrength: Float = 0.5f
) {
    fun validated(): LumaConfig = copy(
        name = name.take(40).ifBlank { "Imported Config" },
        hdrStrength = hdrStrength.coerceIn(0f, 1f),
        noiseReduction = noiseReduction.coerceIn(0f, 1f),
        sharpening = sharpening.coerceIn(0f, 1f),
        contrast = contrast.coerceIn(0.5f, 2f),
        saturation = saturation.coerceIn(0f, 2f),
        temperature = temperature.coerceIn(-100f, 100f),
        tint = tint.coerceIn(-100f, 100f),
        nightStrength = nightStrength.coerceIn(0f, 1f)
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("format", "LUMA_CONFIG")
        put("version", 1)
        put("name", name)
        put("hdrEnabled", hdrEnabled)
        put("hdrStrength", hdrStrength)
        put("noiseReduction", noiseReduction)
        put("sharpening", sharpening)
        put("contrast", contrast)
        put("saturation", saturation)
        put("temperature", temperature)
        put("tint", tint)
        put("nightModeEnabled", nightModeEnabled)
        put("nightStrength", nightStrength)
    }

    companion object {
        fun fromJson(json: JSONObject): LumaConfig {
            require(json.optString("format") == "LUMA_CONFIG") { "File bukan konfigurasi LUMA" }
            require(json.optInt("version", 0) == 1) { "Versi konfigurasi tidak didukung" }
            return LumaConfig(
                name = json.optString("name", "Imported Config"),
                hdrEnabled = json.optBoolean("hdrEnabled", true),
                hdrStrength = json.optDouble("hdrStrength", .5).toFloat(),
                noiseReduction = json.optDouble("noiseReduction", .5).toFloat(),
                sharpening = json.optDouble("sharpening", .3).toFloat(),
                contrast = json.optDouble("contrast", 1.0).toFloat(),
                saturation = json.optDouble("saturation", 1.0).toFloat(),
                temperature = json.optDouble("temperature", 0.0).toFloat(),
                tint = json.optDouble("tint", 0.0).toFloat(),
                nightModeEnabled = json.optBoolean("nightModeEnabled", false),
                nightStrength = json.optDouble("nightStrength", .5).toFloat()
            ).validated()
        }
    }
}

private class LumaConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("luma_config_engine", Context.MODE_PRIVATE)
    private val prefix = "profile_"

    fun builtIns() = listOf(
        LumaConfig(name = "LUMA Natural"),
        LumaConfig(name = "LUMA HDR+", hdrStrength = .8f, noiseReduction = .65f,
            sharpening = .45f, contrast = 1.05f),
        LumaConfig(name = "LUMA Night", hdrStrength = .9f, noiseReduction = .9f,
            sharpening = .25f, nightModeEnabled = true, nightStrength = .9f),
        LumaConfig(name = "LUMA Cinematic", hdrStrength = .35f, noiseReduction = .3f,
            sharpening = .25f, contrast = 1.15f, saturation = .9f)
    )

    fun all(): List<LumaConfig> {
        val saved = prefs.all.filterKeys { it.startsWith(prefix) }.values.mapNotNull { raw ->
            runCatching { LumaConfig.fromJson(JSONObject(raw as String)) }.getOrNull()
        }
        return (saved + builtIns()).distinctBy { it.name }
    }

    fun save(config: LumaConfig) {
        val safe = config.validated()
        prefs.edit().putString(prefix + safe.name, safe.toJson().toString()).apply()
    }

    fun active(): LumaConfig {
        val name = prefs.getString("active", "LUMA Natural") ?: "LUMA Natural"
        return all().firstOrNull { it.name == name } ?: builtIns().first()
    }

    fun activate(config: LumaConfig) {
        save(config)
        prefs.edit().putString("active", config.name).apply()
    }

    fun import(context: Context, uri: android.net.Uri): LumaConfig {
        val raw = context.contentResolver.openInputStream(uri)?.use {
            it.bufferedReader().readText()
        } ?: error("File tidak bisa dibuka")
        require(raw.length <= 100_000) { "File konfigurasi terlalu besar" }
        val config = LumaConfig.fromJson(JSONObject(raw))
        save(config)
        activate(config)
        return config
    }

    fun export(context: Context, uri: android.net.Uri, config: LumaConfig) {
        context.contentResolver.openOutputStream(uri)?.use {
            it.write(config.validated().toJson().toString(4).toByteArray(Charsets.UTF_8))
        } ?: error("File tujuan tidak bisa dibuka")
    }
}

class MainActivity : ComponentActivity() {
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        setContent { LumaCameraApp() }
    }
}

// ───────────────────────── App ─────────────────────────

@Composable
private fun LumaCameraApp() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val executor = remember { ContextCompat.getMainExecutor(context) }
    val analysisExecutor = remember { java.util.concurrent.Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { analysisExecutor.shutdown() } }
    val ring = remember { FrameRing() }
    val prefs = remember { context.getSharedPreferences("luma_settings", 0) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    val configStore = remember { LumaConfigStore(context) }
    var activeConfig by remember { mutableStateOf(configStore.active()) }
    var configOpen by remember { mutableStateOf(false) }
    var configMessage by remember { mutableStateOf("") }
    var pendingExportConfig by remember { mutableStateOf<LumaConfig?>(null) }

    val importConfigLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching { configStore.import(context, uri) }
                .onSuccess {
                    activeConfig = it
                    configMessage = "Config ${it.name} berhasil diimpor"
                }
                .onFailure { configMessage = "Import gagal: ${it.message ?: "file tidak valid"}" }
        }
    }

    val exportConfigLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val config = pendingExportConfig
        if (uri != null && config != null) {
            runCatching { configStore.export(context, uri, config) }
                .onSuccess { configMessage = "Config berhasil diekspor" }
                .onFailure { configMessage = "Export gagal: ${it.message ?: "kesalahan file"}" }
        }
        pendingExportConfig = null
    }

    var language by remember { mutableStateOf(prefs.getString("language", "id") ?: "id") }
    val en = language == "en"
    fun tr(id: String, eng: String) = if (en) eng else id

    var welcomeDone by remember { mutableStateOf(prefs.getBoolean("welcome_done", false)) }

    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var audioGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        audioGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    var facing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var mode by remember { mutableStateOf(ShootMode.PHOTO) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var flashMode by remember { mutableStateOf(FlashMode.OFF) }
    var torch by remember { mutableStateOf(false) }
    var fastFlash by remember { mutableStateOf(prefs.getBoolean("fast_flash", true)) }
    var glass by remember { mutableStateOf(prefs.getBoolean("glass", true)) }

    var settingsOpen by remember { mutableStateOf(false) }
    var diagnosticsOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var menuPage by remember { mutableStateOf("main") }
    var livePhotoClip by remember { mutableStateOf(false) }
    var liveSupported by remember { mutableStateOf(true) }
    var focusLocked by remember { mutableStateOf(false) }
    var lastFocusPoint by remember { mutableStateOf<Pair<Float, Float>?>(null) }

    var timerSec by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(0) }
    var timerActive by remember { mutableStateOf(false) }

    var zoom by remember { mutableFloatStateOf(1f) }          // zoom tampilan (1x = kamera utama)
    var zoomByTap by remember { mutableStateOf(false) }
    var exposure by remember { mutableIntStateOf(0) }
    var ratio by remember { mutableStateOf("3:4") }
    var quality by remember { mutableStateOf("1080p") }
    var videoQualities by remember { mutableStateOf(listOf("1080p", "720p")) }
    var filter by remember { mutableStateOf(PhotoFilter.ORIGINAL) }
    var grid by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }
    var diagnosticText by remember { mutableStateOf("") }
    var lastPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var lastMediaUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var lastMediaIsVideo by remember { mutableStateOf(false) }

    var flashTarget by remember { mutableFloatStateOf(0f) }
    var screenFlash by remember { mutableStateOf(false) }

    var oisOn by remember { mutableStateOf(true) }
    var eisOn by remember { mutableStateOf(true) }
    var oisSupported by remember { mutableStateOf(false) }
    var eisSupported by remember { mutableStateOf(false) }

    var apertureIdx by remember { mutableIntStateOf(1) }
    var focusFrac by remember { mutableStateOf(.5f to .5f) }
    var liveFrame by remember { mutableStateOf<Bitmap?>(null) }

    // Multi-lens
    var backLenses by remember { mutableStateOf<List<LensInfo>>(emptyList()) }
    var opticalStops by remember { mutableStateOf<List<Float>>(emptyList()) }
    var lensesDetected by remember { mutableStateOf(false) }
    var currentLensId by remember { mutableStateOf<String?>(null) }
    var switching by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<Bitmap?>(null) }
    var snapshotShow by remember { mutableStateOf(false) }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    val camZoomState = camera?.cameraInfo?.zoomState?.value
    val minZoom = camZoomState?.minZoomRatio ?: 1f
    val maxZoom = camZoomState?.maxZoomRatio ?: 1f

    val multiLens = facing == CameraSelector.LENS_FACING_BACK && backLenses.size >= 2
    val mainLens = backLenses.minByOrNull { abs(it.factor - 1f) }
    val currentLens = backLenses.firstOrNull { it.id == currentLensId } ?: mainLens
    val userMin = if (multiLens) backLenses.first().factor else minZoom
    val userMax = if (multiLens) {
        backLenses.maxOf { it.factor * it.maxZoom }.coerceAtMost(20f)
    } else maxZoom

    // zoom halus: pegas lembut untuk tap, respons cepat untuk pinch
    val animZoom by animateFloatAsState(
        targetValue = zoom.coerceIn(userMin, userMax.coerceAtLeast(userMin)),
        animationSpec = if (zoomByTap) spring(dampingRatio = 1f, stiffness = 140f)
        else spring(dampingRatio = 1f, stiffness = 900f),
        label = "zoom"
    )

    val blurR by animateDpAsState(if (menuOpen) 22.dp else 0.dp, tween(350), label = "blur")
    val dimA by animateFloatAsState(if (menuOpen) .28f else 0f, tween(300), label = "dim")
    val controlsAlpha by animateFloatAsState(if (menuOpen) 0f else 1f, tween(220), label = "ctrl")
    val snapAlpha by animateFloatAsState(
        if (snapshotShow) 1f else 0f,
        tween(if (snapshotShow) 60 else 380),
        label = "snap"
    )
    val flashAlpha by animateFloatAsState(
        flashTarget,
        tween(if (flashTarget > 0f) 30 else 260),
        label = "shutterflash"
    )

    LaunchedEffect(status) {
        if (status.isNotEmpty()) {
            delay(if (status.contains("FAILED")) 5000 else 2500)
            status = ""
        }
    }

    LaunchedEffect(flashTarget) {
        if (flashTarget > 0f) {
            delay(70)
            flashTarget = 0f
        }
    }

    LaunchedEffect(snapshotShow) {
        if (snapshotShow) {
            delay(1600)           // pengaman bila stream tidak pernah melapor
            snapshotShow = false
            switching = false
        } else {
            delay(450)
            snapshot = null
        }
    }

    LaunchedEffect(screenFlash) {
        val act = context as? android.app.Activity ?: return@LaunchedEffect
        val lp = act.window.attributes
        lp.screenBrightness =
            if (screenFlash) 1f else android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        act.window.attributes = lp
    }

    fun loadThumb(uri: android.net.Uri, video: Boolean): Bitmap? = try {
        if (Build.VERSION.SDK_INT >= 29) {
            context.contentResolver.loadThumbnail(uri, android.util.Size(320, 320), null)
        } else if (!video) {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        } else null
    } catch (_: Exception) {
        null
    }

    fun refreshLatestMedia() {
        try {
            fun latest(collection: android.net.Uri, dateCol: String, idCol: String): Pair<Long, android.net.Uri>? {
                context.contentResolver.query(
                    collection, arrayOf(idCol, dateCol), null, null, "$dateCol DESC"
                )?.use { c ->
                    if (c.moveToFirst()) {
                        return Pair(
                            c.getLong(1),
                            android.content.ContentUris.withAppendedId(collection, c.getLong(0))
                        )
                    }
                }
                return null
            }

            val img = latest(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media._ID
            )
            val vid = latest(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media._ID
            )
            val pick = listOfNotNull(
                img?.let { Triple(it.first, it.second, false) },
                vid?.let { Triple(it.first, it.second, true) }
            ).maxByOrNull { it.first } ?: return

            lastMediaUri = pick.second
            lastMediaIsVideo = pick.third
            lastPhoto = loadThumb(pick.second, pick.third)
        } catch (_: Exception) {
        }
    }

    fun setTorch(enabled: Boolean) {
        val active = camera ?: return
        if (!active.cameraInfo.hasFlashUnit() || facing != CameraSelector.LENS_FACING_BACK) {
            torch = false
            status = tr("FLASH TIDAK DIDUKUNG", "TORCH NOT SUPPORTED")
            return
        }
        try {
            active.cameraControl.enableTorch(enabled)
            torch = enabled
            status = if (enabled) "TORCH ON" else ""
        } catch (_: Exception) {
            torch = false
            status = tr("FLASH GAGAL", "TORCH FAILED")
        }
    }

    // Flash ON memakai "flash kilat" (torch singkat) agar tanpa jeda pre-flash; AUTO diserahkan ke CameraX.
    fun imageFlash(): Int =
        if (facing != CameraSelector.LENS_FACING_BACK) ImageCapture.FLASH_MODE_OFF
        else when (flashMode) {
            FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
            FlashMode.ON -> if (fastFlash) ImageCapture.FLASH_MODE_OFF else ImageCapture.FLASH_MODE_ON
        }

    fun cyclePhotoFlash() {
        flashMode = when (flashMode) {
            FlashMode.OFF -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.ON
            FlashMode.ON -> FlashMode.OFF
        }
        capture?.flashMode = imageFlash()
        status = "FLASH ${flashMode.label}"
    }

    fun onFlashClick() {
        if (mode == ShootMode.VIDEO) setTorch(!torch) else cyclePhotoFlash()
    }

    fun focusAt(x: Float, y: Float, lock: Boolean) {
        val active = camera ?: return
        try {
            val point = previewView.meteringPointFactory.createPoint(x, y)
            val action = FocusMeteringAction.Builder(point)
                .addPoint(point, FocusMeteringAction.FLAG_AF)
                .addPoint(point, FocusMeteringAction.FLAG_AE)
                .apply {
                    if (lock) disableAutoCancel()
                    else setAutoCancelDuration(3, TimeUnit.SECONDS)
                }
                .build()
            val future = active.cameraControl.startFocusAndMetering(action)
            future.addListener({
                status = try {
                    if (future.get().isFocusSuccessful) "FOCUS OK" else "FOCUS NOT CONFIRMED"
                } catch (_: Exception) {
                    "FOCUS UNAVAILABLE"
                }
            }, executor)
            focusLocked = lock
            lastFocusPoint = x to y
        } catch (_: Exception) {
            status = "FOCUS UNAVAILABLE"
        }
    }

    fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val multi = facing == CameraSelector.LENS_FACING_BACK && backLenses.size >= 2
            val lens = if (multi) {
                backLenses.firstOrNull { it.id == currentLensId }
                    ?: backLenses.minByOrNull { abs(it.factor - 1f) }
            } else null
            val wantAnalysis = livePhotoClip && liveSupported
            try {
                val provider = future.get()
                val selector = buildSelector(facing, lens)

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                val image = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetAspectRatio(
                        if (ratio == "9:16") androidx.camera.core.AspectRatio.RATIO_16_9
                        else androidx.camera.core.AspectRatio.RATIO_4_3
                    )
                    .setFlashMode(imageFlash())
                    .build()

                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(
                            qualityOf(quality),
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                        )
                    )
                    .build()
                val video = VideoCapture.withOutput(recorder)

                @Suppress("DEPRECATION")
                val analysis = if (wantAnalysis) {
                    ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setTargetResolution(android.util.Size(720, 1280))
                        .build().also {
                            it.setAnalyzer(analysisExecutor) { img ->
                                try {
                                    ring.onFrame(img)
                                } finally {
                                    img.close()
                                }
                            }
                        }
                } else null

                provider.unbindAll()

                if (snapshotShow) {
                    var sawIdle = false
                    previewView.previewStreamState.observe(lifecycle, object : Observer<PreviewView.StreamState> {
                        override fun onChanged(value: PreviewView.StreamState) {
                            if (value == PreviewView.StreamState.IDLE) sawIdle = true
                            if (value == PreviewView.StreamState.STREAMING && sawIdle) {
                                snapshotShow = false
                                switching = false
                                previewView.previewStreamState.removeObserver(this)
                            }
                        }
                    })
                }

                val bound = if (analysis != null) {
                    provider.bindToLifecycle(lifecycle, selector, preview, image, video, analysis)
                } else {
                    provider.bindToLifecycle(lifecycle, selector, preview, image, video)
                }

                camera = bound
                capture = image
                videoCapture = video

                // kualitas video yang benar-benar didukung perangkat
                val sq = try {
                    QualitySelector.getSupportedQualities(bound.cameraInfo).mapNotNull { qualityLabel(it) }
                } catch (_: Exception) {
                    emptyList()
                }
                if (sq.isNotEmpty()) {
                    videoQualities = sq
                    if (quality !in sq) quality = if ("1080p" in sq) "1080p" else sq.first()
                }

                val (o, e) = stabSupport(bound)
                oisSupported = o
                eisSupported = e

                val zs = bound.cameraInfo.zoomState.value
                val minZ = zs?.minZoomRatio ?: 1f
                val maxZ = zs?.maxZoomRatio ?: 1f
                val camZoom = if (lens != null) animZoom / lens.factor else animZoom
                bound.cameraControl.setZoomRatio(camZoom.coerceIn(minZ, maxZ))

                torch = false
                bound.cameraControl.enableTorch(false)
                exposure = 0
                focusLocked = false
                status = ""
                if (!snapshotShow) switching = false
            } catch (e: Exception) {
                camera = null
                capture = null
                videoCapture = null
                switching = false
                snapshotShow = false
                if (wantAnalysis) {
                    // 4 use case sekaligus tidak didukung → matikan LIVE dan bind ulang otomatis
                    liveSupported = false
                    livePhotoClip = false
                    status = tr("LIVE TIDAK DIDUKUNG DI KAMERA INI", "LIVE NOT SUPPORTED ON THIS CAMERA")
                } else if (multi) {
                    backLenses = emptyList()
                    currentLensId = null
                    status = tr("LENSA LAIN TIDAK BISA DIBUKA", "OTHER LENS UNAVAILABLE")
                } else {
                    status = "CAMERA ERROR: ${e.javaClass.simpleName}"
                }
            }
        }, executor)
    }

    // Deteksi lensa sekali setelah izin kamera diberikan
    LaunchedEffect(granted) {
        if (granted) {
            val f = ProcessCameraProvider.getInstance(context)
            f.addListener({
                val plan = try {
                    detectLensPlan(context, f.get())
                } catch (_: Exception) {
                    LensPlan(emptyList(), emptyList())
                }
                opticalStops = plan.stops
                backLenses = if (plan.lenses.size >= 2) plan.lenses else emptyList()
                if (backLenses.size >= 2) {
                    currentLensId = backLenses.minByOrNull { abs(it.factor - 1f) }?.id
                }
                lensesDetected = true
            }, executor)
        }
    }

    LaunchedEffect(
        granted, lensesDetected, facing, ratio, quality, currentLensId, backLenses.size, livePhotoClip
    ) {
        if (granted && lensesDetected && !isRecording) bindCamera()
    }

    // Stabilizer: OIS selalu bila diminta, EIS hanya saat mode VIDEO (EIS memotong sedikit bingkai)
    LaunchedEffect(camera, oisOn, eisOn, mode, oisSupported, eisSupported) {
        val c = camera ?: return@LaunchedEffect
        applyStabilization(c, oisOn && oisSupported, eisOn && eisSupported && mode == ShootMode.VIDEO)
    }

    // Terapkan zoom + pindah lensa otomatis saat zoom melewati batas lensa
    LaunchedEffect(animZoom, multiLens, isRecording, camera) {
        if (!multiLens) {
            camera?.cameraControl?.setZoomRatio(animZoom.coerceIn(minZoom, maxZoom))
            return@LaunchedEffect
        }
        val cur = currentLens ?: return@LaunchedEffect
        if (switching) return@LaunchedEffect
        if (!isRecording) {
            val want = pickLens(backLenses, animZoom, cur)
            if (want.id != cur.id) {
                switching = true
                snapshot = try {
                    previewView.bitmap
                } catch (_: Exception) {
                    null
                }
                snapshotShow = snapshot != null
                currentLensId = want.id
                return@LaunchedEffect
            }
        }
        camera?.cameraControl?.setZoomRatio((animZoom / cur.factor).coerceIn(minZoom, maxZoom))
    }

    // Snapshot kecil preview: dipakai untuk blur bezel dan overlay blur Cinematic
    LaunchedEffect(camera, glass, mode, ratio, isRecording) {
        if (camera == null) return@LaunchedEffect
        val needed = (glass && ratio != "9:16") || mode == ShootMode.CINEMATIC
        while (needed && isActive) {
            if (!isRecording && !switching && !menuOpen) {
                val full = try {
                    previewView.bitmap
                } catch (_: Exception) {
                    null
                }
                if (full != null) {
                    liveFrame = Bitmap.createScaledBitmap(
                        full, max(2, full.width / 14), max(2, full.height / 14), true
                    )
                    full.recycle()
                }
            }
            delay(if (mode == ShootMode.CINEMATIC) 90L else 220L)
        }
    }

    LaunchedEffect(granted) {
        if (granted) refreshLatestMedia()
    }

    fun scanDiagnostics(): String {
        val z = camera?.cameraInfo?.zoomState?.value
        val lensText = if (backLenses.size >= 2) {
            backLenses.joinToString { "${zl(it.factor)}x (id ${it.id}${if (it.parentId != null) " fisik" else ""})" }
        } else {
            "tidak ada lensa terpisah (satu kamera, atau logical camera yang diatur sistem)"
        }
        return """
            LUMA DEVICE CHECK
            Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
            Model: ${Build.MANUFACTURER} ${Build.MODEL}
            CameraX zoom aktif: ${z?.minZoomRatio ?: "-"}x – ${z?.maxZoomRatio ?: "-"}x
            Lensa dipakai app: $lensText
            Stop zoom optik: ${if (opticalStops.isEmpty()) "-" else opticalStops.joinToString { zl(it) }}
            OIS: ${if (oisSupported) "ada" else "tidak ada"} · EIS: ${if (eisSupported) "ada" else "tidak ada"}
            Kualitas video: ${videoQualities.joinToString()}
            Torch: ${if (camera?.cameraInfo?.hasFlashUnit() == true) "AVAILABLE" else "NOT DETECTED"}
            LIVE: ${if (liveSupported) "didukung" else "tidak didukung"}

            DAFTAR KAMERA (Camera2)
        """.trimIndent() + "\n" + dumpCameras(context)
    }

    fun insertJpeg(bytes: ByteArray): android.net.Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "LUMA_${stamp()}.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/LumaCamera")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        lastMediaUri = uri
        lastMediaIsVideo = false
        return uri
    }

    fun finishLivePhoto(jpeg: ByteArray, markNs: Long) {
        scope.launch {
            val waitMs = (markNs + 1_500_000_000L - System.nanoTime()) / 1_000_000L + 150L
            if (waitMs > 0) delay(waitMs)
            val frames = ring.snapshot(markNs - 1_500_000_000L, markNs + 1_500_000_000L)
            val bytes = withContext(Dispatchers.Default) {
                if (frames.size < 8) {
                    jpeg
                } else {
                    val tmp = File(context.cacheDir, "luma_live_${stamp()}.mp4")
                    val ok = encodeFramesToMp4(frames, ring.w, ring.h, ring.rotation, tmp)
                    if (!ok) {
                        tmp.delete()
                        jpeg
                    } else {
                        val mp4 = tmp.readBytes()
                        tmp.delete()
                        val before = frames.count { it.tNs < markNs }
                        buildMotionPhoto(jpeg, mp4, before * 1_000_000L / LIVE_FPS)
                    }
                }
            }
            val uri = try {
                insertJpeg(bytes)
            } catch (_: Exception) {
                null
            }
            status = when {
                uri == null -> "PHOTO PROCESS FAILED"
                bytes.size > jpeg.size -> tr("FOTO LIVE TERSIMPAN", "LIVE PHOTO SAVED")
                else -> tr("FOTO TERSIMPAN (LIVE GAGAL)", "PHOTO SAVED (LIVE FAILED)")
            }
        }
    }

    fun saveFilteredPhoto(temp: File, markNs: Long?) {
        try {
            val source = BitmapFactory.decodeFile(temp.absolutePath) ?: error("Cannot decode photo")
            var outputBitmap = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val canvas = AndroidCanvas(outputBitmap)
            val config = activeConfig.validated()

            val combinedMatrix = ColorMatrix(filter.matrix).apply {
                postConcat(ColorMatrix().apply { setSaturation(config.saturation) })
                val c = config.contrast
                val offset = 128f * (1f - c)
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            c, 0f, 0f, 0f, offset + config.temperature * .12f,
                            0f, c, 0f, 0f, offset + config.tint * .04f,
                            0f, 0f, c, 0f, offset - config.temperature * .12f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }

            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(combinedMatrix)
            }
            canvas.drawBitmap(source, 0f, 0f, paint)
            source.recycle()

            if (mode == ShootMode.CINEMATIC) {
                val blurred = cinematicBlur(outputBitmap, focusFrac.first, focusFrac.second, apertureIdx)
                outputBitmap.recycle()
                outputBitmap = blurred
            }

            val baos = ByteArrayOutputStream()
            outputBitmap.compress(Bitmap.CompressFormat.JPEG, 95, baos)
            val jpeg = baos.toByteArray()

            val sc = 320f / max(outputBitmap.width, outputBitmap.height)
            lastPhoto = Bitmap.createScaledBitmap(
                outputBitmap,
                max(1, (outputBitmap.width * sc).toInt()),
                max(1, (outputBitmap.height * sc).toInt()),
                true
            )
            lastMediaIsVideo = false
            outputBitmap.recycle()
            temp.delete()

            if (markNs != null) {
                finishLivePhoto(jpeg, markNs)
                status = tr("MENYIMPAN FOTO LIVE…", "SAVING LIVE PHOTO…")
            } else {
                val uri = insertJpeg(jpeg)
                status = if (uri != null) {
                    "${tr("FOTO TERSIMPAN", "PHOTO SAVED")} · ${filter.title.uppercase(Locale.US)}"
                } else "PHOTO PROCESS FAILED"
            }
        } catch (_: Exception) {
            status = "PHOTO PROCESS FAILED"
            temp.delete()
        }
    }

    fun doCapture() {
        val image = capture ?: run {
            status = "CAMERA NOT READY"
            return
        }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val backFlash = facing == CameraSelector.LENS_FACING_BACK && flashMode == FlashMode.ON &&
            fastFlash && camera?.cameraInfo?.hasFlashUnit() == true
        val frontFlash = facing == CameraSelector.LENS_FACING_FRONT && flashMode == FlashMode.ON
        val live = livePhotoClip && liveSupported && ring.count() >= 8

        scope.launch {
            if (backFlash) {
                camera?.cameraControl?.enableTorch(true)   // nyalakan dulu agar AE menyesuaikan, lalu jepret
                delay(150)
            }
            if (frontFlash) {
                screenFlash = true
                delay(250)
            }
            flashTarget = if (backFlash || frontFlash) .95f else .5f

            val markNs = System.nanoTime()
            val temp = File(context.cacheDir, "luma_${stamp()}.jpg")
            val output = ImageCapture.OutputFileOptions.Builder(temp).build()

            image.takePicture(output, executor, object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                    if (backFlash && !torch) camera?.cameraControl?.enableTorch(false)
                    screenFlash = false
                    saveFilteredPhoto(temp, if (live) markNs else null)
                }

                override fun onError(exception: ImageCaptureException) {
                    if (backFlash && !torch) camera?.cameraControl?.enableTorch(false)
                    screenFlash = false
                    temp.delete()
                    status = "${tr("FOTO GAGAL", "PHOTO FAILED")}: ${exception.imageCaptureError}"
                }
            })
        }
    }

    fun fireShutter() {
        if (mode == ShootMode.VIDEO) {
            if (isRecording) {
                recording?.stop()
            } else {
                startVideo(
                    context, videoCapture, executor, audioGranted,
                    { rec ->
                        recording = rec
                        isRecording = true
                    },
                    { result, uri ->
                        recording = null
                        isRecording = false
                        if (torch) setTorch(false)
                        status = result
                        if (uri != null) {
                            lastMediaUri = uri
                            lastMediaIsVideo = true
                            lastPhoto = loadThumb(uri, true) ?: lastPhoto
                        }
                    }
                )
            }
        } else {
            doCapture()
        }
    }

    fun onShutter() {
        if (mode == ShootMode.VIDEO && isRecording) {
            recording?.stop()
            return
        }
        if (timerActive) {
            timerActive = false
            return
        }
        if (timerSec > 0) timerActive = true else fireShutter()
    }

    // Timer: berjalan sebagai efek tersendiri → tahan terhadap recomposition dan berlaku juga untuk video
    LaunchedEffect(timerActive) {
        if (timerActive) {
            for (i in timerSec downTo 1) {
                countdown = i
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                delay(1000)
            }
            countdown = 0
            fireShutter()
            timerActive = false
        } else {
            countdown = 0
        }
    }

    CompositionLocalProvider(LocalGlass provides glass) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = IosYellow,
            background = LumaBlack,
            surface = Color(0xFF191B20)
        )
    ) {
        when {
            !welcomeDone -> {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color(0xFF191B20), Color.Black))
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(104.dp)
                                .clip(RoundedCornerShape(30.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFFE7CB75), Color(0xFF9D792A))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("L", color = LumaDarkText, fontSize = 66.sp, fontWeight = FontWeight.Black)
                        }
                        Spacer(Modifier.height(24.dp))
                        Text(
                            "LUMA CAMERA", color = Color.White, fontSize = 25.sp,
                            fontWeight = FontWeight.Bold, letterSpacing = 4.sp
                        )
                        Spacer(Modifier.height(9.dp))
                        Text(
                            tr("Abadikan duniamu.", "Capture your world."),
                            color = Color.White.copy(.7f), fontSize = 14.sp
                        )
                        Spacer(Modifier.height(30.dp))
                        Button(
                            onClick = {
                                welcomeDone = true
                                prefs.edit().putBoolean("welcome_done", true).apply()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = LumaGold),
                            shape = RoundedCornerShape(18.dp),
                            contentPadding = PaddingValues(horizontal = 36.dp, vertical = 13.dp)
                        ) {
                            Text(
                                tr("MULAI", "GET STARTED"), color = LumaDarkText,
                                fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp
                            )
                        }
                        Spacer(Modifier.height(20.dp))
                        LanguagePicker(language) {
                            language = it
                            prefs.edit().putString("language", it).apply()
                        }
                    }
                }
            }

            !granted -> {
                Box(
                    Modifier.fillMaxSize().background(LumaBlack),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "LUMA CAMERA", color = Color.White, fontSize = 24.sp,
                            fontWeight = FontWeight.Bold, letterSpacing = 3.sp
                        )
                        Spacer(Modifier.height(18.dp))
                        Button(onClick = {
                            permissionLauncher.launch(
                                arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                            )
                        }) { Text(tr("Izinkan Kamera", "Allow Camera")) }
                        Spacer(Modifier.height(12.dp))
                        LanguagePicker(language) {
                            language = it
                            prefs.edit().putString("language", it).apply()
                        }
                    }
                }
            }

            else -> {
                BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
                    val full = ratio == "9:16"
                    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                    val botInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    val previewH = maxWidth * 4f / 3f
                    // preview didekatkan ke kontrol bawah → "dagu" bawah tipis, sisa ruang jadi bezel atas
                    val previewTop = if (full) 0.dp
                    else (maxHeight - botInset - 166.dp - previewH).coerceAtLeast(topInset + 54.dp)

                    // ===== BEZEL BLUR (di luar bingkai 3:4) =====
                    val frame = liveFrame
                    if (glass && !full && frame != null) {
                        Image(
                            bitmap = frame.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.High,
                            modifier = Modifier.fillMaxSize()
                                .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(16.dp) else Modifier)
                        )
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f)))
                    }

                    // ===== PREVIEW =====
                    val previewModifier = if (full) Modifier.fillMaxSize()
                    else Modifier.padding(top = previewTop).fillMaxWidth().aspectRatio(3f / 4f)

                    Box(previewModifier.clip(RoundedCornerShape(if (full) 0.dp else 24.dp))) {
                        Box(Modifier.fillMaxSize().blur(blurR)) {
                            AndroidView(
                                factory = { previewView },
                                modifier = Modifier.fillMaxSize()
                                    .pointerInput(camera, userMin, userMax) {
                                        detectTransformGestures { _, _, zoomChange, _ ->
                                            if (zoomChange != 1f) {
                                                zoomByTap = false
                                                zoom = (zoom * zoomChange).coerceIn(userMin, userMax)
                                            }
                                        }
                                    }
                                    .pointerInput(camera, mode) {
                                        detectTapGestures { point ->
                                            if (menuOpen) {
                                                menuOpen = false
                                            } else {
                                                if (mode == ShootMode.CINEMATIC) {
                                                    focusFrac = (point.x / size.width) to (point.y / size.height)
                                                }
                                                if (!focusLocked) focusAt(point.x, point.y, false)
                                            }
                                        }
                                    }
                            )

                            if (grid) {
                                Canvas(Modifier.fillMaxSize()) {
                                    val c = Color.White.copy(.35f)
                                    for (i in 1..2) {
                                        drawLine(c, Offset(size.width * i / 3f, 0f),
                                            Offset(size.width * i / 3f, size.height), 1.2f)
                                        drawLine(c, Offset(0f, size.height * i / 3f),
                                            Offset(size.width, size.height * i / 3f), 1.2f)
                                    }
                                }
                            }

                            // Cinematic: lapisan blur dengan lubang tajam di titik fokus (ketuk untuk pindah fokus)
                            val cf = liveFrame
                            if (mode == ShootMode.CINEMATIC && cf != null) {
                                val cx by animateFloatAsState(
                                    focusFrac.first, spring(dampingRatio = .8f, stiffness = 200f), label = "cx"
                                )
                                val cy by animateFloatAsState(
                                    focusFrac.second, spring(dampingRatio = .8f, stiffness = 200f), label = "cy"
                                )
                                val rad = .26f + .12f * apertureIdx
                                Image(
                                    bitmap = cf.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    filterQuality = FilterQuality.High,
                                    modifier = Modifier.fillMaxSize()
                                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                        .drawWithContent {
                                            drawContent()
                                            drawRect(
                                                brush = Brush.radialGradient(
                                                    colorStops = arrayOf(
                                                        0f to Color.Black,
                                                        .5f to Color.Black,
                                                        1f to Color.Transparent
                                                    ),
                                                    center = Offset(size.width * cx, size.height * cy),
                                                    radius = size.minDimension * rad * 1.7f
                                                ),
                                                blendMode = BlendMode.DstOut
                                            )
                                        }
                                        .then(
                                            if (Build.VERSION.SDK_INT >= 31) Modifier.blur((14 - 3 * apertureIdx).dp)
                                            else Modifier
                                        )
                                )
                            }

                            // snapshot frame terakhir: menutupi jeda saat pindah lensa
                            val snap = snapshot
                            if (snap != null && snapAlpha > .01f) {
                                Image(
                                    bitmap = snap.asImageBitmap(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                        .blur(8.dp)
                                        .graphicsLayer {
                                            alpha = snapAlpha
                                            val s = 1f + .03f * snapAlpha
                                            scaleX = s
                                            scaleY = s
                                        }
                                )
                            }
                        }

                        // Macro + zoom (tombol zoom mengikuti kemampuan lensa perangkat)
                        Box(
                            Modifier.align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .graphicsLayer { alpha = controlsAlpha }
                                .padding(bottom = if (full) 200.dp else 14.dp, start = 16.dp, end = 16.dp)
                        ) {
                            if (mode != ShootMode.VIDEO) {
                                Box(
                                    Modifier.align(Alignment.CenterStart)
                                        .size(32.dp)
                                        .bounceClick {
                                            status = tr("MACRO TIDAK DIDUKUNG", "MACRO NOT SUPPORTED")
                                        }
                                        .liquidGlass(CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.FilterVintage, null, tint = IosYellow, modifier = Modifier.size(16.dp))
                                }
                            }

                            val stops: List<Float> = run {
                                val raw = mutableListOf<Float>()
                                if (multiLens) {
                                    raw.addAll(backLenses.map { it.factor })
                                } else {
                                    if (minZoom < .95f) raw.add(minZoom.coerceAtLeast(.5f))
                                    raw.addAll(opticalStops)
                                }
                                raw.add(1f)
                                if (userMax >= 2f && raw.none { abs(it - 2f) < .3f }) raw.add(2f)
                                if (!multiLens && maxZoom >= 5f && raw.none { it >= 4f }) raw.add(5f)
                                raw.filter { it >= userMin - .01f && it <= userMax + .01f }
                                    .map { Math.round(it * 10f) / 10f }
                                    .distinct()
                                    .sorted()
                            }
                            val nearest = stops.minByOrNull { abs(it - animZoom) } ?: 1f

                            Row(
                                Modifier.align(Alignment.Center)
                                    .liquidGlass(CircleShape)
                                    .pointerInput(userMin, userMax) {
                                        detectHorizontalDragGestures { _, dragAmount ->
                                            if (userMax > userMin) {
                                                zoomByTap = false
                                                zoom = (zoom * Math.exp(dragAmount * .006).toFloat())
                                                    .coerceIn(userMin, userMax)
                                            }
                                        }
                                    }
                                    .padding(4.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                stops.forEach { f ->
                                    val selected = f == nearest
                                    val sz by animateDpAsState(
                                        if (selected) 40.dp else 32.dp,
                                        spring(dampingRatio = .65f, stiffness = 400f),
                                        label = "stop-size"
                                    )
                                    Box(
                                        Modifier.size(sz)
                                            .bounceClick {
                                                zoomByTap = true
                                                zoom = f.coerceIn(userMin, userMax)
                                            }
                                            .clip(CircleShape)
                                            .background(if (selected) Color(0x99000000) else Color.Transparent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            if (selected) zl(animZoom) + "×" else zl(f),
                                            color = if (selected) IosYellow else Color.White,
                                            fontSize = if (selected) 12.sp else 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }

                        if (countdown > 0) {
                            Text(
                                countdown.toString(),
                                color = Color.White,
                                fontSize = 96.sp,
                                fontWeight = FontWeight.Light,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        }
                    }

                    // ===== TOP BAR (di bezel atas untuk 3:4) =====
                    val topBarY = if (full) topInset + 8.dp
                    else (previewTop - 46.dp).coerceAtLeast(topInset + 4.dp)

                    Box(
                        Modifier.fillMaxWidth()
                            .padding(top = topBarY)
                            .padding(horizontal = 14.dp)
                    ) {
                        GlassPill(Modifier.align(Alignment.CenterStart), { settingsOpen = true }) {
                            Text("JPEG", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }

                        Box(Modifier.align(Alignment.Center)) {
                            when {
                                isRecording -> GlassPill(Modifier, {}) {
                                    Box(Modifier.size(8.dp).clip(CircleShape).background(Color.Red))
                                    Spacer(Modifier.width(6.dp))
                                    Text("REC", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                                status.isNotEmpty() -> GlassPill(Modifier, {}) {
                                    Text(status, color = Color.White, fontSize = 10.sp, maxLines = 1)
                                }
                                mode == ShootMode.VIDEO -> GlassPill(Modifier, {
                                    val i = videoQualities.indexOf(quality)
                                    if (videoQualities.isNotEmpty()) {
                                        quality = videoQualities[(i + 1) % videoQualities.size]
                                    }
                                }) {
                                    Text("$quality · 30", color = IosYellow, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                                mode == ShootMode.CINEMATIC -> GlassPill(Modifier, {
                                    apertureIdx = (apertureIdx + 1) % APERTURES.size
                                }) {
                                    Text("ƒ ${APERTURES[apertureIdx]}", color = IosYellow, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                                timerSec > 0 -> GlassPill(Modifier, { timerSec = 0 }) {
                                    Icon(Icons.Default.Timer, null, tint = IosYellow, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("${timerSec}S", color = IosYellow, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        Row(
                            Modifier.align(Alignment.CenterEnd),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val flashOn = if (mode == ShootMode.VIDEO) torch else flashMode != FlashMode.OFF
                            GlassPill(Modifier, { onFlashClick() }) {
                                Icon(
                                    when {
                                        mode == ShootMode.VIDEO && torch -> Icons.Default.FlashOn
                                        mode == ShootMode.VIDEO -> Icons.Default.FlashOff
                                        flashMode == FlashMode.ON -> Icons.Default.FlashOn
                                        flashMode == FlashMode.AUTO -> Icons.Default.FlashAuto
                                        else -> Icons.Default.FlashOff
                                    },
                                    null,
                                    tint = if (flashOn) IosYellow else Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            GlassPill(Modifier, {
                                menuPage = "main"
                                menuOpen = !menuOpen
                            }) {
                                Icon(Icons.Default.Apps, null, tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    // ===== BOTTOM CONTROLS =====
                    Column(
                        Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(bottom = 14.dp)
                            .graphicsLayer { alpha = controlsAlpha },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Shutter
                        Box(
                            Modifier.size(78.dp)
                                .bounceClick { onShutter() }
                                .clip(CircleShape)
                                .border(4.dp, Color.White, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            val inner by animateDpAsState(
                                if (isRecording || timerActive) 30.dp else 62.dp,
                                spring(dampingRatio = .6f, stiffness = 400f),
                                label = "shutter-inner"
                            )
                            Box(
                                Modifier.size(inner)
                                    .clip(if (isRecording || timerActive) RoundedCornerShape(8.dp) else CircleShape)
                                    .background(
                                        if (isRecording || mode == ShootMode.VIDEO) Color(0xFFFF3B30)
                                        else Color.White
                                    )
                            )
                        }

                        Spacer(Modifier.height(18.dp))

                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Thumbnail (foto atau video terakhir)
                            Box(
                                Modifier.size(46.dp)
                                    .bounceClick {
                                        try {
                                            context.startActivity(
                                                android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                                    val u = lastMediaUri
                                                    if (u != null) {
                                                        setDataAndType(u, if (lastMediaIsVideo) "video/*" else "image/*")
                                                    } else {
                                                        setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
                                                    }
                                                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                            )
                                        } catch (_: Exception) {
                                            status = tr("GALERI TIDAK TERSEDIA", "GALLERY UNAVAILABLE")
                                        }
                                    }
                                    .liquidGlass(RoundedCornerShape(12.dp))
                            ) {
                                lastPhoto?.let {
                                    Image(
                                        bitmap = it.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                if (lastMediaIsVideo) {
                                    Icon(
                                        Icons.Default.PlayArrow, null, tint = Color.White,
                                        modifier = Modifier.align(Alignment.Center).size(22.dp)
                                    )
                                }
                            }

                            // Selector mode ala iOS 26: gelembung kaca bisa digeser lalu dilepas
                            ModeSelector(
                                mode = mode,
                                enabled = !isRecording,
                                onSelect = { m ->
                                    if (m == ShootMode.VIDEO && !audioGranted) {
                                        permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                    }
                                    mode = m
                                },
                                modifier = Modifier.weight(1f)
                            )

                            // Flip camera
                            Box(
                                Modifier.size(46.dp)
                                    .bounceClick {
                                        if (!isRecording) {
                                            setTorch(false)
                                            zoomByTap = false
                                            zoom = 1f
                                            if (facing == CameraSelector.LENS_FACING_BACK) {
                                                currentLensId = null
                                                facing = CameraSelector.LENS_FACING_FRONT
                                            } else {
                                                currentLensId = mainLens?.id
                                                facing = CameraSelector.LENS_FACING_BACK
                                            }
                                        }
                                    }
                                    .liquidGlass(CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Cameraswitch, null, tint = Color.White, modifier = Modifier.size(22.dp))
                            }
                        }
                    }

                    // ===== OVERLAY: redup panel, kilatan flash, flash layar depan =====
                    if (dimA > 0.01f) {
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dimA)))
                    }
                    if (flashAlpha > 0.01f) {
                        Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = flashAlpha)))
                    }
                    if (screenFlash) {
                        Box(Modifier.fillMaxSize().background(Color.White))
                    }

                    // ===== MENU PANEL (liquid glass, on/off beranimasi) =====
                    if (menuOpen) {
                        Box(
                            Modifier.fillMaxSize().pointerInput(Unit) {
                                detectTapGestures { menuOpen = false }
                            }
                        )
                    }

                    AnimatedVisibility(
                        visible = menuOpen,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        enter = fadeIn(tween(220)) +
                            scaleIn(
                                initialScale = .86f,
                                transformOrigin = TransformOrigin(.5f, 1f),
                                animationSpec = spring(dampingRatio = .7f, stiffness = 320f)
                            ) +
                            slideInVertically(spring(dampingRatio = .75f, stiffness = 320f)) { it / 4 },
                        exit = fadeOut(tween(160)) +
                            scaleOut(targetScale = .92f, transformOrigin = TransformOrigin(.5f, 1f)) +
                            slideOutVertically(tween(200)) { it / 5 }
                    ) {
                        Column(
                            Modifier.fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 14.dp, vertical = 14.dp)
                                .liquidGlass(RoundedCornerShape(34.dp), dark = .50f, light = .75f)
                                .pointerInput(Unit) { detectTapGestures { } }
                                .padding(horizontal = 12.dp, vertical = 18.dp)
                        ) {
                            Crossfade(targetState = menuPage, animationSpec = tween(200), label = "menu-page") { page ->
                                Column(
                                    Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    if (page == "main") {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                            val flashActive = if (mode == ShootMode.VIDEO) torch else flashMode != FlashMode.OFF
                                            MenuItem("FLASH", flashActive, 0, { onFlashClick() }) {
                                                Icon(
                                                    when {
                                                        mode == ShootMode.VIDEO && torch -> Icons.Default.FlashOn
                                                        mode == ShootMode.VIDEO -> Icons.Default.FlashOff
                                                        flashMode == FlashMode.ON -> Icons.Default.FlashOn
                                                        flashMode == FlashMode.AUTO -> Icons.Default.FlashAuto
                                                        else -> Icons.Default.FlashOff
                                                    },
                                                    null, tint = if (flashActive) IosYellow else Color.White,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                            MenuItem("LIVE", livePhotoClip, 1, {
                                                if (liveSupported) livePhotoClip = !livePhotoClip
                                                else status = tr("LIVE TIDAK DIDUKUNG", "LIVE NOT SUPPORTED")
                                            }) {
                                                Icon(
                                                    Icons.Default.MotionPhotosOn, null,
                                                    tint = if (livePhotoClip) IosYellow else Color.White,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                            MenuItem(
                                                if (timerSec > 0) "${timerSec}S" else "TIMER", timerSec > 0, 2,
                                                { timerSec = when (timerSec) { 0 -> 3; 3 -> 10; else -> 0 } }
                                            ) {
                                                Icon(
                                                    Icons.Default.Timer, null,
                                                    tint = if (timerSec > 0) IosYellow else Color.White,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        }

                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                            MenuItem("EXPOSURE", exposure != 0, 3, { menuPage = "exposure" }) {
                                                Icon(
                                                    Icons.Default.Exposure, null,
                                                    tint = if (exposure != 0) IosYellow else Color.White,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                            MenuItem("STYLES", activeConfig.name != "LUMA Natural", 4, { menuPage = "styles" }) {
                                                Icon(Icons.Default.Palette, null, tint = Color.White, modifier = Modifier.size(22.dp))
                                            }
                                            MenuItem("FILTER", filter != PhotoFilter.ORIGINAL, 5, { menuPage = "filter" }) {
                                                Icon(
                                                    Icons.Default.Filter, null,
                                                    tint = if (filter != PhotoFilter.ORIGINAL) IosYellow else Color.White,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        }

                                        MenuItem("ASPECT", false, 6, {
                                            if (!isRecording) ratio = if (ratio == "3:4") "9:16" else "3:4"
                                        }) {
                                            Text(ratio, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    } else {
                                        Text(
                                            "‹  " + tr("KEMBALI", "BACK"),
                                            color = IosYellow,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.align(Alignment.Start)
                                                .clickable { menuPage = "main" }
                                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                        )

                                        when (page) {
                                            "exposure" -> {
                                                val range = camera?.cameraInfo?.exposureState?.exposureCompensationRange
                                                val low = (range?.lower ?: -4).toFloat()
                                                val high = (range?.upper ?: 4).toFloat()
                                                Text(
                                                    "${tr("PENCAHAYAAN", "EXPOSURE")}: $exposure",
                                                    color = Color.White, fontSize = 12.sp
                                                )
                                                Slider(
                                                    value = exposure.toFloat().coerceIn(low, high),
                                                    onValueChange = {
                                                        exposure = it.toInt()
                                                        camera?.cameraControl?.setExposureCompensationIndex(exposure)
                                                    },
                                                    valueRange = low..high,
                                                    enabled = low < high,
                                                    modifier = Modifier.padding(horizontal = 12.dp)
                                                )
                                            }

                                            "filter" -> Row(
                                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                PhotoFilter.values().forEach { item ->
                                                    FilterChip(
                                                        selected = filter == item,
                                                        onClick = { filter = item },
                                                        label = { Text(item.title, fontSize = 12.sp) }
                                                    )
                                                }
                                            }

                                            else -> Column(
                                                Modifier.fillMaxWidth(),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Row(
                                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    configStore.all().forEach { profile ->
                                                        FilterChip(
                                                            selected = activeConfig.name == profile.name,
                                                            onClick = {
                                                                configStore.activate(profile)
                                                                activeConfig = profile
                                                            },
                                                            label = { Text(profile.name, fontSize = 12.sp) }
                                                        )
                                                    }
                                                }
                                                TextButton(onClick = {
                                                    menuOpen = false
                                                    configOpen = true
                                                }) { Text("LUMA Config Manager", color = IosYellow) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ===== DIALOGS =====
                    if (settingsOpen) {
                        AlertDialog(
                            onDismissRequest = { settingsOpen = false },
                            containerColor = Color(0xF01C1C1E),
                            shape = RoundedCornerShape(28.dp),
                            title = { Text(tr("Pengaturan Luma", "Luma Settings")) },
                            text = {
                                Column(
                                    Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    Text(tr("BAHASA", "LANGUAGE"), color = IosYellow, fontWeight = FontWeight.Bold)
                                    LanguagePicker(language) {
                                        language = it
                                        prefs.edit().putString("language", it).apply()
                                    }

                                    SettingSwitch(
                                        "Liquid glass",
                                        tr("Efek kaca di tombol dan panel, serta bezel blur", "Glass effect on controls, panel and blurred bezel"),
                                        glass
                                    ) {
                                        glass = it
                                        prefs.edit().putBoolean("glass", it).apply()
                                    }

                                    SettingSwitch(tr("Garis grid", "Grid lines"), null, grid) { grid = it }

                                    SettingSwitch(
                                        tr("Flash kilat", "Fast flash"),
                                        tr("Flash ON menyala singkat sebelum jepret, tanpa jeda pre-flash", "Flash ON fires right before capture, no slow pre-flash"),
                                        fastFlash
                                    ) {
                                        fastFlash = it
                                        prefs.edit().putBoolean("fast_flash", it).apply()
                                        capture?.flashMode = imageFlash()
                                    }

                                    Text(tr("RASIO FOTO", "PHOTO ASPECT RATIO"), color = IosYellow, fontWeight = FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        listOf("3:4", "9:16").forEach {
                                            FilterChip(
                                                selected = ratio == it,
                                                onClick = { ratio = it },
                                                label = { Text(it) },
                                                enabled = !isRecording
                                            )
                                        }
                                    }

                                    Text(
                                        tr("KUALITAS VIDEO (sesuai perangkat)", "VIDEO QUALITY (device supported)"),
                                        color = IosYellow, fontWeight = FontWeight.Bold
                                    )
                                    Row(
                                        Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        videoQualities.forEach {
                                            FilterChip(
                                                selected = quality == it,
                                                onClick = { quality = it },
                                                label = { Text(it) },
                                                enabled = !isRecording
                                            )
                                        }
                                    }

                                    Text(tr("STABILIZER", "STABILIZER"), color = IosYellow, fontWeight = FontWeight.Bold)
                                    SettingSwitch(
                                        "OIS",
                                        if (oisSupported) tr("Stabilizer optik di lensa", "Optical stabilization")
                                        else tr("Tidak didukung kamera ini", "Not supported by this camera"),
                                        oisOn && oisSupported, oisSupported
                                    ) { oisOn = it }
                                    SettingSwitch(
                                        "EIS",
                                        if (eisSupported) tr("Hanya saat merekam video; bingkai sedikit terpotong", "Video only; slightly crops the frame")
                                        else tr("Tidak didukung kamera ini", "Not supported by this camera"),
                                        eisOn && eisSupported, eisSupported
                                    ) { eisOn = it }

                                    OutlinedButton(onClick = {
                                        settingsOpen = false
                                        configOpen = true
                                    }) { Text("LUMA Config Manager · ${activeConfig.name}") }

                                    OutlinedButton(onClick = {
                                        diagnosticText = scanDiagnostics()
                                        diagnosticsOpen = true
                                    }) { Text(tr("SCAN KOMPATIBILITAS PERANGKAT", "SCAN DEVICE COMPATIBILITY")) }

                                    Text("Luma Camera v1.5", fontWeight = FontWeight.Bold)
                                    Text("Developer: Oktaa", fontSize = 12.sp)
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { settingsOpen = false }) {
                                    Text(tr("SELESAI", "DONE"))
                                }
                            }
                        )
                    }

                    if (configOpen) {
                        AlertDialog(
                            onDismissRequest = { configOpen = false },
                            containerColor = Color(0xF01C1C1E),
                            shape = RoundedCornerShape(28.dp),
                            title = { Text("LUMA Config Manager") },
                            text = {
                                Column(
                                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        "Config aktif: ${activeConfig.name}",
                                        color = IosYellow, fontWeight = FontWeight.Bold
                                    )

                                    configStore.all().forEach { profile ->
                                        Row(
                                            Modifier.fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    if (activeConfig.name == profile.name) IosYellow.copy(.14f)
                                                    else Color.White.copy(.04f)
                                                )
                                                .clickable {
                                                    configStore.activate(profile)
                                                    activeConfig = profile
                                                    configMessage = "Config diterapkan: ${profile.name}"
                                                }
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(profile.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                                Text(
                                                    "Saturation ${"%.2f".format(Locale.US, profile.saturation)} · " +
                                                        "Contrast ${"%.2f".format(Locale.US, profile.contrast)}",
                                                    color = Color.White.copy(.6f), fontSize = 10.sp
                                                )
                                            }
                                            if (activeConfig.name == profile.name) {
                                                Text("AKTIF", color = IosYellow, fontSize = 9.sp)
                                            }
                                        }
                                    }

                                    if (configMessage.isNotBlank()) {
                                        Text(configMessage, color = IosYellow, fontSize = 11.sp)
                                    }

                                    Text(
                                        "Catatan: config saat ini menerapkan filter warna, saturasi, " +
                                            "kontras, temperatur, dan tint pada hasil foto. HDR multi-frame " +
                                            "dan night stacking belum diaktifkan oleh CameraX pipeline ini.",
                                        color = Color.Gray, fontSize = 10.sp
                                    )
                                }
                            },
                            confirmButton = {
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    TextButton(onClick = {
                                        importConfigLauncher.launch(arrayOf("application/json", "text/*"))
                                    }) { Text("IMPORT") }

                                    TextButton(onClick = {
                                        pendingExportConfig = activeConfig
                                        exportConfigLauncher.launch(
                                            activeConfig.name.replace(" ", "_") + ".luma.json"
                                        )
                                    }) { Text("EXPORT") }

                                    TextButton(onClick = { configOpen = false }) { Text("TUTUP") }
                                }
                            }
                        )
                    }

                    if (diagnosticsOpen) {
                        AlertDialog(
                            onDismissRequest = { diagnosticsOpen = false },
                            containerColor = Color(0xF01C1C1E),
                            shape = RoundedCornerShape(28.dp),
                            title = { Text(tr("Diagnostik Perangkat", "Device Diagnostics")) },
                            text = {
                                Text(
                                    diagnosticText,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = { diagnosticsOpen = false }) {
                                    Text(tr("TUTUP", "CLOSE"))
                                }
                            }
                        )
                    }
                }
            }
        }
    }
    }
}

// ───────────────────────── Komponen ─────────────────────────

@Composable
private fun SettingSwitch(
    label: String,
    sub: String?,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(label)
            if (sub != null) Text(sub, fontSize = 11.sp, color = Color.Gray)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/** Selector mode ala iOS 26: gelembung kaca yang bisa digeser, membesar saat ditekan, lalu snap saat dilepas. */
@Composable
private fun ModeSelector(
    mode: ShootMode,
    enabled: Boolean,
    onSelect: (ShootMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val modes = ShootMode.values()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    BoxWithConstraints(modifier.height(50.dp)) {
        val totalPx = with(density) { maxWidth.toPx() }
        val itemPx = totalPx / modes.size
        val itemDp = maxWidth / modes.size
        val off = remember { Animatable(0f) }
        var dragging by remember { mutableStateOf(false) }
        var pressed by remember { mutableStateOf(false) }
        val idx = modes.indexOf(mode)

        LaunchedEffect(idx, itemPx) {
            if (!dragging) off.animateTo(idx * itemPx, spring(dampingRatio = .72f, stiffness = 350f))
        }

        val bubble by animateFloatAsState(
            if (pressed || dragging) 1.18f else 1f,
            spring(dampingRatio = .5f, stiffness = 380f),
            label = "bubble"
        )
        val nearest = (off.value / itemPx).roundToInt().coerceIn(0, modes.size - 1)

        Box(Modifier.matchParentSize().liquidGlass(CircleShape))

        Box(
            Modifier.offset { IntOffset(off.value.roundToInt(), 0) }
                .width(itemDp)
                .fillMaxHeight()
                .padding(3.dp)
                .graphicsLayer { scaleX = bubble; scaleY = bubble }
                .liquidGlass(CircleShape, dark = .35f, light = if (pressed || dragging) 2.4f else 1.6f)
        )

        Row(
            Modifier.matchParentSize()
                .pointerInput(enabled, itemPx) {
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            tryAwaitRelease()
                            pressed = false
                        },
                        onTap = { pos ->
                            if (enabled) {
                                onSelect(modes[(pos.x / itemPx).toInt().coerceIn(0, modes.size - 1)])
                            }
                        }
                    )
                }
                .pointerInput(enabled, itemPx) {
                    detectHorizontalDragGestures(
                        onDragStart = { if (enabled) dragging = true },
                        onDragEnd = {
                            val t = (off.value / itemPx).roundToInt().coerceIn(0, modes.size - 1)
                            dragging = false
                            if (enabled) onSelect(modes[t])
                            scope.launch {
                                off.animateTo(t * itemPx, spring(dampingRatio = .72f, stiffness = 350f))
                            }
                        },
                        onDragCancel = {
                            dragging = false
                            scope.launch {
                                off.animateTo(idx * itemPx, spring(dampingRatio = .72f, stiffness = 350f))
                            }
                        },
                        onHorizontalDrag = { change, dx ->
                            if (enabled) {
                                change.consume()
                                scope.launch {
                                    off.snapTo((off.value + dx).coerceIn(0f, itemPx * (modes.size - 1)))
                                }
                            }
                        }
                    )
                },
            verticalAlignment = Alignment.CenterVertically
        ) {
            modes.forEachIndexed { i, m ->
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Text(
                        m.title,
                        color = if (i == nearest) IosYellow else Color.White.copy(.85f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassPill(
    modifier: Modifier,
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier
            .bounceClick(onClick = onClick)
            .liquidGlass(RoundedCornerShape(14.dp))
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
private fun MenuItem(
    label: String,
    active: Boolean,
    index: Int,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index * 40L)
        appear.animateTo(1f, spring(dampingRatio = .6f, stiffness = 300f))
    }
    Column(
        Modifier.width(92.dp)
            .graphicsLayer {
                val p = appear.value
                alpha = p.coerceIn(0f, 1f)
                scaleX = .6f + .4f * p
                scaleY = .6f + .4f * p
                translationY = (1f - p) * 30f
            }
            .bounceClick(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            Modifier.size(52.dp).liquidGlass(CircleShape, dark = .35f, light = .8f),
            contentAlignment = Alignment.Center
        ) { content() }
        Text(
            label,
            color = if (active) IosYellow else Color.White.copy(.7f),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = .6.sp
        )
    }
}

@Composable
private fun LanguagePicker(language: String, onChange: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        FilterChip(
            selected = language == "id",
            onClick = { onChange("id") },
            label = { Text("🇮🇩 Indonesia") }
        )
        FilterChip(
            selected = language == "en",
            onClick = { onChange("en") },
            label = { Text("🇬🇧 English") }
        )
    }
}

private fun videoErrorName(code: Int): String = when (code) {
    VideoRecordEvent.Finalize.ERROR_UNKNOWN -> "UNKNOWN"
    VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED -> "FILE_SIZE_LIMIT"
    VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE -> "STORAGE_PENUH"
    VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE -> "SOURCE_INACTIVE"
    VideoRecordEvent.Finalize.ERROR_INVALID_OUTPUT_OPTIONS -> "OUTPUT_OPTIONS"
    VideoRecordEvent.Finalize.ERROR_ENCODING_FAILED -> "ENCODING_FAILED"
    VideoRecordEvent.Finalize.ERROR_RECORDER_ERROR -> "RECORDER_ERROR"
    VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA -> "NO_VALID_DATA"
    else -> "KODE_LAIN"
}

private fun startVideo(
    context: Context,
    vc: VideoCapture<Recorder>?,
    executor: java.util.concurrent.Executor,
    audio: Boolean,
    onStart: (Recording) -> Unit,
    onFinish: (String, android.net.Uri?) -> Unit
) {
    val video = vc ?: run {
        onFinish("VIDEO CAPTURE UNAVAILABLE", null)
        return
    }

    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "LUMA_${stamp()}.mp4")
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/LumaCamera")
    }

    val output = MediaStoreOutputOptions.Builder(
        context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    ).setContentValues(values).build()

    try {
        var pending = video.output.prepareRecording(context, output)
        if (audio) pending = pending.withAudioEnabled()

        val rec = pending.start(executor) { event ->
            if (event is VideoRecordEvent.Finalize) {
                if (event.hasError()) {
                    onFinish("VIDEO FAILED: ${videoErrorName(event.error)} (${event.error})", null)
                } else {
                    val uri = event.outputResults.outputUri
                    val size = try {
                        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                    } catch (_: Exception) {
                        -1L
                    }
                    onFinish(
                        if (size > 0) "VIDEO SAVED · ${String.format(Locale.US, "%.1f", size / 1048576f)} MB"
                        else "VIDEO SAVED (ukuran tidak terbaca)",
                        uri
                    )
                }
            }
        }
        onStart(rec)
    } catch (e: Exception) {
        onFinish("VIDEO FAILED: ${e.javaClass.simpleName}", null)
    }
}