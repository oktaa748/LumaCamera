
package com.luma.camera

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.MediaStore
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
private val White = Color(0xFFFFFFFF)
private val Muted = Color(0xFF737985)
private val Accent = Color(0xFFD9AE45)

private val Glass = Color(0xBFFFFFFF)
private val GlassBorder = Color(0xDFFFFFFF)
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
    alpha: Float = 0.78f
): Modifier {
    return this
        .shadow(
            elevation = 12.dp,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = 0.12f),
            spotColor = Color.Black.copy(alpha = 0.12f)
        )
        .background(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = alpha),
                    Color(0xFFEAF0F8).copy(alpha = alpha * 0.78f),
                    Color.White.copy(alpha = alpha * 0.90f)
                )
            ),
            shape = shape
        )
        .border(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.98f),
                    Color.White.copy(alpha = 0.35f),
                    Color(0xFFD7DFEA).copy(alpha = 0.8f)
                )
            ),
            shape = shape
        )
}

@Composable
private fun LumaCameraApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember {
        ContextCompat.getMainExecutor(context)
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
                it[Manifest.permission.CAMERA] == true ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED

            hasAudioPermission =
                it[Manifest.permission.RECORD_AUDIO] == true ||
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
    var zoom by remember { mutableFloatStateOf(1f) }
    var status by remember { mutableStateOf("READY") }

    var photoRatio by remember { mutableStateOf("4:3") }
    var videoQuality by remember { mutableStateOf("1080p") }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode =
                PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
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
                flashEnabled = false

                camera?.cameraControl?.setZoomRatio(1f)
                status = "READY"

            } catch (e: Exception) {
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

                // Bottom gradient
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

                // Main interface
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(
                            top = 38.dp,
                            start = 20.dp,
                            end = 20.dp,
                            bottom = 25.dp
                        ),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {

                    // TOP BAR
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "LUMA",
                                color = White,
                                fontSize = 25.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 3.sp
                            )

                            Text(
                                if (isRecording) "● RECORDING" else status,
                                color = if (isRecording) Color.Red
                                else White.copy(alpha = 0.78f),
                                fontSize = 10.sp,
                                letterSpacing = 1.5.sp
                            )
                        }

                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(11.dp)
                        ) {
                            GlassIconButton(
                                onClick = {
                                    flashEnabled = !flashEnabled
                                    camera?.cameraControl?.enableTorch(
                                        flashEnabled
                                    )
                                }
                            ) {
                                Icon(
                                    if (flashEnabled)
                                        Icons.Default.FlashOn
                                    else Icons.Default.FlashOff,
                                    contentDescription = "Flash",
                                    tint = DarkText
                                )
                            }

                            GlassIconButton(
                                onClick = {
                                    settingsOpen = true
                                }
                            ) {
                                Icon(
                                    Icons.Default.Settings,
                                    contentDescription = "Settings",
                                    tint = DarkText
                                )
                            }
                        }
                    }

                    // CAMERA CONTROLS
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {

                        // ZOOM SELECTOR
                        Row(
                            Modifier
                                .glass(CircleShape, 0.88f)
                                .padding(5.dp),
                            horizontalArrangement =
                                Arrangement.spacedBy(5.dp)
                        ) {
                            listOf(0.5f, 1f, 2f).forEach { factor ->
                                val selected = zoom == factor
                                val zoomState = camera?.cameraInfo?.zoomState?.value
                                val enabled = !isRecording &&
                                    lensFacing ==
                                    CameraSelector.LENS_FACING_BACK &&
                                    (zoomState == null ||
                                        factor >= zoomState.minZoomRatio &&
                                        factor <= zoomState.maxZoomRatio)

                                val bg by animateColorAsState(
                                    if (selected) Color.White
                                    else Color.Transparent,
                                    label = "zoom"
                                )

                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(bg)
                                        .clickable(enabled = enabled) {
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
                                            horizontal = 16.dp,
                                            vertical = 9.dp
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "${factor}x",
                                        color = if (selected) DarkText
                                        else if (enabled) DarkText.copy(
                                            alpha = 0.8f
                                        ) else Muted.copy(alpha = 0.35f),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(20.dp))

                        // MODE SELECTOR
                        Row(
                            Modifier
                                .glass(CircleShape, 0.88f)
                                .padding(5.dp),
                            horizontalArrangement =
                                Arrangement.spacedBy(4.dp)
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
                                    color = if (selected) DarkText else Muted,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(bg)
                                        .clickable(enabled = !isRecording) {
                                            mode = item
                                        }
                                        .padding(
                                            horizontal = 14.dp,
                                            vertical = 10.dp
                                        )
                                )
                            }
                        }

                        Spacer(Modifier.height(24.dp))

                        // SHUTTER ROW
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement =
                                Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {

                            GlassIconButton(
                                onClick = {
                                    val intent = android.content.Intent(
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
                                size = 52.dp
                            ) {
                                Icon(
                                    Icons.Default.PhotoLibrary,
                                    contentDescription = "Gallery",
                                    tint = DarkText
                                )
                            }

                            // SHUTTER
                            Box(
                                Modifier
                                    .size(88.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                Color.White.copy(alpha = 0.95f),
                                                Color.White.copy(alpha = 0.38f),
                                                Color.White.copy(alpha = 0.8f)
                                            )
                                        )
                                    )
                                    .border(
                                        1.dp,
                                        Color.White,
                                        CircleShape
                                    )
                                    .padding(6.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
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
                                        modifier = Modifier.size(31.dp)
                                    )
                                } else {
                                    Box(
                                        Modifier
                                            .size(27.dp)
                                            .clip(
                                                if (isRecording)
                                                    RoundedCornerShape(7.dp)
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
                                size = 52.dp
                            ) {
                                Icon(
                                    Icons.Default.Cameraswitch,
                                    contentDescription = "Switch camera",
                                    tint = DarkText
                                )
                            }
                        }

                        Spacer(Modifier.height(13.dp))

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
                        shape = RoundedCornerShape(28.dp),
                        title = {
                            Text(
                                "Camera Settings",
                                color = DarkText,
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Column(
                                verticalArrangement =
                                    Arrangement.spacedBy(17.dp)
                            ) {
                                Text(
                                    "PHOTO RATIO",
                                    color = Accent,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp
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
                                            label = { Text(ratio) },
                                            colors = FilterChipDefaults
                                                .filterChipColors(
                                                    selectedContainerColor =
                                                        Color(0xFFFFE8A8),
                                                    selectedLabelColor =
                                                        DarkText
                                                )
                                        )
                                    }
                                }

                                Text(
                                    "VIDEO QUALITY",
                                    color = Accent,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp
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
                                            label = { Text(quality) },
                                            colors = FilterChipDefaults
                                                .filterChipColors(
                                                    selectedContainerColor =
                                                        Color(0xFFFFE8A8),
                                                    selectedLabelColor =
                                                        DarkText
                                                )
                                        )
                                    }
                                }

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
                                    "DONE",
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
    size: Dp = 45.dp,
    content: @Composable () -> Unit
) {
    Box(
        Modifier
            .size(size)
            .glass(CircleShape, 0.88f)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
