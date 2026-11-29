package com.luma.camera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View

import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts

import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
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

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Grid3x3
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner

import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

import org.json.JSONObject
import kotlin.math.abs

private val LumaBlack = Color(0xFF08090B)
private val LumaGold = Color(0xFFD9B64D)
private val LumaWhite = Color.White
private val LumaDarkText = Color(0xFF20232A)

private fun stamp(): String =
    SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())

private enum class ShootMode(val title: String) {
    CINEMATIC("CINEMATIC"), PHOTO("PHOTO"), VIDEO("VIDEO")
}

private enum class FlashMode(val label: String) {
    OFF("OFF"), AUTO("AUTO"), ON("ON")
}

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

private data class LumaStrings(
    val start: String, val tagline: String, val permission: String, val ready: String,
    val settings: String, val language: String, val glass: String, val glassDesc: String,
    val ratio: String, val quality: String, val fps: String, val tools: String,
    val filters: String, val exposure: String, val focus: String, val liveClip: String,
    val liveDesc: String, val done: String, val scan: String, val diagnostics: String,
    val close: String, val galleryError: String, val photoFailed: String,
    val photoSaved: String, val videoSaved: String, val videoFailed: String,
    val noTorch: String, val torchFailed: String, val recording: String
)

private fun strings(en: Boolean) = if (en) LumaStrings(
    "GET STARTED", "Capture your world.", "Allow Camera", "READY",
    "Luma Settings", "LANGUAGE", "Liquid Glass", "Glass effect",
    "PHOTO ASPECT RATIO", "VIDEO RESOLUTION", "FRAME RATE", "TOOLS",
    "FILTER", "EXPOSURE", "FOCUS LOCK", "LIVE CLIP (EXPERIMENTAL)",
    "Saves a separate MP4 clip; not a true Motion Photo.", "DONE",
    "SCAN DEVICE COMPATIBILITY", "Device Diagnostics", "CLOSE",
    "GALLERY UNAVAILABLE", "PHOTO FAILED", "PHOTO SAVED", "VIDEO SAVED",
    "VIDEO FAILED", "TORCH NOT SUPPORTED", "TORCH FAILED", "RECORDING"
) else LumaStrings(
    "MULAI", "Abadikan duniamu.", "Izinkan Kamera", "SIAP",
    "Pengaturan Luma", "BAHASA", "Liquid Glass", "Efek kaca",
    "RASIO FOTO", "RESOLUSI VIDEO", "FRAME RATE", "TOOLS",
    "FILTER", "PENCAHAYAAN", "KUNCI FOKUS", "LIVE CLIP (EKSPERIMENTAL)",
    "Menyimpan MP4 terpisah; bukan Motion Photo.", "SELESAI",
    "SCAN KOMPATIBILITAS PERANGKAT", "Diagnostik Perangkat", "TUTUP",
    "GALERI TIDAK TERSEDIA", "FOTO GAGAL", "FOTO TERSIMPAN", "VIDEO TERSIMPAN",
    "VIDEO GAGAL", "FLASH TIDAK DIDUKUNG", "FLASH GAGAL", "MEREKAM"
)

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
            require(json.optString("format") == "LUMA_CONFIG") {
                "File bukan konfigurasi LUMA"
            }
            require(json.optInt("version", 0) == 1) {
                "Versi konfigurasi tidak didukung"
            }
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
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.BLACK
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        setContent { LumaCameraApp() }
    }
}

private fun Modifier.lumaGlass(
    enabled: Boolean,
    shape: RoundedCornerShape = RoundedCornerShape(26.dp)
): Modifier = if (enabled) {
    shadow(10.dp, shape)
        .background(
            Brush.linearGradient(
                listOf(Color.White.copy(.22f), Color.White.copy(.075f), Color.White.copy(.12f))
            ), shape
        )
        .border(1.dp, Color.White.copy(.25f), shape)
} else {
    background(Color(0xE91B1D22), shape).border(1.dp, Color.White.copy(.13f), shape)
}
@Composable
private fun LumaCameraApp() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val executor = remember { ContextCompat.getMainExecutor(context) }
    val prefs = remember { context.getSharedPreferences("luma_settings", 0) }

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
                .onFailure {
                    configMessage = "Import gagal: ${it.message ?: "file tidak valid"}"
                }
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
    val t = strings(en)

    var welcomeDone by remember { mutableStateOf(prefs.getBoolean("welcome_done", false)) }
    var glass by remember { mutableStateOf(prefs.getBoolean("glass", true)) }

    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    var audioGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {
            granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED

            audioGranted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        }

    var facing by remember {
        mutableIntStateOf(
            androidx.camera.core.CameraSelector.LENS_FACING_BACK
        )
    }

    var mode by remember { mutableStateOf(ShootMode.PHOTO) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember {
        mutableStateOf<VideoCapture<Recorder>?>(null)
    }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var flashMode by remember { mutableStateOf(FlashMode.OFF) }
    var torch by remember { mutableStateOf(false) }

    var settingsOpen by remember { mutableStateOf(false) }
    var toolsOpen by remember { mutableStateOf(false) }
    var filtersOpen by remember { mutableStateOf(false) }
    var diagnosticsOpen by remember { mutableStateOf(false) }
    var livePhotoClip by remember { mutableStateOf(false) }
    var focusLocked by remember { mutableStateOf(false) }

    var lastFocusPoint by remember {
        mutableStateOf<Pair<Float, Float>?>(null)
    }

    var zoom by remember { mutableFloatStateOf(1f) }
    var exposure by remember { mutableIntStateOf(0) }
    var ratio by remember { mutableStateOf("3:4") }
    var quality by remember { mutableStateOf("1080p") }
    var fps by remember { mutableStateOf("30") }
    var filter by remember { mutableStateOf(PhotoFilter.ORIGINAL) }
    var grid by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf(t.ready) }
    var diagnosticText by remember { mutableStateOf("") }
    var lastPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var lastMediaIsVideo by remember { mutableStateOf(false) }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode =
                PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    fun refreshLatestPhoto() {
        try {
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(MediaStore.Images.Media._ID)

            context.contentResolver.query(
                collection,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(0)
                    val uri = android.content.ContentUris.withAppendedId(
                        collection, id
                    )

                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        lastPhoto = BitmapFactory.decodeStream(stream)
                        lastMediaIsVideo = false
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    fun setTorch(enabled: Boolean) {
        val active = camera ?: return

        if (
            !active.cameraInfo.hasFlashUnit() ||
            facing != androidx.camera.core.CameraSelector.LENS_FACING_BACK
        ) {
            torch = false
            status = t.noTorch
            return
        }

        try {
            active.cameraControl.enableTorch(enabled)
            torch = enabled
            status = if (enabled) "TORCH ON" else t.ready
        } catch (_: Exception) {
            torch = false
            status = t.torchFailed
        }
    }

    fun cyclePhotoFlash() {
        flashMode = when (flashMode) {
            FlashMode.OFF -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.ON
            FlashMode.ON -> FlashMode.OFF
        }

        val value = when (flashMode) {
            FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
            FlashMode.ON -> ImageCapture.FLASH_MODE_ON
        }

        capture?.flashMode = value
        status = "PHOTO FLASH ${flashMode.label}"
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
                    if (future.get().isFocusSuccessful) {
                        "FOCUS OK"
                    } else {
                        "FOCUS NOT CONFIRMED"
                    }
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
            try {
                val provider = future.get()

                val selector =
                    androidx.camera.core.CameraSelector.Builder()
                        .requireLensFacing(facing)
                        .build()

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                val image = ImageCapture.Builder()
                    .setCaptureMode(
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                    )
                    .setTargetAspectRatio(
                        if (ratio == "9:16") {
                            androidx.camera.core.AspectRatio.RATIO_16_9
                        } else {
                            androidx.camera.core.AspectRatio.RATIO_4_3
                        }
                    )
                    .setFlashMode(
                        when (flashMode) {
                            FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
                            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
                            FlashMode.ON -> ImageCapture.FLASH_MODE_ON
                        }
                    )
                    .build()

                val targetQuality =
                    if (quality == "720p") Quality.HD else Quality.FHD

                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(
                            targetQuality,
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                        )
                    )
                    .build()

                val video = VideoCapture.withOutput(recorder)

                provider.unbindAll()

                val bound = provider.bindToLifecycle(
                    lifecycle,
                    selector,
                    preview,
                    image,
                    video
                )

                camera = bound
                capture = image
                videoCapture = video

                val zs = bound.cameraInfo.zoomState.value

                zoom = 1f.coerceIn(
                    zs?.minZoomRatio ?: 1f,
                    zs?.maxZoomRatio ?: 1f
                )

                bound.cameraControl.setZoomRatio(zoom)
                torch = false
                bound.cameraControl.enableTorch(false)
                exposure = 0
                focusLocked = false
                status = t.ready

            } catch (e: Exception) {
                camera = null
                capture = null
                videoCapture = null
                status = "CAMERA ERROR: ${e.javaClass.simpleName}"
            }
        }, executor)
    }

    LaunchedEffect(granted, facing, ratio, quality) {
        if (granted && !isRecording) bindCamera()
    }

    val cameraZoomState = camera?.cameraInfo?.zoomState?.value
    val minZoom = cameraZoomState?.minZoomRatio ?: 1f
    val maxZoom = cameraZoomState?.maxZoomRatio ?: 1f

    val animatedZoom by animateFloatAsState(
        targetValue = zoom.coerceIn(minZoom, maxZoom),
        animationSpec = tween(durationMillis = 115),
        label = "smooth-camera-zoom"
    )

    LaunchedEffect(animatedZoom, camera) {
        camera?.cameraControl?.setZoomRatio(animatedZoom)
    }

    LaunchedEffect(granted) {
        if (granted) refreshLatestPhoto()
    }

    fun scanDiagnostics(): String {
        val z = camera?.cameraInfo?.zoomState?.value

        return """
            LUMA DEVICE CHECK
            Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
            Model: ${Build.MANUFACTURER} ${Build.MODEL}
            CameraX zoom: ${z?.minZoomRatio ?: "-"}x – ${z?.maxZoomRatio ?: "-"}x
            Torch: ${if (camera?.cameraInfo?.hasFlashUnit() == true) "AVAILABLE" else "NOT DETECTED"}
            Photo flash: ${flashMode.label}
            Video quality: $quality
            FPS: 30 (Recorder default; perangkat dapat membatasi encoder)
            Front camera: depends on device CameraX/HAL compatibility
            Motion Photo: companion MP4 only, not a single Motion Photo file
        """.trimIndent()
    }

    fun saveFilteredPhoto(temp: File) {
        try {
            val source = BitmapFactory.decodeFile(temp.absolutePath)
                ?: error("Cannot decode photo")

            val outputBitmap = Bitmap.createBitmap(
                source.width,
                source.height,
                Bitmap.Config.ARGB_8888
            )

            val canvas = Canvas(outputBitmap)
            val config = activeConfig.validated()

            val combinedMatrix = ColorMatrix(filter.matrix).apply {
                postConcat(
                    ColorMatrix().apply {
                        setSaturation(config.saturation)
                    }
                )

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

            val values = ContentValues().apply {
                put(
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    "LUMA_${stamp()}.jpg"
                )
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "DCIM/LumaCamera"
                )
            }

            val uri = context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            ) ?: error("MediaStore insert failed")

            context.contentResolver.openOutputStream(uri)?.use {
                outputBitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)
            }

            lastPhoto = outputBitmap.copy(Bitmap.Config.ARGB_8888, false)
            lastMediaIsVideo = false

            source.recycle()
            outputBitmap.recycle()
            temp.delete()

            status = "${t.photoSaved} · ${filter.title.uppercase(Locale.US)}"

        } catch (_: Exception) {
            status = "PHOTO PROCESS FAILED"
            temp.delete()
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = LumaGold,
            background = LumaBlack,
            surface = Color(0xFF191B20)
        )
    ) {
        when {
            !welcomeDone -> {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF191B20), Color.Black)
                        )
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            Modifier.size(104.dp)
                                .clip(RoundedCornerShape(30.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            Color(0xFFE7CB75),
                                            Color(0xFF9D792A)
                                        )
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "L",
                                color = LumaDarkText,
                                fontSize = 66.sp,
                                fontWeight = FontWeight.Black
                            )
                        }

                        Spacer(Modifier.height(24.dp))

                        Text(
                            "LUMA CAMERA",
                            color = LumaWhite,
                            fontSize = 25.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp
                        )

                        Spacer(Modifier.height(9.dp))

                        Text(
                            t.tagline,
                            color = LumaWhite.copy(.7f),
                            fontSize = 14.sp
                        )

                        Spacer(Modifier.height(30.dp))

                        Button(
                            onClick = {
                                welcomeDone = true
                                prefs.edit()
                                    .putBoolean("welcome_done", true)
                                    .apply()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LumaGold
                            ),
                            shape = RoundedCornerShape(18.dp),
                            contentPadding = PaddingValues(
                                horizontal = 36.dp,
                                vertical = 13.dp
                            )
                        ) {
                            Text(
                                t.start,
                                color = LumaDarkText,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.4.sp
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
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "LUMA CAMERA",
                            color = LumaWhite,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 3.sp
                        )

                        Spacer(Modifier.height(18.dp))

                        Button(onClick = {
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.CAMERA,
                                    Manifest.permission.RECORD_AUDIO
                                )
                            )
                        }) {
                            Text(t.permission)
                        }

                        Spacer(Modifier.height(12.dp))

                        LanguagePicker(language) {
                            language = it
                            prefs.edit().putString("language", it).apply()
                        }
                    }
                }
            }

            else -> {
                BoxWithConstraints(
                    Modifier.fillMaxSize().background(Color.Black)
                ) {
                    val previewModifier =
                        if (ratio == "9:16") {
                            Modifier.fillMaxSize()
                        } else {
                            Modifier.fillMaxWidth()
                                .aspectRatio(3f / 4f)
                                .align(Alignment.Center)
                        }

                    AndroidView(
                        factory = { previewView },
                        modifier = previewModifier
                            .pointerInput(camera, minZoom, maxZoom) {
                                detectTransformGestures {
                                        _, _, zoomChange, _ ->
                                    if (zoomChange != 1f) {
                                        zoom = (zoom * zoomChange)
                                            .coerceIn(minZoom, maxZoom)
                                    }
                                }
                            }
                            .pointerInput(camera) {
                                detectTapGestures { point ->
                                    if (!focusLocked) {
                                        focusAt(point.x, point.y, false)
                                    }
                                }
                            }
                    )

                    if (grid) {
                        Column(Modifier.fillMaxSize()) {
                            repeat(2) {
                                Box(
                                    Modifier.weight(1f)
                                        .fillMaxWidth()
                                        .border(
                                            .35.dp,
                                            Color.White.copy(.30f)
                                        )
                                )
                            }
                        }

                        Row(Modifier.fillMaxSize()) {
                            repeat(2) {
                                Box(
                                    Modifier.weight(1f)
                                        .fillMaxHeight()
                                        .border(
                                            .35.dp,
                                            Color.White.copy(.30f)
                                        )
                                )
                            }
                        }
                    }

                    Box(
                        Modifier.fillMaxWidth()
                            .fillMaxHeight(.40f)
                            .align(Alignment.BottomCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        Color(0x99000000),
                                        Color(0xF5000000)
                                    )
                                )
                            )
                    )

                    Column(
                        Modifier.fillMaxSize().padding(
                            start = 12.dp,
                            end = 12.dp,
                            top = 38.dp,
                            bottom = 13.dp
                        ),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                Modifier.weight(1f)
                                    .lumaGlass(glass, RoundedCornerShape(24.dp))
                                    .padding(
                                        horizontal = 10.dp,
                                        vertical = 8.dp
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(Modifier.width(43.dp)) {
                                    Text(
                                        "LUMA",
                                        color = LumaWhite,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.2.sp
                                    )

                                    Text(
                                        if (isRecording) "● REC"
                                        else "● ${status.uppercase(Locale.US)}",
                                        color = if (isRecording) Color.Red
                                        else LumaWhite.copy(.72f),
                                        fontSize = 6.sp,
                                        maxLines = 1
                                    )
                                }

                                Box(
                                    Modifier.width(1.dp)
                                        .height(27.dp)
                                        .background(Color.White.copy(.28f))
                                )

                                CompactTopOption(
                                    text = ratio,
                                    onClick = {
                                        if (!isRecording) {
                                            ratio =
                                                if (ratio == "3:4") "9:16"
                                                else "3:4"
                                        }
                                    }
                                )

                                if (mode == ShootMode.VIDEO) {
                                    CompactTopOption(
                                        quality,
                                        onClick = {
                                            if (!isRecording) {
                                                quality =
                                                    if (quality == "1080p") "720p"
                                                    else "1080p"
                                            }
                                        }
                                    )

                                    CompactTopOption(
                                        "30 FPS",
                                        onClick = {
                                            status =
                                                "FPS ditentukan oleh kemampuan encoder perangkat"
                                        }
                                    )
                                }
                            }

                            SmallGlassButton(glass, {
                                if (mode == ShootMode.VIDEO) {
                                    setTorch(!torch)
                                } else if (
                                    facing == androidx.camera.core.CameraSelector.LENS_FACING_BACK
                                ) {
                                    cyclePhotoFlash()
                                } else {
                                    status =
                                        "FRONT CAMERA: SCREEN FLASH NOT CONFIGURED"
                                }
                            }, 39.dp) {
                                Icon(
                                    when {
                                        mode == ShootMode.VIDEO && torch ->
                                            Icons.Default.FlashOn
                                        mode == ShootMode.VIDEO ->
                                            Icons.Default.FlashOff
                                        flashMode == FlashMode.ON ->
                                            Icons.Default.FlashOn
                                        flashMode == FlashMode.AUTO ->
                                            Icons.Default.FlashAuto
                                        else -> Icons.Default.FlashOff
                                    },
                                    null,
                                    tint = if (flashMode != FlashMode.OFF || torch) {
                                        LumaGold
                                    } else {
                                        LumaWhite
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            SmallGlassButton(glass, { grid = !grid }, 39.dp) {
                                Icon(
                                    Icons.Default.Grid3x3,
                                    null,
                                    tint = LumaWhite,
                                    modifier = Modifier.size(17.dp)
                                )
                            }

                            SmallGlassButton(
                                glass,
                                { settingsOpen = true },
                                39.dp
                            ) {
                                Icon(
                                    Icons.Default.Settings,
                                    null,
                                    tint = LumaWhite,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }

                        Column(
                            Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            val zoomOptions = buildList {
                                if (minZoom < .95f) {
                                    add(minZoom.coerceAtLeast(.5f))
                                }
                                add(1f)
                                if (maxZoom >= 2f) add(2f)
                                if (maxZoom >= 3f) add(3f)
                                if (maxZoom >= 5f) add(5f)
                            }.distinct()

                            Row(
                                Modifier.fillMaxWidth(.84f)
                                    .lumaGlass(glass, RoundedCornerShape(30.dp))
                                    .pointerInput(
                                        minZoom,
                                        maxZoom,
                                        isRecording
                                    ) {
                                        detectHorizontalDragGestures {
                                                _, dragAmount ->
                                            if (maxZoom > minZoom) {
                                                val sensitivity =
                                                    (maxZoom - minZoom) / 260f

                                                zoom = (zoom +
                                                    dragAmount * sensitivity)
                                                    .coerceIn(minZoom, maxZoom)
                                            }
                                        }
                                    }
                                    .padding(
                                        horizontal = 8.dp,
                                        vertical = 7.dp
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                Text(
                                    String.format(
                                        Locale.US,
                                        "%.1fx",
                                        zoom
                                    ),
                                    color = LumaGold,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 5.dp)
                                )

                                zoomOptions.forEach { factor ->
                                    val selected = abs(zoom - factor) < .10f

                                    val bg by animateColorAsState(
                                        if (selected) Color.White
                                        else Color.Transparent,
                                        label = "zoom-preset"
                                    )

                                    Box(
                                        Modifier.clip(CircleShape)
                                            .background(bg)
                                            .clickable {
                                                zoom = factor.coerceIn(
                                                    minZoom,
                                                    maxZoom
                                                )
                                            }
                                            .padding(
                                                horizontal = 10.dp,
                                                vertical = 7.dp
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            if (factor < 1f) {
                                                String.format(
                                                    Locale.US,
                                                    "%.1fx",
                                                    factor
                                                )
                                            } else {
                                                "${factor.toInt()}x"
                                            },
                                            color = if (selected) {
                                                LumaDarkText
                                            } else {
                                                LumaWhite
                                            },
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(13.dp))

                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                RoundIcon(glass, 49.dp, {
                                    try {
                                        context.startActivity(
                                            android.content.Intent(
                                                android.content.Intent.ACTION_VIEW
                                            ).apply {
                                                setDataAndType(
                                                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                                    "image/*"
                                                )
                                            }
                                        )
                                    } catch (_: Exception) {
                                        status = t.galleryError
                                    }
                                }) {
                                    if (lastPhoto != null) {
                                        Image(
                                            bitmap = lastPhoto!!.asImageBitmap(),
                                            contentDescription = "Last captured photo",
                                            modifier = Modifier.fillMaxSize()
                                                .clip(CircleShape)
                                        )
                                    } else {
                                        Box(
                                            Modifier.fillMaxSize()
                                                .background(
                                                    Color.White.copy(.10f),
                                                    CircleShape
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                "▧",
                                                color = LumaWhite,
                                                fontSize = 23.sp
                                            )
                                        }
                                    }
                                }

                                Box(
                                    Modifier.size(72.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isRecording) {
                                                Color(0xFFFF3B30)
                                            } else {
                                                Color.White
                                            }
                                        )
                                        .border(
                                            3.dp,
                                            Color.White.copy(.92f),
                                            CircleShape
                                        )
                                        .padding(
                                            if (isRecording) 17.dp else 5.dp
                                        )
                                        .clip(
                                            if (isRecording) {
                                                RoundedCornerShape(7.dp)
                                            } else {
                                                CircleShape
                                            }
                                        )
                                        .background(
                                            if (isRecording) {
                                                Color.White
                                            } else {
                                                Color(0xFF20232A)
                                            }
                                        )
                                        .clickable {
                                            if (
                                                mode == ShootMode.PHOTO ||
                                                mode == ShootMode.CINEMATIC
                                            ) {
                                                val image = capture ?: run {
                                                    status = "CAMERA NOT READY"
                                                    return@clickable
                                                }

                                                val temp = File(
                                                    context.cacheDir,
                                                    "luma_${stamp()}.jpg"
                                                )

                                                val output =
                                                    ImageCapture.OutputFileOptions
                                                        .Builder(temp)
                                                        .build()

                                                image.takePicture(
                                                    output,
                                                    executor,
                                                    object : ImageCapture.OnImageSavedCallback {
                                                        override fun onImageSaved(
                                                            result: ImageCapture.OutputFileResults
                                                        ) {
                                                            saveFilteredPhoto(temp)

                                                            if (
                                                                livePhotoClip &&
                                                                !isRecording
                                                            ) {
                                                                startCompanionClip(
                                                                    context,
                                                                    videoCapture,
                                                                    executor,
                                                                    audioGranted,
                                                                    { rec ->
                                                                        recording = rec
                                                                        isRecording = true
                                                                    },
                                                                    {
                                                                        recording = null
                                                                        isRecording = false
                                                                        status =
                                                                            "PHOTO + MP4 CLIP SAVED"
                                                                    }
                                                                )
                                                            }
                                                        }

                                                        override fun onError(
                                                            exception: ImageCaptureException
                                                        ) {
                                                            temp.delete()
                                                            status =
                                                                "${t.photoFailed}: ${exception.imageCaptureError}"
                                                        }
                                                    }
                                                )
                                            } else if (isRecording) {
                                                recording?.stop()
                                            } else {
                                                startVideo(
                                                    context,
                                                    videoCapture,
                                                    executor,
                                                    audioGranted,
                                                    { rec ->
                                                        recording = rec
                                                        isRecording = true
                                                    },
                                                    { result ->
                                                        recording = null
                                                        isRecording = false

                                                        if (torch) {
                                                            setTorch(false)
                                                        }

                                                        status = result
                                                    }
                                                )
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) { }

                                RoundIcon(glass, 49.dp, {
                                    if (!isRecording) {
                                        setTorch(false)

                                        facing =
                                            if (
                                                facing == androidx.camera.core.CameraSelector.LENS_FACING_BACK
                                            ) {
                                                androidx.camera.core.CameraSelector.LENS_FACING_FRONT
                                            } else {
                                                androidx.camera.core.CameraSelector.LENS_FACING_BACK
                                            }
                                    }
                                }) {
                                    Icon(
                                        Icons.Default.Cameraswitch,
                                        null,
                                        tint = LumaWhite,
                                        modifier = Modifier.size(23.dp)
                                    )
                                }
                            }

                            Spacer(Modifier.height(12.dp))

                            Row(
                                Modifier.fillMaxWidth(.82f)
                                    .lumaGlass(glass, RoundedCornerShape(32.dp))
                                    .padding(4.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                listOf(
                                    ShootMode.CINEMATIC,
                                    ShootMode.PHOTO,
                                    ShootMode.VIDEO
                                ).forEach { item ->
                                    val selected = mode == item

                                    val bg by animateColorAsState(
                                        if (selected) Color.White.copy(.12f)
                                        else Color.Transparent,
                                        label = "mode-tab"
                                    )

                                    Column(
                                        Modifier.weight(1f)
                                            .clip(CircleShape)
                                            .background(bg)
                                            .clickable(enabled = !isRecording) {
                                                mode = item
                                            }
                                            .padding(vertical = 7.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            item.title,
                                            color = if (selected) LumaGold
                                            else LumaWhite.copy(.82f),
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold
                                        )

                                        if (selected) {
                                            Box(
                                                Modifier.padding(top = 2.dp)
                                                    .size(4.dp)
                                                    .clip(CircleShape)
                                                    .background(LumaGold)
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(4.dp))

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = { toolsOpen = !toolsOpen },
                                    contentPadding = PaddingValues(
                                        horizontal = 7.dp,
                                        vertical = 2.dp
                                    )
                                ) {
                                    Icon(
                                        Icons.Default.Tune,
                                        null,
                                        tint = LumaWhite,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        t.tools,
                                        color = LumaWhite,
                                        fontSize = 9.sp
                                    )
                                }

                                TextButton(
                                    onClick = { filtersOpen = !filtersOpen },
                                    contentPadding = PaddingValues(
                                        horizontal = 7.dp,
                                        vertical = 2.dp
                                    )
                                ) {
                                    Text(
                                        "${t.filters} · ${filter.title.uppercase(Locale.US)}",
                                        color = LumaWhite,
                                        fontSize = 9.sp
                                    )
                                }
                            }

                            if (toolsOpen) {
                                Column(
                                    Modifier.fillMaxWidth()
                                        .lumaGlass(
                                            glass,
                                            RoundedCornerShape(17.dp)
                                        )
                                        .padding(
                                            horizontal = 11.dp,
                                            vertical = 7.dp
                                        )
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            t.liveClip,
                                            color = LumaWhite,
                                            fontSize = 9.sp
                                        )

                                        Switch(
                                            checked = livePhotoClip,
                                            onCheckedChange = {
                                                livePhotoClip = it
                                            },
                                            enabled = !isRecording,
                                            modifier = Modifier.height(28.dp)
                                        )
                                    }

                                    Text(
                                        t.liveDesc,
                                        color = LumaWhite.copy(.62f),
                                        fontSize = 8.sp
                                    )

                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            t.focus,
                                            color = LumaWhite,
                                            fontSize = 9.sp
                                        )

                                        Switch(
                                            checked = focusLocked,
                                            onCheckedChange = { lock ->
                                                val p = lastFocusPoint

                                                if (lock && p != null) {
                                                    focusAt(p.first, p.second, true)
                                                } else {
                                                    focusLocked = false
                                                    camera?.cameraControl
                                                        ?.cancelFocusAndMetering()
                                                }
                                            },
                                            modifier = Modifier.height(28.dp)
                                        )
                                    }

                                    val range = camera?.cameraInfo
                                        ?.exposureState
                                        ?.exposureCompensationRange

                                    val low = (range?.lower ?: -4).toFloat()
                                    val high = (range?.upper ?: 4).toFloat()

                                    Text(
                                        "${t.exposure}: $exposure",
                                        color = LumaWhite,
                                        fontSize = 9.sp
                                    )

                                    Slider(
                                        value = exposure.toFloat()
                                            .coerceIn(low, high),
                                        onValueChange = {
                                            exposure = it.toInt()
                                            camera?.cameraControl
                                                ?.setExposureCompensationIndex(exposure)
                                        },
                                        valueRange = low..high,
                                        enabled = !isRecording && low < high
                                    )
                                }
                            }

                            if (filtersOpen) {
                                Row(
                                    Modifier.fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    PhotoFilter.values().forEach { item ->
                                        FilterChip(
                                            selected = filter == item,
                                            onClick = { filter = item },
                                            label = {
                                                Text(item.title, fontSize = 9.sp)
                                            }
                                        )
                                    }
                                }
                            }

                            Text(
                                "LUMA CAMERA · OKTAA · v1.2",
                                color = LumaWhite.copy(.55f),
                                fontSize = 7.sp,
                                letterSpacing = 1.3.sp
                            )
                        }
                    }

                    if (settingsOpen) {
                        AlertDialog(
                            onDismissRequest = { settingsOpen = false },
                            title = { Text(t.settings) },
                            text = {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    Text(
                                        t.language,
                                        color = LumaGold,
                                        fontWeight = FontWeight.Bold
                                    )

                                    LanguagePicker(language) {
                                        language = it
                                        prefs.edit().putString("language", it).apply()
                                    }

                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(t.glass)
                                            Text(
                                                t.glassDesc,
                                                fontSize = 10.sp,
                                                color = Color.Gray
                                            )
                                        }

                                        Switch(
                                            checked = glass,
                                            onCheckedChange = {
                                                glass = it
                                                prefs.edit()
                                                    .putBoolean("glass", it)
                                                    .apply()
                                            }
                                        )
                                    }

                                    Text(
                                        t.ratio,
                                        color = LumaGold,
                                        fontWeight = FontWeight.Bold
                                    )

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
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
                                        t.quality,
                                        color = LumaGold,
                                        fontWeight = FontWeight.Bold
                                    )

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        listOf("720p", "1080p").forEach {
                                            FilterChip(
                                                selected = quality == it,
                                                onClick = { quality = it },
                                                label = { Text(it) },
                                                enabled = !isRecording
                                            )
                                        }
                                    }

                                    Text(
                                        t.fps,
                                        color = LumaGold,
                                        fontWeight = FontWeight.Bold
                                    )

                                    Text(
                                        "30 FPS (mode standar Recorder)",
                                        fontSize = 12.sp,
                                        color = Color.Gray
                                    )

                                    Text(
                                        "Photo flash: ${flashMode.label}",
                                        color = LumaGold,
                                        fontWeight = FontWeight.Bold
                                    )

                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        FlashMode.values().forEach { item ->
                                            FilterChip(
                                                selected = flashMode == item,
                                                onClick = {
                                                    flashMode = item
                                                    capture?.flashMode = when (item) {
                                                        FlashMode.OFF ->
                                                            ImageCapture.FLASH_MODE_OFF
                                                        FlashMode.AUTO ->
                                                            ImageCapture.FLASH_MODE_AUTO
                                                        FlashMode.ON ->
                                                            ImageCapture.FLASH_MODE_ON
                                                    }
                                                },
                                                label = { Text(item.label) }
                                            )
                                        }
                                    }

                                    OutlinedButton(
                                        onClick = { configOpen = true }
                                    ) {
                                        Text(
                                            "LUMA Config Manager · ${activeConfig.name}"
                                        )
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            diagnosticText = scanDiagnostics()
                                            diagnosticsOpen = true
                                        }
                                    ) {
                                        Text(t.scan)
                                    }

                                    Text(
                                        "Luma Camera v1.2",
                                        fontWeight = FontWeight.Bold
                                    )

                                    Text(
                                        "Developer: Oktaa",
                                        fontSize = 12.sp
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = { settingsOpen = false }
                                ) {
                                    Text(t.done)
                                }
                            }
                        )
                    }

                    if (configOpen) {
                        AlertDialog(
                            onDismissRequest = { configOpen = false },
                            title = { Text("LUMA Config Manager") },
                            text = {
                                Column(
                                    modifier = Modifier.heightIn(max = 420.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        "Config aktif: ${activeConfig.name}",
                                        color = LumaGold,
                                        fontWeight = FontWeight.Bold
                                    )

                                    configStore.all().forEach { profile ->
                                        Row(
                                            Modifier.fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    if (activeConfig.name == profile.name) {
                                                        LumaGold.copy(.14f)
                                                    } else {
                                                        Color.White.copy(.04f)
                                                    }
                                                )
                                                .clickable {
                                                    configStore.activate(profile)
                                                    activeConfig = profile
                                                    configMessage =
                                                        "Config diterapkan: ${profile.name}"
                                                }
                                                .padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    profile.name,
                                                    color = LumaWhite,
                                                    fontWeight = FontWeight.SemiBold
                                                )

                                                Text(
                                                    "Saturation ${"%.2f".format(Locale.US, profile.saturation)} · " +
                                                        "Contrast ${"%.2f".format(Locale.US, profile.contrast)}",
                                                    color = LumaWhite.copy(.6f),
                                                    fontSize = 10.sp
                                                )
                                            }

                                            if (activeConfig.name == profile.name) {
                                                Text(
                                                    "AKTIF",
                                                    color = LumaGold,
                                                    fontSize = 9.sp
                                                )
                                            }
                                        }
                                    }

                                    if (configMessage.isNotBlank()) {
                                        Text(
                                            configMessage,
                                            color = LumaGold,
                                            fontSize = 11.sp
                                        )
                                    }

                                    Text(
                                        "Catatan: config saat ini menerapkan filter warna, saturasi, " +
                                            "kontras, temperatur, dan tint pada hasil foto. HDR multi-frame " +
                                            "dan night stacking belum diaktifkan oleh CameraX pipeline ini.",
                                        color = Color.Gray,
                                        fontSize = 10.sp
                                    )
                                }
                            },
                            confirmButton = {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    TextButton(
                                        onClick = {
                                            importConfigLauncher.launch(
                                                arrayOf("application/json", "text/*")
                                            )
                                        }
                                    ) {
                                        Text("IMPORT")
                                    }

                                    TextButton(
                                        onClick = {
                                            pendingExportConfig = activeConfig
                                            exportConfigLauncher.launch(
                                                activeConfig.name.replace(" ", "_") +
                                                    ".luma.json"
                                            )
                                        }
                                    ) {
                                        Text("EXPORT")
                                    }

                                    TextButton(
                                        onClick = { configOpen = false }
                                    ) {
                                        Text("TUTUP")
                                    }
                                }
                            }
                        )
                    }

                    if (diagnosticsOpen) {
                        AlertDialog(
                            onDismissRequest = { diagnosticsOpen = false },
                            title = { Text(t.diagnostics) },
                            text = {
                                Text(
                                    diagnosticText,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = { diagnosticsOpen = false }
                                ) {
                                    Text(t.close)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactTopOption(text: String, onClick: () -> Unit) {
    Text(
        "$text⌄",
        color = LumaWhite,
        fontSize = 9.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier.clickable { onClick() }
            .padding(vertical = 3.dp, horizontal = 1.dp)
    )
}

@Composable
private fun LanguagePicker(
    language: String,
    onChange: (String) -> Unit
) {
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

private fun startVideo(
    context: Context,
    vc: VideoCapture<Recorder>?,
    executor: java.util.concurrent.Executor,
    audio: Boolean,
    onStart: (Recording) -> Unit,
    onFinish: (String) -> Unit
) {
    val video = vc ?: run {
        onFinish("VIDEO CAPTURE UNAVAILABLE")
        return
    }

    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "LUMA_${stamp()}.mp4")
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        put(
            MediaStore.Video.Media.RELATIVE_PATH,
            "Movies/LumaCamera"
        )
    }

    val output = MediaStoreOutputOptions.Builder(
        context.contentResolver,
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    ).setContentValues(values).build()

    try {
        var pending = video.output.prepareRecording(context, output)

        if (audio) {
            pending = pending.withAudioEnabled()
        }

        val rec = pending.start(executor) { event ->
            if (event is VideoRecordEvent.Finalize) {
                onFinish(
                    if (event.hasError()) {
                        "VIDEO FAILED (${event.error})"
                    } else {
                        "VIDEO SAVED"
                    }
                )
            }
        }

        onStart(rec)

    } catch (e: Exception) {
        onFinish("VIDEO FAILED: ${e.javaClass.simpleName}")
    }
}

private fun startCompanionClip(
    context: Context,
    vc: VideoCapture<Recorder>?,
    executor: java.util.concurrent.Executor,
    audio: Boolean,
    onStart: (Recording) -> Unit,
    onFinish: () -> Unit
) {
    val video = vc ?: run {
        onFinish()
        return
    }

    val values = ContentValues().apply {
        put(
            MediaStore.MediaColumns.DISPLAY_NAME,
            "LUMA_CLIP_${stamp()}.mp4"
        )
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        put(
            MediaStore.Video.Media.RELATIVE_PATH,
            "Movies/LumaCamera/Clips"
        )
    }

    val output = MediaStoreOutputOptions.Builder(
        context.contentResolver,
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    ).setContentValues(values).build()

    try {
        var pending = video.output.prepareRecording(context, output)

        if (audio) {
            pending = pending.withAudioEnabled()
        }

        val rec = pending.start(executor) { event ->
            if (event is VideoRecordEvent.Finalize) {
                onFinish()
            }
        }

        onStart(rec)

        android.os.Handler(
            android.os.Looper.getMainLooper()
        ).postDelayed({ rec.stop() }, 2500L)

    } catch (_: Exception) {
        onFinish()
    }
}

@Composable
private fun SmallGlassButton(
    glass: Boolean,
    onClick: () -> Unit,
    size: Dp = 39.dp,
    content: @Composable () -> Unit
) {
    Box(
        Modifier.size(size)
            .lumaGlass(glass, RoundedCornerShape(50))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun RoundIcon(
    glass: Boolean,
    size: Dp,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        Modifier.size(size)
            .clip(CircleShape)
            .lumaGlass(glass, RoundedCornerShape(50))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}