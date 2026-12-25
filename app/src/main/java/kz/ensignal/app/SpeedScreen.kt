package kz.ensignal.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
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
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

private const val MAX_KBS = 12800f
private const val DL_STREAMS = 4
private const val UL_STREAMS = 2
private const val DL_DURATION_MS = 7500L
private const val UL_DURATION_MS = 7500L
private const val UL_CHUNK_BYTES = 256 * 1024

fun fmt(kbs: Float, unit: String = "auto"): Pair<String, String> {
    val clean = max(0f, kbs)
    return when (unit) {
        "mbps" -> {
            val mbps = clean * 8f / 1000f
            val txt = when {
                mbps >= 100f -> "${mbps.roundToInt()}"
                mbps >= 10f -> "%.1f".format(Locale.US, mbps)
                else -> "%.2f".format(Locale.US, mbps)
            }
            txt to "Mbps"
        }
        "kbs" -> "${clean.roundToInt()}" to "KB/s"
        "mbs" -> {
            val mb = clean / 1024f
            (if (mb >= 10f) "%.1f" else "%.2f").format(Locale.US, mb) to "MB/s"
        }
        else -> when {
            clean < 1024f -> "${clean.roundToInt()}" to "KB/s"
            clean / 1024f >= 10f -> "%.1f".format(Locale.US, clean / 1024f) to "MB/s"
            else -> "%.2f".format(Locale.US, clean / 1024f) to "MB/s"
        }
    }
}

private fun blocks(kbs: Float, maxKbs: Float = MAX_KBS) =
    (kbs / maxKbs * 18f).coerceIn(0f, 18f)

private fun detectNetLabel(context: Context): Pair<String, Float> {
    return try {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        when {
            caps == null -> "НЕТ СЕТИ" to MAX_KBS
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WI-FI" to 25600f
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET" to 25600f
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
                val downKbps = caps.linkDownstreamBandwidthKbps
                when {
                    downKbps >= 100_000 -> "5G NR" to 64000f
                    downKbps >= 10_000 -> "4G LTE" to 25600f
                    downKbps >= 1_500 -> "3G UMTS" to 2688f
                    else -> "4G LTE" to 12800f
                }
            }
            else -> "4G LTE" to MAX_KBS
        }
    } catch (_: Exception) {
        "4G LTE" to MAX_KBS
    }
}

private fun getLocalIpAddress(): String {
    return try {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "—"
        for (intf in interfaces) {
            for (addr in intf.inetAddresses) {
                if (!addr.isLoopbackAddress && addr is Inet4Address) {
                    return addr.hostAddress ?: "—"
                }
            }
        }
        "—"
    } catch (_: Exception) {
        "—"
    }
}

private fun probeTcpPing(timeoutMs: Int = 1200): Int? {
    val hosts = listOf("1.1.1.1" to 443, "8.8.8.8" to 53)
    for ((host, port) in hosts) {
        try {
            Socket().use { s ->
                val start = SystemClock.elapsedRealtime()
                s.connect(InetSocketAddress(host, port), timeoutMs)
                return (SystemClock.elapsedRealtime() - start).toInt().coerceAtLeast(1)
            }
        } catch (_: Exception) {
        }
    }
    return null
}

private fun computeJitter(samples: List<Int>): Int {
    if (samples.size < 2) return 0
    return samples.zipWithNext { a, b -> abs(b - a) }.average().roundToInt()
}

private fun computeTrimmedMean(samples: List<Float>): Float {
    if (samples.isEmpty()) return 0f
    if (samples.size < 6) return samples.average().toFloat()
    val sorted = samples.sorted()
    val dropLow = (sorted.size * 0.22f).toInt().coerceAtLeast(1)
    val dropHigh = 2.coerceAtMost(sorted.size - dropLow - 1)
    val trimmed = sorted.subList(dropLow, sorted.size - dropHigh)
    return if (trimmed.isNotEmpty()) trimmed.average().toFloat() else samples.average().toFloat()
}

class Speed {
    var phase by mutableStateOf("idle")
    var cur by mutableFloatStateOf(0f)
    var dl by mutableFloatStateOf(0f)
    var ul by mutableFloatStateOf(0f)
    var ping by mutableStateOf("—")
    var pingDl by mutableStateOf("—")
    var pingUl by mutableStateOf("—")
    var jitter by mutableStateOf("—")
    var netLabel by mutableStateOf("4G LTE")
    var maxScaleKbs by mutableFloatStateOf(MAX_KBS)
    var scores by mutableStateOf(listOf(0, 0, 0, 0))
    var reasons = listOf<String>()
    private var job: Job? = null
    val testing get() = phase == "dl" || phase == "ul"

    fun run(
        context: Context,
        scope: CoroutineScope,
        region: Region = REGIONS.first(),
        onTrafficMB: (Double) -> Unit,
        onRecordSaved: () -> Unit = {},
        done: (String) -> Unit
    ) {
        job?.cancel()
        val (label, scaleMax) = detectNetLabel(context)
        netLabel = label
        maxScaleKbs = scaleMax

        job = scope.launch {
            phase = "dl"
            cur = 0f
            dl = 0f
            ul = 0f
            ping = "—"
            pingDl = "—"
            pingUl = "—"
            jitter = "—"

            val totalProbes = 8
            val pingResult = withContext(Dispatchers.IO) {
                val samples = mutableListOf<Int>()
                repeat(totalProbes) {
                    if (!isActive) return@withContext null
                    probeTcpPing()?.let { samples.add(it) }
                    delay(70)
                }
                if (samples.isEmpty()) return@withContext null
                samples
            }

            if (pingResult == null) {
                phase = "idle"
                cur = 0f
                done("Нет подключения к интернету")
                return@launch
            }

            val idleMin = pingResult.minOrNull() ?: pingResult.first()
            val idleMax = pingResult.maxOrNull() ?: idleMin
            val idleJitter = computeJitter(pingResult)
            val lossPct = (((totalProbes - pingResult.size) * 100f) / totalProbes).coerceIn(0f, 100f)

            ping = "$idleMin"
            jitter = "$idleJitter"

            // Download (4 параллельных потока, ~7.5 сек)
            val (dlBytesResult, dlLoadedPings) = withContext(Dispatchers.IO) {
                val totalBytes = AtomicLong(0L)
                val lastReportedBytes = AtomicLong(0L)
                val speedSamples = mutableListOf<Float>()
                val loadedPings = mutableListOf<Int>()
                val startMs = SystemClock.elapsedRealtime()
                val endMs = startMs + DL_DURATION_MS

                val workers = List(DL_STREAMS) {
                    launch(Dispatchers.IO) {
                        val buf = ByteArray(32 * 1024)
                        while (isActive && SystemClock.elapsedRealtime() < endMs) {
                            var conn: HttpURLConnection? = null
                            try {
                                val url = URL("https://speed.cloudflare.com/__down?bytes=25000000&r=${System.nanoTime()}")
                                conn = (url.openConnection() as HttpURLConnection).apply {
                                    connectTimeout = 4500
                                    readTimeout = 5000
                                    useCaches = false
                                    setRequestProperty("Cache-Control", "no-cache")
                                }
                                conn.connect()
                                if (conn.responseCode !in 200..299) break
                                conn.inputStream.use { input ->
                                    while (isActive && SystemClock.elapsedRealtime() < endMs) {
                                        val read = input.read(buf)
                                        if (read <= 0) break
                                        totalBytes.addAndGet(read.toLong())
                                    }
                                }
                            } catch (_: Exception) {
                                delay(120)
                            } finally {
                                conn?.disconnect()
                            }
                        }
                    }
                }

                val pingJob = launch(Dispatchers.IO) {
                    delay(900)
                    repeat(3) {
                        if (!isActive || SystemClock.elapsedRealtime() >= endMs) return@launch
                        probeTcpPing(900)?.let { lp ->
                            synchronized(loadedPings) { loadedPings.add(lp) }
                            withContext(Dispatchers.Main) { pingDl = "$lp" }
                        }
                        delay(1700)
                    }
                }

                var prevBytes = 0L
                var prevTime = startMs
                while (isActive && SystemClock.elapsedRealtime() < endMs) {
                    delay(200)
                    val now = SystemClock.elapsedRealtime()
                    val bytesNow = totalBytes.get()
                    val dt = (now - prevTime).coerceAtLeast(1L) / 1000.0
                    val deltaBytes = bytesNow - prevBytes
                    prevBytes = bytesNow
                    prevTime = now

                    val instantKbs = ((deltaBytes / 1024.0) / dt).toFloat()
                    if (now - startMs > 1000L && instantKbs > 0f) {
                        speedSamples.add(instantKbs)
                    }
                    val elapsedSec = ((now - startMs).coerceAtLeast(100L)) / 1000.0
                    val avgKbs = ((bytesNow / 1024.0) / elapsedSec).toFloat()
                    val reported = lastReportedBytes.getAndSet(bytesNow)
                    val deltaMB = (bytesNow - reported) / (1024.0 * 1024.0)

                    withContext(Dispatchers.Main) {
                        cur = if (instantKbs > 0f) instantKbs else avgKbs
                        dl = avgKbs
                        if (deltaMB > 0.0) onTrafficMB(deltaMB)
                    }
                }

                pingJob.cancel()
                workers.forEach { it.cancel() }

                val finalBytes = totalBytes.get()
                val totalSec = ((SystemClock.elapsedRealtime() - startMs).coerceAtLeast(100L)) / 1000.0
                val fallbackKbs = ((finalBytes / 1024.0) / totalSec).toFloat()
                val finalKbs = if (speedSamples.size >= 4) computeTrimmedMean(speedSamples) else fallbackKbs
                val remMB = (finalBytes - lastReportedBytes.get()) / (1024.0 * 1024.0)
                val lpCopy = synchronized(loadedPings) { loadedPings.toList() }

                withContext(Dispatchers.Main) {
                    dl = finalKbs
                    cur = finalKbs
                    if (remMB > 0.0) onTrafficMB(remMB)
                    if (pingDl == "—") {
                        pingDl = "${lpCopy.average().takeIf { !it.isNaN() }?.roundToInt() ?: idleMin}"
                    }
                }
                finalBytes to lpCopy
            }

            if (dlBytesResult <= 0L) {
                phase = "idle"
                cur = 0f
                done("Ошибка измерения загрузки")
                return@launch
            }

            // Upload (2 параллельных потока, ~7.5 сек; считаем ТОЛЬКО после HTTP 200..299)
            phase = "ul"
            val (ulBytesResult, ulLoadedPings) = withContext(Dispatchers.IO) {
                val ackedBytes = AtomicLong(0L)
                val lastReportedBytes = AtomicLong(0L)
                val speedSamples = mutableListOf<Float>()
                val loadedPings = mutableListOf<Int>()
                val payload = ByteArray(UL_CHUNK_BYTES) { 0x41 }
                val startMs = SystemClock.elapsedRealtime()
                val endMs = startMs + UL_DURATION_MS

                val workers = List(UL_STREAMS) {
                    launch(Dispatchers.IO) {
                        while (isActive && SystemClock.elapsedRealtime() < endMs) {
                            var conn: HttpURLConnection? = null
                            try {
                                val url = URL("https://speed.cloudflare.com/__up?r=${System.nanoTime()}")
                                conn = (url.openConnection() as HttpURLConnection).apply {
                                    requestMethod = "POST"
                                    doOutput = true
                                    connectTimeout = 4500
                                    readTimeout = 5000
                                    useCaches = false
                                    setFixedLengthStreamingMode(payload.size)
                                    setRequestProperty("Content-Type", "application/octet-stream")
                                }
                                conn.outputStream.use { out ->
                                    out.write(payload)
                                    out.flush()
                                }
                                val code = conn.responseCode
                                if (code in 200..299) {
                                    ackedBytes.addAndGet(payload.size.toLong())
                                }
                            } catch (_: Exception) {
                                delay(120)
                            } finally {
                                conn?.disconnect()
                            }
                        }
                    }
                }

                val pingJob = launch(Dispatchers.IO) {
                    delay(900)
                    repeat(3) {
                        if (!isActive || SystemClock.elapsedRealtime() >= endMs) return@launch
                        probeTcpPing(900)?.let { lp ->
                            synchronized(loadedPings) { loadedPings.add(lp) }
                            withContext(Dispatchers.Main) { pingUl = "$lp" }
                        }
                        delay(1700)
                    }
                }

                var prevBytes = 0L
                var prevTime = startMs
                while (isActive && SystemClock.elapsedRealtime() < endMs) {
                    delay(250)
                    val now = SystemClock.elapsedRealtime()
                    val bytesNow = ackedBytes.get()
                    val dt = (now - prevTime).coerceAtLeast(1L) / 1000.0
                    val deltaBytes = bytesNow - prevBytes
                    prevBytes = bytesNow
                    prevTime = now

                    val elapsedSec = ((now - startMs).coerceAtLeast(250L)) / 1000.0
                    val avgKbs = ((bytesNow / 1024.0) / elapsedSec).toFloat()
                    if (deltaBytes > 0L) {
                        val instantKbs = ((deltaBytes / 1024.0) / dt).toFloat()
                        if (now - startMs > 1000L) speedSamples.add(instantKbs)
                    }
                    val reported = lastReportedBytes.getAndSet(bytesNow)
                    val deltaMB = (bytesNow - reported) / (1024.0 * 1024.0)

                    withContext(Dispatchers.Main) {
                        cur = avgKbs
                        ul = avgKbs
                        if (deltaMB > 0.0) onTrafficMB(deltaMB)
                    }
                }

                pingJob.cancel()
                workers.forEach { it.cancel() }

                val finalBytes = ackedBytes.get()
                val totalSec = ((SystemClock.elapsedRealtime() - startMs).coerceAtLeast(250L)) / 1000.0
                val fallbackKbs = ((finalBytes / 1024.0) / totalSec).toFloat()
                val finalKbs = if (speedSamples.size >= 4) computeTrimmedMean(speedSamples) else fallbackKbs
                val remMB = (finalBytes - lastReportedBytes.get()) / (1024.0 * 1024.0)
                val lpCopy = synchronized(loadedPings) { loadedPings.toList() }

                withContext(Dispatchers.Main) {
                    ul = finalKbs
                    cur = finalKbs
                    if (remMB > 0.0) onTrafficMB(remMB)
                    if (pingUl == "—") {
                        pingUl = "${lpCopy.average().takeIf { !it.isNaN() }?.roundToInt() ?: idleMin}"
                    }
                }
                finalBytes to lpCopy
            }

            phase = "done"
            cur = dl
            rate(idleMin, idleJitter)

            val dlList = if (dlLoadedPings.isNotEmpty()) dlLoadedPings else listOf(idleMin)
            val ulList = if (ulLoadedPings.isNotEmpty()) ulLoadedPings else listOf(idleMin)
            val internalIp = withContext(Dispatchers.IO) { getLocalIpAddress() }

            val record = SpeedRecord(
                id = System.currentTimeMillis().toString(),
                timestampMs = System.currentTimeMillis(),
                netLabel = netLabel,
                operator = "activ",
                deviceModel = Build.MODEL,
                serverName = region.server,
                serverCity = region.city,
                downMbps = dl * 8f / 1000f,
                upMbps = ul * 8f / 1000f,
                usedDownMB = (dlBytesResult / (1024.0 * 1024.0)).toFloat(),
                usedUpMB = (ulBytesResult / (1024.0 * 1024.0)).toFloat(),
                idlePing = idleMin,
                idleMin = idleMin,
                idleMax = idleMax,
                idleJitter = idleJitter,
                dlPing = dlList.average().roundToInt(),
                dlMin = dlList.minOrNull() ?: idleMin,
                dlMax = dlList.maxOrNull() ?: idleMin,
                dlJitter = computeJitter(dlList),
                ulPing = ulList.average().roundToInt(),
                ulMin = ulList.minOrNull() ?: idleMin,
                ulMax = ulList.maxOrNull() ?: idleMin,
                ulJitter = computeJitter(ulList),
                packetLossPct = lossPct.roundToInt(),
                userLat = 0.0,
                userLng = 0.0,
                serverLat = 0.0,
                serverLng = 0.0,
                internalIp = internalIp,
                externalIp = "—"
            )
            SpeedHistoryStore.add(context, record)
            onRecordSaved()

            done("Тест завершён")
        }
    }

    private fun rate(p: Int, j: Int) {
        val d = dl * 8 / 1000
        val u = ul * 8 / 1000
        val web = if (d >= 15 && p <= 45) 5 else if (d >= 5 && p <= 90) 4 else if (d >= 2 && p <= 150) 3 else if (d >= .5f) 2 else 1
        val game = if (p <= 20 && j <= 8 && d >= 3) 5 else if (p <= 40 && j <= 18 && d >= 1.5f) 4 else if (p <= 70 && j <= 30) 3 else if (p <= 110) 2 else 1
        val video = if (d >= 25 && j <= 35) 5 else if (d >= 8) 4 else if (d >= 3.5f) 3 else if (d >= 1.2f) 2 else 1
        val call = if (u >= 3.8f && d >= 3.8f && p <= 50 && j <= 20) 5 else if (u >= 1.8f && d >= 1.8f && p <= 90 && j <= 30) 4
            else if (u >= 1 && d >= 1 && p <= 150) 3 else if (u >= .4f) 2 else 1
        scores = listOf(web, game, video, call)
        reasons = listOf(
            "Сайт: ↓ ${"%.1f".format(Locale.US, d)} Mbps · Ping $p мс",
            "Игры: Ping $p мс · Jitter $j мс (5/5 ≤ 20 мс)",
            "Видео: ↓ ${"%.1f".format(Locale.US, d)} Mbps (4K ≥ 25, HD ≥ 8)",
            "Zoom: ↑ ${"%.1f".format(Locale.US, u)} Mbps · Ping $p мс · Jitter $j мс"
        )
    }
}

private fun sector(c: Offset, rIn: Float, rOut: Float, a: Float, sweep: Float) = Path().apply {
    arcTo(Rect(c, rOut), a, sweep, true)
    arcTo(Rect(c, rIn), a + sweep, -sweep, false)
    close()
}

@Composable
private fun Dial(s: Speed, modifier: Modifier) {
    var angle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(s.testing) {
        while (s.testing) withFrameNanos { angle = (angle + 1.03f) % 360 }
    }
    val value by animateFloatAsState(s.cur, label = "dial")

    Canvas(modifier) {
        scale(size.width / 496f, Offset.Zero) {
            val c = Offset(248f, 248f)
            fun radial(r: Float, center: Offset, vararg stops: Pair<Float, Color>) =
                Brush.radialGradient(*stops, center = center, radius = r)
            fun w(a: Float) = Color.White.copy(alpha = a)

            drawCircle(
                radial(280f, c - Offset(48f, 52f), 0f to Color(0xFF1C1F26), .55f to Color(0xFF08090C), 1f to Color(0xFF010102)),
                234f, c
            )
            val exact = blocks(value, s.maxScaleKbs)
            if (exact > .1f) {
                val glow = if (exact >= 13.5f) Color(0x242E9462) else if (exact >= 8.5f) Color(0x26BA521E) else Color(0x24C48A2A)
                drawCircle(radial(212f, c, .46f to Color.Transparent, .75f to glow, 1f to Color.Transparent), 212f, c)
            }
            for (i in 0 until 18) {
                val a = 90f + i * 20f + 1.29f
                val sweep = 17.42f
                val bed = sector(c, 128f, 186f, a, sweep)
                drawPath(bed, Color(0xEB121419))
                drawPath(bed, w(.07f), style = Stroke(1.6f))
                val f = (exact - i).coerceIn(0f, 1f)
                if (f <= .01f) continue
                val colors = when {
                    i < 8 -> listOf(Color(0x9E5C3A0E), Color(0xC2B07822), Color(0xD6DAA444))
                    i < 13 -> listOf(Color(0xA6581E0E), Color(0xC7A8481E), Color(0xDBD46C34))
                    else -> listOf(Color(0xA8123E2A), Color(0xC7267650), Color(0xDB42A876))
                }
                val part = sector(c, 128f, 186f, a, sweep * f)
                drawPath(part, colors[1].copy(alpha = .25f), style = Stroke(7f))
                drawPath(part, radial(186f, c, .69f to colors[0], .86f to colors[1], 1f to colors[2]))
                val edge = max(0f, sweep * f - 1.7f)
                drawArc(w(.28f), a + .86f, edge, false, c - Offset(185f, 185f), Size(370f, 370f), style = Stroke(1.25f))
                drawArc(Color(0x7A000000), a + .86f, edge, false, c - Offset(129f, 129f), Size(258f, 258f), style = Stroke(1.2f))
            }
            fun tick(deg: Float, r0: Float, r1: Float, color: Color, width: Float) {
                val r = Math.toRadians(deg.toDouble())
                val d = Offset(cos(r).toFloat(), sin(r).toFloat())
                drawLine(color, c + d * r0, c + d * r1, width)
            }
            for (t in 0 until 72) {
                val major = t % 6 == 0
                tick(t * 5f + angle, if (major) 196f else 202f, 213f, w(if (major) .48f else .18f), if (major) 2f else 1.2f)
            }
            val box = c - Offset(224f, 224f)
            drawArc(w(.22f), -165.6f, 126f, false, box, Size(448f, 448f), style = Stroke(2.4f))
            drawArc(w(.08f), 14.4f, 115.2f, false, box, Size(448f, 448f), style = Stroke(1.6f))
            drawCircle(radial(140f, c - Offset(26f, 32f), 0f to Color(0xFF23262E), .55f to Color(0xFF0D0E12), 1f to Color(0xFF040507)), 116f, c)
            for (n in 0 until 84) tick(n * 360f / 84 + angle * .4f, 107f, 116f, if (n % 2 == 0) w(.12f) else Color(0xA6000000), 1.8f)
            drawCircle(radial(115f, c - Offset(18f, 26f), 0f to Color(0xFF191C22), .7f to Color(0xFF07080A), 1f to Color(0xFF020203)), 96f, c)
            drawCircle(w(.14f), 96f, c, style = Stroke(1.5f))
        }
    }
}

@Composable
private fun Icon3D(id: Int, size: Int) =
    Image(painterResource(id), null, Modifier.size(size.dp).clip(RoundedCornerShape((size / 4).dp)))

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
    fun toast(m: String) = Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show()

    var displayUnit by remember(unit) { mutableStateOf(if (unit == "mbs") "mbs" else "mbps") }
    var activeQuickMode by remember { mutableStateOf<QuickModeType?>(null) }

    var history by remember { mutableStateOf(SpeedHistoryStore.load(ctx)) }
    var showHistory by remember { mutableStateOf(false) }
    var selectedRecord by remember { mutableStateOf<SpeedRecord?>(null) }
    var showRouteMap by remember { mutableStateOf(false) }

    val start = {
        s.run(
            context = ctx,
            scope = scope,
            region = region,
            onTrafficMB = onTrafficMB,
            onRecordSaved = { history = SpeedHistoryStore.load(ctx) },
            done = ::toast
        )
    }

    var siteOn by remember { mutableStateOf(QuickModePrefs.isAdBlockOn(ctx)) }
    var gameOn by remember { mutableStateOf(QuickModePrefs.isGameOptOn(ctx)) }
    var videoOn by remember { mutableStateOf(QuickModePrefs.isVideoBoostOn(ctx)) }
    var zoomOn by remember { mutableStateOf(QuickModePrefs.isZoomOn(ctx)) }

    LaunchedEffect(activeQuickMode) {
        siteOn = QuickModePrefs.isAdBlockOn(ctx)
        gameOn = QuickModePrefs.isGameOptOn(ctx)
        videoOn = QuickModePrefs.isVideoBoostOn(ctx)
        zoomOn = QuickModePrefs.isZoomOn(ctx)
    }

    LaunchedEffect(Unit) {
        val (lbl, scaleMax) = detectNetLabel(ctx)
        s.netLabel = lbl
        s.maxScaleKbs = scaleMax
        history = SpeedHistoryStore.load(ctx)
    }

    BackHandler(enabled = showRouteMap || selectedRecord != null || showHistory) {
        when {
            showRouteMap -> showRouteMap = false
            selectedRecord != null -> selectedRecord = null
            showHistory -> showHistory = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(13.dp, 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple("Скачать", s.dl, "dl"), Triple("Загрузить", s.ul, "ul")).forEach { (name, v, ph) ->
                    val border = if (s.phase != ph) Line else if (ph == "dl") Color(0x73E6A825) else Color(0x73E06024)
                    val f = fmt(v, displayUnit)
                    Row(
                        Modifier.weight(1f).glass(15.dp, border, Color(0xFF050608), Color(0xFF0D0F13)).padding(9.dp, 8.dp),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically
                    ) {
                        T(name, 11f, Muted)
                        Row(verticalAlignment = Alignment.Bottom) {
                            T(if (v > 0) f.first else "—", 16.5f)
                            T(" " + if (v > 0) f.second else if (displayUnit == "mbs") "MB/s" else "Mbps", 9.5f, Muted)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.SpaceBetween) {
                T("Ping ${s.ping}", 10.5f, if (s.ping != "—") accent else Muted)
                T("↓ ${s.pingDl}", 10.5f, Muted)
                T("↑ ${s.pingUl}", 10.5f, Muted)
                T("Jitter ${s.jitter}", 10.5f, Muted)
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("mbps" to "Mbps", "mbs" to "MB/s").forEach { (key, label) ->
                    val sel = displayUnit == key
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (sel) accent.copy(alpha = 0.16f) else Color(0xFF0B0E12))
                            .border(1.dp, if (sel) accent else Line, RoundedCornerShape(999.dp))
                            .clickable { displayUnit = key }
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        T(label, 10f, if (sel) accent else Muted)
                    }
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(accent.copy(alpha = 0.12f))
                        .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                        .clickable {
                            history = SpeedHistoryStore.load(ctx)
                            showHistory = true
                        }
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    T("Результаты (${history.size})", 10f, accent)
                }
            }

            Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
                Box(Modifier.size(248.dp).clickable(null, null) { start() }, Alignment.Center) {
                    Dial(s, Modifier.fillMaxSize())
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val idle = s.phase == "idle"
                        val curFmt = fmt(s.cur, displayUnit)
                        T(when (s.phase) { "dl" -> "СКАЧИВАНИЕ"; "ul" -> "ЗАГРУЗКА"; else -> s.netLabel }, 8.5f, Color(0x7AFFFFFF))
                        T(if (idle) "СТАРТ" else curFmt.first, if (idle) 19f else 32f)
                        val b = blocks(s.cur, s.maxScaleKbs)
                        T(
                            if (idle) "ТЕСТ" else curFmt.second,
                            10f,
                            if (b >= 13.5f) Color(0xFF36B877) else if (b >= 8.5f) Color(0xFFEA6F24) else Color(0xFFF2B638)
                        )
                    }
                }
                T(
                    if (s.phase == "done") "ГОТОВО · ПОВТОР" else if (s.phase == "idle") "НАЖМИТЕ ТЕСТ" else "",
                    12.5f,
                    if (s.phase == "done") Color(0xFFCBD5E1) else Muted,
                    modifier = Modifier.padding(top = 10.dp).clickable(enabled = !s.testing) { start() }
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                val icons = listOf(R.drawable.q_web, R.drawable.q_game, R.drawable.q_video, R.drawable.q_call)
                val modes = listOf(QuickModeType.SITE, QuickModeType.GAMES, QuickModeType.VIDEO, QuickModeType.ZOOM)
                val actives = listOf(siteOn, gameOn, videoOn, zoomOn)

                listOf("Сайт", "Игры", "Видео", "Zoom").forEachIndexed { i, name ->
                    val borderColor = if (actives[i]) accent.copy(alpha = 0.7f) else Line
                    Column(
                        Modifier
                            .weight(1f)
                            .glass(15.dp, borderColor, Color(0xFF101115), Color(0xFF050507))
                            .clickable { activeQuickMode = modes[i] }
                            .padding(3.dp, 6.dp),
                        Arrangement.spacedBy(3.dp),
                        Alignment.CenterHorizontally
                    ) {
                        Icon3D(icons[i], 44)
                        T(name, 9.5f, if (actives[i]) accent else Color(0xFF8D97A8))
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            val n = s.scores[i]
                            val on = listOf(0xFFC94242, 0xFFD96E2C, 0xFFD6A43E, 0xFF52A67A, 0xFF2EA46E)
                            repeat(5) { d ->
                                Box(
                                    Modifier.size(4.dp).background(
                                        if (d < n) Color(on[n - 1]) else Color(0xFF1F232C),
                                        RoundedCornerShape(2.dp)
                                    )
                                )
                            }
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Icon3D(R.drawable.ic_phone, 30)
                    Column(Modifier.padding(start = 6.dp)) {
                        T("activ", 11f)
                        T(Build.MODEL, 10f, Muted, false)
                    }
                }
                Box(Modifier.size(1.dp, 22.dp).background(Color(0x1AFFFFFF)))
                Row(
                    Modifier
                        .weight(1f)
                        .clickable { onOpenRegionPicker() }
                        .padding(vertical = 2.dp),
                    Arrangement.End,
                    Alignment.CenterVertically
                ) {
                    Column(Modifier.padding(end = 6.dp), horizontalAlignment = Alignment.End) {
                        T(region.server, 11f)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            T("${region.city} ", 10f, Muted, false)
                            T("▾", 10f, accent, false)
                        }
                    }
                    Icon3D(R.drawable.ic_server, 30)
                }
            }
        }

        // Полноэкранная панель режимов (Сайт / Оптимизация игры / Видео / Zoom)
        activeQuickMode?.let { mode ->
            QuickModeOverlay(
                mode = mode,
                onClose = { activeQuickMode = null }
            )
        }

        // История результатов
        if (showHistory) {
            SpeedHistoryScreen(
                records = history,
                accent = accent,
                onSelect = { selectedRecord = it },
                onClearAll = {
                    SpeedHistoryStore.clear(ctx)
                    history = emptyList()
                },
                onClose = { showHistory = false }
            )
        }

        // Детали выбранного теста
        selectedRecord?.let { rec ->
            if (showRouteMap) {
                SpeedRouteMapScreen(
                    record = rec,
                    accent = accent,
                    onBack = { showRouteMap = false }
                )
            } else {
                SpeedDetailScreen(
                    record = rec,
                    accent = accent,
                    onBack = { selectedRecord = null },
                    onOpenRouteMap = { showRouteMap = true },
                    onDelete = {
                        selectedRecord = null
                        history = SpeedHistoryStore.load(ctx)
                    },
                    onCloseAll = {
                        showRouteMap = false
                        selectedRecord = null
                        showHistory = false
                    }
                )
            }
        }
    }
}
