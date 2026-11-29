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
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.text.SimpleDateFormat
import java.util.Locale

private val Black = Color(0xFF08090B)
private val White = Color(0xFFF8F8FA)
private val Muted = Color(0xFF9A9CA3)
private val Glass = Color(0x99090A0D)
private val Accent = Color(0xFFFFD45C)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.BLACK
        window.decorView.systemUiVisibility =
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN

        setContent { LumaCameraApp() }
    }
}

private enum class CameraMode(val label: String) {
    PHOTO("PHOTO"),
    VIDEO("VIDEO"),
    CINEMATIC("CINEMATIC")
}

@Composable
private fun LumaCameraApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { ContextCompat.getMainExecutor(context) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasCameraPermission = it[Manifest.permission.CAMERA] == true
        hasAudioPermission = it[Manifest.permission.RECORD_AUDIO] == true
    }

    var lensFacing by remember {
        mutableIntStateOf(CameraSelector.LENS_FACING_BACK)
    }
    var mode by remember { mutableStateOf(CameraMode.PHOTO) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember {
        mutableStateOf<VideoCapture<Recorder>?>(null)
    }
    var recording by remember { mutableStateOf<Recording?>(null) }

    var isRecording by remember { mutableStateOf(false) }
    var flashEnabled by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var status by remember { mutableStateOf("READY") }

    var photoRatio by remember { mutableStateOf("4:3") }
    var videoQuality by remember { mutableStateOf("1080p") }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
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

                val preview = Preview.Builder().build().also {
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

    LaunchedEffect(hasCameraPermission, lensFacing, photoRatio, videoQuality) {
        if (hasCameraPermission && !isRecording) {
            bindCamera()
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Black,
            surface = Black,
            primary = White,
            onPrimary = Black
        )
    ) {
        if (!hasCameraPermission) {
            Box(
                Modifier.fillMaxSize().background(Black),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "LUMA CAMERA",
                        color = White,
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.CAMERA,
                                Manifest.permission.RECORD_AUDIO
                            )
                        )
                    }) {
                        Text("Izinkan Kamera")
                    }
                }
            }
        } else {
            Box(
                Modifier.fillMaxSize().background(Color.Black)
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )

                Box(
                    Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.5f)
                        .align(Alignment.BottomCenter)
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color(0xE6000000)
                                )
                            )
                        )
                )

                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(
                            top = 38.dp,
                            start = 22.dp,
                            end = 22.dp,
                            bottom = 25.dp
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
                                fontSize = 25.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 3.sp
                            )
                            Text(
                                if (isRecording) "● RECORDING" else status,
                                color = if (isRecording) Color.Red else Muted,
                                fontSize = 10.sp,
                                letterSpacing = 1.5.sp
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircleButton(
                                onClick = {
                                    flashEnabled = !flashEnabled
                                    camera?.cameraControl?.enableTorch(
                                        flashEnabled
                                    )
                                }
                            ) {
                                Icon(
                                    if (flashEnabled) Icons.Default.FlashOn
                                    else Icons.Default.FlashOff,
                                    contentDescription = "Flash",
                                    tint = White
                                )
                            }

                            CircleButton(onClick = {
                                settingsOpen = true
                            }) {
                                Icon(
                                    Icons.Default.Settings,
                                    contentDescription = "Settings",
                                    tint = White
                                )
                            }
                        }
                    }

                    // BOTTOM CAMERA CONTROLS
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // ZOOM
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(Glass)
                                .padding(5.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            listOf(0.5f, 1f, 2f).forEach { factor ->
                                val selected = zoom == factor

                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(
                                            if (selected) White
                                            else Color.Transparent
                                        )
                                        .clickable(
                                            enabled = !isRecording &&
                                                lensFacing ==
                                                CameraSelector.LENS_FACING_BACK
                                        ) {
                                            zoom = factor
                                            camera?.cameraControl
                                                ?.setZoomRatio(factor)
                                        }
                                        .padding(
                                            horizontal = 15.dp,
                                            vertical = 9.dp
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "${factor}x",
                                        color = if (selected) Black else White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(22.dp))

                        // MODE SELECTOR
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(Glass)
                                .padding(5.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            CameraMode.values().forEach { item ->
                                val selected = mode == item

                                Text(
                                    item.label,
                                    color = if (selected) White else Muted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(
                                            if (selected) Color(0xFF44464D)
                                            else Color.Transparent
                                        )
                                        .clickable(enabled = !isRecording) {
                                            mode = item
                                        }
                                        .padding(
                                            horizontal = 15.dp,
                                            vertical = 10.dp
                                        )
                                )
                            }
                        }

                        Spacer(Modifier.height(25.dp))

                        // SHUTTER
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircleButton(
                                onClick = {
                                    val intent = android.content.Intent(
                                        android.content.Intent.ACTION_VIEW
                                    ).apply {
                                        type = "image/*"
                                        setDataAndType(
                                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                            "image/*"
                                        )
                                    }
                                    try {
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                        status = "GALLERY UNAVAILABLE"
                                    }
                                },
                                size = 50.dp
                            ) {
                                Icon(
                                    Icons.Default.PhotoLibrary,
                                    contentDescription = "Gallery",
                                    tint = White
                                )
                            }

                            Box(
                                Modifier
                                    .size(84.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x66FFFFFF))
                                    .padding(5.dp)
                                    .clip(CircleShape)
                                    .background(White)
                                    .clickable {
                                        if (mode == CameraMode.PHOTO) {
                                            val capture = imageCapture
                                                ?: return@clickable

                                            val values = ContentValues().apply {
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
                                                ImageCapture.OutputFileOptions.Builder(
                                                    context.contentResolver,
                                                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                                    values
                                                ).build()

                                            capture.takePicture(
                                                output,
                                                executor,
                                                object : ImageCapture.OnImageSavedCallback {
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

                                                val values = ContentValues().apply {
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
                                                    MediaStoreOutputOptions.Builder(
                                                        context.contentResolver,
                                                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                                                    ).setContentValues(values).build()

                                                var pending =
                                                    video.output.prepareRecording(
                                                        context,
                                                        output
                                                    )

                                                if (hasAudioPermission) {
                                                    pending = pending.withAudioEnabled()
                                                }

                                                recording = pending.start(executor) {
                                                    event ->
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
                                        tint = Black,
                                        modifier = Modifier.size(30.dp)
                                    )
                                } else {
                                    Box(
                                        Modifier
                                            .size(27.dp)
                                            .clip(
                                                if (isRecording)
                                                    RoundedCornerShape(6.dp)
                                                else CircleShape
                                            )
                                            .background(Color.Red)
                                    )
                                }
                            }

                            CircleButton(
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
                                size = 50.dp
                            ) {
                                Icon(
                                    Icons.Default.Cameraswitch,
                                    contentDescription = "Switch camera",
                                    tint = White
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Text(
                            "CAPTURE THE MOMENT",
                            color = White.copy(alpha = 0.55f),
                            fontSize = 9.sp,
                            letterSpacing = 2.sp
                        )
                    }
                }

                // SETTINGS
                if (settingsOpen) {
                    AlertDialog(
                        onDismissRequest = { settingsOpen = false },
                        containerColor = Color(0xFF191A1F),
                        title = {
                            Text("Camera Settings", color = White)
                        },
                        text = {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(15.dp)
                            ) {
                                Text("PHOTO RATIO", color = Muted)

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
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

                                Text("VIDEO QUALITY", color = Muted)

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf("720p", "1080p").forEach { quality ->
                                        FilterChip(
                                            selected = videoQuality == quality,
                                            onClick = {
                                                videoQuality = quality
                                            },
                                            label = { Text(quality) }
                                        )
                                    }
                                }

                                Text(
                                    "Pilihan kualitas video mengikuti dukungan kamera perangkat.",
                                    color = Muted,
                                    fontSize = 11.sp
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                settingsOpen = false
                            }) {
                                Text("DONE", color = Accent)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CircleButton(
    onClick: () -> Unit,
    size: Dp = 43.dp,
    content: @Composable () -> Unit
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(Glass)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

private fun timestamp(): String =
    SimpleDateFormat(
        "yyyyMMdd_HHmmss",
        Locale.US
    ).format(System.currentTimeMillis())