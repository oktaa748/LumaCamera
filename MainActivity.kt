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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Grid3x3
import androidx.compose.material.icons.filled.PhotoLibrary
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private val LumaBlack = Color(0xFF08090B)
private val LumaGold = Color(0xFFD9B64D)
private val LumaWhite = Color.White
private val LumaDarkText = Color(0xFF20232A)

private fun stamp(): String =
    SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())

private enum class ShootMode(val title: String) {
    CINEMATIC("CINEMATIC"), VIDEO("VIDEO"), PHOTO("PHOTO")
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
    val start: String, val tagline: String, val permission: String,
    val ready: String, val settings: String, val language: String,
    val glass: String, val glassDesc: String, val ratio: String,
    val quality: String, val fps: String, val tools: String,
    val filters: String, val exposure: String, val focus: String,
    val liveClip: String, val liveDesc: String, val done: String,
    val scan: String, val diagnostics: String, val close: String,
    val galleryError: String, val photoFailed: String, val photoSaved: String,
    val videoSaved: String, val videoFailed: String, val noTorch: String,
    val torchFailed: String, val recording: String
)

private fun strings(en: Boolean) = if (en) LumaStrings(
    "GET STARTED", "Capture your world.", "Allow Camera", "READY",
    "Luma Settings", "LANGUAGE", "Liquid Glass", "Glass effect",
    "PHOTO ASPECT RATIO", "VIDEO RESOLUTION", "FRAME RATE", "TOOLS",
    "FILTER", "EXPOSURE", "FOCUS LOCK", "LIVE CLIP (EXPERIMENTAL)",
    "Saves a separate MP4 clip; not a true Motion Photo.",
    "DONE", "SCAN DEVICE COMPATIBILITY", "Device Diagnostics", "CLOSE",
    "GALLERY UNAVAILABLE", "PHOTO FAILED", "PHOTO SAVED", "VIDEO SAVED",
    "VIDEO FAILED", "TORCH NOT SUPPORTED", "TORCH FAILED", "RECORDING"
) else LumaStrings(
    "MULAI", "Abadikan duniamu.", "Izinkan Kamera", "SIAP",
    "Pengaturan Luma", "BAHASA", "Liquid Glass", "Efek kaca",
    "RASIO FOTO", "RESOLUSI VIDEO", "FRAME RATE", "TOOLS",
    "FILTER", "PENCAHAYAAN", "KUNCI FOKUS", "LIVE CLIP (EKSPERIMENTAL)",
    "Menyimpan MP4 terpisah; bukan Motion Photo asli.",
    "SELESAI", "SCAN KOMPATIBILITAS PERANGKAT", "Diagnostik Perangkat", "TUTUP",
    "GALERI TIDAK TERSEDIA", "FOTO GAGAL", "FOTO TERSIMPAN", "VIDEO TERSIMPAN",
    "VIDEO GAGAL", "FLASH TIDAK DIDUKUNG", "FLASH GAGAL", "MEREKAM"
)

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
    shape: RoundedCornerShape = RoundedCornerShape(28.dp)
): Modifier = if (enabled) {
    shadow(12.dp, shape)
        .background(Brush.linearGradient(listOf(Color.White.copy(.24f), Color.White.copy(.09f))), shape)
        .border(1.dp, Color.White.copy(.28f), shape)
} else {
    background(Color(0xE91B1D22), shape).border(1.dp, Color.White.copy(.12f), shape)
}

@Composable
private fun LumaCameraApp() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val executor = remember { ContextCompat.getMainExecutor(context) }
    val prefs = remember { context.getSharedPreferences("luma_settings", 0) }

    var language by remember { mutableStateOf(prefs.getString("language", "id") ?: "id") }
    val en = language == "en"
    val t = strings(en)
    var welcomeDone by remember { mutableStateOf(prefs.getBoolean("welcome_done", false)) }
    var glass by remember { mutableStateOf(prefs.getBoolean("glass", true)) }
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var audioGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        audioGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    var facing by remember { mutableIntStateOf(androidx.camera.core.CameraSelector.LENS_FACING_BACK) }
    var mode by remember { mutableStateOf(ShootMode.PHOTO) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var toolsOpen by remember { mutableStateOf(false) }
    var filtersOpen by remember { mutableStateOf(false) }
    var diagnosticsOpen by remember { mutableStateOf(false) }
    var livePhotoClip by remember { mutableStateOf(false) }
    var focusLocked by remember { mutableStateOf(false) }
    var lastFocusPoint by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var exposure by remember { mutableIntStateOf(0) }
    var ratio by remember { mutableStateOf("3:4") }
    var quality by remember { mutableStateOf("1080p") }
    var fps by remember { mutableStateOf("30") }
    var filter by remember { mutableStateOf(PhotoFilter.ORIGINAL) }
    var grid by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf(t.ready) }
    var diagnosticText by remember { mutableStateOf("") }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    fun setTorch(enabled: Boolean) {
        val active = camera ?: return
        if (!active.cameraInfo.hasFlashUnit()) {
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

    fun focusAt(x: Float, y: Float, lock: Boolean) {
        val active = camera ?: return
        try {
            val point = previewView.meteringPointFactory.createPoint(x, y)
            val action = FocusMeteringAction.Builder(point)
                .addPoint(point, FocusMeteringAction.FLAG_AF)
                .addPoint(point, FocusMeteringAction.FLAG_AE)
                .apply { if (lock) disableAutoCancel() else setAutoCancelDuration(3, TimeUnit.SECONDS) }
                .build()
            val future = active.cameraControl.startFocusAndMetering(action)
            future.addListener({
                status = try {
                    if (future.get().isFocusSuccessful) "FOCUS OK" else "FOCUS NOT CONFIRMED"
                } catch (_: Exception) { "FOCUS UNAVAILABLE" }
            }, executor)
            focusLocked = lock
            lastFocusPoint = x to y
        } catch (_: Exception) { status = "FOCUS UNAVAILABLE" }
    }

    DisposableEffect(previewView) {
        previewView.setOnTouchListener { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_UP && !focusLocked) focusAt(event.x, event.y, false)
            true
        }
        onDispose { previewView.setOnTouchListener(null) }
    }

    fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                val selector = androidx.camera.core.CameraSelector.Builder().requireLensFacing(facing).build()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val image = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetAspectRatio(if (ratio == "9:16") androidx.camera.core.AspectRatio.RATIO_16_9 else androidx.camera.core.AspectRatio.RATIO_4_3)
                    .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                    .build()
                val targetQuality = if (quality == "720p") Quality.HD else Quality.FHD
                val recorder = Recorder.Builder().setQualitySelector(
                    QualitySelector.from(targetQuality, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))
                ).build()
                val video = VideoCapture.withOutput(recorder)
                provider.unbindAll()
                val bound = provider.bindToLifecycle(lifecycle, selector, preview, image, video)
                camera = bound
                capture = image
                videoCapture = video
                val zs = bound.cameraInfo.zoomState.value
                zoom = 1f.coerceIn(zs?.minZoomRatio ?: 1f, zs?.maxZoomRatio ?: 1f)
                bound.cameraControl.setZoomRatio(zoom)
                torch = false
                bound.cameraControl.enableTorch(false)
                exposure = 0
                focusLocked = false
                status = t.ready
            } catch (e: Exception) {
                camera = null
                status = "CAMERA ERROR: ${e.javaClass.simpleName}"
            }
        }, executor)
    }

    LaunchedEffect(granted, facing, ratio, quality) {
        if (granted && !isRecording) bindCamera()
    }

    fun scanDiagnostics(): String {
        val z = camera?.cameraInfo?.zoomState?.value
        return """
            LUMA DEVICE CHECK
            Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
            Model: ${Build.MANUFACTURER} ${Build.MODEL}
            CameraX zoom: ${z?.minZoomRatio ?: "-"}x – ${z?.maxZoomRatio ?: "-"}x
            Torch: ${if (camera?.cameraInfo?.hasFlashUnit() == true) "AVAILABLE" else "NOT DETECTED"}
            Video quality: $quality
            FPS pilihan UI: $fps (belum dipaksa ke sensor; mengikuti konfigurasi perangkat)
            Ultrawide: tersedia jika logical camera mengekspos zoom di bawah 1.0x
            Motion Photo: belum didukung sebagai satu file Motion Photo
        """.trimIndent()
    }

    fun saveFilteredPhoto(temp: File) {
        try {
            val source = BitmapFactory.decodeFile(temp.absolutePath) ?: error("Cannot decode photo")
            val outputBitmap = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(outputBitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(ColorMatrix(filter.matrix))
            }
            canvas.drawBitmap(source, 0f, 0f, paint)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "LUMA_${stamp()}.jpg")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/LumaCamera")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("MediaStore insert failed")
            context.contentResolver.openOutputStream(uri)?.use { outputBitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            source.recycle()
            outputBitmap.recycle()
            temp.delete()
            status = "${t.photoSaved} · ${filter.title.uppercase(Locale.US)}"
        } catch (_: Exception) {
            status = "PHOTO PROCESS FAILED"
            temp.delete()
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = LumaGold, background = LumaBlack, surface = Color(0xFF191B20))) {
        when {
            !welcomeDone -> {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF191B20), Color.Black))), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(112.dp).clip(RoundedCornerShape(32.dp)).background(Brush.linearGradient(listOf(Color(0xFFE7CB75), Color(0xFF9D792A)))), contentAlignment = Alignment.Center) {
                            Text("L", color = LumaDarkText, fontSize = 70.sp, fontWeight = FontWeight.Black)
                        }
                        Spacer(Modifier.height(26.dp))
                        Text("LUMA CAMERA", color = LumaWhite, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                        Spacer(Modifier.height(10.dp))
                        Text(t.tagline, color = LumaWhite.copy(.7f), fontSize = 14.sp)
                        Spacer(Modifier.height(32.dp))
                        Button(onClick = {
                            welcomeDone = true
                            prefs.edit().putBoolean("welcome_done", true).apply()
                        }, colors = ButtonDefaults.buttonColors(containerColor = LumaGold), shape = RoundedCornerShape(18.dp), contentPadding = PaddingValues(horizontal = 38.dp, vertical = 14.dp)) {
                            Text(t.start, color = LumaDarkText, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                        }
                        Spacer(Modifier.height(22.dp))
                        LanguagePicker(language) {
                            language = it
                            prefs.edit().putString("language", it).apply()
                        }
                    }
                }
            }
            !granted -> {
                Box(Modifier.fillMaxSize().background(LumaBlack), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("LUMA CAMERA", color = LumaWhite, fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                        Spacer(Modifier.height(18.dp))
                        Button(onClick = { permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }) { Text(t.permission) }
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
                    val previewModifier = if (ratio == "9:16") Modifier.fillMaxSize()
                        else Modifier.fillMaxWidth().aspectRatio(3f / 4f).align(Alignment.Center)
                    AndroidView(
                        factory = { previewView },
                        modifier = previewModifier.pointerInput(camera) {
                            detectTransformGestures { _, _, zoomChange, _ ->
                                val s = camera?.cameraInfo?.zoomState?.value
                                if (s != null) {
                                    zoom = (zoom * zoomChange).coerceIn(s.minZoomRatio, s.maxZoomRatio)
                                    camera?.cameraControl?.setZoomRatio(zoom)
                                }
                            }
                        }
                    )

                    if (grid) {
                        Column(Modifier.fillMaxSize()) {
                            repeat(2) { Box(Modifier.weight(1f).fillMaxWidth().border(.35.dp, Color.White.copy(.35f))) }
                        }
                        Row(Modifier.fillMaxSize()) {
                            repeat(2) { Box(Modifier.weight(1f).fillMaxHeight().border(.35.dp, Color.White.copy(.35f))) }
                        }
                    }

                    Box(Modifier.fillMaxWidth().fillMaxHeight(.38f).align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x88000000), Color(0xF0000000)))))

                    Column(
                        Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, top = 42.dp, bottom = 18.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // TOP LIQUID-GLASS CONTROL BAR
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                Modifier.weight(1f).lumaGlass(glass, RoundedCornerShape(32.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                Column(Modifier.width(52.dp)) {
                                    Text("LUMA", color = LumaWhite, fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                                    Text(if (isRecording) "● ${t.recording}" else "● ${status.uppercase(Locale.US)}", color = if (isRecording) Color.Red else LumaWhite.copy(.78f), fontSize = 7.sp, maxLines = 1)
                                }
                                Box(Modifier.width(1.dp).height(30.dp).background(Color.White.copy(.35f)))
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(if (ratio == "3:4") "3:4⌄" else "9:16⌄", color = LumaWhite, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                                        modifier = Modifier.clickable(enabled = !isRecording) { ratio = if (ratio == "3:4") "9:16" else "3:4" }.padding(vertical = 2.dp))
                                }
                                if (mode == ShootMode.VIDEO) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("${quality}⌄", color = LumaWhite, fontSize = 9.sp, fontWeight = FontWeight.Medium,
                                            modifier = Modifier.clickable(enabled = !isRecording) { quality = if (quality == "1080p") "720p" else "1080p" }.padding(vertical = 2.dp))
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("${fps} FPS⌄", color = LumaWhite, fontSize = 8.sp, fontWeight = FontWeight.Medium,
                                            modifier = Modifier.clickable(enabled = !isRecording) { fps = if (fps == "30") "60" else "30" }.padding(vertical = 2.dp))
                                    }
                                }
                            }
                            SmallGlassButton(glass, { setTorch(!torch) }) {
                                Icon(if (torch) Icons.Default.FlashOn else Icons.Default.FlashOff, null, tint = LumaWhite, modifier = Modifier.size(20.dp))
                            }
                            SmallGlassButton(glass, { grid = !grid }) {
                                Icon(Icons.Default.Grid3x3, null, tint = LumaWhite, modifier = Modifier.size(19.dp))
                            }
                            SmallGlassButton(glass, { settingsOpen = true }) {
                                Icon(Icons.Default.Settings, null, tint = LumaWhite, modifier = Modifier.size(19.dp))
                            }
                        }

                        // BOTTOM CAMERA CONTROLS: ZOOM -> SHUTTER -> MODES
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            val state = camera?.cameraInfo?.zoomState?.value
                            val minZoom = state?.minZoomRatio ?: 1f
                            val maxZoom = state?.maxZoomRatio ?: 1f
                            Row(
                                Modifier.lumaGlass(glass, RoundedCornerShape(40.dp)).padding(horizontal = 9.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically
                            ) {
                                val options = buildList {
                                    if (minZoom < .95f) add(minZoom.coerceAtLeast(.5f))
                                    add(1f)
                                    if (maxZoom >= 2f) add(2f)
                                    if (maxZoom >= 3f) add(3f)
                                    if (maxZoom >= 5f) add(5f)
                                }.distinct()
                                options.forEach { factor ->
                                    val selected = abs(zoom - factor) < .08f
                                    val bg by animateColorAsState(if (selected) Color.White else Color.Transparent, label = "zoom")
                                    Box(Modifier.clip(CircleShape).background(bg).clickable {
                                        val z = camera?.cameraInfo?.zoomState?.value
                                        if (z != null) {
                                            zoom = factor.coerceIn(z.minZoomRatio, z.maxZoomRatio)
                                            camera?.cameraControl?.setZoomRatio(zoom)
                                        }
                                    }.padding(horizontal = 13.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
                                        Text(if (factor < 1f) String.format(Locale.US, "%.1fx", factor) else "${factor.toInt()}x", color = if (selected) LumaDarkText else LumaWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            Spacer(Modifier.height(22.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                                RoundIcon(glass, 58.dp, {
                                    try {
                                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                            setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
                                        })
                                    } catch (_: Exception) { status = t.galleryError }
                                }) {
                                    Icon(Icons.Default.PhotoLibrary, null, tint = LumaWhite, modifier = Modifier.size(25.dp))
                                }

                                Box(
                                    Modifier.size(88.dp).clip(CircleShape).background(Color.White.copy(.96f))
                                        .border(2.dp, Color.White, CircleShape).padding(5.dp)
                                        .border(2.dp, LumaDarkText.copy(.75f), CircleShape).clip(CircleShape)
                                        .clickable(enabled = mode == ShootMode.PHOTO || !isRecording) {
                                            if (mode == ShootMode.PHOTO || mode == ShootMode.CINEMATIC) {
                                                val image = capture ?: return@clickable
                                                val temp = File(context.cacheDir, "luma_${stamp()}.jpg")
                                                val output = ImageCapture.OutputFileOptions.Builder(temp).build()
                                                image.takePicture(output, executor, object : ImageCapture.OnImageSavedCallback {
                                                    override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                                                        saveFilteredPhoto(temp)
                                                        if (livePhotoClip) {
                                                            startCompanionClip(context, videoCapture, executor, audioGranted, { rec ->
                                                                recording = rec
                                                                isRecording = true
                                                            }, {
                                                                recording = null
                                                                isRecording = false
                                                                status = "PHOTO + MP4 CLIP SAVED"
                                                            })
                                                        }
                                                    }
                                                    override fun onError(exception: ImageCaptureException) {
                                                        temp.delete()
                                                        status = "${t.photoFailed}: ${exception.imageCaptureError}"
                                                    }
                                                })
                                            } else if (isRecording) {
                                                recording?.stop()
                                                setTorch(false)
                                            } else {
                                                startVideo(context, videoCapture, executor, audioGranted, { rec ->
                                                    recording = rec
                                                    isRecording = true
                                                }, { result ->
                                                    recording = null
                                                    isRecording = false
                                                    setTorch(false)
                                                    status = result
                                                })
                                            }
                                        }, contentAlignment = Alignment.Center
                                ) {
                                    if (mode == ShootMode.PHOTO || mode == ShootMode.CINEMATIC) {
                                        Icon(Icons.Default.CameraAlt, null, tint = LumaDarkText, modifier = Modifier.size(34.dp))
                                    } else {
                                        Box(Modifier.size(25.dp).clip(if (isRecording) RoundedCornerShape(5.dp) else CircleShape).background(Color.Red))
                                    }
                                }

                                RoundIcon(glass, 58.dp, {
                                    if (!isRecording) facing = if (facing == androidx.camera.core.CameraSelector.LENS_FACING_BACK) androidx.camera.core.CameraSelector.LENS_FACING_FRONT else androidx.camera.core.CameraSelector.LENS_FACING_BACK
                                }) {
                                    Icon(Icons.Default.Cameraswitch, null, tint = LumaWhite, modifier = Modifier.size(27.dp))
                                }
                            }

                            Spacer(Modifier.height(17.dp))
                            Row(
                                Modifier.fillMaxWidth(.88f).lumaGlass(glass, RoundedCornerShape(40.dp)).padding(5.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
                            ) {
                                listOf(ShootMode.CINEMATIC, ShootMode.PHOTO, ShootMode.VIDEO).forEach { item ->
                                    val selected = mode == item
                                    val bg by animateColorAsState(if (selected) Color.White.copy(.10f) else Color.Transparent, label = "mode")
                                    Column(Modifier.weight(1f).clip(CircleShape).background(bg).clickable(enabled = !isRecording) { mode = item }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(item.title, color = if (selected) LumaGold else LumaWhite, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        if (selected) Box(Modifier.padding(top = 3.dp).size(5.dp).clip(CircleShape).background(LumaGold))
                                    }
                                }
                            }

                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { toolsOpen = !toolsOpen }) {
                                    Icon(Icons.Default.Tune, null, tint = LumaWhite, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text(t.tools, color = LumaWhite, fontSize = 9.sp)
                                }
                                TextButton(onClick = { filtersOpen = !filtersOpen }) {
                                    Text("${t.filters} · ${filter.title.uppercase(Locale.US)}", color = LumaWhite, fontSize = 9.sp)
                                }
                            }

                            if (toolsOpen) {
                                Column(Modifier.fillMaxWidth().lumaGlass(glass, RoundedCornerShape(18.dp)).padding(10.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(t.liveClip, color = LumaWhite, fontSize = 10.sp)
                                        Switch(checked = livePhotoClip, onCheckedChange = { livePhotoClip = it }, enabled = !isRecording)
                                    }
                                    Text(t.liveDesc, color = LumaWhite.copy(.65f), fontSize = 9.sp)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(t.focus, color = LumaWhite, fontSize = 10.sp)
                                        Switch(checked = focusLocked, onCheckedChange = { lock ->
                                            val p = lastFocusPoint
                                            if (lock && p != null) focusAt(p.first, p.second, true)
                                            else {
                                                focusLocked = false
                                                camera?.cameraControl?.cancelFocusAndMetering()
                                            }
                                        })
                                    }
                                    val range = camera?.cameraInfo?.exposureState?.exposureCompensationRange
                                    val low = (range?.lower ?: -4).toFloat()
                                    val high = (range?.upper ?: 4).toFloat()
                                    Text("${t.exposure}: $exposure", color = LumaWhite, fontSize = 10.sp)
                                    Slider(value = exposure.toFloat().coerceIn(low, high), onValueChange = {
                                        exposure = it.toInt()
                                        camera?.cameraControl?.setExposureCompensationIndex(exposure)
                                    }, valueRange = low..high, enabled = !isRecording && low < high)
                                }
                            }
                            if (filtersOpen) {
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    PhotoFilter.values().forEach { item ->
                                        FilterChip(selected = filter == item, onClick = { filter = item }, label = { Text(item.title, fontSize = 10.sp) })
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("LUMA CAMERA · OKTAA · v0.9", color = LumaWhite.copy(.65f), fontSize = 8.sp, letterSpacing = 1.5.sp)
                        }
                    }

                    if (settingsOpen) {
                        AlertDialog(onDismissRequest = { settingsOpen = false }, title = { Text(t.settings) }, text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(t.language, color = LumaGold, fontWeight = FontWeight.Bold)
                                LanguagePicker(language) {
                                    language = it
                                    prefs.edit().putString("language", it).apply()
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column {
                                        Text(t.glass)
                                        Text(t.glassDesc, fontSize = 10.sp, color = Color.Gray)
                                    }
                                    Switch(checked = glass, onCheckedChange = {
                                        glass = it
                                        prefs.edit().putBoolean("glass", it).apply()
                                    })
                                }
                                Text(t.ratio, color = LumaGold, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("3:4", "9:16").forEach {
                                        FilterChip(selected = ratio == it, onClick = { ratio = it }, label = { Text(it) }, enabled = !isRecording)
                                    }
                                }
                                Text(t.quality, color = LumaGold, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("720p", "1080p").forEach {
                                        FilterChip(selected = quality == it, onClick = { quality = it }, label = { Text(it) }, enabled = !isRecording)
                                    }
                                }
                                Text(t.fps, color = LumaGold, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("30", "60").forEach {
                                        FilterChip(selected = fps == it, onClick = { fps = it }, label = { Text("${it} FPS") }, enabled = !isRecording)
                                    }
                                }
                                OutlinedButton(onClick = {
                                    diagnosticText = scanDiagnostics()
                                    diagnosticsOpen = true
                                }) { Text(t.scan) }
                                Text("Luma Camera v0.9", fontWeight = FontWeight.Bold)
                                Text("Developer: Oktaa", fontSize = 12.sp)
                            }
                        }, confirmButton = {
                            TextButton(onClick = { settingsOpen = false }) { Text(t.done) }
                        })
                    }

                    if (diagnosticsOpen) {
                        AlertDialog(onDismissRequest = { diagnosticsOpen = false }, title = { Text(t.diagnostics) }, text = {
                            Text(diagnosticText, style = MaterialTheme.typography.bodySmall)
                        }, confirmButton = {
                            TextButton(onClick = { diagnosticsOpen = false }) { Text(t.close) }
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguagePicker(language: String, onChange: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = language == "id", onClick = { onChange("id") }, label = { Text("🇮🇩 Indonesia") })
        FilterChip(selected = language == "en", onClick = { onChange("en") }, label = { Text("🇬🇧 English") })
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
    val video = vc ?: run { onFinish("VIDEO CAPTURE UNAVAILABLE"); return }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "LUMA_${stamp()}.mp4")
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/LumaCamera")
    }
    val output = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(values).build()
    var pending = video.output.prepareRecording(context, output)
    if (audio) pending = pending.withAudioEnabled()
    val rec = pending.start(executor) { event ->
        if (event is VideoRecordEvent.Finalize) onFinish(if (event.hasError()) "VIDEO FAILED (${event.error})" else "VIDEO SAVED")
    }
    onStart(rec)
}

private fun startCompanionClip(
    context: Context,
    vc: VideoCapture<Recorder>?,
    executor: java.util.concurrent.Executor,
    audio: Boolean,
    onStart: (Recording) -> Unit,
    onFinish: () -> Unit
) {
    val video = vc ?: run { onFinish(); return }
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "LUMA_CLIP_${stamp()}.mp4")
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/LumaCamera/Clips")
    }
    val output = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(values).build()
    var pending = video.output.prepareRecording(context, output)
    if (audio) pending = pending.withAudioEnabled()
    val rec = pending.start(executor) { event -> if (event is VideoRecordEvent.Finalize) onFinish() }
    onStart(rec)
    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ rec.stop() }, 2500L)
}

@Composable
private fun SmallGlassButton(glass: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.size(36.dp).lumaGlass(glass, RoundedCornerShape(50)).clickable { onClick() }, contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun RoundIcon(glass: Boolean, size: Dp, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.size(size).lumaGlass(glass, RoundedCornerShape(50)).clickable { onClick() }, contentAlignment = Alignment.Center) { content() }
}
