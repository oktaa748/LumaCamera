package com.luma.camera

import android.app.ActivityManager
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.MediaCodecList
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

/* ───────────────────────── Warna ───────────────────────── */
private val LumaYellow = Color(0xFFFFD60A)
private val LumaBg = Color(0xFF0B0E14)
private val LumaCard = Color(0xFF1B2230)
private val LumaOk = Color(0xFF30D158)
private val LumaGrey = Color(0xFF5B6475)

/* ───────────────────── First-run flag ───────────────────── */
object LumaPrefs {
    private const val FILE = "luma_prefs"
    private const val KEY = "device_check_done"
    fun isCheckDone(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY, false)
    fun setCheckDone(c: Context, v: Boolean = true) =
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY, v).apply()
}

/* ───────────────────── Model data ───────────────────── */
data class ScanLens(val id: String, val focalEq: Float, val role: String, val macro: Boolean)

data class DeviceReport(
    val model: String,
    val ramGb: Float,
    val soc: String,
    val cores: Int,
    val maxGhz: Float,
    val android: String,
    val gpu: String,
    val glEs: String,
    val vulkan: Boolean,
    val gyro: Boolean,
    val gyroHz: Int,
    val ois: Boolean,
    val eis: Boolean,
    val lenses: List<ScanLens>,
    val mainMp: Int,
    val maxVideo: String,
    val maxFps: Int,
    val hevc: Boolean,
    val hwLevel: String,
    val flash: Boolean,
) {
    val hasUltra get() = lenses.any { it.role == "Ultrawide" }
    val hasTele get() = lenses.any { it.role == "Telephoto" }
    val hasMacro get() = lenses.any { it.macro }
    val tier: String
        get() {
            var s = 0
            if (ramGb >= 6) s += 2 else if (ramGb >= 4) s += 1
            if (cores >= 8) s += 1
            if (hwLevel == "FULL" || hwLevel == "LEVEL_3") s += 2 else if (hwLevel == "LIMITED") s += 1
            if (ois || eis) s += 1
            if (hasUltra) s += 1
            if (maxFps >= 60) s += 1
            return when { s >= 7 -> "FLAGSHIP"; s >= 4 -> "MID-RANGE"; else -> "ENTRY" }
        }
}

/* ───────────────────── Scanner ───────────────────── */
object LumaDeviceScanner {

    fun scan(ctx: Context): DeviceReport {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val ramGb = (mi.totalMem / 1024f / 1024f / 1024f * 10).roundToInt() / 10f

        val soc = if (Build.VERSION.SDK_INT >= 31 && Build.SOC_MODEL.isNotBlank() && Build.SOC_MODEL != "unknown")
            Build.SOC_MODEL else Build.HARDWARE

        val cores = Runtime.getRuntime().availableProcessors()
        val maxKhz = (0 until cores).maxOfOrNull { i ->
            runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toInt() }
                .getOrDefault(0)
        } ?: 0

        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val gyroHz = gyro?.minDelay?.takeIf { it > 0 }?.let { 1_000_000 / it } ?: 0

        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val seen = mutableSetOf<String>()
        val raw = mutableListOf<Triple<String, Float, Boolean>>() // id, eqFocal, macroCapable
        var mainChars: CameraCharacteristics? = null

        fun add(id: String) {
            if (!seen.add(id)) return
            runCatching {
                val c = cm.getCameraCharacteristics(id)
                if (c.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) return
                val f = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return
                val s = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return
                val eq = f * (43.27f / hypot(s.width, s.height))
                val macro = (c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f) >= 10f
                raw += Triple(id, eq, macro)
            }
        }
        runCatching {
            cm.cameraIdList.forEach { id ->
                add(id)
                if (Build.VERSION.SDK_INT >= 28)
                    runCatching { cm.getCameraCharacteristics(id).physicalCameraIds.forEach(::add) }
            }
        }

        // Klasifikasi lensa berdasarkan focal length ekuivalen 35mm
        val mainEq = raw.minByOrNull { kotlin.math.abs(it.second - 26f) }?.second ?: 26f
        val lenses = raw.sortedBy { it.second }.map { (id, eq, macro) ->
            val role = when {
                eq <= 20f -> "Ultrawide"
                eq >= mainEq * 1.8f -> "Telephoto"
                else -> "Main"
            }
            ScanLens(id, eq, role, macro && role == "Ultrawide")
        }
        lenses.firstOrNull { it.role == "Main" }?.let { mainChars = runCatching { cm.getCameraCharacteristics(it.id) }.getOrNull() }
        val c = mainChars ?: runCatching {
            cm.getCameraCharacteristics(cm.cameraIdList.first())
        }.getOrNull()

        val ois = c?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)
            ?.contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON) == true
        val eis = c?.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)
            ?.contains(CameraCharacteristics.CONTROL_VIDEO_STABILIZATION_MODE_ON) == true
        val px = c?.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val mp = px?.let { (it.width * it.height / 1_000_000f).roundToInt() } ?: 0
        val fps = c?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.maxOfOrNull { it.upper } ?: 30
        val flash = c?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        val level = when (c?.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "LEGACY"
        }

        val maxVideo = c?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(android.media.MediaRecorder::class.java)
            ?.maxByOrNull { it.width * it.height }
            ?.let { s ->
                when {
                    maxOf(s.width, s.height) >= 7680 -> "8K"
                    maxOf(s.width, s.height) >= 3840 -> "4K"
                    maxOf(s.width, s.height) >= 1920 -> "1080p"
                    else -> "720p"
                }
            } ?: "1080p"

        val hevc = runCatching {
            MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any { ci ->
                ci.isEncoder && ci.supportedTypes.any { it.equals("video/hevc", true) } &&
                    (Build.VERSION.SDK_INT < 29 || ci.isHardwareAccelerated)
            }
        }.getOrDefault(false)

        val gl = (am.deviceConfigurationInfo.reqGlEsVersion).let { "GLES ${it shr 16}.${it and 0xFFFF}" }
        val vulkan = ctx.packageManager.hasSystemFeature("android.hardware.vulkan.level")

        return DeviceReport(
            model = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
            ramGb = ramGb, soc = soc, cores = cores, maxGhz = maxKhz / 1_000_000f,
            android = "Android ${Build.VERSION.RELEASE}",
            gpu = readGpuName(), glEs = gl, vulkan = vulkan,
            gyro = gyro != null, gyroHz = gyroHz,
            ois = ois, eis = eis, lenses = lenses, mainMp = mp,
            maxVideo = maxVideo, maxFps = fps, hevc = hevc, hwLevel = level, flash = flash,
        )
    }

    private fun readGpuName(): String = try {
        val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2); EGL14.eglInitialize(d, v, 0, v, 1)
        val attr = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE
        )
        val cfg = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        EGL14.eglChooseConfig(d, attr, 0, cfg, 0, 1, n, 0)
        val ctx = EGL14.eglCreateContext(d, cfg[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        val sf = EGL14.eglCreatePbufferSurface(d, cfg[0],
            intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(d, sf, sf, ctx)
        val r = GLES20.glGetString(GLES20.GL_RENDERER) ?: "Unknown GPU"
        EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(d, sf); EGL14.eglDestroyContext(d, ctx); EGL14.eglTerminate(d)
        r
    } catch (t: Throwable) { "Unknown GPU" }
}

/* ───────────────────── Layar Device Check ───────────────────── */
private data class CheckRow(
    val title: String, val badge: String, val detail: String, val warn: Boolean = false
)

private fun DeviceReport.rows(): List<CheckRow> {
    val lensText = buildString {
        if (hasUltra) append("Ultrawide")
        if (lenses.any { it.role == "Main" }) { if (isNotEmpty()) append(" · "); append("Main") }
        if (hasTele) { if (isNotEmpty()) append(" · "); append("Tele") }
        if (hasMacro) { if (isNotEmpty()) append(" · "); append("Macro") }
        if (isEmpty()) append("Tidak terdeteksi")
    }
    val stab = buildList {
        if (ois) add("OIS"); if (eis) add("EIS"); if (gyro) add("Gyro")
    }.joinToString(" · ").ifEmpty { "Tidak tersedia" }
    return listOf(
        CheckRow("Perangkat & SoC", "%.1f GB RAM".format(Locale.US, ramGb),
            "$soc · $cores Core${if (maxGhz > 0) " @ %.1f GHz".format(Locale.US, maxGhz) else ""} · $android"),
        CheckRow("Grafis & Akselerasi", if (vulkan) "VULKAN" else "OPENGL",
            "$gpu · $glEs"),
        CheckRow("Sensor Stabilisasi",
            if (gyroHz > 0) "${gyroHz}Hz" else if (gyro) "AKTIF" else "TIDAK ADA",
            if (gyro) "Gyroscope aktif · $stab siap" else stab, warn = !gyro),
        CheckRow("Kamera & Encoder", "${lenses.size} LENSA · $hwLevel",
            "$lensText · ${mainMp}MP · ${if (hevc) "$maxVideo HW/HEVC" else maxVideo}"),
        CheckRow("Adaptasi Fitur", tier,
            "Video ≤ ${maxVideo}@${maxFps.coerceAtLeast(30)} · " +
                (if (hasUltra) "Ultrawide " else "") + (if (hasTele) "Tele " else "") +
                (if (hasMacro) "Makro " else "") + "Portrait · Sinematik", warn = true),
    )
}

@Composable
fun LumaDeviceCheckScreen(onContinue: () -> Unit) {
    val ctx = LocalContext.current
    var report by remember { mutableStateOf<DeviceReport?>(null) }
    var revealed by remember { mutableIntStateOf(0) }
    var showDetail by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val r = withContext(Dispatchers.Default) { runCatching { LumaDeviceScanner.scan(ctx) }.getOrNull() }
        delay(500)
        report = r
        repeat(5) { revealed = it + 1; delay(450) }
    }

    val done = revealed >= 5 && report != null
    val progress by animateFloatAsState(if (report == null) 0.08f else revealed / 5f,
        tween(500, easing = FastOutSlowInEasing), label = "p")
    val pulse = rememberInfiniteTransition(label = "pulse").animateFloat(
        1f, 1.08f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "s"
    )

    Column(
        Modifier.fillMaxSize().background(LumaBg).statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(48.dp))
        // Ikon (ganti dengan logo LUMA)
        Box(
            Modifier.size(72.dp).scale(if (done) 1f else pulse.value).clip(RoundedCornerShape(20.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFFE9ECF5), Color(0xFF8E96AE)))),
            contentAlignment = Alignment.Center
        ) { Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xFF0B1B3A))) }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("LUMA", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.width(8.dp))
            Text("CAMERA", color = LumaYellow, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(LumaYellow.copy(.15f))
                    .padding(horizontal = 8.dp, vertical = 3.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            report?.let { "${it.model} · ${if (done) "Kalibrasi Selesai" else "Memindai…"}" } ?: "Memindai perangkat…",
            color = Color.White.copy(.9f), fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Box(Modifier.width(220.dp).height(4.dp).clip(CircleShape).background(Color.White.copy(.1f))) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().clip(CircleShape).background(LumaYellow))
        }
        Spacer(Modifier.height(22.dp))

        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(LumaCard.copy(.9f))
                .border(1.dp, Color.White.copy(.08f), RoundedCornerShape(26.dp)).padding(vertical = 6.dp)
        ) {
            val rows = report?.rows().orEmpty()
            rows.forEachIndexed { i, row ->
                AnimatedVisibility(
                    visible = revealed > i,
                    enter = fadeIn(tween(350)) + slideInVertically(tween(350)) { it / 3 }
                ) {
                    Column {
                        CheckRowView(row, ok = revealed > i + 0)
                        if (i < rows.lastIndex) HorizontalDivider(color = Color.White.copy(.07f),
                            modifier = Modifier.padding(horizontal = 18.dp))
                    }
                }
            }
            if (report == null || revealed == 0) Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) {
                CircularProgressIndicator(color = LumaYellow, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
            }
        }

        Spacer(Modifier.height(14.dp))
        Text("Lihat Detail Teknis", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.alpha(if (done) 1f else 0.3f).clip(CircleShape)
                .background(Color.White.copy(.08f))
                .clickable(enabled = done) { showDetail = true }
                .padding(horizontal = 22.dp, vertical = 10.dp))

        Spacer(Modifier.weight(1f))
        Text(if (done) "Fitur aplikasi telah disesuaikan · Tekan tombol di bawah untuk mulai"
        else "Mengecek kemampuan kamera perangkat…",
            color = Color.White.copy(.65f), fontSize = 12.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onContinue, enabled = done,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(28.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = LumaYellow, contentColor = Color(0xFF3A3000),
                disabledContainerColor = LumaYellow.copy(.25f), disabledContentColor = Color(0xFF3A3000).copy(.5f)
            )
        ) { Text("Lanjutkan ke Kamera", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        Spacer(Modifier.height(16.dp))
    }

    if (showDetail) report?.let { DetailDialog(it) { showDetail = false } }
}

@Composable
private fun CheckRowView(row: CheckRow, ok: Boolean) {
    val dot by animateColorAsState(
        if (!ok) LumaGrey else if (row.warn) LumaYellow else LumaOk, tween(400), label = "dot"
    )
    val badgeColor = if (row.warn) LumaYellow else LumaOk
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 6.dp).size(11.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                Text(row.badge, color = badgeColor, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(badgeColor.copy(.16f))
                        .padding(horizontal = 9.dp, vertical = 4.dp))
            }
            Spacer(Modifier.height(3.dp))
            Text(row.detail, color = Color.White.copy(.72f), fontSize = 12.5.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun DetailDialog(r: DeviceReport, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LumaCard,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup", color = LumaYellow) } },
        title = { Text("Detail Teknis", color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                fun line(k: String, v: String) = k to v
                listOf(
                    line("Model", r.model), line("SoC", r.soc), line("RAM", "${r.ramGb} GB"),
                    line("GPU", r.gpu), line("Camera2 level", r.hwLevel),
                    line("Sensor utama", "${r.mainMp} MP"),
                    line("Video maks", "${r.maxVideo} @ ${r.maxFps} fps"),
                    line("HEVC hardware", if (r.hevc) "Ya" else "Tidak"),
                    line("OIS / EIS", "${if (r.ois) "Ya" else "Tidak"} / ${if (r.eis) "Ya" else "Tidak"}"),
                    line("Flash", if (r.flash) "Ada" else "Tidak ada"),
                ).forEach { (k, v) ->
                    Row(Modifier.padding(vertical = 4.dp)) {
                        Text(k, color = Color.White.copy(.6f), fontSize = 13.sp, modifier = Modifier.width(110.dp))
                        Text(v, color = Color.White, fontSize = 13.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Lensa belakang", color = LumaYellow, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                r.lenses.forEach {
                    Text("ID ${it.id} · ${it.role}${if (it.macro) " (makro)" else ""} · ${it.focalEq.roundToInt()}mm eq",
                        color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp))
                }
                if (r.lenses.size <= 1 || r.hwLevel == "LIMITED")
                    Text("Catatan: sebagian HP (mis. Huawei) menyembunyikan lensa fisik dari aplikasi pihak ketiga, " +
                        "jadi lensa tambahan bisa tidak terbaca.", color = Color.White.copy(.55f),
                        fontSize = 11.5.sp, modifier = Modifier.padding(top = 10.dp))
            }
        }
    )
}

/* ───────────────────── Komponen UI kamera (gaya referensi) ───────────────────── */

/** Pil zoom: 0,6 | 1× | 2 | 3 | 5 — yang aktif dikasih lingkaran gelap + teks kuning. */
@Composable
fun LumaZoomPills(options: List<Float>, selected: Float, onSelect: (Float) -> Unit, modifier: Modifier = Modifier) {
    fun label(z: Float) = if (z % 1f == 0f) z.toInt().toString() else String.format(Locale("id"), "%.1f", z)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        options.forEach { z ->
            val sel = z == selected
            Box(
                Modifier.size(if (sel) 42.dp else 34.dp).clip(CircleShape)
                    .background(if (sel) Color.Black.copy(.55f) else Color.Transparent)
                    .clickable { onSelect(z) },
                contentAlignment = Alignment.Center
            ) {
                Text(label(z) + if (sel) "×" else "", color = if (sel) LumaYellow else Color.White,
                    fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

/** Panel kedalaman sinematik: ƒ/xx.x + slider kuning + chip AI / DEPTH. depth 0..1 */
@Composable
fun LumaDepthPanel(depth: Float, onDepth: (Float) -> Unit, modifier: Modifier = Modifier) {
    val f = 16f - depth * (16f - 1.4f)
    Column(
        modifier.clip(RoundedCornerShape(22.dp)).background(Color(0xE6101726))
            .border(1.dp, Color.White.copy(.08f), RoundedCornerShape(22.dp)).padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ƒ/%.1f".format(Locale.US, f), color = LumaYellow, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            Spacer(Modifier.weight(1f))
            listOf("AI ▾", "DEPTH").forEach {
                Text(it, color = LumaYellow, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White.copy(.07f))
                        .padding(horizontal = 10.dp, vertical = 5.dp))
            }
        }
        Slider(
            value = depth, onValueChange = onDepth,
            colors = SliderDefaults.colors(
                thumbColor = Color.White, activeTrackColor = LumaYellow,
                inactiveTrackColor = Color.White.copy(.15f)
            )
        )
    }
}

/** Chip kuning "AE/AF LOCK" */
@Composable
fun LumaAeAfLockChip(modifier: Modifier = Modifier) {
    Text("AE/AF LOCK", color = LumaYellow, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold,
        modifier = modifier.clip(CircleShape).background(Color.Black.copy(.6f))
            .padding(horizontal = 14.dp, vertical = 8.dp))
}

/** Histogram mini (kotak kaca di pojok kiri atas). bins: 0..1 */
@Composable
fun LumaHistogram(bins: FloatArray, modifier: Modifier = Modifier) {
    Canvas(
        modifier.size(width = 150.dp, height = 56.dp).clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(.35f)).border(1.dp, Color.White.copy(.2f), RoundedCornerShape(14.dp))
    ) {
        if (bins.isEmpty()) return@Canvas
        val p = Path()
        bins.forEachIndexed { i, v ->
            val x = size.width * i / (bins.size - 1).coerceAtLeast(1)
            val y = size.height - (v.coerceIn(0f, 1f) * (size.height - 8f)) - 4f
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        drawPath(p, Color.White.copy(.85f), style = Stroke(width = 2f))
    }
}