package kz.ensignal.app

import android.os.Build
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
import java.util.Locale
import kotlin.math.*
import kotlin.random.Random

private const val GEN = "4G LTE"
private const val MAX_KBS = 12800f

fun fmt(kbs: Float, unit: String = "auto"): Pair<String, String> {
    val clean = max(0f, kbs)
    return when (unit) {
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

private fun blocks(kbs: Float) = (kbs / MAX_KBS * 18f).coerceIn(0f, 18f)

class Speed {
    var phase by mutableStateOf("idle")
    var cur by mutableFloatStateOf(0f)
    var dl by mutableFloatStateOf(0f)
    var ul by mutableFloatStateOf(0f)
    var ping by mutableStateOf("—")
    var pingDl by mutableStateOf("—")
    var pingUl by mutableStateOf("—")
    var jitter by mutableStateOf("—")
    var scores by mutableStateOf(listOf(0, 0, 0, 0))
    var reasons = listOf<String>()
    private var job: Job? = null
    val testing get() = phase == "dl" || phase == "ul"

    fun run(
        scope: CoroutineScope,
        region: Region,
        onTrafficMB: (Double) -> Unit,
        done: (String) -> Unit
    ) {
        job?.cancel()
        job = scope.launch {
            phase = "dl"; cur = 0f; dl = 0f; ul = 0f
            val p = (region.pingMin + Random.nextFloat() * (region.pingMax - region.pingMin)).roundToInt()
            val j = (4 + Random.nextFloat() * 24).roundToInt()
            ping = "$p"; jitter = "$j"; pingDl = "—"; pingUl = "—"
            val targetDl = MAX_KBS * (.28f + Random.nextFloat() * .72f)
            val targetUl = targetDl * (.28f + Random.nextFloat() * .35f)
            for (step in 1..44) {
                delay(135)
                if (step <= 24) {
                    cur = max(12f, targetDl * (step / 24f).pow(1.1f) + sin(step * .85f) * MAX_KBS * .04f)
                    dl = cur
                    pingDl = "${(p * 1.4f + Random.nextFloat() * 14).roundToInt()}"
                    onTrafficMB((cur / 1024.0) * 0.14)
                } else if (step == 25) {
                    phase = "ul"
                } else {
                    cur = max(8f, targetUl * ((step - 25) / 19f).pow(1.05f) + cos(step * .85f) * MAX_KBS * .025f)
                    ul = cur
                    pingUl = "${(p * 1.8f + Random.nextFloat() * 18).roundToInt()}"
                    onTrafficMB((cur / 1024.0) * 0.10)
                }
            }
            delay(135)
            phase = "done"; cur = dl
            rate(p, j)
            done("$GEN · ${"%.2f".format(Locale.US, blocks(dl))}/18 блоков")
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
    val value by androidx.compose.animation.core.animateFloatAsState(s.cur, label = "dial")

    Canvas(modifier) {
        scale(size.width / 496f, Offset.Zero) {
            val c = Offset(248f, 248f)
            fun radial(r: Float, center: Offset, vararg stops: Pair<Float, Color>) =
                Brush.radialGradient(*stops, center = center, radius = r)
            fun w(a: Float) = Color.White.copy(alpha = a)

            drawCircle(radial(280f, c - Offset(48f, 52f), 0f to Color(0xFF1C1F26), .55f to Color(0xFF08090C), 1f to Color(0xFF010102)), 234f, c)
            val exact = blocks(value)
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
    val start = { s.run(scope, region, onTrafficMB, ::toast) }

    Column(Modifier.fillMaxSize().padding(13.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Triple("Скачать", s.dl, "dl"), Triple("Загрузить", s.ul, "ul")).forEach { (name, v, ph) ->
                val border = if (s.phase != ph) Line else if (ph == "dl") Color(0x73E6A825) else Color(0x73E06024)
                val f = fmt(v, unit)
                Row(
                    Modifier.weight(1f).glass(15.dp, border, Color(0xFF050608), Color(0xFF0D0F13)).padding(9.dp, 8.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically
                ) {
                    T(name, 11f, Muted)
                    Row(verticalAlignment = Alignment.Bottom) {
                        T(if (v > 0) f.first else "—", 16.5f)
                        T(" " + if (v > 0) f.second else if (unit == "mbs") "MB/s" else "KB/s", 9.5f, Muted)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.SpaceBetween) {
            T("Ping ${s.ping}", 10.5f, Muted)
            T("↓ ${s.pingDl}", 10.5f, Muted)
            T("↑ ${s.pingUl}", 10.5f, Muted)
            T("Jitter ${s.jitter}", 10.5f, Muted)
        }
        Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
            Box(Modifier.size(248.dp).clickable(null, null) { start() }, Alignment.Center) {
                Dial(s, Modifier.fillMaxSize())
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val idle = s.phase == "idle"
                    val curFmt = fmt(s.cur, unit)
                    T(when (s.phase) { "dl" -> "СКАЧИВАНИЕ"; "ul" -> "ЗАГРУЗКА"; else -> GEN }, 8.5f, Color(0x7AFFFFFF))
                    T(if (idle) "СТАРТ" else curFmt.first, if (idle) 19f else 32f)
                    val b = blocks(s.cur)
                    T(
                        if (idle) "ТЕСТ" else curFmt.second,
                        10f,
                        if (b >= 13.5f) Color(0xFF36B877) else if (b >= 8.5f) Color(0xFFEA6F24) else Color(0xFFF2B638)
                    )
                }
            }
            T(
                if (s.phase == "done") "ГОТОВО · ПОВТОР" else "",
                13f,
                Color(0xFFCBD5E1),
                modifier = Modifier.padding(top = 10.dp).clickable(enabled = s.phase == "done") { start() }
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            val icons = listOf(R.drawable.q_web, R.drawable.q_game, R.drawable.q_video, R.drawable.q_call)
            listOf("Сайт", "Игры", "Видео", "Zoom").forEachIndexed { i, name ->
                Column(
                    Modifier.weight(1f).glass(15.dp, Line, Color(0xFF101115), Color(0xFF050507))
                        .clickable { s.reasons.getOrNull(i)?.let(::toast) }.padding(3.dp, 6.dp),
                    Arrangement.spacedBy(3.dp),
                    Alignment.CenterHorizontally
                ) {
                    Icon3D(icons[i], 44)
                    T(name, 9.5f, Color(0xFF8D97A8))
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        val n = s.scores[i]
                        val on = listOf(0xFFC94242, 0xFFD96E2C, 0xFFD6A43E, 0xFF52A67A, 0xFF2EA46E)
                        repeat(5) { d ->
                            Box(Modifier.size(4.dp).background(if (d < n) Color(on[n - 1]) else Color(0xFF1F232C), RoundedCornerShape(2.dp)))
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Icon3D(R.drawable.ic_phone, 30)
                Column(Modifier.padding(start = 6.dp)) {
                    T("Kcell/activ", 11f)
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
}
