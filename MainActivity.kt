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
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraFilter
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
        0.9f,0f,0f,0f,-3f, 0f,1.02f,0f,0f,0f, 0f,0f,1.15f,0f,8f, 0f,0f,0f,1f,0f
    )),
    MONO("Mono", floatArrayOf(
        .30f,.59f,.11f,0f,0f, .30f,.59f,.11f,0f,0f, .30f,.59f,.11f,0f,0f, 0f,0f,0f,1f,0f
    ))
}

private data class CameraLens(
    val id: String,
    val label: String,
    val focalLength: Float,
    val facing: Int
)

private fun discoverLenses(context: Context): List<CameraLens> {
    val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    return try {
        manager.cameraIdList.mapNotNull { id ->
            val c = manager.getCameraCharacteristics(id)
            val facing = c.get(CameraCharacteristics.LENS_FACING) ?: return@mapNotNull null
            val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.minOrNull() ?: 0f
            val label = if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                "FRONT"
            } else {
                when {
                    focal <= 2.0f -> "ULTRA"
                    focal >= 7.0f -> "TELE"
                    else -> "MAIN"
                }
            }
            CameraLens(id, label, focal, facing)
        }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun Modifier.lumaGlass(
    enabled: Boolean,
    shape: RoundedCornerShape = RoundedCornerShape(28.dp)
): Modifier = if (enabled) {
    shadow(12.dp, shape)
        .background(
            Brush.linearGradient(
                listOf(Color.White.copy(.24f), Color.White.copy(.09f))
            ), shape
        )
        .border(1.dp, Color.White.copy(.28f), shape)
} else {
    background(Color(0xE91B1D22), shape)
        .border(1.dp, Color.White.copy(.12f), shape)
}

@Composable
private fun LumaCameraApp() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val executor = remember { ContextCompat.getMainExecutor(context) }
    val prefs = remember { context.getSharedPreferences("luma_settings", 0) }

    var glass by remember { mutableStateOf(prefs.getBoolean("glass", true)) }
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
        granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        audioGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    val lenses = remember { discoverLenses(context) }
    val backLenses = remember(lenses) {
        lenses.filter { it.facing == CameraCharacteristics.LENS_FACING_BACK }
            .sortedBy { it.focalLength }
    }
    val frontLens = remember(lenses) {
        lenses.firstOrNull { it.facing == CameraCharacteristics.LENS_FACING_FRONT }
    }

    var facing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var selectedLensId by remember { mutableStateOf<String?>(null) }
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
    var selectedFps by remember { mutableStateOf("30") }
    var filter by remember { mutableStateOf(PhotoFilter.ORIGINAL) }
    var grid by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("READY") }
    var diagnosticText by remember { mutableStateOf("Belum dipindai") }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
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
                }.build()
            val future = active.cameraControl.startFocusAndMetering(action)
            future.addListener({
                status = try {
                    if (future.get().isFocusSuccessful) {
                        if (lock) "FOCUS LOCKED" else "FOCUS OK"
                    } else "FOCUS NOT CONFIRMED"
                } catch (_: Exception) { "FOCUS UNAVAILABLE" }
            }, executor)
            focusLocked = lock
            lastFocusPoint = x to y
        } catch (_: Exception) {
            status = "FOCUS UNAVAILABLE"
        }
    }

    DisposableEffect(previewView) {
        previewView.setOnTouchListener { _, event ->
            if (event.action == android.view.MotionEvent.ACTION_UP && !focusLocked) {
                focusAt(event.x, event.y, false)
            }
            true
        }
        onDispose { previewView.setOnTouchListener(null) }
    }

    fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                val selector = if (selectedLensId != null && facing == CameraSelector.LENS_FACING_BACK) {
                    CameraSelector.Builder()
                        .addCameraFilter(CameraFilter { infos ->
                            infos.filter {
                                Camera2CameraInfo.from(it).cameraId == selectedLensId
                            }
                        }).build()
                } else {
                    CameraSelector.Builder().requireLensFacing(facing).build()
                }

                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val image = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetAspectRatio(
                        if (ratio == "9:16") AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3
                    )
                    .setFlashMode(ImageCapture.FLASH_MODE_OFF)
                    .build()
                val targetQuality = if (quality == "720p") Quality.HD else Quality.FHD
                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(
                            targetQuality,
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                        )
                    ).build()
                val video = VideoCapture.withOutput(recorder)

                provider.unbindAll()
                val bound = provider.bindToLifecycle(lifecycle, selector, preview, image, video)
                camera = bound
                capture = image
                videoCapture = video
                zoom = 1f
                bound.cameraControl.setZoomRatio(1f)
                torch = false
                bound.cameraControl.enableTorch(false)
                exposure = 0
                focusLocked = false
                status = "READY"
            } catch (e: Exception) {
                camera = null
                status = "CAMERA ERROR: ${e.javaClass.simpleName}"
            }
        }, executor)
    }

    LaunchedEffect(granted, facing, selectedLensId, ratio, quality) {
        if (granted && !isRecording) bindCamera()
    }

    fun scanDiagnostics(): String {
        val cam = camera
        val zoomState = cam?.cameraInfo?.zoomState?.value
        val hasTorch = cam?.cameraInfo?.hasFlashUnit() == true
        val gpu = try {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            activityManager.deviceConfigurationInfo?.let {
                "GLES ${it.reqGlEsVersion.toString(16)}"
            } ?: "Tidak diketahui"
        } catch (_: Exception) { "Tidak diketahui" }
        val lensesText = if (lenses.isEmpty()) "Tidak dapat dibaca" else {
            lenses.joinToString { "${it.label} (ID ${it.id}, ${it.focalLength}mm)" }
        }
        val result = """
            LUMA DEVICE CHECK
            Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
            Model: ${Build.MANUFACTURER} ${Build.MODEL}
            GPU API: $gpu
            Kamera terdeteksi: ${lenses.size}
            Lensa: $lensesText
            Torch: ${if (hasTorch) "TERSEDIA" else "TIDAK TERDETEKSI"}
            Zoom CameraX: ${zoomState?.minZoomRatio ?: "-"}x – ${zoomState?.maxZoomRatio ?: "-"}x
            Video: ${quality} (ketersediaan final bergantung perangkat)
            Motion Photo: belum didukung sebagai satu file Motion Photo
            Cinematic blur: belum aktif pada build ini
        """.trimIndent()
        prefs.edit().putString("last_diagnostics", result).apply()
        return result
    }

    fun saveFilteredPhoto(temp: File) {
        try {
            val source = BitmapFactory.decodeFile(temp.absolutePath)
                ?: throw IllegalStateException("Cannot decode photo")
            val outputBitmap = Bitmap.createBitmap(
                source.width, source.height, Bitmap.Config.ARGB_8888
            )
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
            val uri = context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
            ) ?: throw IllegalStateException("MediaStore insert failed")
            context.contentResolver.openOutputStream(uri)?.use {
                outputBitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)
            }
            source.recycle()
            outputBitmap.recycle()
            temp.delete()
            status = "PHOTO SAVED · ${filter.title.uppercase(Locale.US)}"
        } catch (_: Exception) {
            status = "PHOTO PROCESS FAILED"
            temp.delete()
        }
    }

    fun setTorch(enabled: Boolean) {
        val active = camera ?: return
        if (!active.cameraInfo.hasFlashUnit()) {
            torch = false
            status = "TORCH NOT SUPPORTED"
            return
        }
        try {
            active.cameraControl.enableTorch(enabled)
            torch = enabled
            status = if (enabled) "TORCH ON" else "READY"
        } catch (_: Exception) {
            torch = false
            status = "TORCH FAILED"
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = LumaGold,
            background = LumaBlack,
            surface = Color(0xFF191B20)
        )
    ) {
        if (!granted) {
            Box(
                Modifier.fillMaxSize().background(LumaBlack),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "LUMA CAMERA", color = LumaWhite, fontSize = 25.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 3.sp
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(onClick = {
                        permissionLauncher.launch(
                            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                        )
                    }) { Text("Izinkan Kamera") }
                }
            }
        } else {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                AndroidView(
                    factory = { previewView },
                    modifier = (if (ratio == "3:4") {
                        Modifier.fillMaxWidth().aspectRatio(3f / 4f).align(Alignment.Center)
                    } else {
                        Modifier.fillMaxSize()
                    }).pointerInput(camera) {
                        detectTransformGestures { _, _, zoomChange, _ ->
                            val state = camera?.cameraInfo?.zoomState?.value
                            if (state != null) {
                                zoom = (zoom * zoomChange).coerceIn(
                                    state.minZoomRatio, state.maxZoomRatio
                                )
                                camera?.cameraControl?.setZoomRatio(zoom)
                            }
                        }
                    }
                )

                if (grid) {
                    Column(Modifier.fillMaxSize()) {
                        repeat(2) {
                            Box(
                                Modifier.weight(1f).fillMaxWidth()
                                    .border(.35.dp, Color.White.copy(.35f))
                            )
                        }
                    }
                    Row(Modifier.fillMaxSize()) {
                        repeat(2) {
                            Box(
                                Modifier.weight(1f).fillMaxHeight()
                                    .border(.35.dp, Color.White.copy(.35f))
                            )
                        }
                    }
                }

                Box(
                    Modifier.fillMaxWidth().fillMaxHeight(.42f)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xAA000000), Color(0xEE000000))
                            )
                        )
                )

                Column(
                    Modifier.fillMaxSize().padding(
                        top = 38.dp, start = 16.dp, end = 16.dp, bottom = 18.dp
                    ),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "LUMA", color = LumaWhite, fontSize = 19.sp,
                                fontWeight = FontWeight.Bold, letterSpacing = 3.sp
                            )
                            Text(
                                if (isRecording) "● RECORDING" else status,
                                color = if (isRecording) Color.Red else LumaWhite.copy(.75f),
                                fontSize = 9.sp
                            )
                        }
                        SmallGlassButton(glass, { toolsOpen = !toolsOpen }) {
                            Icon(Icons.Default.Tune, null, tint = LumaWhite,
                                modifier = Modifier.size(19.dp))
                        }
                    }

                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            Modifier.lumaGlass(glass, RoundedCornerShape(24.dp)).padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            val state = camera?.cameraInfo?.zoomState?.value
                            val maxZoom = state?.maxZoomRatio ?: 1f
                            val options = buildList {
                                add(1f)
                                if (maxZoom >= 2f) add(2f)
                                if (maxZoom >= 3f) add(3f)
                                if (maxZoom >= 5f) add(5f)
                            }
                            options.forEach { factor ->
                                val selected = abs(zoom - factor) < .08f
                                val bg by animateColorAsState(
                                    if (selected) Color.White else Color.Transparent,
                                    label = "zoom"
                                )
                                Box(
                                    Modifier.clip(CircleShape).background(bg)
                                        .clickable {
                                            val s = camera?.cameraInfo?.zoomState?.value
                                            if (s != null) {
                                                zoom = factor.coerceIn(
                                                    s.minZoomRatio, s.maxZoomRatio
                                                )
                                                camera?.cameraControl?.setZoomRatio(zoom)
                                            }
                                        }.padding(horizontal = 12.dp, vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "${factor.toInt()}x",
                                        color = if (selected) LumaDarkText else LumaWhite,
                                        fontSize = 11.sp, fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        if (facing == CameraSelector.LENS_FACING_BACK && backLenses.size > 1) {
                            Spacer(Modifier.height(7.dp))
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                backLenses.forEach { lens ->
                                    val active = selectedLensId == lens.id
                                    FilterChip(
                                        selected = active,
                                        onClick = {
                                            if (!isRecording) selectedLensId =
                                                if (active) null else lens.id
                                        },
                                        label = { Text(lens.label, fontSize = 9.sp) }
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(15.dp))
                        Row(
                            Modifier.lumaGlass(glass, CircleShape).padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            ShootMode.values().forEach { item ->
                                val selected = mode == item
                                val bg by animateColorAsState(
                                    if (selected) Color.White else Color.Transparent,
                                    label = "mode"
                                )
                                Text(
                                    item.title,
                                    modifier = Modifier.clip(CircleShape).background(bg)
                                        .clickable(enabled = !isRecording) { mode = item }
                                        .padding(horizontal = 13.dp, vertical = 8.dp),
                                    color = if (selected) LumaDarkText else LumaWhite,
                                    fontSize = 9.sp, fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        if (mode == ShootMode.VIDEO) {
                            Row(
                                Modifier.fillMaxWidth().lumaGlass(glass, RoundedCornerShape(22.dp)).padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("RESOLUTION", color = LumaWhite.copy(.65f), fontSize = 8.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        listOf("720p", "1080p").forEach { q ->
                                            Text(q, modifier = Modifier.clip(CircleShape)
                                                .background(if (quality == q) Color.White else Color.Transparent)
                                                .clickable(enabled = !isRecording) { quality = q }
                                                .padding(horizontal = 9.dp, vertical = 6.dp),
                                                color = if (quality == q) LumaDarkText else LumaWhite,
                                                fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                Box(Modifier.width(1.dp).height(28.dp).background(Color.White.copy(.25f)))
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("FRAME RATE", color = LumaWhite.copy(.65f), fontSize = 8.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        listOf("30", "60").forEach { fps ->
                                            Text("${fps}fps", modifier = Modifier.clip(CircleShape)
                                                .background(if (selectedFps == fps) Color.White else Color.Transparent)
                                                .clickable(enabled = !isRecording) {
                                                    selectedFps = fps
                                                    status = "FPS $fps SELECTED · DEVICE SUPPORT MAY VARY"
                                                }
                                                .padding(horizontal = 9.dp, vertical = 6.dp),
                                                color = if (selectedFps == fps) LumaDarkText else LumaWhite,
                                                fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }

                        if (toolsOpen) {
                            Column(
                                Modifier.fillMaxWidth().lumaGlass(glass, RoundedCornerShape(26.dp)).padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (mode == ShootMode.VIDEO) "VIDEO CONTROLS" else "PHOTO CONTROLS",
                                        color = LumaWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.sp)
                                    Text("✕", color = LumaWhite, modifier = Modifier.clickable { toolsOpen = false })
                                }
                                if (mode != ShootMode.VIDEO) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                        GlassControlTile("⚡", "FLASH", torch) {
                                            if (mode == ShootMode.PHOTO) {
                                                torch = false
                                                capture?.flashMode = if (capture?.flashMode == ImageCapture.FLASH_MODE_ON)
                                                    ImageCapture.FLASH_MODE_OFF else ImageCapture.FLASH_MODE_ON
                                                status = if (capture?.flashMode == ImageCapture.FLASH_MODE_ON) "PHOTO FLASH ON" else "READY"
                                            } else setTorch(!torch)
                                        }
                                        GlassControlTile("◉", "LIVE", livePhotoClip) { livePhotoClip = !livePhotoClip }
                                        GlassControlTile("◷", "TIMER", false) { status = "TIMER COMING SOON" }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                        GlassControlTile("±", "EXPOSURE", false) { status = "EXPOSURE BELOW" }
                                        GlassControlTile("▱", "STYLES", false) { status = "PHOTO STYLE" }
                                        GlassControlTile("◌", "FILTER", filtersOpen) { filtersOpen = !filtersOpen }
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                        GlassControlTile("▣", "ASPECT", false) { settingsOpen = true }
                                        GlassControlTile("#", "GRID", grid) { grid = !grid }
                                        GlassControlTile("⚙", "SETTINGS", false) { settingsOpen = true }
                                    }
                                    if (filtersOpen) {
                                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            PhotoFilter.values().forEach { item ->
                                                FilterChip(selected = filter == item, onClick = { filter = item },
                                                    label = { Text(item.title, fontSize = 10.sp) })
                                            }
                                        }
                                    }
                                    val range = camera?.cameraInfo?.exposureState?.exposureCompensationRange
                                    val low = (range?.lower ?: -4).toFloat()
                                    val high = (range?.upper ?: 4).toFloat()
                                    Text("EXPOSURE  $exposure", color = LumaWhite, fontSize = 9.sp)
                                    Slider(value = exposure.toFloat().coerceIn(low, high),
                                        onValueChange = {
                                            exposure = it.toInt()
                                            camera?.cameraControl?.setExposureCompensationIndex(exposure)
                                        }, valueRange = low..high, enabled = !isRecording && low < high)
                                } else {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                        GlassControlTile("⚡", "TORCH", torch) { setTorch(!torch) }
                                        GlassControlTile("#", "GRID", grid) { grid = !grid }
                                        GlassControlTile("⚙", "SETTINGS", false) { settingsOpen = true }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RoundIcon(glass, 43.dp, {
                                try {
                                    context.startActivity(
                                        android.content.Intent(android.content.Intent.ACTION_VIEW)
                                            .apply {
                                                setDataAndType(
                                                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                                    "image/*"
                                                )
                                            }
                                    )
                                } catch (_: Exception) { status = "GALLERY UNAVAILABLE" }
                            }) {
                                Icon(
                                    Icons.Default.PhotoLibrary, null, tint = LumaWhite,
                                    modifier = Modifier.size(19.dp)
                                )
                            }

                            Box(
                                Modifier.size(72.dp).clip(CircleShape).background(Color.White)
                                    .border(1.dp, Color.White, CircleShape).padding(5.dp)
                                    .clip(CircleShape).background(Color.White)
                                    .clickable(enabled = mode == ShootMode.PHOTO || !isRecording) {
                                        if (mode == ShootMode.PHOTO) {
                                            val image = capture ?: return@clickable
                                            val temp = File(context.cacheDir, "luma_${stamp()}.jpg")
                                            val output = ImageCapture.OutputFileOptions.Builder(temp).build()
                                            image.takePicture(
                                                output, executor,
                                                object : ImageCapture.OnImageSavedCallback {
                                                    override fun onImageSaved(
                                                        result: ImageCapture.OutputFileResults
                                                    ) {
                                                        saveFilteredPhoto(temp)
                                                        if (livePhotoClip) {
                                                            startCompanionClip(
                                                                context, videoCapture, executor,
                                                                audioGranted,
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
                                                        status = "PHOTO FAILED: ${exception.imageCaptureError}"
                                                    }
                                                }
                                            )
                                        } else {
                                            if (isRecording) {
                                                recording?.stop()
                                                setTorch(false)
                                            } else {
                                                startVideo(
                                                    context, videoCapture, executor, audioGranted,
                                                    { rec ->
                                                        recording = rec
                                                        isRecording = true
                                                    },
                                                    { result ->
                                                        recording = null
                                                        isRecording = false
                                                        setTorch(false)
                                                        status = result
                                                    }
                                                )
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (mode == ShootMode.PHOTO) {
                                    Icon(
                                        Icons.Default.CameraAlt, null, tint = LumaDarkText,
                                        modifier = Modifier.size(27.dp)
                                    )
                                } else {
                                    Box(
                                        Modifier.size(23.dp)
                                            .clip(if (isRecording) RoundedCornerShape(5.dp) else CircleShape)
                                            .background(Color.Red)
                                    )
                                }
                            }

                            RoundIcon(glass, 43.dp, {
                                if (!isRecording) {
                                    if (facing == CameraSelector.LENS_FACING_BACK) {
                                        facing = CameraSelector.LENS_FACING_FRONT
                                        selectedLensId = frontLens?.id
                                    } else {
                                        facing = CameraSelector.LENS_FACING_BACK
                                        selectedLensId = null
                                    }
                                }
                            }) {
                                Icon(
                                    Icons.Default.Cameraswitch, null, tint = LumaWhite,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "LUMA CAMERA · OKTAA · v0.8",
                            color = LumaWhite.copy(.65f), fontSize = 8.sp,
                            letterSpacing = 1.5.sp
                        )
                    }
                }

                if (settingsOpen) {
                    AlertDialog(
                        onDismissRequest = { settingsOpen = false },
                        title = { Text("Pengaturan Luma") },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text("Liquid Glass")
                                        Text("Efek kaca", fontSize = 10.sp, color = Color.Gray)
                                    }
                                    Switch(
                                        checked = glass,
                                        onCheckedChange = {
                                            glass = it
                                            prefs.edit().putBoolean("glass", it).apply()
                                        }
                                    )
                                }
                                Text("PHOTO RATIO", color = LumaGold, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("3:4", "9:16").forEach {
                                        FilterChip(
                                            selected = ratio == it,
                                            onClick = { ratio = it },
                                            label = { Text(it) },
                                            enabled = !isRecording
                                        )
                                    }
                                }
                                Text("VIDEO QUALITY", color = LumaGold, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("720p", "1080p").forEach {
                                        FilterChip(
                                            selected = quality == it,
                                            onClick = { quality = it },
                                            label = { Text(it) },
                                            enabled = !isRecording
                                        )
                                    }
                                }
                                OutlinedButton(onClick = {
                                    diagnosticText = scanDiagnostics()
                                    diagnosticsOpen = true
                                }) { Text("SCAN KOMPATIBILITAS PERANGKAT") }
                                Text("Luma Camera v0.8", fontWeight = FontWeight.Bold)
                                Text("Developer: Oktaa", fontSize = 12.sp)
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { settingsOpen = false }) { Text("SELESAI") }
                        }
                    )
                }

                if (diagnosticsOpen) {
                    AlertDialog(
                        onDismissRequest = { diagnosticsOpen = false },
                        title = { Text("Diagnostik Perangkat") },
                        text = {
                            Text(
                                diagnosticText,
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = { diagnosticsOpen = false }) { Text("TUTUP") }
                        }
                    )
                }
            }
        }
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
        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/LumaCamera")
    }
    val output = MediaStoreOutputOptions.Builder(
        context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    ).setContentValues(values).build()
    var pending = video.output.prepareRecording(context, output)
    if (audio) pending = pending.withAudioEnabled()
    val rec = pending.start(executor) { event ->
        if (event is VideoRecordEvent.Finalize) {
            onFinish(if (event.hasError()) "VIDEO FAILED (${event.error})" else "VIDEO SAVED")
        }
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
    var pending = video.output.prepareRecording(context, output)
    if (audio) pending = pending.withAudioEnabled()
    val rec = pending.start(executor) { event ->
        if (event is VideoRecordEvent.Finalize) onFinish()
    }
    onStart(rec)
    Handler(Looper.getMainLooper()).postDelayed({ rec.stop() }, 2500L)
}

@Composable
private fun SmallGlassButton(
    glass: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        Modifier.size(36.dp).lumaGlass(glass, RoundedCornerShape(50)).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun RoundIcon(
    glass: Boolean,
    size: Dp,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        Modifier.size(size).lumaGlass(glass, RoundedCornerShape(50)).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) { content() }
}
