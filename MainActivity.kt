package com.luma.camera

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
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
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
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
import androidx.compose.foundation.rememberScrollState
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
private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis())

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.BLACK
        window.decorView.systemUiVisibility =  ViewFlags.LAYOUT
        setContent { LumaCameraApp() }
    }
}

private object ViewFlags { const val LAYOUT = 0x00000100 or 0x00000400 }
private enum class ShootMode(val title: String) { CINEMATIC("CINEMATIC"), VIDEO("VIDEO"), PHOTO("PHOTO") }
private enum class PhotoFilter(val title: String, val matrix: FloatArray) {
    ORIGINAL("Original", floatArrayOf(1f,0f,0f,0f,0f, 0f,1f,0f,0f,0f, 0f,0f,1f,0f,0f, 0f,0f,0f,1f,0f)),
    VIVID("Vivid", floatArrayOf(1.18f,0f,0f,0f,0f, 0f,1.18f,0f,0f,0f, 0f,0f,1.18f,0f,0f, 0f,0f,0f,1f,0f)),
    WARM("Warm", floatArrayOf(1.12f,0f,0f,0f,8f, 0f,1.02f,0f,0f,2f, 0f,0f,0.88f,0f,-5f, 0f,0f,0f,1f,0f)),
    COOL("Cool", floatArrayOf(0.9f,0f,0f,0f,-3f, 0f,1.02f,0f,0f,0f, 0f,0f,1.15f,0f,8f, 0f,0f,0f,1f,0f)),
    DRAMATIC("Dramatic", floatArrayOf(1.28f,0f,0f,0f,-18f, 0f,1.28f,0f,0f,-18f, 0f,0f,1.28f,0f,-18f, 0f,0f,0f,1f,0f)),
    MONO("Mono", floatArrayOf(0.30f,0.59f,0.11f,0f,0f, 0.30f,0.59f,0.11f,0f,0f, 0.30f,0.59f,0.11f,0f,0f, 0f,0f,0f,1f,0f)),
    NOIR("Noir", floatArrayOf(0.35f,0.65f,0f,0f,-22f, 0.35f,0.65f,0f,0f,-22f, 0.35f,0.65f,0f,0f,-22f, 0f,0f,0f,1f,0f))
}

private fun Modifier.lumaGlass(enabled: Boolean, shape: RoundedCornerShape = RoundedCornerShape(28.dp)): Modifier =
    if (enabled) this.shadow(12.dp, shape).background(Brush.linearGradient(listOf(Color.White.copy(.24f), Color.White.copy(.09f))), shape).border(1.dp, Color.White.copy(.28f), shape)
    else this.background(Color(0xE91B1D22), shape).border(1.dp, Color.White.copy(.12f), shape)

@Composable
private fun LumaCameraApp() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }
    val prefs = remember { context.getSharedPreferences("luma_settings", 0) }
    var glass by remember { mutableStateOf(prefs.getBoolean("glass", true)) }
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var audioGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        audioGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    var facing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var mode by remember { mutableStateOf(ShootMode.PHOTO) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var toolsOpen by remember { mutableStateOf(false) }
    var filtersOpen by remember { mutableStateOf(false) }
    var pro by remember { mutableStateOf(false) }
    var livePhoto by remember { mutableStateOf(false) }
    var focusLocked by remember { mutableStateOf(false) }
    var lastFocusPoint by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var focusSupported by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var exposure by remember { mutableIntStateOf(0) }
    var ratio by remember { mutableStateOf("4:3") }
    var quality by remember { mutableStateOf("1080p") }
    var filter by remember { mutableStateOf(PhotoFilter.ORIGINAL) }
    var grid by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf("READY") }
    var focusMarker by remember { mutableStateOf(false) }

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
            val builder = FocusMeteringAction.Builder(point)
                .addPoint(point, FocusMeteringAction.FLAG_AF)
                .addPoint(point, FocusMeteringAction.FLAG_AE)
            if (lock) builder.disableAutoCancel() else builder.setAutoCancelDuration(3, TimeUnit.SECONDS)
            val future = active.cameraControl.startFocusAndMetering(builder.build())
            future.addListener({
                try {
                    val result = future.get()
                    focusSupported = result.isFocusSuccessful
                    status = if (result.isFocusSuccessful) {
                        if (lock) "FOCUS LOCKED" else "FOCUS OK"
                    } else "FOCUS NOT CONFIRMED"
                } catch (_: Exception) {
                    focusSupported = false
                    status = "FOCUS FAILED"
                }
            }, mainExecutor)
            focusLocked = lock
            focusMarker = true
            lastFocusPoint = x to y
        } catch (_: Exception) { status = "FOCUS UNAVAILABLE" }
    }

    DisposableEffect(previewView) {
        previewView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> true
                MotionEvent.ACTION_UP -> {
                    if (!focusLocked) focusAt(event.x, event.y, false)
                    true
                }
                else -> true
            }
        }
        onDispose { previewView.setOnTouchListener(null) }
    }

    fun bindCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                val selector = CameraSelector.Builder().requireLensFacing(facing).build()
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val capBuilder = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                capBuilder.setTargetAspectRatio(if (ratio == "16:9") AspectRatio.RATIO_16_9 else AspectRatio.RATIO_4_3)
                capBuilder.setFlashMode(if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)
                val image = capBuilder.build()
                val targetQuality = if (quality == "720p") Quality.HD else Quality.FHD
                val recorder = Recorder.Builder().setQualitySelector(QualitySelector.from(targetQuality, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build()
                val video = VideoCapture.withOutput(recorder)
                provider.unbindAll()
                camera = provider.bindToLifecycle(lifecycle, selector, preview, image, video)
                capture = image
                videoCapture = video
                zoom = 1f
                camera?.cameraControl?.setZoomRatio(1f)
                exposure = 0
                focusLocked = false
                focusMarker = false
                status = "READY"
            } catch (e: Exception) { status = "CAMERA ERROR: ${e.javaClass.simpleName}" }
        }, mainExecutor)
    }

    LaunchedEffect(granted, facing, ratio, quality, flash) { if (granted && !isRecording) bindCamera() }

    fun saveFilteredPhoto(temp: File) {
        try {
            val source = BitmapFactory.decodeFile(temp.absolutePath) ?: throw IllegalStateException("Cannot decode photo")
            val outputBitmap = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(outputBitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(filter.matrix)) }
            canvas.drawBitmap(source, 0f, 0f, paint)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "LUMA_${stamp()}.jpg")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/LumaCamera")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException("MediaStore insert failed")
            context.contentResolver.openOutputStream(uri)?.use { outputBitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            source.recycle(); outputBitmap.recycle(); temp.delete()
            status = "PHOTO SAVED · ${filter.title.uppercase(Locale.US)}"
        } catch (e: Exception) { status = "PHOTO PROCESS FAILED"; temp.delete() }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = LumaGold, background = LumaBlack, surface = Color(0xFF191B20))) {
        if (!granted) {
            Box(Modifier.fillMaxSize().background(LumaBlack), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("LUMA CAMERA", color = LumaWhite, fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Spacer(Modifier.height(18.dp))
                    Button(onClick = { permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }) { Text("Izinkan Kamera") }
                }
            }
        } else {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize().pointerInput(zoom) {
                    detectTransformGestures { _, _, zoomChange, _ ->
                        val state = camera?.cameraInfo?.zoomState?.value
                        if (state != null) {
                            zoom = (zoom * zoomChange).coerceIn(state.minZoomRatio, state.maxZoomRatio)
                            camera?.cameraControl?.setZoomRatio(zoom)
                        }
                    }
                })
                if (filter != PhotoFilter.ORIGINAL) {
                    val tint = when (filter) {
                        PhotoFilter.WARM -> Color(0x33FFB45A)
                        PhotoFilter.COOL -> Color(0x334A9DFF)
                        PhotoFilter.MONO, PhotoFilter.NOIR -> Color(0x66777777)
                        PhotoFilter.VIVID -> Color(0x2248FF70)
                        PhotoFilter.DRAMATIC -> Color(0x44303030)
                        else -> Color.Transparent
                    }
                    Box(Modifier.fillMaxSize().background(tint))
                }
                if (grid) {
                    Column(Modifier.fillMaxSize()) {
                        repeat(2) { Box(Modifier.weight(1f).fillMaxWidth().border(width = .35.dp, color = Color.White.copy(.35f))) }
                    }
                    Row(Modifier.fillMaxSize()) {
                        repeat(2) { Box(Modifier.weight(1f).fillMaxHeight().border(width = .35.dp, color = Color.White.copy(.35f))) }
                    }
                }
                Box(Modifier.fillMaxWidth().fillMaxHeight(.42f).align(Alignment.BottomCenter).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000), Color(0xEE000000)))))

                Column(Modifier.fillMaxSize().padding(top = 38.dp, start = 16.dp, end = 16.dp, bottom = 18.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text("LUMA", color = LumaWhite, fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                            Text(if (isRecording) "● RECORDING" else status, color = if (isRecording) Color.Red else LumaWhite.copy(.75f), fontSize = 9.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            SmallGlassButton(glass, onClick = { flash = !flash; capture?.setFlashMode(if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF) }) {
                                Icon(if (flash) Icons.Default.FlashOn else Icons.Default.FlashOff, null, tint = LumaWhite, modifier = Modifier.size(19.dp))
                            }
                            SmallGlassButton(glass, onClick = { grid = !grid }) {
                                Icon(Icons.Default.Grid3x3, null, tint = LumaWhite, modifier = Modifier.size(18.dp))
                            }
                            SmallGlassButton(glass, onClick = { settingsOpen = true }) {
                                Icon(Icons.Default.Settings, null, tint = LumaWhite, modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(Modifier.lumaGlass(glass, RoundedCornerShape(24.dp)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            val state = camera?.cameraInfo?.zoomState?.value
                            // CameraX zoom ratio is digital zoom. Do not label it as a physical 0.5x lens.
                            val options = buildList { add(1f); if ((state?.maxZoomRatio ?: 1f) >= 2f) add(2f); if ((state?.maxZoomRatio ?: 1f) >= 4f) add(4f); if ((state?.maxZoomRatio ?: 1f) >= 6f) add(6f) }
                            options.forEach { factor ->
                                val selected = abs(zoom - factor) < .08f
                                val bg by animateColorAsState(if (selected) Color.White else Color.Transparent, label = "zoom")
                                Box(Modifier.clip(CircleShape).background(bg).clickable(enabled = !isRecording) { val s = camera?.cameraInfo?.zoomState?.value; if (s != null) { zoom = factor.coerceIn(s.minZoomRatio, s.maxZoomRatio); camera?.cameraControl?.setZoomRatio(zoom) } }.padding(horizontal = 12.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
                                    Text("${factor.toInt()}x", color = if (selected) LumaDarkText else LumaWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Spacer(Modifier.height(15.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            Row(Modifier.lumaGlass(glass, CircleShape).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                ShootMode.values().forEach { item ->
                                    val selected = mode == item
                                    val bg by animateColorAsState(if (selected) Color.White else Color.Transparent, label = "mode")
                                    Text(item.title, modifier = Modifier.clip(CircleShape).background(bg).clickable(enabled = !isRecording) { mode = item }.padding(horizontal = 13.dp, vertical = 8.dp), color = if (selected) LumaDarkText else LumaWhite, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { toolsOpen = !toolsOpen }) { Icon(Icons.Default.Tune, null, tint = LumaWhite, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("TOOLS", color = LumaWhite, fontSize = 10.sp) }
                            TextButton(onClick = { filtersOpen = !filtersOpen }) { Text("FILTER · ${filter.title.uppercase(Locale.US)}", color = LumaWhite, fontSize = 10.sp) }
                        }
                        if (toolsOpen) {
                            Column(Modifier.fillMaxWidth().lumaGlass(glass, RoundedCornerShape(18.dp)).padding(10.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("LIVE PHOTO", color = LumaWhite, fontSize = 11.sp)
                                    Switch(checked = livePhoto, onCheckedChange = { livePhoto = it })
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("PRO MODE", color = LumaWhite, fontSize = 11.sp)
                                    Switch(checked = pro, onCheckedChange = { pro = it })
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(if (focusLocked) "FOCUS LOCKED" else "FOCUS AUTO", color = LumaWhite, fontSize = 11.sp)
                                    Switch(checked = focusLocked, onCheckedChange = { lock ->
                                        val p = lastFocusPoint
                                        if (lock && p != null) focusAt(p.first, p.second, true)
                                        else { focusLocked = false; camera?.cameraControl?.cancelFocusAndMetering(); status = "FOCUS AUTO" }
                                    })
                                }
                                if (pro) {
                                    val range = camera?.cameraInfo?.exposureState?.exposureCompensationRange
                                    val low = (range?.lower ?: -4).toFloat(); val high = (range?.upper ?: 4).toFloat()
                                    Text("EXPOSURE COMPENSATION: $exposure", color = LumaWhite, fontSize = 10.sp)
                                    Slider(value = exposure.toFloat().coerceIn(low, high), onValueChange = { exposure = it.toInt(); camera?.cameraControl?.setExposureCompensationIndex(exposure) }, valueRange = low..high, enabled = !isRecording)
                                }
                                Text("Live Photo menyimpan foto + klip pendek setelah shutter. Bukan rekaman pra-shutter.", color = LumaWhite.copy(.65f), fontSize = 9.sp)
                            }
                        }
                        if (filtersOpen) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PhotoFilter.values().forEach { item ->
                                    FilterChip(selected = filter == item, onClick = { filter = item }, label = { Text(item.title, fontSize = 10.sp) })
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            RoundIcon(glass, 43.dp, { try { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW).apply { setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*") }) } catch (_: Exception) { status = "GALLERY UNAVAILABLE" } }) { Icon(Icons.Default.PhotoLibrary, null, tint = LumaWhite, modifier = Modifier.size(19.dp)) }
                            Box(Modifier.size(72.dp).clip(CircleShape).background(Color.White).border(1.dp, Color.White, CircleShape).padding(5.dp).clip(CircleShape).background(Color.White).clickable(enabled = !isRecording || mode != ShootMode.PHOTO) {
                                if (mode == ShootMode.PHOTO) {
                                    val image = capture ?: return@clickable
                                    val temp = File(context.cacheDir, "luma_${stamp()}.jpg")
                                    val out = ImageCapture.OutputFileOptions.Builder(temp).build()
                                    image.takePicture(out, mainExecutor, object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(result: ImageCapture.OutputFileResults) { saveFilteredPhoto(temp) }
                                        override fun onError(exception: ImageCaptureException) { temp.delete(); status = "PHOTO FAILED: ${exception.imageCaptureError}" }
                                    })
                                    if (livePhoto) startCompanionClip(context, videoCapture, mainExecutor, audioGranted, { recording = it; isRecording = true }, { recording = null; isRecording = false; status = "LIVE PHOTO SAVED (PHOTO + CLIP)" })
                                } else {
                                    if (isRecording) recording?.stop() else startVideo(context, videoCapture, mainExecutor, audioGranted, quality, { recording = it; isRecording = true }, { recording = null; isRecording = false; status = it })
                                }
                            }, contentAlignment = Alignment.Center) {
                                if (mode == ShootMode.PHOTO) Icon(Icons.Default.CameraAlt, null, tint = LumaDarkText, modifier = Modifier.size(27.dp))
                                else Box(Modifier.size(23.dp).clip(if (isRecording) RoundedCornerShape(5.dp) else CircleShape).background(Color.Red))
                            }
                            RoundIcon(glass, 43.dp, { if (!isRecording) facing = if (facing == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK }) { Icon(Icons.Default.Cameraswitch, null, tint = LumaWhite, modifier = Modifier.size(20.dp)) }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("LUMA CAMERA · OKTAA", color = LumaWhite.copy(.65f), fontSize = 8.sp, letterSpacing = 1.5.sp)
                    }
                }

                if (settingsOpen) {
                    AlertDialog(onDismissRequest = { settingsOpen = false }, title = { Text("Pengaturan Luma") }, text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Column { Text("Liquid Glass"); Text("Efek kaca", fontSize = 10.sp, color = Color.Gray) }; Switch(checked = glass, onCheckedChange = { glass = it; prefs.edit().putBoolean("glass", it).apply() }) }
                            Text("PHOTO RATIO", color = LumaGold, fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("4:3", "16:9").forEach { FilterChip(selected = ratio == it, onClick = { ratio = it }, label = { Text(it) }) } }
                            Text("VIDEO QUALITY", color = LumaGold, fontWeight = FontWeight.Bold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("720p", "1080p").forEach { FilterChip(selected = quality == it, onClick = { quality = it }, label = { Text(it) }) } }
                            Divider()
                            Text("Luma Camera v0.5", fontWeight = FontWeight.Bold)
                            Text("Developer: Oktaa", fontSize = 12.sp)
                        }
                    }, confirmButton = { TextButton(onClick = { settingsOpen = false }) { Text("SELESAI") } })
                }
            }
        }
    }
}

private fun startVideo(context: android.content.Context, vc: VideoCapture<Recorder>?, executor: java.util.concurrent.Executor, audio: Boolean, quality: String, onStart: (Recording) -> Unit, onFinish: (String) -> Unit) {
    val video = vc ?: return
    val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "LUMA_${stamp()}.mp4"); put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4"); put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/LumaCamera") }
    val output = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(values).build()
    var pending = video.output.prepareRecording(context, output)
    if (audio) pending = pending.withAudioEnabled()
    val rec = pending.start(executor) { event ->
        when (event) {
            is VideoRecordEvent.Start -> { /* recording reference is assigned by start return */ }
            is VideoRecordEvent.Finalize -> onFinish(if (event.hasError()) "VIDEO FAILED" else "VIDEO SAVED")
        }
    }
    onStart(rec)
}

private fun startCompanionClip(context: android.content.Context, vc: VideoCapture<Recorder>?, executor: java.util.concurrent.Executor, audio: Boolean, onStart: (Recording) -> Unit, onFinish: () -> Unit) {
    val video = vc ?: return
    val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "LUMA_LIVE_${stamp()}.mp4"); put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4"); put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/LumaCamera/LivePhotos") }
    val output = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(values).build()
    var pending = video.output.prepareRecording(context, output)
    if (audio) pending = pending.withAudioEnabled()
    val rec = pending.start(executor) { event -> if (event is VideoRecordEvent.Finalize) onFinish() }
    onStart(rec)
    Handler(Looper.getMainLooper()).postDelayed({ rec.stop() }, 2500L)
}

@Composable
private fun SmallGlassButton(glass: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.size(36.dp).lumaGlass(glass, RoundedCornerShape(50)).clickable { onClick() }, contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun RoundIcon(glass: Boolean, size: Dp, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.size(size).lumaGlass(glass, RoundedCornerShape(50)).clickable { onClick() }, contentAlignment = Alignment.Center) { content() }
}

