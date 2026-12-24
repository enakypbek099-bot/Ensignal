package kz.ensignal.app

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.telephony.TelephonyManager
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.*

private const val MAX_KBS = 12800f

private val CLOUDFLARE_COLO_COORDS = mapOf(
    "AKX" to Triple("Актау", 43.6356, 51.1682),
    "ALA" to Triple("Алматы", 43.2220, 76.8512),
    "NQZ" to Triple("Астана", 51.1605, 71.4704),
    "TSE" to Triple("Астана", 51.1605, 71.4704),
    "TAS" to Triple("Ташкент", 41.2995, 69.2401),
    "FRU" to Triple("Бишкек", 42.8746, 74.5698),
    "GYD" to Triple("Баку", 40.4093, 49.8671),
    "TBS" to Triple("Тбилиси", 41.7151, 44.8271),
    "EVN" to Triple("Ереван", 40.1872, 44.5152),
    "DME" to Triple("Москва", 55.7558, 37.6173),
    "SVO" to Triple("Москва", 55.7558, 37.6173),
    "LED" to Triple("Санкт-Петербург", 59.9343, 30.3351),
    "IST" to Triple("Стамбул", 41.0082, 28.9784),
    "FRA" to Triple("Франкфурт", 50.1109, 8.6821),
    "AMS" to Triple("Амстердам", 52.3676, 4.9041),
    "WAW" to Triple("Варшава", 52.2297, 21.0122),
    "HEL" to Triple("Хельсинки", 60.1699, 24.9384),
    "DXB" to Triple("Дубай", 25.2048, 55.2708),
    "SIN" to Triple("Сингапур", 1.3521, 103.8198),
    "NRT" to Triple("Токио", 35.6762, 139.6503),
    "ICN" to Triple("Сеул", 37.5665, 126.9780)
)

fun fmt(kbs: Float, unit: String = "auto"): Pair<String, String> {
    val clean = max(0f, kbs)
    return when (unit) {
        "mbps" -> {
            val mbps = clean * 8f / 1000f
            val s = when {
                mbps >= 100f -> "%.0f".format(Locale.US, mbps)
                mbps >= 10f -> "%.1f".format(Locale.US, mbps)
                else -> "%.2f".format(Locale.US, mbps)
            }
            s to "Mbps"
        }
        "kbs" -> "${clean.roundToInt()}" to "KB/s"
        "mbs" -> {
            val mb = clean / 1024f
            (if (clean >= 10240f) "%.1f" else "%.2f").format(Locale.US, mb) to "MB/s"
        }
        else -> when {
            clean < 1024f -> "${clean.roundToInt()}" to "KB/s"
            clean / 1024f >= 10f -> "%.1f".format(Locale.US, clean / 1024f) to "MB/s"
            else -> "%.2f".format(Locale.US, clean / 1024f) to "MB/s"
        }
    }
}

private fun detectNetLabel(ctx: Context): Pair<String, Float> {
    val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return "4G LTE" to 12800f
    val cap = cm.getNetworkCapabilities(cm.activeNetwork ?: return "НЕТ СЕТИ" to 6400f) ?: return "НЕТ СЕТИ" to 6400f
    return when {
        cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WI-FI" to 25600f
        cap.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
            val tm = ctx.getSystemService(TelephonyManager::class.java)
            when (runCatching { tm?.dataNetworkType }.getOrNull()) {
                TelephonyManager.NETWORK_TYPE_NR -> "5G NR" to 51200f
                TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE" to 25600f
                TelephonyManager.NETWORK_TYPE_HSPAP,
                TelephonyManager.NETWORK_TYPE_HSPA,
                TelephonyManager.NETWORK_TYPE_UMTS -> "3G UMTS" to 6400f
                else -> "4G LTE" to 25600f
            }
        }
        else -> "СЕТЬ" to 12800f
    }
}

private fun detectOperatorName(ctx: Context): String {
    return try {
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        tm?.networkOperatorName?.ifBlank { null }
            ?: tm?.simOperatorName?.ifBlank { null }
            ?: "Сеть"
    } catch (_: Exception) {
        "Сеть"
    }
}

private fun getLocalIp(): String {
    return try {
        NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { !it.isLoopbackAddress && it is Inet4Address }
            ?.hostAddress ?: "—"
    } catch (_: Exception) {
        "—"
    }
}

@SuppressLint("MissingPermission")
private fun readGpsOrFallback(ctx: Context, region: Region): Pair<Double, Double> {
    return try {
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return region.lat to region.lng
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        val best = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        if (best != null) best.latitude to best.longitude else region.lat to region.lng
    } catch (_: Exception) {
        region.lat to region.lng
    }
}

private fun fetchCloudflareTrace(): Pair<String, String> {
    return try {
        val conn = (URL("https://speed.cloudflare.com/cdn-cgi/trace").openConnection() as HttpURLConnection).apply {
            connectTimeout = 3500
            readTimeout = 3500
        }
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val ip = Regex("""(?m)^ip=(.+)$""").find(text)?.groupValues?.get(1)?.trim().orEmpty().ifBlank { "—" }
        val colo = Regex("""(?m)^colo=(.+)$""").find(text)?.groupValues?.get(1)?.trim().orEmpty()
        ip to colo
    } catch (_: Exception) {
        "—" to ""
    }
}

private fun singleTcpPing(host: String = "1.1.1.1", port: Int = 443, timeoutMs: Int = 1500): Int? {
    return try {
        val t0 = SystemClock.elapsedRealtime()
        Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
        (SystemClock.elapsedRealtime() - t0).toInt().coerceAtLeast(1)
    } catch (_: Exception) {
        null
    }
}

private data class PingStats(val avg: Int, val min: Int, val max: Int, val jitter: Int, val lossPct: Double)

private fun computePingStats(samples: List<Int>, totalAttempts: Int): PingStats {
    if (samples.isEmpty()) return PingStats(0, 0, 0, 0, if (totalAttempts > 0) 100.0 else 0.0)
    val avg = samples.average().roundToInt()
    val minV = samples.minOrNull() ?: avg
    val maxV = samples.maxOrNull() ?: avg
    val jitter = if (samples.size > 1) {
        samples.zipWithNext { a, b -> abs(b - a) }.average().roundToInt()
    } else 0
    val loss = ((totalAttempts - samples.size).coerceAtLeast(0).toDouble() / totalAttempts.coerceAtLeast(1)) * 100.0
    return PingStats(avg, minV, maxV, jitter, loss)
}

class Speed {
    var phase by mutableStateOf("idle")
    var kbs by mutableFloatStateOf(0f)
    var dl by mutableStateOf<Float?>(null)
    var ul by mutableStateOf<Float?>(null)
    var ping by mutableStateOf<Int?>(null)
    var dlPing by mutableStateOf<Int?>(null)
    var ulPing by mutableStateOf<Int?>(null)
    var jitter by mutableStateOf<Int?>(null)
    var btn by mutableStateOf("ТЕСТ")
    var hint by mutableStateOf("НАЖМИТЕ ТЕСТ")
    var netLabel by mutableStateOf("4G LTE")
    var serverColo by mutableStateOf("")
    var maxScaleKbs by mutableFloatStateOf(MAX_KBS)
    private var job: Job? = null

    fun run(
        ctx: Context,
        region: Region,
        scope: CoroutineScope,
        onTrafficMB: (Double) -> Unit,
        onSavedRecord: (SpeedRecord) -> Unit,
        toast: (String) -> Unit
    ) {
        if (phase != "idle" && phase != "done") return
        job?.cancel()
        job = scope.launch {
            val (lbl, scaleMax) = detectNetLabel(ctx)
            netLabel = lbl
            maxScaleKbs = scaleMax
            val operatorName = detectOperatorName(ctx)
            val internalIp = withContext(Dispatchers.IO) { getLocalIp() }
            val (userLat, userLng) = readGpsOrFallback(ctx, region)

            dl = null; ul = null; ping = null; dlPing = null; ulPing = null; jitter = null; kbs = 0f
            phase = "ping"
            btn = "СТОП"
            hint = "ПРОВЕРКА ПИНГА..."

            val traceJob = async(Dispatchers.IO) { fetchCloudflareTrace() }
            val idleSamples = mutableListOf<Int>()
            val idleAttempts = 8
            withContext(Dispatchers.IO) {
                repeat(idleAttempts) {
                    val r = singleTcpPing("1.1.1.1", 443, 1200) ?: singleTcpPing("8.8.8.8", 53, 1200)
                    if (r != null) idleSamples.add(r)
                    delay(120)
                }
            }
            val (externalIp, colo) = traceJob.await()
            serverColo = colo
            val idleStats = computePingStats(idleSamples, idleAttempts)
            // Use minimum RTT as primary Idle Ping (same method as Ookla Speedtest)
            ping = if (idleStats.min > 0) idleStats.min else null
            jitter = if (idleStats.avg > 0) idleStats.jitter else null

            // Phase 2: 7.5s Multi-Stream Download (4 parallel streams)
            phase = "dl"
            hint = "ПРОВЕРКА СКАЧИВАНИЯ..."
            val dlDurationMs = 7_500L
            val dlBytes = AtomicLong(0L)
            val dlActive = AtomicBoolean(true)
            val dlPingSamples = mutableListOf<Int>()
            var dlPingAttempts = 0

            val dlWorkers = (1..4).map {
                launch(Dispatchers.IO) {
                    val buf = ByteArray(64 * 1024)
                    while (dlActive.get() && isActive) {
                        var conn: HttpURLConnection? = null
                        try {
                            conn = (URL("https://speed.cloudflare.com/__down?bytes=25000000&r=${System.nanoTime()}").openConnection() as HttpURLConnection).apply {
                                connectTimeout = 4000
                                readTimeout = 4000
                                setRequestProperty("Cache-Control", "no-cache")
                            }
                            conn.inputStream.use { ins ->
                                while (dlActive.get() && isActive) {
                                    val n = ins.read(buf)
                                    if (n <= 0) break
                                    dlBytes.addAndGet(n.toLong())
                                }
                            }
                        } catch (_: Exception) {
                            delay(80)
                        } finally {
                            conn?.disconnect()
                        }
                    }
                }
            }
            val dlPingJob = launch(Dispatchers.IO) {
                while (dlActive.get() && isActive) {
                    dlPingAttempts++
                    singleTcpPing("1.1.1.1", 443, 1500)?.let { synchronized(dlPingSamples) { dlPingSamples.add(it) } }
                    delay(450)
                }
            }

            val dlStart = SystemClock.elapsedRealtime()
            val dlRateSamples = mutableListOf<Float>()
            var lastDlBytes = 0L
            var lastDlTime = dlStart
            while (SystemClock.elapsedRealtime() - dlStart < dlDurationMs) {
                delay(160)
                val now = SystemClock.elapsedRealtime()
                val cur = dlBytes.get()
                val dt = ((now - lastDlTime).coerceAtLeast(1L)) / 1000f
                val instKbs = ((cur - lastDlBytes).coerceAtLeast(0L) / 1024f) / dt
                lastDlBytes = cur
                lastDlTime = now
                val elapsed = (now - dlStart).toFloat()
                if (elapsed > 900f && instKbs > 0f) dlRateSamples.add(instKbs)
                kbs = (kbs * 0.5f + instKbs * 0.5f)
                if (kbs > maxScaleKbs * 0.85f) maxScaleKbs = kbs * 1.25f
                val secLeft = ((dlDurationMs - elapsed) / 1000f).coerceAtLeast(0f)
                hint = String.format(Locale.US, "СКАЧИВАНИЕ · %.1f с", secLeft)
                if (dlPingSamples.isNotEmpty()) {
                    dlPing = synchronized(dlPingSamples) { dlPingSamples.lastOrNull() }
                }
            }
            dlActive.set(false)
            dlWorkers.forEach { it.cancel() }
            dlPingJob.cancel()

            val dlTotalBytes = dlBytes.get()
            val dlAvgKbs = if (dlRateSamples.isNotEmpty()) {
                val sorted = dlRateSamples.sorted()
                val trim = (sorted.size * 0.15).toInt()
                sorted.subList(trim, (sorted.size - trim).coerceAtLeast(trim + 1)).average().toFloat()
            } else {
                (dlTotalBytes / 1024f) / (dlDurationMs / 1000f)
            }
            dl = dlAvgKbs
            val usedDownMB = dlTotalBytes / (1024.0 * 1024.0)
            val dlStats = computePingStats(synchronized(dlPingSamples) { dlPingSamples.toList() }, dlPingAttempts)
            if (dlStats.avg > 0) dlPing = dlStats.avg

            // Phase 3: 7.5s Real Upload (2 streams, 256 KB chunks, counted ONLY after server HTTP 200 ACK)
            phase = "ul"
            kbs = 0f
            hint = "ПРОВЕРКА ЗАГРУЗКИ..."
            val ulDurationMs = 7_500L
            val ulConfirmedBytes = AtomicLong(0L)
            val ulActive = AtomicBoolean(true)
            val ulPingSamples = mutableListOf<Int>()
            var ulPingAttempts = 0
            val chunkSize = 256 * 1024
            val payload = ByteArray(chunkSize) { 0x5A }

            val ulWorkers = (1..2).map {
                launch(Dispatchers.IO) {
                    while (ulActive.get() && isActive) {
                        var conn: HttpURLConnection? = null
                        try {
                            conn = (URL("https://speed.cloudflare.com/__up").openConnection() as HttpURLConnection).apply {
                                requestMethod = "POST"
                                doOutput = true
                                setFixedLengthStreamingMode(chunkSize)
                                connectTimeout = 4500
                                readTimeout = 6000
                                setRequestProperty("Content-Type", "application/octet-stream")
                            }
                            conn.outputStream.use { os ->
                                os.write(payload)
                                os.flush()
                            }
                            val code = conn.responseCode
                            if (code in 200..299) {
                                ulConfirmedBytes.addAndGet(chunkSize.toLong())
                            }
                        } catch (_: Exception) {
                            delay(80)
                        } finally {
                            conn?.disconnect()
                        }
                    }
                }
            }
            val ulPingJob = launch(Dispatchers.IO) {
                while (ulActive.get() && isActive) {
                    ulPingAttempts++
                    singleTcpPing("1.1.1.1", 443, 1500)?.let { synchronized(ulPingSamples) { ulPingSamples.add(it) } }
                    delay(450)
                }
            }

            val ulStart = SystemClock.elapsedRealtime()
            val ulRateSamples = mutableListOf<Float>()
            while (SystemClock.elapsedRealtime() - ulStart < ulDurationMs) {
                delay(200)
                val now = SystemClock.elapsedRealtime()
                val elapsedSec = ((now - ulStart).coerceAtLeast(1L)) / 1000f
                val confirmed = ulConfirmedBytes.get()
                val avgSoFarKbs = (confirmed / 1024f) / elapsedSec
                if (elapsedSec > 1.2f && avgSoFarKbs > 0f) {
                    ulRateSamples.add(avgSoFarKbs)
                }
                kbs = avgSoFarKbs
                val secLeft = ((ulDurationMs - (now - ulStart)) / 1000f).coerceAtLeast(0f)
                hint = String.format(Locale.US, "ЗАГРУЗКА · %.1f с", secLeft)
                if (ulPingSamples.isNotEmpty()) {
                    ulPing = synchronized(ulPingSamples) { ulPingSamples.lastOrNull() }
                }
            }
            ulActive.set(false)
            ulWorkers.forEach { it.cancel() }
            ulPingJob.cancel()

            val ulTotalBytes = ulConfirmedBytes.get()
            val ulAvgKbs = if (ulRateSamples.isNotEmpty()) {
                ulRateSamples.takeLast((ulRateSamples.size / 2).coerceAtLeast(1)).average().toFloat()
            } else {
                (ulTotalBytes / 1024f) / (ulDurationMs / 1000f)
            }
            ul = ulAvgKbs
            val usedUpMB = ulTotalBytes / (1024.0 * 1024.0)
            val ulStats = computePingStats(synchronized(ulPingSamples) { ulPingSamples.toList() }, ulPingAttempts)
            if (ulStats.avg > 0) ulPing = ulStats.avg

            kbs = dlAvgKbs
            phase = "done"
            btn = "ПОВТОР"
            hint = "ГОТОВО · ПОВТОР"
            onTrafficMB(usedDownMB + usedUpMB)

            val coloInfo = CLOUDFLARE_COLO_COORDS[colo.uppercase(Locale.US)]
            val serverCityName = coloInfo?.first ?: colo.ifBlank { region.city }
            val srvLat = coloInfo?.second ?: region.lat
            val srvLng = coloInfo?.third ?: region.lng

            if (dlAvgKbs > 1f || ulAvgKbs > 1f) {
                val record = SpeedRecord(
                    id = System.currentTimeMillis().toString().takeLast(10),
                    timestampMs = System.currentTimeMillis(),
                    netLabel = lbl,
                    operator = operatorName,
                    deviceModel = Build.MODEL,
                    serverName = "Cloudflare",
                    serverCity = serverCityName,
                    downMbps = (dlAvgKbs * 8.0) / 1000.0,
                    upMbps = (ulAvgKbs * 8.0) / 1000.0,
                    usedDownMB = usedDownMB,
                    usedUpMB = usedUpMB,
                    idlePing = idleStats.min,
                    idleMin = idleStats.min,
                    idleMax = idleStats.max,
                    idleJitter = idleStats.jitter,
                    dlPing = dlStats.avg,
                    dlMin = dlStats.min,
                    dlMax = dlStats.max,
                    dlJitter = dlStats.jitter,
                    ulPing = ulStats.avg,
                    ulMin = ulStats.min,
                    ulMax = ulStats.max,
                    ulJitter = ulStats.jitter,
                    packetLossPct = idleStats.lossPct,
                    userLat = userLat,
                    userLng = userLng,
                    serverLat = srvLat,
                    serverLng = srvLng,
                    internalIp = internalIp,
                    externalIp = externalIp
                )
                onSavedRecord(record)
            } else {
                toast("Нет ответа от сервера скорости")
            }
        }
    }

    fun stop() {
        job?.cancel()
        phase = "idle"
        btn = "ТЕСТ"
        hint = "ОСТАНОВЛЕНО"
    }
}

private fun blockColor(i: Int, accent: Color): Color = when {
    i < 6 -> Color(0xFFE6B245)
    i < 12 -> Color(0xFFE06F24)
    else -> accent
}

@Composable
private fun Gauge(
    s: Speed,
    displayUnit: String,
    accent: Color,
    click: () -> Unit
) {
    val activeBlocks = ((s.kbs / s.maxScaleKbs.coerceAtLeast(1000f)) * 18f).coerceIn(0f, 18f)
    val (valText, unitText) = if (s.phase == "idle") "СТАРТ" to "" else fmt(s.kbs, displayUnit)

    Box(
        Modifier
            .size(238.dp)
            .clickable { click() },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val outerR = size.minDimension / 2f - 6.dp.toPx()
            val innerR = outerR - 30.dp.toPx()

            drawCircle(Color(0xFF0A0C10), outerR + 4.dp.toPx(), c)
            drawCircle(Color.White.copy(alpha = 0.08f), outerR + 4.dp.toPx(), c, style = Stroke(1.dp.toPx()))

            for (t in 0 until 36) {
                val a = Math.toRadians((135.0 + t * (270.0 / 35.0)))
                val r1 = outerR - 2.dp.toPx()
                val r2 = if (t % 3 == 0) outerR + 2.dp.toPx() else outerR
                drawLine(
                    color = Color.White.copy(alpha = if (t % 3 == 0) 0.35f else 0.14f),
                    start = Offset(c.x + (cos(a) * r1).toFloat(), c.y + (sin(a) * r1).toFloat()),
                    end = Offset(c.x + (cos(a) * r2).toFloat(), c.y + (sin(a) * r2).toFloat()),
                    strokeWidth = 1.2.dp.toPx()
                )
            }

            val totalSweep = 270f
            val step = totalSweep / 18f
            val gap = 2.6f
            for (i in 0 until 18) {
                val startDeg = 135f + i * step + gap / 2f
                val sweep = step - gap
                val filled = (activeBlocks - i).coerceIn(0f, 1f)
                val baseColor = if (filled > 0f) blockColor(i, accent).copy(alpha = 0.25f + 0.75f * filled) else Color(0xFF141820)
                drawArc(
                    color = baseColor,
                    startAngle = startDeg,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(c.x - (outerR + innerR) / 2f, c.y - (outerR + innerR) / 2f),
                    size = Size(outerR + innerR, outerR + innerR),
                    style = Stroke(width = (outerR - innerR) - 4.dp.toPx(), cap = StrokeCap.Butt)
                )
            }

            drawCircle(
                Brush.radialGradient(listOf(Color(0xFF141820), Color(0xFF06070A)), c, innerR - 8.dp.toPx()),
                radius = innerR - 8.dp.toPx(),
                center = c
            )
            drawCircle(Color.White.copy(alpha = 0.08f), innerR - 8.dp.toPx(), c, style = Stroke(1.dp.toPx()))
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(s.netLabel, 9.5f, Muted)
            T(valText, if (s.phase == "idle") 26f else 32f, TextMain)
            if (unitText.isNotEmpty()) {
                T(unitText, 11f, accent)
            } else {
                T(s.btn, 11f, Color(0xFFE6B245))
            }
        }
    }
}

private fun ratingDots(valueKbs: Float?, thresholds: List<Float>): Int {
    val v = valueKbs ?: return 0
    return thresholds.count { v >= it }.coerceIn(1, 5)
}

@Composable
fun SpeedScreen(
    s: Speed,
    unit: String = "auto",
    region: Region = REGIONS.first(),
    accent: Color = Accent,
    onTrafficMB: (Double) -> Unit = {},
    onOpenRegionPicker: () -> Unit = {}
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val operatorName = remember { detectOperatorName(ctx) }
    var displayUnit by remember(unit) {
        mutableStateOf(if (unit == "kbs" || unit == "mbs") unit else "mbps")
    }
    var history by remember { mutableStateOf(SpeedHistoryStore.load(ctx)) }
    var showHistory by remember { mutableStateOf(false) }
    var selectedRecord by remember { mutableStateOf<SpeedRecord?>(null) }
    var showRouteMap by remember { mutableStateOf(false) }

    fun toast(m: String) = Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show()

    val startOrStop = {
        if (s.phase == "ping" || s.phase == "dl" || s.phase == "ul") {
            s.stop()
        } else {
            s.run(
                ctx = ctx,
                region = region,
                scope = scope,
                onTrafficMB = onTrafficMB,
                onSavedRecord = { rec ->
                    history = SpeedHistoryStore.add(ctx, rec)
                },
                toast = ::toast
            )
        }
    }

    LaunchedEffect(Unit) {
        val (lbl, scaleMax) = detectNetLabel(ctx)
        s.netLabel = lbl
        s.maxScaleKbs = scaleMax
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(13.dp, 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple("Скачать", s.dl, "dl"), Triple("Загрузить", s.ul, "ul")).forEach { (name, v, _) ->
                    val (vt, ut) = if (v != null) fmt(v, displayUnit) else "—" to (if (displayUnit == "mbps") "Mbps" else if (displayUnit == "kbs") "KB/s" else "MB/s")
                    Row(
                        Modifier
                            .weight(1f)
                            .glass(14.dp, if (v != null) accent.copy(alpha = 0.45f) else Line)
                            .padding(12.dp, 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        T(name, 10.5f, Muted, false)
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            T(vt, 17f, TextMain)
                            T(ut, 9.5f, Muted, false)
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                T("Ping ${s.ping ?: "—"}", 10.5f, pingColor(s.ping))
                T("↓ ${s.dlPing ?: "—"}", 10.5f, Muted, false)
                T("↑ ${s.ulPing ?: "—"}", 10.5f, Muted, false)
                T("Jitter ${s.jitter ?: "—"}", 10.5f, Muted, false)
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("mbps" to "Mbps", "mbs" to "MB/s").forEach { (id, lbl) ->
                        val active = displayUnit == id
                        Box(
                            Modifier
                                .glass(999.dp, if (active) accent.copy(alpha = 0.65f) else Line)
                                .clickable { displayUnit = id }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            T(lbl, 9.8f, if (active) accent else Muted)
                        }
                    }
                }
                Box(
                    Modifier
                        .glass(999.dp, accent.copy(alpha = 0.45f))
                        .clickable { showHistory = true }
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    T("Результаты (${history.size})", 10.2f, accent)
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Gauge(s, displayUnit, accent, startOrStop)
                    T(s.hint, 11f, if (s.phase == "done") TextMain else Muted)
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val items = listOf(
                    Triple("Сайт", R.drawable.q_web, ratingDots(s.dl, listOf(200f, 800f, 2000f, 4000f, 8000f))),
                    Triple("Игры", R.drawable.q_game, if (s.ping == null) 0 else when {
                        s.ping!! < 45 -> 5
                        s.ping!! < 70 -> 4
                        s.ping!! < 110 -> 3
                        s.ping!! < 150 -> 2
                        else -> 1
                    }),
                    Triple("Видео", R.drawable.q_video, ratingDots(s.dl, listOf(400f, 1200f, 3000f, 6000f, 12000f))),
                    Triple("Zoom", R.drawable.q_call, ratingDots(s.ul, listOf(150f, 400f, 800f, 1500f, 3000f)))
                )
                items.forEach { (title, icon, score) ->
                    Column(
                        Modifier.weight(1f).glass(14.dp).padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Image(painterResource(icon), null, Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)))
                        T(title, 9.8f, TextMain)
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            repeat(5) { idx ->
                                val c = when {
                                    idx >= score -> Color(0xFF232833)
                                    score >= 4 -> accent
                                    score == 3 -> Color(0xFFE6B245)
                                    else -> PingRed
                                }
                                Box(Modifier.size(5.dp).background(c, RoundedCornerShape(99.dp)))
                            }
                        }
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Image(painterResource(R.drawable.ic_phone), null, Modifier.size(22.dp))
                    Column {
                        T(operatorName, 11f, TextMain)
                        T(Build.MODEL, 9.5f, Muted, false)
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.clickable { onOpenRegionPicker() }
                ) {
                    val srvCity = CLOUDFLARE_COLO_COORDS[s.serverColo.uppercase(Locale.US)]?.first ?: region.city
                    Column(horizontalAlignment = Alignment.End) {
                        T("Cloudflare", 11f, TextMain)
                        T(if (s.serverColo.isNotBlank()) "${s.serverColo} · $srvCity ▾" else "${region.city} ▾", 9.5f, Muted, false)
                    }
                    Image(painterResource(R.drawable.ic_server), null, Modifier.size(22.dp))
                }
            }
        }

        if (showHistory) {
            SpeedHistoryScreen(
                records = history,
                accent = accent,
                onSelect = { selectedRecord = it },
                onClearAll = {
                    SpeedHistoryStore.clear(ctx)
                    history = emptyList()
                },
                onClose = {
                    showHistory = false
                    selectedRecord = null
                    showRouteMap = false
                }
            )
        }

        selectedRecord?.let { rec ->
            SpeedDetailScreen(
                record = rec,
                accent = accent,
                onOpenRouteMap = { showRouteMap = true },
                onDelete = {
                    history = SpeedHistoryStore.delete(ctx, rec.id)
                    selectedRecord = null
                },
                onBack = { selectedRecord = null },
                onCloseAll = {
                    showRouteMap = false
                    selectedRecord = null
                    showHistory = false
                }
            )
        }

        if (showRouteMap && selectedRecord != null) {
            SpeedRouteMapScreen(
                record = selectedRecord!!,
                accent = accent,
                onBack = { showRouteMap = false }
            )
        }
    }
}
