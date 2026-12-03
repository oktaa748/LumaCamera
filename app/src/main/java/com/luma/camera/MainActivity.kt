package com.luma.camera

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.YuvImage
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore

import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts

import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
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
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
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
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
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
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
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

// Foto Live ala iPhone: 30 fps, 1,5 detik sebelum + 1,5 detik sesudah jepret (total 3 detik) dengan suara
private const val LIVE_FPS = 30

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
        return this.clip(shape)
            .background(Color(0xE61C1C1E))
            .border(1.dp, Color.White.copy(.12f), shape)
    }
    return this
        .clip(shape)
        // badan kaca: hampir bening, sedikit peredam saja supaya ikon/teks tetap terbaca
        .background(Color.Black.copy(alpha = dark * .22f))
        .background(
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(.17f * light),
                    Color.White.copy(.015f * light),
                    Color.White.copy(.045f * light)
                )
            )
        )
        .drawWithContent {
            drawContent()
            val outline = shape.createOutline(size, layoutDirection, this)
            val outlinePath = Path().apply { addOutline(outline) }
            val diag = Offset(size.width, size.height)

            // pantulan cahaya lembut di bagian atas
            drawRect(
                Brush.verticalGradient(
                    listOf(Color.White.copy(.30f * light), Color.Transparent),
                    endY = size.height * .45f
                )
            )
            // pendar tepi bagian dalam (kesan ketebalan kaca)
            drawPath(
                outlinePath,
                Brush.linearGradient(
                    0f to Color.White.copy(.55f * light),
                    .5f to Color.Transparent,
                    1f to Color.White.copy(.35f * light),
                    start = Offset.Zero, end = diag
                ),
                alpha = .24f,
                style = Stroke(width = 6.dp.toPx())
            )
            // tepi spekular tajam: terang di sudut kiri-atas dan kanan-bawah, redup di tengah
            drawPath(
                outlinePath,
                Brush.linearGradient(
                    0f to Color.White.copy(.95f * light),
                    .28f to Color.White.copy(.12f),
                    .72f to Color.White.copy(.12f),
                    1f to Color.White.copy(.65f * light),
                    start = Offset.Zero, end = diag
                ),
                style = Stroke(width = 1.8.dp.toPx())
            )
        }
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

// Urutan = urutan di selector (VIDEO · PHOTO · PORTRAIT · HD · NIGHT). Mode CINEMATIC sudah dihapus.
private enum class ShootMode(val title: String) {
    VIDEO("VIDEO"), PHOTO("PHOTO"),
    PORTRAIT("PORTRAIT"), HD("HD"), NIGHT("NIGHT")
}

private enum class FlashMode(val label: String) {
    OFF("OFF"), AUTO("AUTO"), ON("ON")
}

private val APERTURES = listOf(1.4f, 2.8f, 5.6f)

/** Matriks gaya: saturasi, kontras, kehangatan (+hangat / -dingin), dan angkat/turunkan bayangan. */
private fun styleMatrix(sat: Float, con: Float, warm: Float = 0f, lift: Float = 0f): FloatArray {
    val m = ColorMatrix()
    m.setSaturation(sat)
    val off = 128f * (1f - con) + lift
    m.postConcat(
        ColorMatrix(
            floatArrayOf(
                con, 0f, 0f, 0f, off,
                0f, con, 0f, 0f, off,
                0f, 0f, con, 0f, off,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    if (warm != 0f) {
        m.postConcat(
            ColorMatrix(
                floatArrayOf(
                    1f + warm * .10f, 0f, 0f, 0f, warm * 6f,
                    0f, 1f, 0f, 0f, 0f,
                    0f, 0f, 1f - warm * .12f, 0f, -warm * 6f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }
    return m.array
}

private enum class PhotoFilter(val title: String, val matrix: FloatArray) {
    ORIGINAL("Original", floatArrayOf(
        1f,0f,0f,0f,0f, 0f,1f,0f,0f,0f, 0f,0f,1f,0f,0f, 0f,0f,0f,1f,0f
    )),
    VIVID("Vivid", styleMatrix(1.30f, 1.06f)),
    VIVID_WARM("Vivid Warm", styleMatrix(1.28f, 1.05f, warm = 1f)),
    VIVID_COOL("Vivid Cool", styleMatrix(1.28f, 1.05f, warm = -1f)),
    DRAMATIC("Dramatic", styleMatrix(.88f, 1.24f, lift = -10f)),
    DRAMATIC_WARM("Dramatic Warm", styleMatrix(.88f, 1.24f, warm = 1f, lift = -10f)),
    DRAMATIC_COOL("Dramatic Cool", styleMatrix(.88f, 1.24f, warm = -1f, lift = -10f)),
    WARM("Warm", floatArrayOf(
        1.12f,0f,0f,0f,8f, 0f,1.02f,0f,0f,2f, 0f,0f,0.88f,0f,-5f, 0f,0f,0f,1f,0f
    )),
    COOL("Cool", floatArrayOf(
        .9f,0f,0f,0f,-3f, 0f,1.02f,0f,0f,0f, 0f,0f,1.15f,0f,8f, 0f,0f,0f,1f,0f
    )),
    MONO("Mono", floatArrayOf(
        .30f,.59f,.11f,0f,0f, .30f,.59f,.11f,0f,0f, .30f,.59f,.11f,0f,0f, 0f,0f,0f,1f,0f
    )),
    SILVERTONE("Silvertone", styleMatrix(0f, 1.10f, warm = -.25f, lift = 6f)),
    NOIR("Noir", styleMatrix(0f, 1.38f, lift = -14f))
}

// ───────────────────────── Color palette ala iPhone (Photographic Styles) ─────────────────────────

/** Gaya dasar: saturasi, kontras, serta posisi awal titik di palet (tone = naik/turun, warmth = kiri/kanan). */
private enum class PhotoStyle(
    val title: String,
    val sat: Float,
    val con: Float,
    val tone0: Float,
    val warmth0: Float
) {
    STANDARD("Standard", 1f, 1f, 0f, 0f),
    RICH("Rich Contrast", 1.08f, 1.18f, -.3f, 0f),
    VIBRANT("Vibrant", 1.35f, 1.05f, .15f, 0f),
    WARM("Warm", 1.05f, 1.03f, 0f, .6f),
    COOL("Cool", 1.05f, 1.03f, 0f, -.6f)
}

/** tone: -1 (gelap, kontras) … +1 (terang, lembut). warmth: -1 (biru/dingin) … +1 (oranye/hangat). */
private data class ColorPalette(
    val style: PhotoStyle = PhotoStyle.STANDARD,
    val tone: Float = 0f,
    val warmth: Float = 0f
) {
    val neutral: Boolean
        get() = style == PhotoStyle.STANDARD && abs(tone) < .001f && abs(warmth) < .001f
}

private fun paletteMatrix(p: ColorPalette): ColorMatrix {
    val m = ColorMatrix()
    m.setSaturation(p.style.sat)
    val c = p.style.con * (1f - p.tone * .12f)
    val off = 128f * (1f - c) + p.tone * 18f
    val w = p.warmth
    m.postConcat(
        ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, off + w * 10f,
                0f, c, 0f, 0f, off + w * 2f,
                0f, 0f, c, 0f, off - w * 10f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    return m
}

/** Matriks warna final (filter + config + palette). Dipakai preview DAN hasil foto. */
private fun lookMatrix(filter: PhotoFilter, config: LumaConfig, pal: ColorPalette = ColorPalette()): ColorMatrix {
    val m = ColorMatrix(filter.matrix)
    m.postConcat(ColorMatrix().apply { setSaturation(config.saturation) })
    val c = config.contrast
    val offset = 128f * (1f - c)
    m.postConcat(
        ColorMatrix(
            floatArrayOf(
                c, 0f, 0f, 0f, offset + config.temperature * .12f,
                0f, c, 0f, 0f, offset + config.tint * .04f,
                0f, 0f, c, 0f, offset - config.temperature * .12f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    if (!pal.neutral) m.postConcat(paletteMatrix(pal))
    return m
}

private fun isNeutralLook(filter: PhotoFilter, config: LumaConfig, pal: ColorPalette = ColorPalette()): Boolean =
    filter == PhotoFilter.ORIGINAL && abs(config.saturation - 1f) < .001f &&
        abs(config.contrast - 1f) < .001f && abs(config.temperature) < .001f && abs(config.tint) < .001f &&
        pal.neutral

// ───────────────────────── Lensa ─────────────────────────

/** factor = zoom relatif terhadap kamera utama. parentId != null → lensa fisik di dalam logical camera. */
private data class LensInfo(
    val id: String,
    val factor: Float,
    val maxZoom: Float,
    val parentId: String? = null,
    val minZoom: Float = 1f
)

/** macro = kamera macro khusus (mis. 2 MP, fokus sangat dekat) bila ada; tidak ikut jadi tombol zoom. */
private data class LensPlan(
    val lenses: List<LensInfo>,
    val stops: List<Float>,
    val macro: LensInfo? = null,
    val note: String = ""
)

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

/** Memanggil setter boolean milik builder CameraX lewat refleksi: aman dikompilasi di versi CameraX berapa pun. */
private fun setBoolSafe(target: Any, method: String, value: Boolean): Boolean = try {
    target.javaClass.getMethod(method, java.lang.Boolean.TYPE).invoke(target, value)
    true
} catch (_: Throwable) {
    false
}

/** Apakah CameraX di proyek ini sudah punya CameraSelector.Builder.setPhysicalCameraId (CameraX 1.4+). */
private fun physicalSelectorAvailable(): Boolean = try {
    CameraSelector.Builder::class.java.methods.any { it.name == "setPhysicalCameraId" }
} catch (_: Throwable) {
    false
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
 * Hasil `note` berisi alasan teknis (dipakai di Diagnostik) kalau ultrawide tidak ditemukan.
 */
@OptIn(ExperimentalCamera2Interop::class)
private fun detectLensPlan(context: Context, provider: ProcessCameraProvider): LensPlan {
    val notes = StringBuilder()
    val empty = LensPlan(emptyList(), emptyList())
    return try {
        val mgr = context.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
        val infos = provider.availableCameraInfos
        val backInfos = CameraSelector.DEFAULT_BACK_CAMERA.filter(infos)
        notes.appendLine(
            "Kamera belakang yang terlihat CameraX: ${backInfos.size} " +
                "(id ${backInfos.mapNotNull { camId(it) }.joinToString(",").ifEmpty { "-" }})"
        )
        val mainInfo = backInfos.firstOrNull() ?: return empty.copy(note = notes.toString())
        val mainId = camId(mainInfo) ?: return empty.copy(note = notes.toString())
        val mainCh = mgr.getCameraCharacteristics(mainId)
        val zs = mainInfo.zoomState.value
        // Baca juga rentang zoom langsung dari Camera2: bila CameraX belum melapor (null), ultrawide tetap terdeteksi.
        val zrLow = if (Build.VERSION.SDK_INT >= 30) {
            mainCh.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.lower
        } else null
        val mainMin = min(zs?.minZoomRatio ?: 1f, zrLow ?: 1f)
        val zrUp = if (Build.VERSION.SDK_INT >= 30) {
            mainCh.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.upper
        } else null
        val digital = mainCh.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)
        val mainMax = zs?.maxZoomRatio ?: zrUp ?: digital ?: 1f
        notes.appendLine(
            "Kamera utama id $mainId · zoom CameraX ${zs?.let { zl(it.minZoomRatio) } ?: "?"}–${zl(mainMax)}" +
                " · zoom Camera2 ${zrLow?.let { zl(it) } ?: "-"}"
        )

        val lenses = mutableListOf(LensInfo(mainId, 1f, mainMax, null, min(mainMin, 1f)))
        val stops = sortedSetOf(1f)
        var macro: LensInfo? = null

        // Ultrawide yang terjangkau lewat zoom ratio (Pixel, Samsung, Xiaomi, dll.): cukup baca rentang zoom,
        // tidak perlu membaca kamera fisik sama sekali → tombol ultrawide selalu muncul.
        val uwByZoom = mainMin < .95f
        if (uwByZoom) {
            stops.add((Math.round(mainMin * 10f) / 10f).coerceAtLeast(.5f))
            notes.appendLine("Ultrawide: lewat zoom di bawah 1x (aktif)")
        }

        val mainEq = eqFocal(mainCh)
        if (mainEq == null) {
            notes.appendLine("Focal length kamera utama tidak terbaca → lensa fisik tidak bisa dibandingkan")
            return LensPlan(lenses, stops.toList(), null, notes.toString())
        }
        val canPhysical = physicalSelectorAvailable()
        notes.appendLine(
            "CameraX setPhysicalCameraId: " +
                if (canPhysical) "tersedia" else "TIDAK tersedia (butuh CameraX 1.4 ke atas)"
        )
        val phys = if (Build.VERSION.SDK_INT >= 28) mainCh.physicalCameraIds.toList() else emptyList()
        notes.appendLine("ID fisik di kamera utama: ${if (phys.isEmpty()) "-" else phys.joinToString(",")}")

        if (phys.size >= 2) {
            for (pid in phys) {
                val ch = try {
                    mgr.getCameraCharacteristics(pid)
                } catch (_: Exception) {
                    notes.appendLine("Fisik $pid: karakteristik tidak bisa dibaca aplikasi (dikunci sistem)")
                    continue
                }
                val eq = eqFocal(ch)
                if (eq == null) {
                    notes.appendLine("Fisik $pid: focal length tidak terbaca")
                    continue
                }
                val f = eq / mainEq
                val snapped = Math.round(f * 10f) / 10f
                val minFocus = ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                notes.appendLine("Fisik $pid: ${zl(snapped)}x · ${String.format(Locale.US, "%.0f", megapixels(ch))}MP")
                // kamera macro khusus: resolusi kecil, fokus sangat dekat (≥ 8 dioptri ≈ ≤ 12 cm)
                if (macro == null && canPhysical && minFocus >= 8f && megapixels(ch) <= 5.5f && f in .8f..2.6f) {
                    macro = LensInfo(pid, 1f, 1f, mainId)
                    continue
                }
                if (f in .85f..1.4f || megapixels(ch) < 1.5f || (f >= .85f && megapixels(ch) < 5f)) continue
                stops.add(snapped)
                // ultrawide yang benar-benar TIDAK terjangkau lewat zoom ratio → buka lensa fisiknya
                if (f < 1f && !uwByZoom && canPhysical &&
                    lenses.none { abs(it.factor - snapped) < .15f }
                ) {
                    lenses.add(LensInfo(pid, snapped, 5f, mainId))
                }
            }
        }

        // Kamera terpisah (ID sendiri di daftar CameraX). Dijalankan bila tidak ada logical camera,
        // atau bila logical camera sudah dicek tetapi ultrawide belum ditemukan (banyak HP Xiaomi/Redmi
        // menaruh ultrawide sebagai ID kamera terpisah).
        if (phys.size < 2 || (!uwByZoom && lenses.none { it.factor < .95f })) {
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
                val snapped = Math.round(f * 10f) / 10f
                val minFocus = ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
                notes.appendLine("Kamera terpisah id $id: ${zl(snapped)}x · ${String.format(Locale.US, "%.0f", megapixels(ch))}MP")
                if (macro == null && minFocus >= 8f && megapixels(ch) <= 5.5f && f in .8f..2.6f) {
                    macro = LensInfo(id, 1f, info.zoomState.value?.maxZoomRatio ?: 1f)
                    continue
                }
                if (f in .85f..1.4f || megapixels(ch) < 1.5f || (f >= .85f && megapixels(ch) < 5f)) continue
                if (lenses.none { abs(it.factor - snapped) < .15f }) {
                    lenses.add(LensInfo(id, snapped, info.zoomState.value?.maxZoomRatio ?: 1f))
                    stops.add(snapped)
                }
            }
        }
        val hasUw = uwByZoom || lenses.any { it.factor < .95f }
        if (!hasUw) {
            notes.appendLine(
                "Ultrawide TIDAK ditemukan: tidak lewat zoom <1x, tidak sebagai kamera terpisah, " +
                    "dan tidak sebagai lensa fisik yang bisa dibuka."
            )
        }
        LensPlan(lenses.sortedBy { it.factor }, stops.toList(), macro, notes.toString())
    } catch (e: Exception) {
        notes.appendLine("Deteksi lensa gagal: ${e.javaClass.simpleName}")
        empty.copy(note = notes.toString())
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
        val ids = mgr.cameraIdList
        sb.appendLine("DUMB ID RAW · Camera2 IDs: ${ids.size}")
        sb.appendLine("Daftar ID: ${ids.joinToString(",").ifEmpty { "-" }}")
        for (id in ids) {
            val ch = mgr.getCameraCharacteristics(id)
            val face = when (ch.get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_BACK -> "BACK"
                CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
                else -> "EXTERNAL/UNKNOWN"
            }
            val level = when (ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                else -> "UNKNOWN"
            }
            val zr = if (Build.VERSION.SDK_INT >= 30) ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) else null
            val phys = if (Build.VERSION.SDK_INT >= 28) ch.physicalCameraIds.toList() else emptyList()
            val caps = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
            val logical = Build.VERSION.SDK_INT >= 28 &&
                caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
            val focal = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.joinToString("/") { String.format(Locale.US, "%.2f", it) } ?: "-"
            val sensor = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            val pixels = ch.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
            val minFocus = ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
            val eq = eqFocal(ch)?.let { String.format(Locale.US, "%.1fmm", it) } ?: "?"
            sb.appendLine("ID=$id · $face · $level · eq=$eq · focal=$focal")
            sb.appendLine("  logicalMultiCamera=$logical · zoom=${zr?.lower ?: "-"}–${zr?.upper ?: "-"}")
            sb.appendLine("  sensor=${sensor?.width ?: "-"}x${sensor?.height ?: "-"}mm · pixels=${pixels?.width ?: "-"}x${pixels?.height ?: "-"} · minFocus=$minFocus")
            sb.appendLine("  physicalCameraIds=${if (phys.isEmpty()) "[]" else phys.joinToString(prefix = "[", postfix = "]")}")

            // ukuran JPEG terbesar yang diizinkan sistem ke aplikasi pihak ketiga
            try {
                val smap = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val mj = smap?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width.toLong() * it.height }
                sb.appendLine("  JPEG max normal=${mj?.let { "${it.width}x${it.height}" } ?: "-"}")
                if (Build.VERSION.SDK_INT >= 31) {
                    val mm = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
                        ?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width.toLong() * it.height }
                    sb.appendLine("  JPEG max sensor=${mm?.let { "${it.width}x${it.height}" } ?: "tidak diekspos"}")
                }
            } catch (_: Exception) {
                sb.appendLine("  JPEG max: tidak terbaca")
            }

            for (p in phys) {
                try {
                    val pc = mgr.getCameraCharacteristics(p)
                    val peq = eqFocal(pc)?.let { String.format(Locale.US, "%.1fmm", it) } ?: "?"
                    val pf = pc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                        ?.joinToString("/") { String.format(Locale.US, "%.2f", it) } ?: "-"
                    sb.appendLine("    PHYSICAL ID=$p · eq=$peq · focal=$pf · ${String.format(Locale.US, "%.1f", megapixels(pc))}MP")
                } catch (e: Exception) {
                    sb.appendLine("    PHYSICAL ID=$p · unreadable=${e.javaClass.simpleName}")
                }
            }
        }
    } catch (e: Exception) {
        sb.appendLine("DUMB ID gagal: ${e.javaClass.simpleName}: ${e.message}")
    }
    return sb.toString()
}

// ───────────────────────── Stabilizer & kualitas video ─────────────────────────

/**
 * (OIS didukung, EIS didukung).
 * Banyak HP melaporkan OIS hanya pada kamera FISIK di dalam logical camera, bukan pada ID logical-nya,
 * jadi bila logical tidak melapor OIS, semua kamera fisiknya ikut diperiksa.
 */
@OptIn(ExperimentalCamera2Interop::class)
private fun stabSupport(context: Context, camera: Camera): Pair<Boolean, Boolean> = try {
    val c2 = Camera2CameraInfo.from(camera.cameraInfo)
    var ois = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
        ?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true
    val eis = c2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
        ?.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true
    if (!ois && Build.VERSION.SDK_INT >= 28) {
        val mgr = context.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
        ois = mgr.getCameraCharacteristics(c2.cameraId).physicalCameraIds.any { pid ->
            try {
                mgr.getCameraCharacteristics(pid)
                    .get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
                    ?.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON) == true
            } catch (_: Exception) {
                false
            }
        }
    }
    ois to eis
} catch (_: Exception) {
    false to false
}

/** Kamera macro lewat mode AF MACRO (bila perangkat melaporkannya). */
@OptIn(ExperimentalCamera2Interop::class)
private fun afMacroSupported(camera: Camera): Boolean = try {
    Camera2CameraInfo.from(camera.cameraInfo)
        .getCameraCharacteristic(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
        ?.contains(CameraMetadata.CONTROL_AF_MODE_MACRO) == true
} catch (_: Exception) {
    false
}

/**
 * Semua opsi Camera2 diset sekali jalan (setCaptureRequestOptions menimpa yang lama).
 * OIS dan EIS sekarang berdiri sendiri (hybrid, seperti kamera bawaan HP): tidak lagi saling mematikan.
 * EIS lewat Camera2 hanya dipakai bila jalur CameraX (setVideoStabilizationEnabled) tidak tersedia;
 * kalau CameraX sudah mengatur EIS, kuncinya tidak ditimpa di sini supaya tidak bentrok.
 */
@OptIn(ExperimentalCamera2Interop::class)
private fun applyCameraOptions(camera: Camera, ois: Boolean, eisInterop: Boolean, macroAf: Boolean) {
    try {
        val b = CaptureRequestOptions.Builder()
        b.setCaptureRequestOption(
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
            if (ois) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
            else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF
        )
        if (eisInterop) {
            b.setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
            )
        }
        if (macroAf && afMacroSupported(camera)) {
            b.setCaptureRequestOption(
                CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_MACRO
            )
        }
        Camera2CameraControl.from(camera.cameraControl).setCaptureRequestOptions(b.build())
    } catch (_: Exception) {
    }
}

/** Satu set use case yang berhasil di-bind (stab = EIS lewat CameraX benar-benar dipasang). */
private class BoundSet(
    val cam: Camera,
    val image: ImageCapture,
    val video: VideoCapture<Recorder>,
    val stab: Boolean
)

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

/** Bitrate video target per kualitas (supaya hasil tidak dikompresi terlalu keras). */
private fun videoBitrate(q: String): Int = when (q) {
    "4K" -> 50_000_000
    "1080p" -> 20_000_000
    "720p" -> 10_000_000
    else -> 4_000_000
}

// ───────────────────────── Foto Live (3 detik, 30 fps, dengan suara) ─────────────────────────

/** Buffer cincin berisi ±5 detik frame (JPEG kecil, hingga 30 fps) dari ImageAnalysis. */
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

/** Perekam suara berjalan terus (cincin ±6 detik) selama LIVE aktif, supaya suara sebelum jepret ikut terekam. */
private class AudioRing {
    private val rate = 44100
    private val buf = ShortArray(rate * 6)
    private var written = 0L
    private var t0Ns = 0L
    @Volatile private var running = false
    @Volatile private var gen = 0

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.CAMCORDER, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, min * 2
            )
        } catch (_: Throwable) {
            return
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return
        }
        gen += 1
        val my = gen
        running = true
        Thread {
            val tmp = ShortArray(2048)
            try {
                rec.startRecording()
                synchronized(this) {
                    written = 0L
                    t0Ns = System.nanoTime()
                }
                while (running && gen == my) {
                    val n = rec.read(tmp, 0, tmp.size)
                    if (n > 0) {
                        synchronized(this) {
                            for (i in 0 until n) buf[((written + i) % buf.size).toInt()] = tmp[i]
                            written += n
                        }
                    }
                }
            } catch (_: Throwable) {
            } finally {
                try { rec.stop() } catch (_: Throwable) {}
                rec.release()
            }
        }.also { it.isDaemon = true }.start()
    }

    fun stop() {
        running = false
    }

    /** Potongan PCM antara dua waktu (nanodetik, jam System.nanoTime); null bila terlalu pendek. */
    fun slice(fromNs: Long, toNs: Long): ShortArray? = synchronized(this) {
        val oldest = max(0L, written - buf.size)
        val s = max(oldest, (fromNs - t0Ns) * rate / 1_000_000_000L)
        val e = min(written, (toNs - t0Ns) * rate / 1_000_000_000L)
        if (e - s < rate / 4) return null
        ShortArray((e - s).toInt()) { buf[((s + it) % buf.size).toInt()] }
    }
}

private class AacResult(
    val format: MediaFormat,
    val samples: List<Pair<ByteArray, MediaCodec.BufferInfo>>
)

private fun encodeAac(pcm: ShortArray, rate: Int): AacResult? {
    var codec: MediaCodec? = null
    try {
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec = enc
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        val out = ArrayList<Pair<ByteArray, MediaCodec.BufferInfo>>()
        var outFmt: MediaFormat? = null
        val info = MediaCodec.BufferInfo()
        var pos = 0
        var inDone = false
        var outDone = false
        while (!outDone) {
            if (!inDone) {
                val ii = enc.dequeueInputBuffer(10_000)
                if (ii >= 0) {
                    val ib = enc.getInputBuffer(ii)
                    if (ib != null) {
                        ib.clear()
                        ib.order(ByteOrder.LITTLE_ENDIAN)
                        val n = min(pcm.size - pos, ib.capacity() / 2)
                        val pts = pos * 1_000_000L / rate
                        if (n <= 0) {
                            enc.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            for (i in 0 until n) ib.putShort(pcm[pos + i])
                            enc.queueInputBuffer(ii, 0, n * 2, pts, 0)
                            pos += n
                        }
                    }
                }
            }
            val oi = enc.dequeueOutputBuffer(info, 10_000)
            if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                outFmt = enc.outputFormat
            } else if (oi >= 0) {
                val b = enc.getOutputBuffer(oi)
                if (b != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                    b.position(info.offset)
                    b.limit(info.offset + info.size)
                    val bytes = ByteArray(info.size)
                    b.get(bytes)
                    val bi = MediaCodec.BufferInfo()
                    bi.set(0, bytes.size, info.presentationTimeUs, info.flags)
                    out.add(bytes to bi)
                }
                enc.releaseOutputBuffer(oi, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
            }
        }
        val f = outFmt ?: return null
        return AacResult(f, out)
    } catch (_: Throwable) {
        return null
    } finally {
        try { codec?.stop() } catch (_: Exception) {}
        try { codec?.release() } catch (_: Exception) {}
    }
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

/**
 * Encode frame jadi MP4. Timestamp frame diambil dari waktu asli (bukan dianggap mulus 30 fps),
 * jadi kecepatan putar tetap benar walau ada frame yang terlewat. Bila `audio` ada, track suara ikut ditulis.
 */
private fun encodeFramesToMp4(
    frames: List<FrameRing.Frame>, w: Int, h: Int, rotation: Int, out: File,
    corrections: List<Pair<Float, Float>>? = null,
    audio: AacResult? = null
): Boolean {
    var codec: MediaCodec? = null
    var muxer: MediaMuxer? = null
    var started = false
    try {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000)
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
        val t0 = frames.first().tNs
        fun ptsOf(i: Int): Long =
            if (i < frames.size) (frames[i].tNs - t0) / 1000L
            else (frames.last().tNs - t0) / 1000L + frameUs

        var track = -1
        var aTrack = -1
        var idx = 0
        var inDone = false
        var outDone = false
        while (!outDone) {
            if (!inDone) {
                val ii = enc.dequeueInputBuffer(10_000)
                if (ii >= 0) {
                    if (idx >= frames.size) {
                        enc.queueInputBuffer(ii, 0, 0, ptsOf(idx), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inDone = true
                    } else {
                        val jpg = frames[idx].jpeg
                        val bmp = BitmapFactory.decodeByteArray(jpg, 0, jpg.size)
                        val img = enc.getInputImage(ii)
                        val shift = corrections?.getOrNull(idx)
                        val use = if (bmp != null && shift != null && bmp.width == w && bmp.height == h) {
                            try {
                                stabilizedFrame(bmp, shift)
                            } catch (_: Throwable) {
                                bmp
                            }
                        } else bmp
                        if (use != null && img != null && use.width == w && use.height == h) fillYuv(img, use)
                        if (use !== bmp) use?.recycle()
                        bmp?.recycle()
                        enc.queueInputBuffer(ii, 0, w * h * 3 / 2, ptsOf(idx), 0)
                        idx++
                    }
                }
            }
            val oi = enc.dequeueOutputBuffer(info, 10_000)
            if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = mux.addTrack(enc.outputFormat)
                if (audio != null) aTrack = mux.addTrack(audio.format)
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
        if (started && audio != null && aTrack >= 0) {
            for ((bytes, bi) in audio.samples) {
                mux.writeSampleData(aTrack, ByteBuffer.wrap(bytes), bi)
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

// ───────────────────────── Performa perangkat ─────────────────────────

private enum class PerfTier { LOW, MID, HIGH }

/** Perkiraan kelas perangkat dari RAM/heap dan jumlah core; bisa ditimpa manual di Pengaturan. */
private fun detectPerfTier(context: Context): PerfTier = try {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
    val mem = am.memoryClass
    val cores = Runtime.getRuntime().availableProcessors()
    when {
        am.isLowRamDevice || mem <= 192 -> PerfTier.LOW
        mem >= 384 && cores >= 8 && Build.VERSION.SDK_INT >= 31 -> PerfTier.HIGH
        else -> PerfTier.MID
    }
} catch (_: Exception) {
    PerfTier.MID
}

// ───────────────────────── Foto: decode aman memori, align, stacking ─────────────────────────

/** Hasil jepretan dalam memori (JPEG mentah + info rotasi/crop dari CameraX). */
private class CapturedPhoto(val jpeg: ByteArray, val rotation: Int, val crop: Rect)

private fun captureOf(img: ImageProxy): CapturedPhoto? = try {
    val buf = img.planes[0].buffer
    val bytes = ByteArray(buf.remaining())
    buf.get(bytes)
    CapturedPhoto(bytes, img.imageInfo.rotationDegrees, Rect(img.cropRect))
} catch (_: Exception) {
    null
}

/** Apakah JPEG hasil jepretan utuh (tanpa crop dari CameraX)? Bila ya dan tanpa filter, file bisa disimpan apa adanya. */
private fun isFullFrame(p: CapturedPhoto): Boolean {
    val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(p.jpeg, 0, p.jpeg.size, b)
    if (b.outWidth <= 0 || b.outHeight <= 0) return false
    val cr = p.crop
    return cr.width() <= 0 || cr.height() <= 0 || (cr.width() >= b.outWidth && cr.height() >= b.outHeight)
}

/** Simpan orientasi lewat EXIF (tanpa decode ulang), supaya foto resolusi penuh tidak perlu diproses jadi Bitmap. */
private fun fixOrientation(context: Context, p: CapturedPhoto): ByteArray {
    if (p.rotation == 0) return p.jpeg
    val tmp = File.createTempFile("luma_raw", ".jpg", context.cacheDir)
    return try {
        tmp.writeBytes(p.jpeg)
        val ex = android.media.ExifInterface(tmp.absolutePath)
        val cur = ex.getAttributeInt(
            android.media.ExifInterface.TAG_ORIENTATION,
            android.media.ExifInterface.ORIENTATION_UNDEFINED
        )
        if (cur == android.media.ExifInterface.ORIENTATION_UNDEFINED ||
            cur == android.media.ExifInterface.ORIENTATION_NORMAL
        ) {
            val o = when (p.rotation) {
                90 -> android.media.ExifInterface.ORIENTATION_ROTATE_90
                180 -> android.media.ExifInterface.ORIENTATION_ROTATE_180
                270 -> android.media.ExifInterface.ORIENTATION_ROTATE_270
                else -> android.media.ExifInterface.ORIENTATION_NORMAL
            }
            ex.setAttribute(android.media.ExifInterface.TAG_ORIENTATION, o.toString())
            ex.saveAttributes()
            tmp.readBytes()
        } else p.jpeg
    } catch (_: Throwable) {
        p.jpeg
    } finally {
        tmp.delete()
    }
}

/** Thumbnail kecil untuk kotak galeri (decode berskala, ringan di memori). */
private fun thumbOf(p: CapturedPhoto): Bitmap? {
    val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(p.jpeg, 0, p.jpeg.size, b)
    if (b.outWidth <= 0 || b.outHeight <= 0) return null
    var s = 1
    while (max(b.outWidth, b.outHeight) / s > 640) s *= 2
    val bmp = BitmapFactory.decodeByteArray(
        p.jpeg, 0, p.jpeg.size, BitmapFactory.Options().apply { inSampleSize = s }
    ) ?: return null
    if (p.rotation == 0) return bmp
    val rotated = Bitmap.createBitmap(
        bmp, 0, 0, bmp.width, bmp.height,
        Matrix().apply { postRotate(p.rotation.toFloat()) }, true
    )
    if (rotated !== bmp) bmp.recycle()
    return rotated
}

/** Decode JPEG dengan batas jumlah piksel (agar sensor 50–200 MP tidak membuat HP entry kehabisan memori). */
private fun decodeCaptured(p: CapturedPhoto, maxPixels: Long): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(p.jpeg, 0, p.jpeg.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while ((bounds.outWidth.toLong() / sample) * (bounds.outHeight.toLong() / sample) > maxPixels) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    var bmp = BitmapFactory.decodeByteArray(p.jpeg, 0, p.jpeg.size, opts) ?: return null

    val cr = p.crop
    val fullFrame = cr.width() <= 0 || cr.height() <= 0 ||
        (cr.width() >= bounds.outWidth && cr.height() >= bounds.outHeight)
    if (!fullFrame) {
        val l = (cr.left / sample).coerceIn(0, bmp.width - 1)
        val t = (cr.top / sample).coerceIn(0, bmp.height - 1)
        val cw = (cr.width() / sample).coerceIn(1, bmp.width - l)
        val ch = (cr.height() / sample).coerceIn(1, bmp.height - t)
        val cropped = Bitmap.createBitmap(bmp, l, t, cw, ch)
        if (cropped !== bmp) bmp.recycle()
        bmp = cropped
    }
    if (p.rotation != 0) {
        val m = Matrix().apply { postRotate(p.rotation.toFloat()) }
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        if (rotated !== bmp) bmp.recycle()
        bmp = rotated
    }
    return bmp
}

private fun renderLook(source: Bitmap, matrix: ColorMatrix): Bitmap {
    val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { colorFilter = ColorMatrixColorFilter(matrix) }
    AndroidCanvas(out).drawBitmap(source, 0f, 0f, paint)
    return out
}

private class Gray(val w: Int, val h: Int, val d: ByteArray)

private fun grayOf(b: Bitmap, tw: Int): Gray {
    val th = max(8, Math.round(tw.toFloat() * b.height / b.width))
    val s = Bitmap.createScaledBitmap(b, tw, th, true)
    val px = IntArray(tw * th)
    s.getPixels(px, 0, tw, 0, 0, tw, th)
    if (s !== b) s.recycle()
    val d = ByteArray(tw * th)
    for (i in px.indices) {
        val c = px[i]
        d[i] = ((((c shr 16) and 255) * 77 + ((c shr 8) and 255) * 150 + (c and 255) * 29) shr 8).toByte()
    }
    return Gray(tw, th, d)
}

/**
 * Cari geseran (dx, dy) sehingga cur(x+dx, y+dy) ≈ ref(x, y), di sekitar tebakan (dx0, dy0) ± r.
 * Hanya membandingkan area tengah gambar supaya tepi/objek bergerak tidak mengganggu.
 */
private fun searchShift(ref: Gray, cur: Gray, dx0: Int, dy0: Int, r: Int, stride: Int): Pair<Int, Int> {
    val w = ref.w
    val h = ref.h
    var best = Long.MAX_VALUE
    var bx = dx0
    var by = dy0
    for (dy in dy0 - r..dy0 + r) {
        for (dx in dx0 - r..dx0 + r) {
            val x0 = max(w / 4, -dx)
            val x1 = min(w * 3 / 4, w - dx)
            val y0 = max(h / 4, -dy)
            val y1 = min(h * 3 / 4, h - dy)
            if (x1 <= x0 || y1 <= y0) continue
            var sad = 0L
            var cnt = 0
            var y = y0
            while (y < y1) {
                val ro = y * w
                val co = (y + dy) * w + dx
                var x = x0
                while (x < x1) {
                    sad += abs((ref.d[ro + x].toInt() and 255) - (cur.d[co + x].toInt() and 255))
                    cnt++
                    x += stride
                }
                y += stride
            }
            if (cnt == 0) continue
            val score = sad * 1024L / cnt
            if (score < best) {
                best = score
                bx = dx
                by = dy
            }
        }
    }
    return bx to by
}

/** Geseran cur terhadap ref dalam piksel resolusi penuh (kasar → halus, 3 tingkat). */
private fun alignShift(ref: Bitmap, cur: Bitmap): Pair<Float, Float> {
    val levels = intArrayOf(96, 384, 1152)
    val radius = intArrayOf(5, 5, 4)
    val stride = intArrayOf(1, 2, 3)
    var dx = 0
    var dy = 0
    var prevW = 0
    for (i in levels.indices) {
        val tw = levels[i]
        if (tw > ref.width) break
        val a = grayOf(ref, tw)
        val b = grayOf(cur, tw)
        if (prevW > 0) {
            dx = dx * tw / prevW
            dy = dy * tw / prevW
        }
        val s = searchShift(a, b, dx, dy, radius[i], stride[i])
        dx = s.first
        dy = s.second
        prevW = tw
    }
    if (prevW == 0) return 0f to 0f
    val k = ref.width.toFloat() / prevW
    return dx * k to dy * k
}

/** Mode malam: rata-rata beberapa frame yang sudah diselaraskan (noise turun), lalu cerahkan. */
private fun stackNight(frames: List<Bitmap>, strength: Float): Bitmap {
    val ref = frames[frames.size / 2]
    val w = ref.width
    val h = ref.height
    val acc = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = AndroidCanvas(acc)
    c.drawBitmap(ref, 0f, 0f, null)
    var n = 1
    for (f in frames) {
        if (f === ref || f.width != w || f.height != h) continue
        n++
        val (dx, dy) = try {
            alignShift(ref, f)
        } catch (_: Exception) {
            0f to 0f
        }
        // rata-rata berjalan: frame ke-n dicampur dengan bobot 1/n
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = max(1, 255 / n) }
        c.save()
        c.translate(-dx, -dy)
        c.drawBitmap(f, 0f, 0f, p)
        c.restore()
    }
    val gain = 1.2f + .6f * strength
    val lift = 6f + 10f * strength
    val cm = ColorMatrix(
        floatArrayOf(
            gain, 0f, 0f, 0f, lift,
            0f, gain, 0f, 0f, lift,
            0f, 0f, gain, 0f, lift,
            0f, 0f, 0f, 1f, 0f
        )
    )
    cm.postConcat(ColorMatrix().apply { setSaturation(1.08f) })
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    AndroidCanvas(out).drawBitmap(acc, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(cm) })
    acc.recycle()
    return out
}

// ───────────────────────── Stabilisasi digital untuk Foto Live ─────────────────────────

private const val STAB_ZOOM = 1.07f

/**
 * Meredam getaran tangan pada klip foto live: gerakan antar-frame diukur, jalurnya dihaluskan,
 * lalu tiap frame digeser sebesar selisihnya (dengan crop 7% supaya tepi tidak terlihat).
 * Hasil: daftar koreksi (px pada resolusi frame) untuk tiap frame.
 */
private fun stabilizationPath(frames: List<FrameRing.Frame>, frameW: Int, frameH: Int): List<Pair<Float, Float>> {
    val n = frames.size
    val zero = List(n) { 0f to 0f }
    if (n < 4) return zero
    val coarse = ArrayList<Gray>(n)
    val fine = ArrayList<Gray>(n)
    for (f in frames) {
        val o = BitmapFactory.Options().apply { inSampleSize = 2 }
        val b = BitmapFactory.decodeByteArray(f.jpeg, 0, f.jpeg.size, o) ?: return zero
        coarse.add(grayOf(b, 90))
        fine.add(grayOf(b, 180))
        b.recycle()
    }
    val px = FloatArray(n)
    val py = FloatArray(n)
    for (i in 1 until n) {
        val c = searchShift(coarse[i - 1], coarse[i], 0, 0, 6, 1)
        val f = searchShift(fine[i - 1], fine[i], c.first * 2, c.second * 2, 2, 1)
        px[i] = px[i - 1] + f.first
        py[i] = py[i - 1] + f.second
    }
    val k = frameW / 180f
    val limit = (STAB_ZOOM - 1f) / 2f * min(frameW, frameH) * .9f
    val win = 12   // jendela penghalusan (frame); lebih besar karena sekarang 30 fps
    return List(n) { i ->
        val a = max(0, i - win)
        val b = min(n - 1, i + win)
        var sx = 0f
        var sy = 0f
        for (j in a..b) {
            sx += px[j]
            sy += py[j]
        }
        val cnt = (b - a + 1).toFloat()
        val dx = (sx / cnt - px[i]) * k
        val dy = (sy / cnt - py[i]) * k
        dx.coerceIn(-limit, limit) to dy.coerceIn(-limit, limit)
    }
}

private fun stabilizedFrame(src: Bitmap, shift: Pair<Float, Float>): Bitmap {
    val w = src.width
    val h = src.height
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val m = Matrix()
    m.postTranslate(-w / 2f, -h / 2f)
    m.postScale(STAB_ZOOM, STAB_ZOOM)
    m.postTranslate(w / 2f + shift.first, h / 2f + shift.second)
    AndroidCanvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
    return out
}

// ───────────────────────── Blur kedalaman (dipakai Portrait sebagai cadangan) ─────────────────────────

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

/**
 * Portrait: orang dipisahkan dari latar memakai ML Kit Selfie Segmentation, latar di-blur sesuai bukaan (ap).
 * Bila tidak ada orang yang terdeteksi (atau segmentasi gagal) → jatuh ke blur titik-fokus.
 * Harus dipanggil dari thread latar (menunggu hasil ML Kit).
 */
private fun portraitBlur(src: Bitmap, fx: Float, fy: Float, ap: Int): Bitmap {
    try {
        val w = src.width
        val h = src.height
        val longSide = max(w, h)
        val sc = if (longSide > 1024) 1024f / longSide else 1f
        val small = if (sc < 1f) {
            Bitmap.createScaledBitmap(src, max(2, (w * sc).toInt()), max(2, (h * sc).toInt()), true)
        } else src

        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .enableRawSizeMask()
            .build()
        val segmenter = Segmentation.getClient(options)
        val mask = try {
            Tasks.await(segmenter.process(InputImage.fromBitmap(small, 0)))
        } finally {
            segmenter.close()
        }

        val mw = mask.width
        val mh = mask.height
        val buf = mask.buffer
        buf.rewind()
        val alpha = ByteArray(mw * mh)
        var fg = 0
        for (i in alpha.indices) {
            val conf = buf.float
            val t = ((conf - .35f) / .30f).coerceIn(0f, 1f)
            val s = t * t * (3f - 2f * t)          // tepi lembut
            alpha[i] = (s * 255f).toInt().toByte()
            if (s > .5f) fg++
        }
        if (small !== src) small.recycle()
        if (fg < alpha.size * .02f) return cinematicBlur(src, fx, fy, ap)

        val mb = Bitmap.createBitmap(mw, mh, Bitmap.Config.ALPHA_8)
        mb.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(alpha))

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = AndroidCanvas(out)
        val div = when (ap) {
            0 -> 30
            1 -> 22
            else -> 14
        }
        val tiny = Bitmap.createScaledBitmap(src, max(2, w / div), max(2, h / div), true)
        c.drawBitmap(tiny, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        tiny.recycle()

        val layer = c.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), null)
        c.drawBitmap(src, 0f, 0f, null)
        val maskPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        c.drawBitmap(mb, null, Rect(0, 0, w, h), maskPaint)
        c.restoreToCount(layer)
        mb.recycle()
        return out
    } catch (_: Throwable) {
        return cinematicBlur(src, fx, fy, ap)
    }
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

@OptIn(ExperimentalCamera2Interop::class)
@Composable
private fun LumaCameraApp() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    val executor = remember { ContextCompat.getMainExecutor(context) }
    val analysisExecutor = remember { java.util.concurrent.Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { analysisExecutor.shutdown() } }
    val ring = remember { FrameRing() }
    val audioRing = remember { AudioRing() }
    val prefs = remember { context.getSharedPreferences("luma_settings", 0) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current

    // Pemantau AE (auto exposure): dipakai flash ala iPhone untuk menunggu exposure stabil sebelum jepret
    val aeSettled = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val aeCallback = remember {
        object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(
                session: CameraCaptureSession,
                request: CaptureRequest,
                result: TotalCaptureResult
            ) {
                val s = result.get(CaptureResult.CONTROL_AE_STATE)
                aeSettled.set(
                    s == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                        s == CaptureResult.CONTROL_AE_STATE_LOCKED
                )
            }
        }
    }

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

    // LUMA Device Check: tampil sekali setelah welcome (flag di LumaPrefs), dan bisa diulang dari Settings
    var deviceChecked by remember { mutableStateOf(LumaPrefs.isCheckDone(context)) }
    var rescanOpen by remember { mutableStateOf(false) }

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
    var topShowLive by remember { mutableStateOf(prefs.getBoolean("top_live", true)) }
    var topShowFlash by remember { mutableStateOf(prefs.getBoolean("top_flash", true)) }
    var topShowFilter by remember { mutableStateOf(prefs.getBoolean("top_filter", false)) }
    var topShowPalette by remember { mutableStateOf(prefs.getBoolean("top_palette", false)) }
    var zoomSliderOpen by remember { mutableStateOf(false) }
    var livePhotoClip by remember { mutableStateOf(false) }
    var liveSupported by remember { mutableStateOf(true) }
    var focusLocked by remember { mutableStateOf(false) }
    var lastFocusPoint by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    // Kotak fokus kuning: posisi ketukan (px, koordinat preview) + penghitung agar animasi diulang tiap ketukan
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusKey by remember { mutableIntStateOf(0) }

    var timerSec by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(0) }
    var timerActive by remember { mutableStateOf(false) }

    var zoom by remember { mutableFloatStateOf(1f) }          // zoom tampilan (1x = kamera utama)
    var zoomByTap by remember { mutableStateOf(false) }
    var exposure by remember { mutableIntStateOf(0) }
    var ratio by remember { mutableStateOf("3:4") }
    var quality by remember { mutableStateOf("1080p") }
    var qualityPicked by remember { mutableStateOf(false) }   // false = otomatis pakai kualitas video tertinggi
    var videoQualities by remember { mutableStateOf(listOf("1080p", "720p")) }
    var filter by remember { mutableStateOf(PhotoFilter.ORIGINAL) }

    // Color palette ala iPhone: gaya + Tone + Warmth (disimpan, dipulihkan saat aplikasi dibuka lagi)
    var pStyle by remember {
        mutableStateOf(
            runCatching { PhotoStyle.valueOf(prefs.getString("p_style", "STANDARD") ?: "STANDARD") }
                .getOrDefault(PhotoStyle.STANDARD)
        )
    }
    var pTone by remember { mutableFloatStateOf(prefs.getFloat("p_tone", 0f)) }
    var pWarmth by remember { mutableFloatStateOf(prefs.getFloat("p_warmth", 0f)) }
    val palette = ColorPalette(pStyle, pTone, pWarmth)
    LaunchedEffect(pStyle, pTone, pWarmth) {
        delay(400)
        prefs.edit()
            .putString("p_style", pStyle.name)
            .putFloat("p_tone", pTone)
            .putFloat("p_warmth", pWarmth)
            .apply()
    }
    var perfMode by remember { mutableStateOf(prefs.getString("perf_mode", "auto") ?: "auto") }
    val tier = remember(perfMode) {
        when (perfMode) {
            "low" -> PerfTier.LOW
            "high" -> PerfTier.HIGH
            else -> detectPerfTier(context)
        }
    }
    var macroOn by remember { mutableStateOf(false) }
    var macroUsesCam by remember { mutableStateOf(false) }   // true = buka kamera macro khusus
    var macroLens by remember { mutableStateOf<LensInfo?>(null) }
    var busy by remember { mutableStateOf(false) }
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
    // jalur EIS yang benar-benar aktif: "-" (tidak ada), "CameraX" (setVideoStabilizationEnabled), "Camera2" (interop)
    var eisPath by remember { mutableStateOf("-") }

    var apertureIdx by remember { mutableIntStateOf(1) }
    var focusFrac by remember { mutableStateOf(.5f to .5f) }
    var liveFrame by remember { mutableStateOf<Bitmap?>(null) }

    // Multi-lens
    var backLenses by remember { mutableStateOf<List<LensInfo>>(emptyList()) }
    var opticalStops by remember { mutableStateOf<List<Float>>(emptyList()) }
    var lensNote by remember { mutableStateOf("") }
    var lensesDetected by remember { mutableStateOf(false) }
    var currentLensId by remember { mutableStateOf<String?>(null) }
    var switching by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<Bitmap?>(null) }
    var snapshotShow by remember { mutableStateOf(false) }

    // Perekam suara Foto Live: hanya jalan saat LIVE aktif, bukan sedang video, dan aplikasi terlihat
    DisposableEffect(livePhotoClip, audioGranted, isRecording, mode, lifecycle) {
        val want = livePhotoClip && audioGranted && !isRecording && mode != ShootMode.VIDEO
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_STOP) audioRing.stop()
            else if (e == Lifecycle.Event.ON_START && want) audioRing.start()
        }
        lifecycle.lifecycle.addObserver(obs)
        if (want) audioRing.start() else audioRing.stop()
        onDispose {
            lifecycle.lifecycle.removeObserver(obs)
            audioRing.stop()
        }
    }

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
    val userMin = if (multiLens) backLenses.minOf { it.factor * it.minZoom } else minZoom
    val userMax = if (multiLens) {
        backLenses.maxOf { it.factor * it.maxZoom }.coerceAtMost(20f)
    } else maxZoom

    // Zoom halus: pegas lembut untuk tap, respons cepat untuk pinch.
    // PENTING: nilai `zoom` dan `zoomAnim` TIDAK dibaca di body composable ini. Kalau dibaca di sini, seluruh
    // UI di-recompose tiap frame selama zoom (penyebab zoom berat di HP entry-mid). Sekarang hanya
    // ZoomStops (komposabel kecil) dan efek di bawah yang membacanya.
    val zoomAnim = remember { Animatable(1f) }
    LaunchedEffect(userMin, userMax) {
        snapshotFlow { zoom }.collectLatest { z ->
            val t = z.coerceIn(userMin, userMax.coerceAtLeast(userMin))
            zoomAnim.animateTo(
                t,
                if (zoomByTap) spring(dampingRatio = 1f, stiffness = 140f)
                else spring(dampingRatio = 1f, stiffness = 900f)
            )
        }
    }

    // Saat menyetel Filter/Palette/Exposure/Styles, preview harus jernih supaya perubahan warna terlihat langsung
    val liveAdjust = menuOpen && menuPage != "main"

    val blurR by animateDpAsState(
        0.dp, tween(350), label = "blur"
    )
    val dimA by animateFloatAsState(
        if (menuOpen && !liveAdjust) .18f else 0f, tween(300), label = "dim"
    )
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

    // Flash ala iPhone (kamera belakang): pre-flash lewat torch sampai exposure stabil → jepret → flash langsung mati.
    // Karena itu ON dan AUTO sama-sama ditangani aplikasi (torch) selama "Flash kilat" aktif, bukan oleh CameraX.
    fun imageFlash(): Int =
        if (facing != CameraSelector.LENS_FACING_BACK) ImageCapture.FLASH_MODE_OFF
        else when (flashMode) {
            FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
            FlashMode.AUTO -> if (fastFlash) ImageCapture.FLASH_MODE_OFF else ImageCapture.FLASH_MODE_AUTO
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

    // Tombol LIVE: minta izin mikrofon bila belum ada supaya Foto Live punya suara
    fun toggleLive() {
        if (!liveSupported) {
            status = tr("LIVE TIDAK DIDUKUNG", "LIVE NOT SUPPORTED")
            return
        }
        livePhotoClip = !livePhotoClip
        if (livePhotoClip && !audioGranted) {
            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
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
                }
                .build()
            active.cameraControl.startFocusAndMetering(action)
            focusLocked = lock
            lastFocusPoint = x to y
            // tampilkan kotak kuning di titik ketukan (animasi diulang tiap ketukan lewat focusKey)
            focusPoint = Offset(x, y)
            focusKey++
        } catch (_: Exception) {
            status = "FOCUS UNAVAILABLE"
        }
    }

    /**
     * Macro, urutan prioritas:
     * 1) ultrawide (biasanya fokus sangat dekat) di-crop sedikit → bidikan close-up,
     * 2) kamera macro khusus bila ada, 3) mode AF MACRO pada kamera utama bila dilaporkan perangkat.
     */
    fun toggleMacro() {
        if (facing != CameraSelector.LENS_FACING_BACK) {
            status = tr("MACRO HANYA DI KAMERA BELAKANG", "MACRO: REAR CAMERA ONLY")
            return
        }
        if (macroOn) {
            macroOn = false
            macroUsesCam = false
            zoomByTap = true
            zoom = 1f
            currentLensId = mainLens?.id
            status = "MACRO OFF"
            return
        }
        val uwFactor = userMin
        val hasUw = uwFactor < .95f
        val af = camera?.let { afMacroSupported(it) } == true
        when {
            hasUw -> {
                macroOn = true
                zoomByTap = true
                zoom = (uwFactor * 1.8f).coerceIn(uwFactor, .95f)
                status = "MACRO ON · ${tr("DEKATKAN KE OBJEK", "MOVE CLOSER")}"
            }
            macroLens != null -> {
                macroOn = true
                macroUsesCam = true
                zoomByTap = true
                zoom = 1f
                status = "MACRO ON · ${tr("DEKATKAN KE OBJEK", "MOVE CLOSER")}"
            }
            af -> {
                macroOn = true
                status = "MACRO ON"
            }
            else -> status = tr(
                "MACRO TIDAK DIDUKUNG DI PERANGKAT INI", "MACRO NOT SUPPORTED ON THIS DEVICE"
            )
        }
    }

    fun bindCamera() {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val macroCam = if (macroOn && macroUsesCam && facing == CameraSelector.LENS_FACING_BACK) macroLens else null
            val multi = facing == CameraSelector.LENS_FACING_BACK && (backLenses.size >= 2 || macroCam != null)
            val lens = when {
                macroCam != null -> macroCam
                multi -> backLenses.firstOrNull { it.id == currentLensId }
                    ?: backLenses.minByOrNull { abs(it.factor - 1f) }
                else -> null
            }
            // EIS lewat CameraX hanya dipasang saat mode VIDEO (preview ikut sedikit ter-crop oleh EIS).
            // Saat EIS aktif, analisis Foto Live dilepas supaya kombinasi use case tidak ditolak perangkat.
            val wantStab = eisOn && mode == ShootMode.VIDEO
            val wantAnalysis = livePhotoClip && liveSupported && !wantStab
            try {
                val provider = future.get()
                val selector = buildSelector(facing, lens)

                // hiRes = izinkan mode resolusi maksimum sensor (CameraX 1.4+); gagal → dicoba tanpa itu
                fun attempt(stab: Boolean, hiRes: Boolean): BoundSet {
                    val previewBuilder = Preview.Builder()
                    try {
                        Camera2Interop.Extender(previewBuilder).setSessionCaptureCallback(aeCallback)
                    } catch (_: Throwable) {
                    }
                    val preview = previewBuilder.build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    // Foto: resolusi tertinggi yang diizinkan perangkat pada rasio terpilih
                    val resolution = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(
                            if (ratio == "9:16") AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                            else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                        )
                        .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                        .apply {
                            if (hiRes) {
                                setAllowedResolutionMode(
                                    ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE
                                )
                            }
                        }
                        .build()

                    val image = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setResolutionSelector(resolution)
                        .setJpegQuality(100)
                        .setFlashMode(imageFlash())
                        .build()

                    // Video: kualitas terpilih (default tertinggi) dengan bitrate tinggi
                    val recorder = Recorder.Builder()
                        .setQualitySelector(
                            QualitySelector.from(
                                qualityOf(quality),
                                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                            )
                        )
                        .setTargetVideoEncodingBitRate(videoBitrate(quality))
                        .build()
                    val videoBuilder = VideoCapture.Builder(recorder)
                    val stabApplied = stab && setBoolSafe(videoBuilder, "setVideoStabilizationEnabled", true)
                    val video = videoBuilder.build()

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

                    val cam = if (analysis != null) {
                        provider.bindToLifecycle(lifecycle, selector, preview, image, video, analysis)
                    } else {
                        provider.bindToLifecycle(lifecycle, selector, preview, image, video)
                    }
                    return BoundSet(cam, image, video, stabApplied)
                }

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

                // Urutan percobaan: (EIS CameraX + resolusi maksimum) → turun bertahap bila perangkat menolak.
                val combos = if (wantStab) {
                    listOf(true to true, true to false, false to true, false to false)
                } else {
                    listOf(false to true, false to false)
                }
                var lastErr: Exception? = null
                var bs: BoundSet? = null
                for ((s, hi) in combos) {
                    try {
                        bs = attempt(s, hi)
                        break
                    } catch (e: Exception) {
                        lastErr = e
                    }
                }
                val finalSet = bs ?: throw (lastErr ?: IllegalStateException("bind gagal"))
                val bound = finalSet.cam

                camera = bound
                capture = finalSet.image
                videoCapture = finalSet.video

                // kualitas video yang benar-benar didukung perangkat; otomatis pilih yang tertinggi
                val sq = try {
                    QualitySelector.getSupportedQualities(bound.cameraInfo).mapNotNull { qualityLabel(it) }
                } catch (_: Exception) {
                    emptyList()
                }
                if (sq.isNotEmpty()) {
                    val order = listOf("4K", "1080p", "720p", "480p")
                    val sorted = sq.sortedBy { order.indexOf(it) }
                    videoQualities = sorted
                    if (!qualityPicked || quality !in sorted) quality = sorted.first()
                }

                val (o, e) = stabSupport(context, bound)
                oisSupported = o
                eisSupported = e
                eisPath = when {
                    !e -> "-"
                    finalSet.stab -> "CameraX"
                    else -> "Camera2"
                }

                val zs = bound.cameraInfo.zoomState.value
                val minZ = zs?.minZoomRatio ?: 1f
                val maxZ = zs?.maxZoomRatio ?: 1f
                if (facing == CameraSelector.LENS_FACING_BACK && minZ < .95f && macroCam == null &&
                    (lens == null || abs(lens.factor - 1f) < .05f)
                ) {
                    val uw = (Math.round(minZ * 10f) / 10f).coerceAtLeast(.5f)
                    if (opticalStops.none { abs(it - uw) < .05f }) opticalStops = (opticalStops + uw).sorted()
                    if (lens != null && lens.minZoom > minZ + .01f) {
                        backLenses = backLenses.map { if (it.id == lens.id) it.copy(minZoom = minZ) else it }
                    }
                }
                val zNow = zoomAnim.value
                val camZoom = if (lens != null) zNow / lens.factor else zNow
                bound.cameraControl.setZoomRatio(camZoom.coerceIn(minZ, maxZ))

                torch = false
                bound.cameraControl.enableTorch(false)
                exposure = 0
                focusLocked = false
                focusPoint = null
                status = ""
                if (!snapshotShow) switching = false
            } catch (e: Exception) {
                camera = null
                capture = null
                videoCapture = null
                switching = false
                snapshotShow = false
                if (quality == "4K") {
                    // 4K ditolak kombinasi use case ini → turun ke 1080p, efek bind akan jalan ulang otomatis
                    quality = "1080p"
                    qualityPicked = true
                    status = tr("4K TIDAK BISA DIPAKAI, PINDAH 1080p", "4K UNAVAILABLE, USING 1080p")
                } else if (wantAnalysis) {
                    // 4 use case sekaligus tidak didukung → matikan LIVE dan bind ulang otomatis
                    liveSupported = false
                    livePhotoClip = false
                    status = tr("LIVE TIDAK DIDUKUNG DI KAMERA INI", "LIVE NOT SUPPORTED ON THIS CAMERA")
                } else if (multi) {
                    // hanya lensa yang gagal yang dibuang; lensa utama dan tombol zoom tetap jalan
                    val bad = lens?.id
                    if (macroCam != null) {
                        macroLens = null
                        macroOn = false
                        macroUsesCam = false
                    } else {
                        val rest = backLenses.filter { it.id != bad }
                        backLenses = if (rest.size >= 2) rest else emptyList()
                        currentLensId = backLenses.minByOrNull { abs(it.factor - 1f) }?.id
                    }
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
                macroLens = plan.macro
                lensNote = plan.note
                backLenses = if (plan.lenses.size >= 2) plan.lenses else emptyList()
                if (backLenses.size >= 2) {
                    currentLensId = backLenses.minByOrNull { abs(it.factor - 1f) }?.id
                }
                lensesDetected = true
            }, executor)
        }
    }

    LaunchedEffect(
        granted, lensesDetected, facing, ratio, quality, currentLensId, backLenses.size, livePhotoClip,
        mode == ShootMode.HD, macroOn && macroUsesCam, eisOn && mode == ShootMode.VIDEO
    ) {
        if (granted && lensesDetected && !isRecording) bindCamera()
    }

    // Stabilizer: OIS dan EIS sekarang berdiri sendiri (hybrid). EIS hanya untuk VIDEO.
    // Bila CameraX sudah memasang EIS (eisPath == "CameraX"), kunci EIS Camera2 tidak ditimpa lagi.
    // Mode AF macro ikut diset di sini.
    LaunchedEffect(camera, oisOn, eisOn, mode, oisSupported, eisSupported, macroOn, eisPath) {
        val c = camera ?: return@LaunchedEffect
        applyCameraOptions(
            c,
            ois = oisOn && oisSupported,
            eisInterop = eisOn && eisSupported && mode == ShootMode.VIDEO && eisPath == "Camera2",
            macroAf = macroOn
        )
    }

    // Filter tampil langsung di preview (matriks yang sama dengan yang dipakai untuk hasil foto)
    LaunchedEffect(filter, activeConfig, palette) {
        try {
            if (isNeutralLook(filter, activeConfig, palette)) {
                previewView.setLayerType(android.view.View.LAYER_TYPE_NONE, null)
            } else {
                val p = Paint().apply { colorFilter = ColorMatrixColorFilter(lookMatrix(filter, activeConfig, palette)) }
                previewView.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, p)
            }
        } catch (_: Exception) {
        }
    }

    // Terapkan zoom + pindah lensa otomatis saat zoom melewati batas lensa.
    // Dibaca lewat snapshotFlow (bukan key LaunchedEffect) → tidak ada recomposition per frame.
    LaunchedEffect(multiLens, isRecording, camera, currentLensId, backLenses, minZoom, maxZoom, macroOn, macroUsesCam) {
        var lastSent = -1f
        snapshotFlow { zoomAnim.value }.collect { z ->
            val cam = camera ?: return@collect

            fun send(ratio: Float) {
                val r = ratio.coerceIn(minZoom, maxZoom)
                if (abs(r - lastSent) > .003f) {
                    lastSent = r
                    cam.cameraControl.setZoomRatio(r)
                }
            }

            // kamera macro khusus: zoom langsung pada kamera itu, tanpa auto-pindah lensa
            if (macroOn && macroUsesCam) {
                send(z)
                return@collect
            }
            if (!multiLens) {
                send(z)
                return@collect
            }
            val cur = currentLens ?: return@collect
            if (switching) return@collect
            if (!isRecording) {
                val want = pickLens(backLenses, z, cur)
                if (want.id != cur.id) {
                    switching = true
                    snapshot = try {
                        previewView.bitmap
                    } catch (_: Exception) {
                        null
                    }
                    snapshotShow = snapshot != null
                    currentLensId = want.id
                    return@collect
                }
            }
            send(z / cur.factor)
        }
    }

    // Snapshot kecil preview: dipakai untuk blur bezel.
    // Dijaga ringan: interval menyesuaikan kelas perangkat, berhenti saat zoom bergerak / memotret,
    // dan pengecilan bitmap dikerjakan di thread latar (bukan di main thread).
    LaunchedEffect(camera, glass, mode, ratio, isRecording, tier) {
        if (camera == null) return@LaunchedEffect
        val needed = glass && ratio != "9:16"
        val div = when (tier) {
            PerfTier.LOW -> 22
            PerfTier.MID -> 16
            PerfTier.HIGH -> 14
        }
        val bezelMs = when (tier) {
            PerfTier.LOW -> 700L
            PerfTier.MID -> 380L
            PerfTier.HIGH -> 220L
        }
        while (needed && isActive) {
            val zooming = abs(zoomAnim.value - zoom) > .01f
            if (!isRecording && !switching && !menuOpen && !zooming && !busy) {
                val full = try {
                    previewView.bitmap
                } catch (_: Exception) {
                    null
                }
                if (full != null) {
                    liveFrame = withContext(Dispatchers.Default) {
                        val s = Bitmap.createScaledBitmap(
                            full, max(2, full.width / div), max(2, full.height / div), true
                        )
                        if (s !== full) full.recycle()
                        s
                    }
                }
            }
            delay(bezelMs)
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
            Jalur EIS aktif: $eisPath (CameraX = setVideoStabilizationEnabled, Camera2 = interop)
            Macro: ${if (macroLens != null) "kamera khusus id ${macroLens?.id}" else "via ultrawide / mode AF"}
            Performa: ${tier.name}
            Kualitas video: ${videoQualities.joinToString()} (aktif: $quality)
            Torch: ${if (camera?.cameraInfo?.hasFlashUnit() == true) "AVAILABLE" else "NOT DETECTED"}
            LIVE: ${if (liveSupported) "didukung" else "tidak didukung"}

            DETEKSI LENSA (alasan ultrawide muncul / tidak)
        """.trimIndent() + "\n" + lensNote + "\nDAFTAR KAMERA (Camera2)\n" + dumpCameras(context)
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

    /**
     * Foto Live ala iPhone: 1,5 detik sebelum + 1,5 detik sesudah jepret, 30 fps, dengan suara.
     * Hasil: Motion Photo (JPEG + MP4 di satu file) yang dikenali galeri Android.
     */
    fun finishLivePhoto(jpeg: ByteArray, markNs: Long) {
        scope.launch {
            val waitMs = (markNs + 1_500_000_000L - System.nanoTime()) / 1_000_000L + 150L
            if (waitMs > 0) delay(waitMs)
            val frames = ring.snapshot(markNs - 1_500_000_000L, markNs + 1_500_000_000L)
            val bytes = withContext(Dispatchers.Default) {
                if (frames.size < 12) {
                    jpeg
                } else {
                    val tmp = File(context.cacheDir, "luma_live_${stamp()}.mp4")
                    // stabilisasi digital: meredam getaran tangan pada klip (gagal → klip tetap dibuat tanpa koreksi)
                    val corrections = try {
                        stabilizationPath(frames, ring.w, ring.h)
                    } catch (_: Throwable) {
                        null
                    }
                    // suara: potongan mikrofon yang sama rentang waktunya dengan frame
                    val pcm = if (audioGranted) audioRing.slice(frames.first().tNs, frames.last().tNs) else null
                    val aac = pcm?.let { encodeAac(it, 44100) }
                    val ok = encodeFramesToMp4(frames, ring.w, ring.h, ring.rotation, tmp, corrections, aac)
                    if (!ok) {
                        tmp.delete()
                        jpeg
                    } else {
                        val mp4 = tmp.readBytes()
                        tmp.delete()
                        // posisi foto utama di dalam klip (µs sejak frame pertama)
                        val presentUs = max(0L, (markNs - frames.first().tNs) / 1000L)
                        buildMotionPhoto(jpeg, mp4, presentUs)
                    }
                }
            }
            val uri = try {
                withContext(Dispatchers.IO) { insertJpeg(bytes) }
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

    /**
     * Proses akhir: filter (sama dengan preview) + efek sesuai mode → JPEG → simpan.
     * Semua kerja berat berjalan di thread latar, bukan di main thread.
     */
    suspend fun finishPhoto(source: Bitmap, markNs: Long?, shotMode: ShootMode) {
        val flt = filter
        val cfg = activeConfig.validated()
        val focus = focusFrac
        val ap = apertureIdx
        val pal = palette

        val result: Pair<ByteArray, Bitmap>? = withContext(Dispatchers.Default) {
            try {
                val looked = renderLook(source, lookMatrix(flt, cfg, pal))
                source.recycle()
                val finalBmp = when (shotMode) {
                    ShootMode.PORTRAIT -> portraitBlur(looked, focus.first, focus.second, ap)
                        .also { looked.recycle() }
                    else -> looked
                }
                val baos = ByteArrayOutputStream()
                finalBmp.compress(Bitmap.CompressFormat.JPEG, if (shotMode == ShootMode.HD) 100 else 98, baos)
                val sc = 320f / max(finalBmp.width, finalBmp.height)
                val thumb = Bitmap.createScaledBitmap(
                    finalBmp,
                    max(1, (finalBmp.width * sc).toInt()),
                    max(1, (finalBmp.height * sc).toInt()),
                    true
                )
                finalBmp.recycle()
                Pair(baos.toByteArray(), thumb)
            } catch (_: Throwable) {
                null
            }
        }
        if (result == null) {
            status = "PHOTO PROCESS FAILED"
            return
        }
        lastPhoto = result.second
        lastMediaIsVideo = false

        if (markNs != null) {
            finishLivePhoto(result.first, markNs)
            status = tr("MENYIMPAN FOTO LIVE…", "SAVING LIVE PHOTO…")
        } else {
            val uri = try {
                withContext(Dispatchers.IO) { insertJpeg(result.first) }
            } catch (_: Exception) {
                null
            }
            status = if (uri != null) {
                "${tr("FOTO TERSIMPAN", "PHOTO SAVED")} · ${shotMode.title}" +
                    if (flt != PhotoFilter.ORIGINAL) " · ${flt.title.uppercase(Locale.US)}" else ""
            } else "PHOTO PROCESS FAILED"
        }
    }

    /**
     * Jalur foto resolusi penuh: JPEG dari sensor disimpan APA ADANYA (hanya orientasi EXIF yang diset),
     * tanpa decode → proses → compress ulang. Dipakai bila tanpa filter/efek dan hasil tidak di-crop.
     */
    suspend fun finishPhotoRaw(p: CapturedPhoto, markNs: Long?, shotMode: ShootMode) {
        val (bytes, thumb) = withContext(Dispatchers.Default) {
            fixOrientation(context, p) to thumbOf(p)
        }
        thumb?.let { lastPhoto = it }
        lastMediaIsVideo = false
        if (markNs != null) {
            finishLivePhoto(bytes, markNs)
            status = tr("MENYIMPAN FOTO LIVE…", "SAVING LIVE PHOTO…")
            return
        }
        val uri = try {
            withContext(Dispatchers.IO) { insertJpeg(bytes) }
        } catch (_: Exception) {
            null
        }
        status = if (uri != null) "${tr("FOTO TERSIMPAN", "PHOTO SAVED")} · ${shotMode.title}"
        else "PHOTO PROCESS FAILED"
    }

    // Deteksi cahaya redup dari preview (untuk flash AUTO)
    fun sceneIsDark(): Boolean = try {
        val b = previewView.bitmap
        if (b == null) {
            false
        } else {
            val s = Bitmap.createScaledBitmap(b, 24, 32, true)
            val px = IntArray(24 * 32)
            s.getPixels(px, 0, 24, 0, 0, 24, 32)
            var sum = 0L
            for (c in px) {
                sum += ((((c shr 16) and 255) * 77 + ((c shr 8) and 255) * 150 + (c and 255) * 29) shr 8)
            }
            if (s !== b) s.recycle()
            b.recycle()
            sum / px.size < 45
        }
    } catch (_: Exception) {
        false
    }

    fun doCapture() {
        val image = capture ?: run {
            status = "CAMERA NOT READY"
            return
        }
        if (busy) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        val shotMode = mode

        // Flash ala iPhone:
        //  • belakang: torch menyala sebagai pre-flash, tunggu exposure stabil, jepret, torch MATI begitu frame terambil
        //  • depan: layar jadi putih hangat (Retina Flash) + kecerahan penuh
        //  • AUTO benar-benar menilai gelap/terang (depan dan belakang). Night tidak memakai flash.
        val wantFlash = shotMode != ShootMode.NIGHT &&
            (flashMode == FlashMode.ON || (flashMode == FlashMode.AUTO && sceneIsDark()))
        val backFlash = facing == CameraSelector.LENS_FACING_BACK && wantFlash && fastFlash &&
            camera?.cameraInfo?.hasFlashUnit() == true
        val frontFlash = facing == CameraSelector.LENS_FACING_FRONT && wantFlash
        val live = livePhotoClip && liveSupported && ring.count() >= 10 && shotMode != ShootMode.NIGHT
        val frameCount = if (shotMode == ShootMode.NIGHT) 4 else 1
        val nightStrength = activeConfig.validated().nightStrength

        // Batas piksel untuk jalur yang memakai Bitmap (filter / portrait / night): 26 MP ARGB ≈ 104 MB per salinan
        // dan berisiko OOM, jadi batasnya dijaga. Foto polos tanpa filter memakai jalur "raw" dan tetap resolusi penuh.
        val cap = when (tier) {
            PerfTier.LOW -> 8_000_000L
            PerfTier.MID -> 13_000_000L
            PerfTier.HIGH -> 26_000_000L
        }
        val maxPx = when (shotMode) {
            ShootMode.HD -> cap * 2
            ShootMode.NIGHT -> min(cap, 6_000_000L)
            ShootMode.PORTRAIT -> min(cap, 12_000_000L)
            else -> cap
        }

        scope.launch {
            busy = true
            if (backFlash) {
                // Kedip 1 (pre-flash): hanya lampu belakang, layar TIDAK ikut putih
                aeSettled.set(false)
                camera?.cameraControl?.enableTorch(true)
                delay(90)
                withTimeoutOrNull(500) { while (!aeSettled.get()) delay(15) }
                // jeda gelap singkat di antara dua kedipan
                camera?.cameraControl?.enableTorch(false)
                delay(70)
                // Kedip 2 (flash utama): lampu menyala lagi, lalu langsung jepret
                aeSettled.set(false)
                camera?.cameraControl?.enableTorch(true)
                delay(60)
                withTimeoutOrNull(250) { while (!aeSettled.get()) delay(15) }
            }
            if (frontFlash) {
                aeSettled.set(false)
                screenFlash = true
                delay(120)
                withTimeoutOrNull(600) { while (!aeSettled.get()) delay(15) }
            }
            // kilat putih di layar hanya untuk flash depan; flash belakang cukup lampunya, layar tetap normal
            flashTarget = if (frontFlash) .95f else if (backFlash) 0f else .5f

            val markNs = System.nanoTime()
            val shots = ArrayList<CapturedPhoto>()
            var errorCode = -1
            for (i in 0 until frameCount) {
                if (frameCount > 1) {
                    status = tr("TAHAN HP… ${i + 1}/$frameCount", "HOLD STILL… ${i + 1}/$frameCount")
                }
                val done = CompletableDeferred<CapturedPhoto?>()
                image.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(img: ImageProxy) {
                        // frame sudah terambil → flash langsung dimatikan
                        if (backFlash && !torch) camera?.cameraControl?.enableTorch(false)
                        screenFlash = false
                        val cp = captureOf(img)
                        img.close()
                        done.complete(cp)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (backFlash && !torch) camera?.cameraControl?.enableTorch(false)
                        screenFlash = false
                        errorCode = exception.imageCaptureError
                        done.complete(null)
                    }
                })
                val cp = done.await() ?: break
                shots.add(cp)
            }

            if (shots.size != frameCount) {
                status = "${tr("FOTO GAGAL", "PHOTO FAILED")}: $errorCode"
                busy = false
                return@launch
            }

            // Jalur resolusi penuh: foto polos (PHOTO/HD, tanpa filter, tanpa crop) disimpan apa adanya
            val raw = frameCount == 1 &&
                (shotMode == ShootMode.PHOTO || shotMode == ShootMode.HD) &&
                isNeutralLook(filter, activeConfig, palette) &&
                withContext(Dispatchers.Default) { isFullFrame(shots[0]) }
            if (raw) {
                finishPhotoRaw(shots[0], if (live) markNs else null, shotMode)
                busy = false
                return@launch
            }

            val bmp: Bitmap? = withContext(Dispatchers.Default) {
                try {
                    if (frameCount == 1) {
                        decodeCaptured(shots[0], maxPx)
                    } else {
                        val frames = shots.mapNotNull { decodeCaptured(it, maxPx) }
                        if (frames.isEmpty()) {
                            null
                        } else {
                            val stacked = stackNight(frames, nightStrength)
                            frames.forEach { it.recycle() }
                            stacked
                        }
                    }
                } catch (_: Throwable) {
                    null
                }
            }
            if (bmp == null) {
                status = "PHOTO PROCESS FAILED"
                busy = false
                return@launch
            }
            finishPhoto(bmp, if (live) markNs else null, shotMode)
            busy = false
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

            // Verifikasi perangkat saat pertama kali install (scan tidak butuh izin kamera)
            !deviceChecked -> {
                LumaDeviceCheckScreen(onContinue = {
                    LumaPrefs.setCheckDone(context)
                    deviceChecked = true
                })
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
                    // Bezel atas dibuat tipis (hanya muat top bar); sisa tinggi layar jadi area kontrol bawah
                    // yang dibagi rata: preview → shutter → mode → tepi bawah berjarak sama.
                    val previewTop = if (full) 0.dp else topInset + 52.dp
                    val bottomAreaH = (maxHeight - previewTop - previewH).coerceAtLeast(170.dp)
                    // Bezel Xiaomi-style: latar hitam bersih, tanpa snapshot/blur di area pinggir.
                    // Liquid Glass tetap dipakai khusus pada tombol kontrol.

                    // ===== PREVIEW =====
                    val previewModifier = if (full) Modifier.fillMaxSize()
                    else Modifier.padding(top = previewTop).fillMaxWidth().aspectRatio(3f / 4f)

                    Box(previewModifier.clip(RoundedCornerShape(0.dp))) {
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
                                        detectTapGestures(
                                            // tahan lama = kunci AE/AF (chip "AE/AF LOCK"); ketuk sekali = lepas kunci
                                            onLongPress = { point ->
                                                if (!menuOpen) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    if (mode == ShootMode.PORTRAIT) {
                                                        focusFrac = (point.x / size.width) to (point.y / size.height)
                                                    }
                                                    focusAt(point.x, point.y, true)
                                                }
                                            },
                                            onTap = { point ->
                                                if (menuOpen) {
                                                    menuOpen = false
                                                } else {
                                                    if (mode == ShootMode.PORTRAIT) {
                                                        focusFrac = (point.x / size.width) to (point.y / size.height)
                                                    }
                                                    focusAt(point.x, point.y, false)
                                                }
                                            }
                                        )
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

                        // Kotak fokus kuning di titik ketukan (hilang sendiri; tetap tampil bila AE/AF dikunci)
                        val fp = focusPoint
                        if (fp != null && !menuOpen) {
                            FocusSquare(fp, focusKey, focusLocked)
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
                                        .bounceClick { toggleMacro() }
                                        .liquidGlass(CircleShape, dark = if (macroOn) .55f else .20f),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.FilterVintage, null,
                                        tint = if (macroOn) IosYellow else Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            val stops: List<Float> = run {
                                val raw = mutableListOf<Float>()
                                if (multiLens) {
                                    raw.addAll(backLenses.map { it.factor })
                                    raw.addAll(opticalStops)   // tele/zoom optik lain tetap jadi tombol
                                } else {
                                    if (minZoom < .95f) raw.add(minZoom.coerceAtLeast(.5f))
                                    raw.addAll(opticalStops)
                                }
                                raw.add(1f)
                                if (userMax >= 2f && raw.none { abs(it - 2f) < .3f }) raw.add(2f)
                                if (!multiLens && maxZoom >= 5f && raw.none { it >= 4f }) raw.add(5f)
                                raw.filter { it >= userMin - .06f && it <= userMax + .01f }
                                    .map { Math.round(it * 10f) / 10f }
                                    .distinct()
                                    .sorted()
                            }

                            // Komposabel terpisah: hanya ia yang ikut berubah tiap frame saat zoom bergerak.
                            // Hanya angka (tanpa gelembung kaca); bahasa Indonesia memakai koma: 0,6
                            ZoomStops(
                                stops = stops,
                                zoomValue = { zoomAnim.value },
                                comma = !en,
                                onTapStop = { f ->
                                    zoomSliderOpen = false
                                    if (macroOn) {
                                        macroOn = false
                                        macroUsesCam = false
                                    }
                                    zoomByTap = true
                                    zoom = f.coerceIn(userMin, userMax)
                                },
                                onLongPressStop = { zoomSliderOpen = true },
                                onDrag = { dx ->
                                    if (userMax > userMin) {
                                        zoomByTap = false
                                        zoom = (zoom * Math.exp(dx * .006).toFloat()).coerceIn(userMin, userMax)
                                    }
                                },
                                modifier = Modifier.align(Alignment.Center)
                            )
                            if (zoomSliderOpen) {
                                Column(
                                    Modifier.align(Alignment.BottomCenter)
                                        .padding(bottom = if (full) 244.dp else 58.dp)
                                        .fillMaxWidth(.72f)
                                        .liquidGlass(RoundedCornerShape(14.dp), dark = .58f)
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            String.format(Locale.US, "%.1fx", zoom),
                                            color = IosYellow, fontSize = 14.sp, fontWeight = FontWeight.Bold
                                        )
                                        Spacer(Modifier.weight(1f))
                                        Text(
                                            "×", color = Color.White.copy(.8f), fontSize = 20.sp,
                                            modifier = Modifier.clickable { zoomSliderOpen = false }.padding(horizontal = 4.dp)
                                        )
                                    }
                                    Slider(
                                        value = zoom.coerceIn(userMin, userMax),
                                        onValueChange = {
                                            zoomByTap = false
                                            zoom = it.coerceIn(userMin, userMax)
                                        },
                                        valueRange = userMin..userMax,
                                        enabled = userMax > userMin
                                    )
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

                        // Chip AE/AF LOCK (muncul setelah tahan lama di preview)
                        if (focusLocked && !menuOpen) {
                            LumaAeAfLockChip(
                                Modifier.align(Alignment.TopCenter).padding(top = 14.dp)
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
                                        qualityPicked = true
                                    }
                                }) {
                                    Text("$quality · 30", color = IosYellow, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                                mode == ShootMode.PORTRAIT -> GlassPill(Modifier, {
                                    apertureIdx = (apertureIdx + 1) % APERTURES.size
                                }) {
                                    Text("ƒ ${APERTURES[apertureIdx]}", color = IosYellow, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                                mode == ShootMode.NIGHT || mode == ShootMode.HD -> GlassPill(Modifier, {}) {
                                    Text(
                                        if (mode == ShootMode.NIGHT) tr("MALAM", "NIGHT") else "HD",
                                        color = IosYellow, fontSize = 11.sp, fontWeight = FontWeight.SemiBold
                                    )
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
                            // Tombol LIVE di bar atas (seperti iPhone)
                            if (topShowLive && (mode == ShootMode.PHOTO || mode == ShootMode.PORTRAIT || mode == ShootMode.HD)) {
                                GlassPill(Modifier, { toggleLive() }) {
                                    Icon(
                                        Icons.Default.MotionPhotosOn, null,
                                        tint = if (livePhotoClip) IosYellow else Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            val flashOn = if (mode == ShootMode.VIDEO) torch else flashMode != FlashMode.OFF
                            if (topShowFilter) GlassPill(Modifier, {
                                menuPage = "filter"
                                menuOpen = true
                            }) {
                                Icon(Icons.Default.Filter, null, tint = if (filter != PhotoFilter.ORIGINAL) IosYellow else Color.White, modifier = Modifier.size(16.dp))
                            }
                            if (topShowPalette) GlassPill(Modifier, {
                                menuPage = "palette"
                                menuOpen = true
                            }) {
                                Icon(Icons.Default.ColorLens, null, tint = if (!palette.neutral) IosYellow else Color.White, modifier = Modifier.size(16.dp))
                            }
                            if (topShowFlash) GlassPill(Modifier, { onFlashClick() }) {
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
                    // Urutan: shutter (thumbnail · shutter · flip) lalu selector mode DI BAWAH shutter.
                    // Mode 3:4  → area di bawah preview dibagi rata (SpaceEvenly).
                    // Mode 9:16 → kontrol melayang di atas preview, menempel ke bawah dengan jarak tetap.
                    Column(
                        Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .then(if (full) Modifier else Modifier.height(bottomAreaH))
                            .navigationBarsPadding()
                            .then(if (full) Modifier.padding(bottom = 14.dp) else Modifier)
                            .graphicsLayer { alpha = controlsAlpha },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = if (full) Arrangement.spacedBy(16.dp, Alignment.Bottom)
                        else Arrangement.SpaceEvenly
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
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

                            // Shutter (tepat di tengah: thumbnail dan tombol flip sama lebar)
                            Box(
                                Modifier.size(78.dp)
                                    .bounceClick { onShutter() }
                                    .clip(CircleShape)
                                    .border(4.dp, Color.White, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                val inner by animateDpAsState(
                                    if (isRecording || timerActive || busy) 30.dp else 62.dp,
                                    spring(dampingRatio = .6f, stiffness = 400f),
                                    label = "shutter-inner"
                                )
                                Box(
                                    Modifier.size(inner)
                                        .clip(
                                            if (isRecording || timerActive || busy) RoundedCornerShape(8.dp)
                                            else CircleShape
                                        )
                                        .background(
                                            if (isRecording || mode == ShootMode.VIDEO) Color(0xFFFF3B30)
                                            else Color.White
                                        )
                                )
                            }

                            // Flip camera
                            Box(
                                Modifier.size(46.dp)
                                    .bounceClick {
                                        if (!isRecording) {
                                            setTorch(false)
                                            macroOn = false
                                            macroUsesCam = false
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

                        // Selector mode ala iOS 26 — di bawah shutter, ukuran ringkas.
                        // 3 mode terlihat sekaligus, geser untuk melihat mode lain.
                        ModeSelector(
                            mode = mode,
                            enabled = !isRecording && !busy,
                            onSelect = { m ->
                                if (m == ShootMode.VIDEO && !audioGranted) {
                                    permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                                }
                                if (m != mode && macroOn) {
                                    macroOn = false
                                    macroUsesCam = false
                                }
                                mode = m
                            },
                            modifier = Modifier.width(240.dp)
                        )
                    }

                    // ===== OVERLAY: redup panel, kilatan flash, flash layar depan =====
                    if (dimA > 0.01f) {
                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dimA)))
                    }
                    if (flashAlpha > 0.01f) {
                        Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = flashAlpha)))
                    }
                    if (screenFlash) {
                        // Retina Flash: hanya kamera depan (putih hangat)
                        Box(Modifier.fillMaxSize().background(Color(0xFFFFF1DC)))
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
                                .liquidGlass(RoundedCornerShape(16.dp), dark = if (menuPage == "main") .34f else .28f, light = .85f)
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
                                            MenuItem("LIVE", livePhotoClip, 1, { toggleLive() }) {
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

                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                            MenuItem("PALETTE", !palette.neutral, 6, { menuPage = "palette" }) {
                                                Icon(
                                                    Icons.Default.ColorLens, null,
                                                    tint = if (!palette.neutral) IosYellow else Color.White,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                            MenuItem("TOP BAR", false, 8, { menuPage = "topbar" }) {
                                                Icon(Icons.Default.Tune, null, tint = Color.White, modifier = Modifier.size(22.dp))
                                            }
                                            MenuItem("ASPECT", false, 7, {
                                                if (!isRecording) ratio = if (ratio == "3:4") "9:16" else "3:4"
                                            }) {
                                                Text(ratio, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            }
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
                                            "topbar" -> {
                                                Text(
                                                    tr("PILIH KONTROL DI BAGIAN ATAS", "CHOOSE TOP BAR CONTROLS"),
                                                    color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                                                )
                                                TopBarToggle("LIVE PHOTO", topShowLive) {
                                                    topShowLive = it; prefs.edit().putBoolean("top_live", it).apply()
                                                }
                                                TopBarToggle("FLASH", topShowFlash) {
                                                    topShowFlash = it; prefs.edit().putBoolean("top_flash", it).apply()
                                                }
                                                TopBarToggle("FILTER", topShowFilter) {
                                                    topShowFilter = it; prefs.edit().putBoolean("top_filter", it).apply()
                                                }
                                                TopBarToggle("PALETTE", topShowPalette) {
                                                    topShowPalette = it; prefs.edit().putBoolean("top_palette", it).apply()
                                                }
                                            }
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

                                            "palette" -> PalettePad(
                                                palette = palette,
                                                en = en,
                                                onStyle = { s ->
                                                    pStyle = s
                                                    pTone = s.tone0
                                                    pWarmth = s.warmth0
                                                },
                                                onPad = { t, w ->
                                                    pTone = t
                                                    pWarmth = w
                                                },
                                                onReset = {
                                                    pTone = pStyle.tone0
                                                    pWarmth = pStyle.warmth0
                                                }
                                            )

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
                                        tr(
                                            "Ala iPhone: flash menyala sebagai pre-flash sampai exposure stabil, lalu mati begitu foto terambil. Depan memakai layar putih hangat.",
                                            "iPhone-style: pre-flash until exposure settles, then off as soon as the photo is captured. Front uses a warm white screen."
                                        ),
                                        fastFlash
                                    ) {
                                        fastFlash = it
                                        prefs.edit().putBoolean("fast_flash", it).apply()
                                        capture?.flashMode = imageFlash()
                                    }

                                    Text(tr("PERFORMA", "PERFORMANCE"), color = IosYellow, fontWeight = FontWeight.Bold)
                                    Text(
                                        tr(
                                            "Auto menyesuaikan RAM/CPU. Ringan: efek blur dikurangi dan foto diproses lebih kecil (cocok HP entry). Penuh: semua efek aktif.",
                                            "Auto adapts to RAM/CPU. Light: fewer blur effects and smaller photo processing (entry phones). Full: all effects on."
                                        ),
                                        color = Color.White.copy(.6f), fontSize = 11.sp
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        listOf(
                                            "auto" to "Auto",
                                            "low" to tr("Ringan", "Light"),
                                            "high" to tr("Penuh", "Full")
                                        ).forEach { (key, label) ->
                                            FilterChip(
                                                selected = perfMode == key,
                                                onClick = {
                                                    perfMode = key
                                                    prefs.edit().putString("perf_mode", key).apply()
                                                },
                                                label = { Text(label) }
                                            )
                                        }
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
                                                onClick = {
                                                    quality = it
                                                    qualityPicked = true
                                                },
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
                                        if (eisSupported) tr(
                                            "Stabilizer digital untuk video, bisa aktif bersama OIS (hybrid). Jalur: $eisPath",
                                            "Digital stabilization for video, works together with OIS (hybrid). Path: $eisPath"
                                        )
                                        else tr("Tidak didukung kamera ini", "Not supported by this camera"),
                                        eisOn && eisSupported, eisSupported
                                    ) { eisOn = it }

                                    OutlinedButton(onClick = {
                                        settingsOpen = false
                                        configOpen = true
                                    }) { Text("LUMA Config Manager · ${activeConfig.name}") }

                                    OutlinedButton(onClick = {
                                        settingsOpen = false
                                        rescanOpen = true
                                    }) { Text(tr("SCAN ULANG PERANGKAT", "RESCAN DEVICE")) }

                                    OutlinedButton(onClick = {
                                        diagnosticText = scanDiagnostics()
                                        diagnosticsOpen = true
                                    }) { Text(tr("SCAN KOMPATIBILITAS PERANGKAT", "SCAN DEVICE COMPATIBILITY")) }

                                    Text("Luma Camera v1.9", fontWeight = FontWeight.Bold)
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
                                        "Catatan: config menerapkan saturasi, kontras, temperatur, dan tint " +
                                            "pada preview dan hasil foto. Kekuatan malam (nightStrength) dipakai " +
                                            "mode NIGHT (stacking 4 frame). HDR multi-frame belum diaktifkan.",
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

                    // Scan ulang perangkat: overlay di atas kamera (kamera tidak di-unbind)
                    if (rescanOpen) {
                        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
                            LumaDeviceCheckScreen(onContinue = { rescanOpen = false })
                        }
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

/**
 * Kotak fokus kuning ala kamera iPhone: muncul di titik ketukan dengan animasi mengecil,
 * lalu memudar setelah ±1,5 detik. Bila AE/AF dikunci (tahan lama), kotak tetap tampil.
 * `point` dalam piksel pada koordinat area preview.
 */
@Composable
private fun FocusSquare(point: Offset, key: Int, locked: Boolean) {
    val scale = remember { Animatable(1.35f) }
    val alpha = remember { Animatable(1f) }
    val lockedNow by rememberUpdatedState(locked)
    val density = LocalDensity.current
    val boxPx = with(density) { 78.dp.toPx() }

    LaunchedEffect(key) {
        alpha.snapTo(1f)
        scale.snapTo(1.35f)
        launch { scale.animateTo(1f, spring(dampingRatio = .55f, stiffness = 380f)) }
        if (!lockedNow) {
            delay(1500)
            if (!lockedNow) alpha.animateTo(0f, tween(300))
        }
    }

    Canvas(
        Modifier
            .offset { IntOffset((point.x - boxPx / 2f).roundToInt(), (point.y - boxPx / 2f).roundToInt()) }
            .size(78.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                this.alpha = alpha.value
            }
    ) {
        val sw = 1.6.dp.toPx()
        val tick = 6.dp.toPx()
        val half = sw / 2f
        drawRoundRect(
            color = IosYellow,
            topLeft = Offset(half, half),
            size = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw),
            cornerRadius = CornerRadius(10.dp.toPx()),
            style = Stroke(width = sw)
        )
        // tanda kecil di tengah tiap sisi (menghadap ke dalam)
        drawLine(IosYellow, Offset(size.width / 2f, sw), Offset(size.width / 2f, sw + tick), sw)
        drawLine(IosYellow, Offset(size.width / 2f, size.height - sw), Offset(size.width / 2f, size.height - sw - tick), sw)
        drawLine(IosYellow, Offset(sw, size.height / 2f), Offset(sw + tick, size.height / 2f), sw)
        drawLine(IosYellow, Offset(size.width - sw, size.height / 2f), Offset(size.width - sw - tick, size.height / 2f), sw)
    }
}

/**
 * Selector mode ala iOS: hanya 3 mode terlihat sekaligus, mode terpilih selalu di tengah (gelembung kaca).
 * Geser ke kiri/kanan untuk memunculkan mode lain; saat dilepas, mode terdekat di-snap ke tengah dan dipilih.
 * Ketuk mode di sisi kiri/kanan untuk langsung pindah ke sana.
 */
@Composable
private fun ModeSelector(
    mode: ShootMode,
    enabled: Boolean,
    onSelect: (ShootMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val modes = ShootMode.values()
    val last = modes.size - 1
    val visible = 3
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    BoxWithConstraints(modifier.height(38.dp)) {
        val totalPx = with(density) { maxWidth.toPx() }
        val itemPx = totalPx / visible
        val itemDp = maxWidth / visible
        // posisi dalam satuan "indeks mode" (pecahan = sedang bergeser di antara dua mode)
        val pos = remember { Animatable(modes.indexOf(mode).toFloat()) }
        var dragging by remember { mutableStateOf(false) }
        var pressed by remember { mutableStateOf(false) }
        val idx = modes.indexOf(mode)

        LaunchedEffect(idx) {
            if (!dragging) pos.animateTo(idx.toFloat(), spring(dampingRatio = .72f, stiffness = 350f))
        }

        val bubble by animateFloatAsState(
            if (pressed || dragging) 1.12f else 1f,
            spring(dampingRatio = .5f, stiffness = 380f),
            label = "bubble"
        )
        val nearest = pos.value.roundToInt().coerceIn(0, last)

        // latar kaca
        Box(Modifier.matchParentSize().liquidGlass(CircleShape))

        // gelembung kaca: selalu di tengah
        Box(
            Modifier.align(Alignment.Center)
                .width(itemDp)
                .fillMaxHeight()
                .padding(3.dp)
                .graphicsLayer { scaleX = bubble; scaleY = bubble }
                .liquidGlass(CircleShape, dark = .35f, light = if (pressed || dragging) 2.4f else 1.6f)
        )

        // deretan mode yang bergeser di belakang gelembung (yang di luar 3 slot terpotong, muncul saat digeser)
        Box(
            Modifier.matchParentSize()
                .clip(CircleShape)
                .pointerInput(enabled, itemPx) {
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            tryAwaitRelease()
                            pressed = false
                        },
                        onTap = { p ->
                            if (enabled) {
                                val t = (pos.value + (p.x - totalPx / 2f) / itemPx).roundToInt().coerceIn(0, last)
                                onSelect(modes[t])
                            }
                        }
                    )
                }
                .pointerInput(enabled, itemPx) {
                    detectHorizontalDragGestures(
                        onDragStart = { if (enabled) dragging = true },
                        onDragEnd = {
                            val t = pos.value.roundToInt().coerceIn(0, last)
                            dragging = false
                            if (enabled) onSelect(modes[t])
                            scope.launch {
                                pos.animateTo(t.toFloat(), spring(dampingRatio = .72f, stiffness = 350f))
                            }
                        },
                        onDragCancel = {
                            dragging = false
                            scope.launch {
                                pos.animateTo(idx.toFloat(), spring(dampingRatio = .72f, stiffness = 350f))
                            }
                        },
                        onHorizontalDrag = { change, dx ->
                            if (enabled) {
                                change.consume()
                                scope.launch {
                                    pos.snapTo((pos.value - dx / itemPx).coerceIn(0f, last.toFloat()))
                                }
                            }
                        }
                    )
                }
        ) {
            modes.forEachIndexed { i, m ->
                val d = abs(i - pos.value)
                Box(
                    Modifier.width(itemDp)
                        .fillMaxHeight()
                        .offset { IntOffset(((totalPx - itemPx) / 2f + (i - pos.value) * itemPx).roundToInt(), 0) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        m.title,
                        color = if (i == nearest) IosYellow else Color.White.copy(.85f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.graphicsLayer { alpha = (1f - .35f * d).coerceIn(0f, 1f) }
                    )
                }
            }
        }
    }
}

/**
 * Tombol zoom berupa ANGKA saja (0,6 · 1× · 2 · 3 · 5), tanpa gelembung/pil kaca.
 * Angka terpilih berwarna kuning dengan lingkaran gelap tipis dan menampilkan nilai zoom saat ini.
 * Membaca nilai zoom animasi di sini saja, bukan di composable induk.
 */
@Composable
private fun ZoomStops(
    stops: List<Float>,
    zoomValue: () -> Float,
    comma: Boolean,
    onTapStop: (Float) -> Unit,
    onLongPressStop: (Float) -> Unit,
    onDrag: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val z = zoomValue()
    val nearest = stops.minByOrNull { abs(it - z) } ?: 1f
    val drag by rememberUpdatedState(onDrag)

    fun label(v: Float): String {
        val s = if (abs(v - Math.round(v)) < .05f) "${Math.round(v)}"
        else String.format(Locale.US, "%.1f", v)
        return if (comma) s.replace('.', ',') else s
    }

    val shadow = androidx.compose.ui.text.TextStyle(
        shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(.65f), Offset(0f, 1f), 4f)
    )

    Row(
        modifier
            .pointerInput(Unit) {
                detectHorizontalDragGestures { _, dragAmount -> drag(dragAmount) }
            },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                    .pointerInput(f) {
                        detectTapGestures(
                            onTap = { onTapStop(f) },
                            onLongPress = { onLongPressStop(f) }
                        )
                    }
                    .clip(CircleShape)
                    .background(if (selected) Color(0x80000000) else Color.Transparent),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (selected) label(z) + "×" else label(f),
                    color = if (selected) IosYellow else Color.White,
                    fontSize = if (selected) 13.sp else 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    style = shadow
                )
            }
        }
    }
}

/**
 * Palet ala iPhone: pilih gaya, lalu geser titik di kotak. Kiri-kanan = Warmth (biru ↔ oranye),
 * atas-bawah = Tone (terang ↔ gelap/kontras). Preview berubah langsung saat digeser.
 */
@Composable
private fun PalettePad(
    palette: ColorPalette,
    en: Boolean,
    onStyle: (PhotoStyle) -> Unit,
    onPad: (tone: Float, warmth: Float) -> Unit,
    onReset: () -> Unit
) {
    val onPadNow by rememberUpdatedState(onPad)
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PhotoStyle.values().forEach { s ->
                FilterChip(
                    selected = palette.style == s,
                    onClick = { onStyle(s) },
                    label = { Text(s.title, fontSize = 12.sp) }
                )
            }
        }

        // Titik preset warna: satu sentuhan untuk warna netral, dingin, hangat, dan vivid.
        val colorDots = listOf(
            Triple("Neutral", 0f, 0f),
            Triple("Cool", .05f, -.55f),
            Triple("Warm", .02f, .55f),
            Triple("Vivid", -.08f, .05f),
            Triple("Soft", .28f, .08f)
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            colorDots.forEachIndexed { index, preset ->
                val dotColor = when (index) {
                    0 -> Color(0xFFE8E8E8)
                    1 -> Color(0xFF5B9BFF)
                    2 -> Color(0xFFFFA45E)
                    3 -> Color(0xFFB77BFF)
                    else -> Color(0xFF8ED6B2)
                }
                Box(
                    Modifier.padding(horizontal = 7.dp).size(24.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                        .border(
                            if (abs(palette.tone - preset.second) < .04f && abs(palette.warmth - preset.third) < .08f) 2.dp else 1.dp,
                            if (abs(palette.tone - preset.second) < .04f && abs(palette.warmth - preset.third) < .08f) Color.White else Color.White.copy(.35f),
                            CircleShape
                        )
                        .clickable { onPad(preset.second, preset.third) }
                )
            }
        }

        BoxWithConstraints(Modifier.size(180.dp).clip(RoundedCornerShape(4.dp))) {
            val wPx = with(LocalDensity.current) { maxWidth.toPx() }
            val hPx = with(LocalDensity.current) { maxHeight.toPx() }
            fun setFrom(x: Float, y: Float) {
                val w = ((x / wPx) * 2f - 1f).coerceIn(-1f, 1f)
                val t = (1f - (y / hPx) * 2f).coerceIn(-1f, 1f)
                onPadNow(t, w)
            }
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { setFrom(it.x, it.y) },
                            onDrag = { change, _ ->
                                change.consume()
                                setFrom(change.position.x, change.position.y)
                            }
                        )
                    }
                    .pointerInput(Unit) { detectTapGestures { setFrom(it.x, it.y) } }
            ) {
                drawRect(
                    Brush.horizontalGradient(
                        listOf(Color(0xFF4F8DF7), Color(0xFF8E8E93), Color(0xFFFF9F43))
                    )
                )
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(.55f), Color.Transparent, Color.Black.copy(.55f))
                    )
                )
                drawLine(Color.White.copy(.25f), Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), 1f)
                drawLine(Color.White.copy(.25f), Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1f)
                val c = Offset(
                    (palette.warmth + 1f) / 2f * size.width,
                    (1f - palette.tone) / 2f * size.height
                )
                drawCircle(Color.White, radius = 14.dp.toPx(), center = c, style = Stroke(3.dp.toPx()))
                drawCircle(Color.White, radius = 4.dp.toPx(), center = c)
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${if (en) "Tone" else "Nada"} ${(palette.tone * 100f).roundToInt()}",
                color = Color.White, fontSize = 11.sp
            )
            Text(
                "${if (en) "Warmth" else "Kehangatan"} ${(palette.warmth * 100f).roundToInt()}",
                color = Color.White, fontSize = 11.sp
            )
            TextButton(onClick = onReset) { Text("RESET", color = IosYellow, fontSize = 11.sp) }
        }
    }
}

@Composable
private fun TopBarToggle(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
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