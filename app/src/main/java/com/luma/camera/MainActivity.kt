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
import android.graphics.Paint
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore

import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts

import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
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

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.input.pointer.PointerEventPass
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner

import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

import org.json.JSONObject
import kotlin.math.abs

private val LumaBlack = Color(0xFF08090B)
private val LumaGold = Color(0xFFD9B64D)
private val LumaDarkText = Color(0xFF20232A)
private val IosYellow = Color(0xFFFFD60A)

private fun stamp(): String =
    SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())

private fun zl(z: Float): String =
    if (abs(z - Math.round(z)) < .05f) "${Math.round(z)}"
    else String.format(Locale.US, "%.1f", z).removePrefix("0")

// ───────────────────────── Liquid glass ─────────────────────────

private fun Modifier.liquidGlass(
    shape: Shape,
    dark: Float = .20f,
    light: Float = 1f
): Modifier = this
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

/** Satu lensa fisik belakang. factor = zoom relatif terhadap kamera utama (1x). */
private data class LensInfo(val id: String, val factor: Float, val maxZoom: Float)

@OptIn(ExperimentalCamera2Interop::class)
private fun buildSelector(facing: Int, lensId: String?): CameraSelector {
    val b = CameraSelector.Builder().requireLensFacing(facing)
    if (lensId != null && facing == CameraSelector.LENS_FACING_BACK) {
        b.addCameraFilter { infos ->
            infos.filter {
                try {
                    Camera2CameraInfo.from(it).cameraId == lensId
                } catch (_: Exception) {
                    false
                }
            }
        }
    }
    return b.build()
}

/**
 * Mendeteksi lensa belakang terpisah (ultrawide / telephoto) lewat Camera2 interop.
 * Jika kamera utama adalah "logical multi-camera", HAL perangkat sudah mengurus
 * perpindahan lensa lewat zoom ratio, jadi fungsi ini mengembalikan list kosong.
 */
@OptIn(ExperimentalCamera2Interop::class)
private fun detectBackLenses(provider: ProcessCameraProvider): List<LensInfo> {
    class Raw(val id: String, val eq: Float, val mp: Float, val maxZoom: Float, val logical: Boolean)

    val infos = provider.availableCameraInfos
    val raws = infos.mapNotNull { info ->
        try {
            val c2 = Camera2CameraInfo.from(info)
            if (c2.getCameraCharacteristic(CameraCharacteristics.LENS_FACING) !=
                CameraCharacteristics.LENS_FACING_BACK
            ) return@mapNotNull null
            val focal = c2.getCameraCharacteristic(
                CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS
            )?.firstOrNull() ?: return@mapNotNull null
            val size = c2.getCameraCharacteristic(
                CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE
            ) ?: return@mapNotNull null
            val px = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
            val mp = if (px != null) px.width * px.height / 1_000_000f else 0f
            val logical = Build.VERSION.SDK_INT >= 28 &&
                c2.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                    ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) == true
            val diag = Math.hypot(size.width.toDouble(), size.height.toDouble()).toFloat()
            Raw(c2.cameraId, focal * 43.27f / diag, mp, info.zoomState.value?.maxZoomRatio ?: 1f, logical)
        } catch (_: Exception) {
            null
        }
    }
    if (raws.isEmpty()) return emptyList()

    val mainId = try {
        Camera2CameraInfo.from(CameraSelector.DEFAULT_BACK_CAMERA.filter(infos).first()).cameraId
    } catch (_: Exception) {
        null
    }
    // Gunakan kamera fisik bila OEM mengekspos logical camera sekaligus physical IDs.
    // Jika hanya logical camera yang tersedia, biarkan HAL mengatur perpindahan lensanya.
    val physicalRaws = raws.filter { !it.logical }
    if (physicalRaws.isEmpty()) return emptyList()
    val main = physicalRaws.firstOrNull { it.id == mainId }
        ?: physicalRaws.minByOrNull { abs(it.eq - 26f) }
        ?: return emptyList()

    val result = mutableListOf(LensInfo(main.id, 1f, main.maxZoom))
    physicalRaws.filter { it.id != main.id }.forEach { r ->
        val f = r.eq / main.eq
        val snapped = when {
            f < .85f -> Math.round(f * 10f) / 10f
            f > 1.4f -> Math.round(f * 2f) / 2f
            else -> return@forEach
        }
        if (result.none { abs(it.factor - snapped) < .15f }) {
            result.add(LensInfo(r.id, snapped, r.maxZoom))
        }
    }
    return result.sortedBy { it.factor }
}

/** Pilih lensa untuk zoom z, dengan hysteresis supaya tidak bolak-balik di batas. */
private fun pickLens(lenses: List<LensInfo>, z: Float, cur: LensInfo): LensInfo {
    var best = lenses.first()
    for (l in lenses) if (z >= l.factor - .001f) best = l
    if (best.factor < cur.factor && z > cur.factor - .08f) return cur
    return best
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
    val prefs = remember { context.getSharedPreferences("luma_settings", 0) }
    val scope = rememberCoroutineScope()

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
    var videoStabilization by remember { mutableStateOf(prefs.getBoolean("video_stabilization", true)) }
    var videoStabilizationSupported by remember { mutableStateOf(false) }
    var flashMode by remember { mutableStateOf(FlashMode.OFF) }
    var torch by remember { mutableStateOf(false) }

    var settingsOpen by remember { mutableStateOf(false) }
    var diagnosticsOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var menuPage by remember { mutableStateOf("main") }
    var livePhotoClip by remember { mutableStateOf(false) }
    var focusLocked by remember { mutableStateOf(false) }
    var lastFocusPoint by remember { mutableStateOf<Pair<Float, Float>?>(null) }

    var timerSec by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(0) }
    var timerJob by remember { mutableStateOf<Job?>(null) }

    var zoom by remember { mutableFloatStateOf(1f) }          // zoom "tampilan" (1x = kamera utama)
    var zoomByTap by remember { mutableStateOf(false) }
    var exposure by remember { mutableIntStateOf(0) }
    var ratio by remember { mutableStateOf("3:4") }
    var quality by remember { mutableStateOf("1080p") }
    var filter by remember { mutableStateOf(PhotoFilter.ORIGINAL) }
    var grid by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("") }
    var diagnosticText by remember { mutableStateOf("") }
    var lastPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var lastMediaUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var lastMediaIsVideo by remember { mutableStateOf(false) }
    var shutterFlash by remember { mutableStateOf(false) }

    // Multi-lens
    var backLenses by remember { mutableStateOf<List<LensInfo>>(emptyList()) }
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

    val animZoom by animateFloatAsState(
        targetValue = zoom.coerceIn(userMin, userMax.coerceAtLeast(userMin)),
        animationSpec = if (zoomByTap) tween(420, easing = FastOutSlowInEasing) else snap(),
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
        if (shutterFlash) .55f else 0f,
        tween(if (shutterFlash) 40 else 240),
        label = "shutterflash"
    )

    LaunchedEffect(status) {
        if (status.isNotEmpty()) {
            delay(if (status.contains("FAILED")) 5000 else 2500)
            status = ""
        }
    }

    LaunchedEffect(shutterFlash) {
        if (shutterFlash) {
            delay(70)
            shutterFlash = false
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

    fun cyclePhotoFlash() {
        flashMode = when (flashMode) {
            FlashMode.OFF -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.ON
            FlashMode.ON -> FlashMode.OFF
        }
        capture?.flashMode = when (flashMode) {
            FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
            FlashMode.ON -> ImageCapture.FLASH_MODE_ON
        }
        status = "FLASH ${flashMode.label}"
    }

    fun onFlashClick() {
        if (mode == ShootMode.VIDEO) setTorch(!torch)
        else if (facing == CameraSelector.LENS_FACING_BACK) cyclePhotoFlash()
        else status = "FRONT CAMERA: SCREEN FLASH NOT CONFIGURED"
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
            try {
                val provider = future.get()
                val selector = buildSelector(facing, lens?.id)

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }

                val image = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetAspectRatio(
                        if (ratio == "9:16") androidx.camera.core.AspectRatio.RATIO_16_9
                        else androidx.camera.core.AspectRatio.RATIO_4_3
                    )
                    .setFlashMode(
                        when (flashMode) {
                            FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
                            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
                            FlashMode.ON -> ImageCapture.FLASH_MODE_ON
                        }
                    )
                    .build()

                val targetQuality = if (quality == "720p") Quality.HD else Quality.FHD
                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(
                            targetQuality,
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                        )
                    )
                    .build()
                val stabilizationAvailable = try {
                    val selectedInfo = selector.filter(provider.availableCameraInfos).firstOrNull()
                    selectedInfo?.let { info ->
                        Camera2CameraInfo.from(info)
                            .getCameraCharacteristic(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
                            ?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true
                    } ?: false
                } catch (_: Exception) {
                    false
                }
                videoStabilizationSupported = stabilizationAvailable
                val video = VideoCapture.Builder(recorder)
                    .setVideoStabilizationEnabled(videoStabilization && stabilizationAvailable)
                    .build()

                provider.unbindAll()

                // Setelah snapshot dipasang, tunggu stream baru lalu pudarkan snapshot.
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

                val bound = provider.bindToLifecycle(lifecycle, selector, preview, image, video)

                camera = bound
                capture = image
                videoCapture = video

                val zs = bound.cameraInfo.zoomState.value
                val minZ = zs?.minZoomRatio ?: 1f
                val maxZ = zs?.maxZoomRatio ?: 1f
                val camZoom = if (lens != null) animZoom / lens.factor else animZoom
                bound.cameraControl.setZoomRatio(camZoom.coerceIn(minZ, maxZ))

                torch = false
                bound.cameraControl.enableTorch(false)
                exposure = 0
                focusLocked = false
                status = if (videoStabilization && !stabilizationAvailable) "STABILIZER TIDAK DIDUKUNG" else ""
                if (!snapshotShow) switching = false
            } catch (e: Exception) {
                camera = null
                capture = null
                videoCapture = null
                switching = false
                snapshotShow = false
                if (multi) {
                    // lensa terpisah tidak bisa dibuka (dibatasi OEM) → kembali ke kamera utama saja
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
                val found = try {
                    detectBackLenses(f.get())
                } catch (_: Exception) {
                    emptyList()
                }
                backLenses = found
                if (found.size >= 2) {
                    currentLensId = found.minByOrNull { abs(it.factor - 1f) }?.id
                }
                lensesDetected = true
            }, executor)
        }
    }

    LaunchedEffect(granted, lensesDetected, facing, ratio, quality, currentLensId, backLenses.size, videoStabilization) {
        if (granted && lensesDetected && !isRecording) bindCamera()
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

    LaunchedEffect(granted) {
        if (granted) refreshLatestMedia()
    }

    fun scanDiagnostics(): String {
        val z = camera?.cameraInfo?.zoomState?.value
        val lensText = if (backLenses.size >= 2) {
            backLenses.joinToString { "${zl(it.factor)}x (id ${it.id})" }
        } else {
            "tidak ada lensa terpisah (satu kamera, atau logical multi-camera yang diatur sistem)"
        }
        return """
            LUMA DEVICE CHECK
            Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
            Model: ${Build.MANUFACTURER} ${Build.MODEL}
            CameraX zoom: ${z?.minZoomRatio ?: "-"}x – ${z?.maxZoomRatio ?: "-"}x
            Lensa belakang: $lensText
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
            val source = BitmapFactory.decodeFile(temp.absolutePath) ?: error("Cannot decode photo")
            val outputBitmap = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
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

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "LUMA_${stamp()}.jpg")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/LumaCamera")
            }
            val uri = context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
            ) ?: error("MediaStore insert failed")

            context.contentResolver.openOutputStream(uri)?.use {
                outputBitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)
            }

            lastPhoto = outputBitmap.copy(Bitmap.Config.ARGB_8888, false)
            lastMediaUri = uri
            lastMediaIsVideo = false
            source.recycle()
            outputBitmap.recycle()
            temp.delete()
            status = "${tr("FOTO TERSIMPAN", "PHOTO SAVED")} · ${filter.title.uppercase(Locale.US)}"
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
        shutterFlash = true
        val temp = File(context.cacheDir, "luma_${stamp()}.jpg")
        val output = ImageCapture.OutputFileOptions.Builder(temp).build()

        image.takePicture(output, executor, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                saveFilteredPhoto(temp)
                if (livePhotoClip && !isRecording) {
                    startCompanionClip(
                        context, videoCapture, executor, audioGranted,
                        { rec ->
                            recording = rec
                            isRecording = true
                        },
                        {
                            recording = null
                            isRecording = false
                            status = "PHOTO + MP4 CLIP SAVED"
                        }
                    )
                }
            }

            override fun onError(exception: ImageCaptureException) {
                temp.delete()
                status = "${tr("FOTO GAGAL", "PHOTO FAILED")}: ${exception.imageCaptureError}"
            }
        })
    }

    fun onShutter() {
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
            if (timerJob != null) {
                timerJob?.cancel()
                timerJob = null
                countdown = 0
                return
            }
            if (timerSec > 0) {
                timerJob = scope.launch {
                    for (i in timerSec downTo 1) {
                        countdown = i
                        delay(1000)
                    }
                    countdown = 0
                    doCapture()
                    timerJob = null
                }
            } else {
                doCapture()
            }
        }
    }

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
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    val full = ratio == "9:16"
                    val previewModifier = if (full) Modifier.fillMaxSize()
                    else Modifier.statusBarsPadding().padding(top = 12.dp, bottom = 0.dp)
                        .fillMaxWidth().aspectRatio(0.78f)

                    // ===== PREVIEW + OVERLAY =====
                    Box(previewModifier) {
                        // lapisan kamera (ini yang di-blur saat panel terbuka)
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
                                    .pointerInput(camera, menuOpen, focusLocked) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(
                                                requireUnconsumed = false,
                                                pass = PointerEventPass.Initial
                                            )
                                            val up = waitForUpOrCancellation(
                                                pass = PointerEventPass.Initial
                                            )
                                            if (up != null &&
                                                (up.position - down.position).getDistance() < 18.dp.toPx()
                                            ) {
                                                if (menuOpen) menuOpen = false
                                                else if (!focusLocked) {
                                                    focusAt(up.position.x, up.position.y, false)
                                                }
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

                        if (dimA > 0.01f) {
                            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dimA)))
                        }
                        if (flashAlpha > 0.01f) {
                            Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = flashAlpha)))
                        }

                        // Top bar
                        Box(
                            Modifier.fillMaxWidth()
                                .then(if (full) Modifier.statusBarsPadding() else Modifier)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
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
                                        quality = if (quality == "1080p") "720p" else "1080p"
                                    }) {
                                        Text("$quality · 30", color = IosYellow, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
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

                        // Macro + zoom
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

                            val stops: List<Float> = if (multiLens) {
                                buildList {
                                    addAll(backLenses.map { it.factor })
                                    if (userMax >= 2f && backLenses.none { abs(it.factor - 2f) < .3f }) add(2f)
                                }.distinct().sorted()
                            } else {
                                buildList {
                                    if (minZoom < .95f) add(minZoom.coerceAtLeast(.5f))
                                    add(1f)
                                    if (maxZoom >= 2f) add(2f)
                                    if (maxZoom >= 3f) add(3f)
                                    if (maxZoom >= 5f) add(5f)
                                }.distinct()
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
                                when {
                                    isRecording -> 30.dp
                                    else -> 62.dp
                                },
                                spring(dampingRatio = .6f, stiffness = 400f),
                                label = "shutter-inner"
                            )
                            Box(
                                Modifier.size(inner)
                                    .clip(if (isRecording) RoundedCornerShape(8.dp) else CircleShape)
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
                            // Thumbnail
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

                            // Mode selector dengan indikator yang meluncur
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                BoxWithConstraints(
                                    Modifier.fillMaxWidth()
                                        .height(46.dp)
                                        .liquidGlass(CircleShape)
                                        .pointerInput(mode, isRecording) {
                                            if (!isRecording) {
                                                awaitEachGesture {
                                                    val down = awaitFirstDown(
                                                        requireUnconsumed = false,
                                                        pass = PointerEventPass.Initial
                                                    )
                                                    var endX = down.position.x
                                                    var endY = down.position.y
                                                    var dragged = false
                                                    do {
                                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                                        val change = event.changes.firstOrNull { it.id == down.id }
                                                            ?: break
                                                        endX = change.position.x
                                                        endY = change.position.y
                                                        val dx = endX - down.position.x
                                                        val dy = endY - down.position.y
                                                        if (kotlin.math.abs(dx) > 12.dp.toPx() &&
                                                            kotlin.math.abs(dx) > kotlin.math.abs(dy)
                                                        ) {
                                                            dragged = true
                                                            change.consume()
                                                        }
                                                    } while (change.pressed)
                                                    val dx = endX - down.position.x
                                                    if (dragged && kotlin.math.abs(dx) > 30.dp.toPx()) {
                                                        val modesNow = ShootMode.values()
                                                        val current = modesNow.indexOf(mode)
                                                        val next = (current + if (dx < 0f) 1 else -1)
                                                            .coerceIn(0, modesNow.lastIndex)
                                                        mode = modesNow[next]
                                                        if (mode == ShootMode.VIDEO && !audioGranted) {
                                                            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        .padding(3.dp)
                                ) {
                                    val modes = ShootMode.values()
                                    val itemW = maxWidth / modes.size
                                    val idx = modes.indexOf(mode)
                                    val indicatorScale = remember { Animatable(1f) }
                                    LaunchedEffect(mode) {
                                        indicatorScale.snapTo(.88f)
                                        indicatorScale.animateTo(
                                            1.08f,
                                            spring(dampingRatio = .48f, stiffness = 520f)
                                        )
                                        indicatorScale.animateTo(
                                            1f,
                                            spring(dampingRatio = .62f, stiffness = 620f)
                                        )
                                    }
                                    val off by animateDpAsState(
                                        itemW * idx,
                                        spring(dampingRatio = .62f, stiffness = 520f),
                                        label = "mode-indicator"
                                    )
                                    Box(
                                        Modifier.offset(x = off)
                                            .width(itemW)
                                            .fillMaxHeight()
                                            .graphicsLayer {
                                                scaleX = indicatorScale.value
                                                scaleY = indicatorScale.value
                                            }
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(.6f))
                                    )
                                    Row(Modifier.fillMaxSize()) {
                                        modes.forEach { item ->
                                            val selected = mode == item
                                            Box(
                                                Modifier.weight(1f).fillMaxHeight()
                                                    .clickable(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                        indication = null,
                                                        enabled = !isRecording
                                                    ) {
                                                        if (item == ShootMode.VIDEO && !audioGranted) {
                                                            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                                        }
                                                        mode = item
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    item.title,
                                                    color = if (selected) IosYellow else Color.White.copy(.85f),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }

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
                                            MenuItem("LIVE", livePhotoClip, 1, { livePhotoClip = !livePhotoClip }) {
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
                                    Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    Text(tr("BAHASA", "LANGUAGE"), color = IosYellow, fontWeight = FontWeight.Bold)
                                    LanguagePicker(language) {
                                        language = it
                                        prefs.edit().putString("language", it).apply()
                                    }

                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(tr("Garis grid", "Grid lines"))
                                        Switch(checked = grid, onCheckedChange = { grid = it })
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

                                    Text(tr("RESOLUSI VIDEO", "VIDEO RESOLUTION"), color = IosYellow, fontWeight = FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        listOf("720p", "1080p").forEach {
                                            FilterChip(
                                                selected = quality == it,
                                                onClick = { quality = it },
                                                label = { Text(it) },
                                                enabled = !isRecording
                                            )
                                        }
                                    }

                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text("VIDEO STABILIZER", fontWeight = FontWeight.SemiBold)
                                            Text(
                                                if (videoStabilizationSupported) "Stabilisasi hardware perangkat"
                                                else "Dukungan bergantung kamera yang dipilih",
                                                fontSize = 11.sp, color = Color.Gray
                                            )
                                        }
                                        Switch(
                                            checked = videoStabilization,
                                            onCheckedChange = {
                                                if (!isRecording) {
                                                    videoStabilization = it
                                                    prefs.edit().putBoolean("video_stabilization", it).apply()
                                                }
                                            },
                                            enabled = !isRecording
                                        )
                                    }

                                    Text(
                                        "30 FPS (mode standar Recorder)",
                                        fontSize = 12.sp, color = Color.Gray
                                    )

                                    OutlinedButton(onClick = {
                                        settingsOpen = false
                                        configOpen = true
                                    }) { Text("LUMA Config Manager · ${activeConfig.name}") }

                                    OutlinedButton(onClick = {
                                        diagnosticText = scanDiagnostics()
                                        diagnosticsOpen = true
                                    }) { Text(tr("SCAN KOMPATIBILITAS PERANGKAT", "SCAN DEVICE COMPATIBILITY")) }

                                    Text("Luma Camera v1.4.1", fontWeight = FontWeight.Bold)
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
                            text = { Text(diagnosticText, style = MaterialTheme.typography.bodySmall) },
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

// ───────────────────────── Komponen ─────────────────────────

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
        put(MediaStore.MediaColumns.DISPLAY_NAME, "LUMA_CLIP_${stamp()}.mp4")
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/LumaCamera/Clips")
    }

    val output = MediaStoreOutputOptions.Builder(
        context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    ).setContentValues(values).build()

    try {
        var pending = video.output.prepareRecording(context, output)
        if (audio) pending = pending.withAudioEnabled()

        val rec = pending.start(executor) { event ->
            if (event is VideoRecordEvent.Finalize) onFinish()
        }
        onStart(rec)

        android.os.Handler(android.os.Looper.getMainLooper())
            .postDelayed({ rec.stop() }, 2500L)
    } catch (_: Exception) {
        onFinish()
    }
}
