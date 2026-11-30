package com.luma.camera

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.media.ExifInterface
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager

import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts

import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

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

/** Saklar global Liquid Glass (diatur dari Settings). */
private val LocalLiquidGlass = compositionLocalOf { true }

@Composable
private fun Modifier.liquidGlass(
    shape: Shape,
    dark: Float = .20f,
    light: Float = 1f
): Modifier {
    if (!LocalLiquidGlass.current) {
        // Mode solid sederhana saat Liquid Glass dimatikan
        return this
            .clip(shape)
            .background(Color(0xFF1C1C1E).copy(alpha = (.70f + dark * .4f).coerceAtMost(.95f)))
            .border(1.dp, Color.White.copy(.14f), shape)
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
            // zoom maksimum dibaca dari Camera2 (zoomState milik kamera yang belum di-bind masih kosong)
            val maxZ = c2.getCameraCharacteristic(
                CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM
            ) ?: 1f
            Raw(c2.cameraId, focal * 43.27f / diag, mp, maxZ, logical)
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
    val main = raws.firstOrNull { it.id == mainId }
        ?: raws.minByOrNull { abs(it.eq - 26f) }
        ?: return emptyList()
    if (main.logical) return emptyList()

    val result = mutableListOf(LensInfo(main.id, 1f, main.maxZoom))
    raws.filter { it.id != main.id && it.mp >= 5f && !it.logical }.forEach { r ->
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
