

package com.luma.camera

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.MediaStore
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.text.SimpleDateFormat
import java.util.Locale

private val Black = Color(0xFF08090B)
private val White = Color.White
private val Muted = Color(0xFF737985)
private val Accent = Color(0xFFD9AE45)
private val DarkText = Color(0xFF222630)

private fun timestamp(): String =
    SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        .format(System.currentTimeMillis())

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.BLACK
        window.decorView.systemUiVisibility =
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN

        setContent {
            LumaCameraApp()
        }
    }
}

private enum class CameraMode(val label: String) {
    PHOTO("PHOTO"),
    VIDEO("VIDEO"),
    CINEMATIC("CINEMATIC")
}

private fun Modifier.glass(
    shape: androidx.compose.ui.graphics.Shape,
    enabled: Boolean,
    alpha: Float = 0.78f
): Modifier {
    return if (enabled) {
        this
            .shadow(9.dp, shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = alpha),
                        Color(0xFFEAF0F8).copy(alpha = alpha * 0.78f),
                        Color.White.copy(alpha = alpha * 0.9f)
                    )
                ),
                shape
            )
            .border(
                1.dp,
                Color.White.copy(alpha = 0.75f),
                shape
            )
    } else {
        this.background(
            Color(0xFF252830).copy(alpha = 0.96f),
            shape
        ).border(
            1.dp,
            Color.White.copy(alpha = 0.13f),
            shape
        )
    }
}

@Composable
private fun LumaCameraApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember {
        ContextCompat.getMainExecutor(context)
    }

    val preferences = remember {
        context.getSharedPreferences("luma_settings", 0)
    }

    var liquidGlass by remember {
        mutableStateOf(preferences.getBoolean("glass", true))
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {
            hasCameraPermission =
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED

            hasAudioPermission =
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
        }

    var lensFacing by remember {
        mutableIntStateOf(CameraSelector.LENS_FACING_BACK)
    }

    var mode by remember {
        mutableStateOf(CameraMode.PHOTO)
    }

    var camera by remember {
        mutableStateOf<Camera?>(null)
    }

    var imageCapture by remember {
        mutableStateOf<ImageCapture?>(null)
    }

    var videoCapture by remember {
        mutableStateOf<VideoCapture<Recorder>?>(null)
    }

    var recording by remember {
        mutableStateOf<Recording?>(null)
    }

    var isRecording by remember { mutableStateOf(false) }
    var flashEnabled by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var proMode by remember { mutableStateOf(false) }
    var focusLocked by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var exposure by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("READY") }

    var photoRatio by remember { mutableStateOf("4:3") }
    var videoQuality by remember { mutableStateOf("1080p") }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode =
                PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }

    DisposableEffect(previewView) {
        previewView.setOnTouchListener { view, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                val activeCamera = camera

                if (activeCamera != null) {
                    try {
                        val point = previewView.meteringPointFactory
                            .createPoint(event.x, event.y)

                        val action = FocusMeteringAction.Builder(point)
                            .disableAutoCancel()
                            .build()

                        activeCamera.cameraControl
                            .startFocusAndMetering(action)

                        focusLocked = true
                        status = "FOCUS LOCKED"
                    } catch (_: Exception) {
                        status = "FOCUS UNAVAILABLE"
                    }
                }
            }
            true
        }

        onDispose {
            previewView.setOnTouchListener(null)
        }
    }

    fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(context)

        future.addListener({
            try {
                val provider = future.get()

                val selector = CameraSelector.Builder()
                    .requireLensFacing(lensFacing)
                    .build()

                val preview = Preview.Builder()
                    .build()
                    .also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }

                val captureBuilder = ImageCapture.Builder()
                    .setCaptureMode(
                        ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                    )

                when (photoRatio) {
                    "16:9" -> captureBuilder.setTargetAspectRatio(
                        AspectRatio.RATIO_16_9
                    )
                    "4:3" -> captureBuilder.setTargetAspectRatio(
                        AspectRatio.RATIO_4_3
                    )
                }

                val capture = captureBuilder.build()

                val quality = if (videoQuality == "720p") {
                    Quality.HD
                } else {
                    Quality.FHD
                }

                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(
                            quality,
                            FallbackStrategy.lowerQualityOrHigherThan(
                                Quality.SD
                            )
                        )
                    )
                    .build()

                val video = VideoCapture.withOutput(recorder)

                provider.unbindAll()

                camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    capture,
                    video
                )

                imageCapture = capture
                videoCapture = video

                zoom = 1f
                exposure = 0
                focusLocked = false
                flashEnabled = false

                camera?.cameraControl?.setZoomRatio(1f)
                status = "READY"

            } catch (_: Exception) {
                status = "CAMERA ERROR"
            }
        }, executor)
    }

    LaunchedEffect(
        hasCameraPermission,
        lensFacing,
        photoRatio,
        videoQuality
    ) {
        if (hasCameraPermission && !isRecording) {
            bindCamera()
        }
    }

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Accent,
            background = Color(0xFFF3F5F9),
            surface = Color(0xFFF8FAFD),
            onSurface = DarkText
        )
    ) {
        if (!hasCameraPermission) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Black),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "LUMA CAMERA",
                        color = White,
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 3.sp
                    )

                    Spacer(Modifier.height(18.dp))

                    Button(
                        onClick = {
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.CAMERA,
                                    Manifest.permission.RECORD_AUDIO
                                )
                            )
                        }
                    ) {
                        Text("Izinkan Kamera")
                    }
                }
            }
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                Box(
                    Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.52f)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color(0x55000000),
                                    Color(0xCC000000)
                                )
                            )
                        )
                )

                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(
                            top = 38.dp,
                            start = 18.dp,
                            end = 18.dp,
                            bottom = 22.dp
                        ),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // TOP BAR
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "LUMA",
                                color = White,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 3.sp
                            )

                            Text(
                                if (isRecording) "● RECORDING" else status,
                                color = if (isRecording) Color.Red
                                else White.copy(alpha = 0.8f),
                                fontSize = 10.sp,
                                letterSpacing = 1.3.sp
                            )
                        }

                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(9.dp)
                        ) {
                            GlassIconButton(
                                onClick = {
                                    flashEnabled = !flashEnabled
                                    camera?.cameraControl?.enableTorch(
                                        flashEnabled
                                    )
                                },
                                glass = liquidGlass
                            ) {
                                Icon(
                                    if (flashEnabled)
                                        Icons.Default.FlashOn
                                    else Icons.Default.FlashOff,
                                    contentDescription = "Flash",
                                    tint = White
                                )
                            }

                            GlassIconButton(
                                onClick = {
                                    settingsOpen = true
                                },
                                glass = liquidGlass
                            ) {
                                Icon(
                                    Icons.Default.Settings,
                                    contentDescription = "Settings",
                                    tint = White
                                )
                            }
                        }
                    }

                    // CAMERA CONTROLS
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // ZOOM
                        Row(
                            Modifier
                                .glass(CircleShape, liquidGlass)
                                .padding(4.dp),
                            horizontalArrangement =
                                Arrangement.spacedBy(4.dp)
                        ) {
                            val zoomState =
                                camera?.cameraInfo?.zoomState?.value

                            val zoomOptions = buildList {
                                if (
                                    zoomState != null &&
                                    zoomState.minZoomRatio <= 0.55f
                                ) add(0.5f)
                                add(1f)
                                if (
                                    zoomState != null &&
                                    zoomState.maxZoomRatio >= 2f
                                ) add(2f)
                            }

                            zoomOptions.forEach { factor ->
                                val selected =
                                    kotlin.math.abs(zoom - factor) < 0.05f

                                val bg by animateColorAsState(
                                    if (selected) Color.White
                                    else Color.Transparent,
                                    label = "zoom"
                                )

                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(bg)
                                        .clickable(enabled = !isRecording) {
                                            val state = camera
                                                ?.cameraInfo
                                                ?.zoomState
                                                ?.value

                                            if (state != null) {
                                                val target = factor.coerceIn(
                                                    state.minZoomRatio,
                                                    state.maxZoomRatio
                                                )

                                                zoom = target
                                                camera?.cameraControl
                                                    ?.setZoomRatio(target)
                                            }
                                        }
                                        .padding(
                                            horizontal = 13.dp,
                                            vertical = 8.dp
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "${factor}x",
                                        color = if (selected) DarkText
                                        else White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // MODE SELECTOR
                        Row(
                            Modifier
                                .glass(CircleShape, liquidGlass)
                                .padding(4.dp),
                            horizontalArrangement =
                                Arrangement.spacedBy(3.dp)
                        ) {
                            CameraMode.values().forEach { item ->
                                val selected = mode == item

                                val bg by animateColorAsState(
                                    if (selected) White
                                    else Color.Transparent,
                                    label = "mode"
                                )

                                Text(
                                    item.label,
                                    color = if (selected) DarkText else White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(bg)
                                        .clickable(enabled = !isRecording) {
                                            mode = item
                                        }
                                        .padding(
                                            horizontal = 12.dp,
                                            vertical = 8.dp
                                        )
                                )
                            }
                        }

                        Spacer(Modifier.height(9.dp))

                        // PRO MODE
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = proMode,
                                onClick = {
                                    proMode = !proMode
                                },
                                label = {
                                    Text(
                                        if (proMode) "PRO ON" else "PRO MODE"
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Tune,
                                        contentDescription = null
                                    )
                                }
                            )

                            FilterChip(
                                selected = focusLocked,
                                onClick = {
                                    focusLocked = !focusLocked

                                    if (!focusLocked) {
                                        status = "FOCUS UNLOCKED"
                                    } else {
                                        status = "FOCUS LOCKED"
                                    }
                                },
                                label = {
                                    Text(
                                        if (focusLocked) "FOCUS LOCKED"
                                        else "FOCUS AUTO"
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.CenterFocusStrong,
                                        contentDescription = null
                                    )
                                }
                            )
                        }

                        if (proMode) {
                            Spacer(Modifier.height(8.dp))

                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .glass(
                                        RoundedCornerShape(18.dp),
                                        liquidGlass
                                    )
                                    .padding(12.dp)
                            ) {
                                Text(
                                    "EXPOSURE  $exposure",
                                    color = White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )

                                val range = camera
                                    ?.cameraInfo
                                    ?.exposureState
                                    ?.exposureCompensationRange

                                val minExposure = range?.lower ?: -4
                                val maxExposure = range?.upper ?: 4

                                Slider(
                                    value = exposure.toFloat(),
                                    onValueChange = {
                                        exposure = it.toInt()
                                        camera?.cameraControl
                                            ?.setExposureCompensationIndex(
                                                exposure
                                            )
                                    },
                                    valueRange = minExposure.toFloat()..
                                        maxExposure.toFloat(),
                                    enabled = !isRecording
                                )
                            }
                        }

                        Spacer(Modifier.height(20.dp))

                        // SHUTTER
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement =
                                Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GlassIconButton(
                                onClick = {
                                    val intent =
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW
                                        ).apply {
                                            type = "image/*"
                                            setDataAndType(
                                                MediaStore.Images.Media
                                                    .EXTERNAL_CONTENT_URI,
                                                "image/*"
                                            )
                                        }

                                    try {
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                        status = "GALLERY UNAVAILABLE"
                                    }
                                },
                                size = 44.dp,
                                glass = liquidGlass
                            ) {
                                Icon(
                                    Icons.Default.PhotoLibrary,
                                    contentDescription = "Gallery",
                                    tint = White
                                )
                            }

                            Box(
                                Modifier
                                    .size(78.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                Color.White,
                                                Color(0xFFBFC5D0)
                                            )
                                        )
                                    )
                                    .border(1.dp, White, CircleShape)
                                    .padding(5.dp)
                                    .clip(CircleShape)
                                    .background(White)
                                    .clickable {
                                        if (mode == CameraMode.PHOTO) {
                                            val capture = imageCapture
                                                ?: return@clickable

                                            val values =
                                                ContentValues().apply {
                                                    put(
                                                        MediaStore.MediaColumns.DISPLAY_NAME,
                                                        "LUMA_${timestamp()}.jpg"
                                                    )
                                                    put(
                                                        MediaStore.MediaColumns.MIME_TYPE,
                                                        "image/jpeg"
                                                    )
                                                    put(
                                                        MediaStore.Images.Media.RELATIVE_PATH,
                                                        "DCIM/LumaCamera"
                                                    )
                                                }

                                            val output =
                                                ImageCapture.OutputFileOptions
                                                    .Builder(
                                                        context.contentResolver,
                                                        MediaStore.Images.Media
                                                            .EXTERNAL_CONTENT_URI,
                                                        values
                                                    )
                                                    .build()

                                            capture.takePicture(
                                                output,
                                                executor,
                                                object :
                                                    ImageCapture.OnImageSavedCallback {
                                                    override fun onImageSaved(
                                                        result: ImageCapture.OutputFileResults
                                                    ) {
                                                        status = "PHOTO SAVED"
                                                    }

                                                    override fun onError(
                                                        exception: ImageCaptureException
                                                    ) {
                                                        status = "PHOTO FAILED"
                                                    }
                                                }
                                            )
                                        } else {
                                            if (isRecording) {
                                                recording?.stop()
                                            } else {
                                                val video = videoCapture
                                                    ?: return@clickable

                                                val values =
                                                    ContentValues().apply {
                                                        put(
                                                            MediaStore.MediaColumns.DISPLAY_NAME,
                                                            "LUMA_${timestamp()}.mp4"
                                                        )
                                                        put(
                                                            MediaStore.MediaColumns.MIME_TYPE,
                                                            "video/mp4"
                                                        )
                                                        put(
                                                            MediaStore.Video.Media.RELATIVE_PATH,
                                                            "Movies/LumaCamera"
                                                        )
                                                    }

                                                val output =
                                                    MediaStoreOutputOptions
                                                        .Builder(
                                                            context.contentResolver,
                                                            MediaStore.Video.Media
                                                                .EXTERNAL_CONTENT_URI
                                                        )
                                                        .setContentValues(values)
                                                        .build()

                                                var pending =
                                                    video.output.prepareRecording(
                                                        context,
                                                        output
                                                    )

                                                if (hasAudioPermission) {
                                                    pending =
                                                        pending.withAudioEnabled()
                                                }

                                                recording = pending.start(
                                                    executor
                                                ) { event ->
                                                    when (event) {
                                                        is VideoRecordEvent.Start -> {
                                                            isRecording = true
                                                            status = "RECORDING"
                                                        }

                                                        is VideoRecordEvent.Finalize -> {
                                                            isRecording = false
                                                            recording = null
                                                            status =
                                                                if (event.hasError())
                                                                    "VIDEO FAILED"
                                                                else
                                                                    "VIDEO SAVED"
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (mode == CameraMode.PHOTO) {
                                    Icon(
                                        Icons.Default.CameraAlt,
                                        contentDescription = "Capture",
                                        tint = DarkText,
                                        modifier = Modifier.size(29.dp)
                                    )
                                } else {
                                    Box(
                                        Modifier
                                            .size(25.dp)
                                            .clip(
                                                if (isRecording)
                                                    RoundedCornerShape(6.dp)
                                                else CircleShape
                                            )
                                            .background(Color.Red)
                                    )
                                }
                            }

                            GlassIconButton(
                                onClick = {
                                    if (!isRecording) {
                                        lensFacing =
                                            if (lensFacing ==
                                                CameraSelector.LENS_FACING_BACK
                                            ) {
                                                CameraSelector.LENS_FACING_FRONT
                                            } else {
                                                CameraSelector.LENS_FACING_BACK
                                            }
                                    }
                                },
                                size = 44.dp,
                                glass = liquidGlass
                            ) {
                                Icon(
                                    Icons.Default.Cameraswitch,
                                    contentDescription = "Switch camera",
                                    tint = White
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        Text(
                            "CAPTURE THE MOMENT",
                            color = White.copy(alpha = 0.8f),
                            fontSize = 9.sp,
                            letterSpacing = 2.sp
                        )
                    }
                }

                // SETTINGS
                if (settingsOpen) {
                    AlertDialog(
                        onDismissRequest = {
                            settingsOpen = false
                        },
                        containerColor = Color(0xFFF3F6FC),
                        shape = RoundedCornerShape(24.dp),
                        title = {
                            Text(
                                "Pengaturan Luma",
                                color = DarkText,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Column(
                                verticalArrangement =
                                    Arrangement.spacedBy(13.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement =
                                        Arrangement.SpaceBetween,
                                    verticalAlignment =
                                        Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            "Liquid Glass",
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            "Efek kaca pada tombol",
                                            fontSize = 11.sp,
                                            color = Muted
                                        )
                                    }

                                    Switch(
                                        checked = liquidGlass,
                                        onCheckedChange = {
                                            liquidGlass = it
                                            preferences.edit()
                                                .putBoolean("glass", it)
                                                .apply()
                                        }
                                    )
                                }

                                Divider()

                                Text(
                                    "PHOTO RATIO",
                                    color = Accent,
                                    fontWeight = FontWeight.Bold
                                )

                                Row(
                                    horizontalArrangement =
                                        Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf("4:3", "16:9").forEach { ratio ->
                                        FilterChip(
                                            selected = photoRatio == ratio,
                                            onClick = {
                                                photoRatio = ratio
                                            },
                                            label = { Text(ratio) }
                                        )
                                    }
                                }

                                Text(
                                    "VIDEO QUALITY",
                                    color = Accent,
                                    fontWeight = FontWeight.Bold
                                )

                                Row(
                                    horizontalArrangement =
                                        Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf("720p", "1080p").forEach {
                                        quality ->
                                        FilterChip(
                                            selected =
                                                videoQuality == quality,
                                            onClick = {
                                                videoQuality = quality
                                            },
                                            label = { Text(quality) }
                                        )
                                    }
                                }

                                Divider()

                                Text(
                                    "TENTANG LUMA CAMERA",
                                    color = Accent,
                                    fontWeight = FontWeight.Bold
                                )

                                Text(
                                    "Luma Camera v0.5",
                                    fontWeight = FontWeight.SemiBold
                                )

                                Text(
                                    "Developer: Oktaa",
                                    color = DarkText,
                                    fontSize = 13.sp
                                )

                                Text(
                                    "Kualitas mengikuti dukungan kamera perangkat.",
                                    color = Muted,
                                    fontSize = 11.sp
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    settingsOpen = false
                                }
                            ) {
                                Text(
                                    "SELESAI",
                                    color = Color(0xFF9B7624),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun GlassIconButton(
    onClick: () -> Unit,
    size: Dp = 42.dp,
    glass: Boolean = true,
    content: @Composable () -> Unit
) {
    Box(
        Modifier
            .size(size)
            .glass(CircleShape, glass, 0.88f)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
