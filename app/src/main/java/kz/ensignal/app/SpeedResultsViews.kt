package kz.ensignal.app

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.*

data class SpeedRecord(
    val id: String,
    val timestampMs: Long,
    val netLabel: String,
    val operator: String,
    val deviceModel: String,
    val serverName: String,
    val serverCity: String,
    val downMbps: Double,
    val upMbps: Double,
    val usedDownMB: Double,
    val usedUpMB: Double,
    val idlePing: Int,
    val idleMin: Int,
    val idleMax: Int,
    val idleJitter: Int,
    val dlPing: Int,
    val dlMin: Int,
    val dlMax: Int,
    val dlJitter: Int,
    val ulPing: Int,
    val ulMin: Int,
    val ulMax: Int,
    val ulJitter: Int,
    val packetLossPct: Double,
    val userLat: Double,
    val userLng: Double,
    val serverLat: Double,
    val serverLng: Double,
    val internalIp: String,
    val externalIp: String
) {
    val shortDate: String
        get() = SimpleDateFormat("dd.MM.yy", Locale.US).format(Date(timestampMs))

    val shortTime: String
        get() = SimpleDateFormat("HH:mm", Locale.US).format(Date(timestampMs))

    val fullDateTime: String
        get() = SimpleDateFormat("dd.MM.yy, HH:mm", Locale.US).format(Date(timestampMs))

    val netBadge: String
        get() = when {
            netLabel.contains("WI-FI", true) -> "Wi-Fi"
            netLabel.contains("5G", true) -> "5G"
            netLabel.contains("4G", true) || netLabel.contains("LTE", true) -> "LTE"
            netLabel.contains("3G", true) -> "3G"
            else -> "NET"
        }
}

object SpeedHistoryStore {
    private const val PREF_NAME = "ensignal_history_v2"
    private const val KEY_LIST = "records_json"
    private const val MAX_ITEMS = 100

    fun load(ctx: Context): List<SpeedRecord> {
        val raw = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_LIST, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        SpeedRecord(
                            id = o.optString("id"),
                            timestampMs = o.optLong("timestampMs"),
                            netLabel = o.optString("netLabel", "4G LTE"),
                            operator = o.optString("operator", "Сеть"),
                            deviceModel = o.optString("deviceModel", android.os.Build.MODEL),
                            serverName = o.optString("serverName", "Cloudflare"),
                            serverCity = o.optString("serverCity", ""),
                            downMbps = o.optDouble("downMbps", 0.0),
                            upMbps = o.optDouble("upMbps", 0.0),
                            usedDownMB = o.optDouble("usedDownMB", 0.0),
                            usedUpMB = o.optDouble("usedUpMB", 0.0),
                            idlePing = o.optInt("idlePing", 0),
                            idleMin = o.optInt("idleMin", 0),
                            idleMax = o.optInt("idleMax", 0),
                            idleJitter = o.optInt("idleJitter", 0),
                            dlPing = o.optInt("dlPing", 0),
                            dlMin = o.optInt("dlMin", 0),
                            dlMax = o.optInt("dlMax", 0),
                            dlJitter = o.optInt("dlJitter", 0),
                            ulPing = o.optInt("ulPing", 0),
                            ulMin = o.optInt("ulMin", 0),
                            ulMax = o.optInt("ulMax", 0),
                            ulJitter = o.optInt("ulJitter", 0),
                            packetLossPct = o.optDouble("packetLossPct", 0.0),
                            userLat = o.optDouble("userLat", 42.3167),
                            userLng = o.optDouble("userLng", 69.5958),
                            serverLat = o.optDouble("serverLat", 42.3167),
                            serverLng = o.optDouble("serverLng", 69.5958),
                            internalIp = o.optString("internalIp", "—"),
                            externalIp = o.optString("externalIp", "—")
                        )
                    )
                }
            }.sortedByDescending { it.timestampMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun save(ctx: Context, list: List<SpeedRecord>) {
        val arr = JSONArray()
        list.take(MAX_ITEMS).forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("timestampMs", r.timestampMs)
                    put("netLabel", r.netLabel)
                    put("operator", r.operator)
                    put("deviceModel", r.deviceModel)
                    put("serverName", r.serverName)
                    put("serverCity", r.serverCity)
                    put("downMbps", r.downMbps)
                    put("upMbps", r.upMbps)
                    put("usedDownMB", r.usedDownMB)
                    put("usedUpMB", r.usedUpMB)
                    put("idlePing", r.idlePing)
                    put("idleMin", r.idleMin)
                    put("idleMax", r.idleMax)
                    put("idleJitter", r.idleJitter)
                    put("dlPing", r.dlPing)
                    put("dlMin", r.dlMin)
                    put("dlMax", r.dlMax)
                    put("dlJitter", r.dlJitter)
                    put("ulPing", r.ulPing)
                    put("ulMin", r.ulMin)
                    put("ulMax", r.ulMax)
                    put("ulJitter", r.ulJitter)
                    put("packetLossPct", r.packetLossPct)
                    put("userLat", r.userLat)
                    put("userLng", r.userLng)
                    put("serverLat", r.serverLat)
                    put("serverLng", r.serverLng)
                    put("internalIp", r.internalIp)
                    put("externalIp", r.externalIp)
                }
            )
        }
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LIST, arr.toString())
            .apply()
    }

    fun add(ctx: Context, record: SpeedRecord): List<SpeedRecord> {
        val updated = (listOf(record) + load(ctx)).take(MAX_ITEMS)
        save(ctx, updated)
        return updated
    }

    fun delete(ctx: Context, id: String): List<SpeedRecord> {
        val updated = load(ctx).filterNot { it.id == id }
        save(ctx, updated)
        return updated
    }

    fun clear(ctx: Context) {
        save(ctx, emptyList())
    }

    fun formatReport(r: SpeedRecord): String = buildString {
        appendLine("ENsignal · ID ${r.id}")
        appendLine("${r.fullDateTime} · ${r.netLabel} (${r.operator})")
        appendLine("Устройство: ${r.deviceModel}")
        appendLine("Сервер: ${r.serverName}${if (r.serverCity.isNotBlank()) " · ${r.serverCity}" else ""}")
        appendLine(String.format(Locale.US, "Скачать: %.1f Мбит/с (%.2f МБ/с) · %.1f МБ", r.downMbps, r.downMbps / 8.0, r.usedDownMB))
        appendLine(String.format(Locale.US, "Загрузить: %.1f Мбит/с (%.2f МБ/с) · %.1f МБ", r.upMbps, r.upMbps / 8.0, r.usedUpMB))
        appendLine("Ping: ${r.idlePing} мс (мин ${r.idleMin}, макс ${r.idleMax}, jitter ${r.idleJitter})")
        appendLine("Ping ↓: ${r.dlPing} мс (jitter ${r.dlJitter}) · Ping ↑: ${r.ulPing} мс (jitter ${r.ulJitter})")
        appendLine(String.format(Locale.US, "Потеря пакетов: %.1f%%", r.packetLossPct))
        appendLine("Внутренний IP: ${r.internalIp}")
        appendLine("Внешний IP: ${r.externalIp}")
    }.trim()
}

private fun fmtMbps(v: Double): String =
    when {
        v >= 100.0 -> String.format(Locale.US, "%.0f", v)
        v >= 10.0 -> String.format(Locale.US, "%.1f", v)
        else -> String.format(Locale.US, "%.2f", v)
    }

@Composable
fun SpeedHistoryScreen(
    records: List<SpeedRecord>,
    accent: Color,
    onSelect: (SpeedRecord) -> Unit,
    onClearAll: () -> Unit,
    onClose: () -> Unit
) {
    var chartMode by remember { mutableStateOf("dl") }
    val chartValues = remember(records, chartMode) {
        records.reversed().map { if (chartMode == "dl") it.downMbps else it.upMbps }
    }
    val maxVal = remember(chartValues) {
        val rawMax = chartValues.maxOrNull() ?: 10.0
        when {
            rawMax <= 20.0 -> 20.0
            rawMax <= 50.0 -> 50.0
            rawMax <= 100.0 -> 100.0
            rawMax <= 200.0 -> 200.0
            rawMax <= 400.0 -> 400.0
            else -> ceil(rawMax / 100.0) * 100.0
        }
    }
    val peakVal = chartValues.maxOrNull() ?: 0.0
    val firstDate = records.lastOrNull()?.shortDate ?: ""
    val lastDate = records.firstOrNull()?.shortDate ?: ""

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                Modifier
                    .size(32.dp)
                    .glass(10.dp)
                    .clickable { onClose() },
                contentAlignment = Alignment.Center
            ) { T("←", 15f) }
            T("РЕЗУЛЬТАТ", 14f)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (records.isNotEmpty()) {
                    Box(
                        Modifier
                            .glass(10.dp, Color(0x28E5484D))
                            .clickable { onClearAll() }
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) { T("Очистить", 9.8f, PingRed) }
                }
                Box(
                    Modifier
                        .size(32.dp)
                        .glass(10.dp)
                        .clickable { onClose() },
                    contentAlignment = Alignment.Center
                ) { T("×", 16f, Color(0xFFCBD5E1)) }
            }
        }
        HorizontalDivider(color = Line)

        Row(
            Modifier
                .fillMaxWidth()
                .padding(14.dp, 10.dp, 14.dp, 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("dl" to "↓ Скачать", "ul" to "↑ Загрузить").forEach { (id, label) ->
                val active = chartMode == id
                Box(
                    Modifier
                        .padding(horizontal = 6.dp)
                        .glass(999.dp, if (active) accent else Line)
                        .clickable { chartMode = id }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    T(label, 11f, if (active) accent else Muted)
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .glass(16.dp)
                .padding(12.dp, 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                T("Мбит/с", 10f, Muted, false)
                if (peakVal > 0.0) {
                    Box(
                        Modifier
                            .background(accent.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        T("Пик: ${fmtMbps(peakVal)} Мбит/с", 9.8f, accent)
                    }
                }
            }
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(118.dp)
            ) {
                val leftPad = 36.dp.toPx()
                val topPad = 8.dp.toPx()
                val bottomPad = 8.dp.toPx()
                val chartW = (size.width - leftPad - 8.dp.toPx()).coerceAtLeast(1f)
                val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                val steps = 4
                val textPaint = android.graphics.Paint().apply {
                    isAntiAlias = true
                    color = android.graphics.Color.parseColor("#788294")
                    textSize = 9.5.dp.toPx()
                }
                for (i in 0..steps) {
                    val frac = i.toFloat() / steps
                    val y = topPad + chartH * (1f - frac)
                    drawLine(
                        color = Color.White.copy(alpha = 0.08f),
                        start = Offset(leftPad, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f
                    )
                    val labelVal = (maxVal * frac).roundToInt().toString()
                    drawContext.canvas.nativeCanvas.drawText(labelVal, 0f, y + 3.dp.toPx(), textPaint)
                }

                if (chartValues.isNotEmpty()) {
                    val dotColor = if (chartMode == "dl") accent else Color(0xFFE06F24)
                    val denom = (chartValues.size - 1).coerceAtLeast(1)
                    chartValues.forEachIndexed { idx, v ->
                        val x = if (chartValues.size == 1) {
                            leftPad + chartW * 0.5f
                        } else {
                            leftPad + chartW * (idx.toFloat() / denom)
                        }
                        val norm = (v / maxVal).coerceIn(0.0, 1.0).toFloat()
                        val y = topPad + chartH * (1f - norm)
                        drawCircle(dotColor.copy(alpha = 0.25f), radius = 8.dp.toPx(), center = Offset(x, y))
                        drawCircle(dotColor, radius = 3.8.dp.toPx(), center = Offset(x, y))
                    }
                }
            }
            if (firstDate.isNotBlank()) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    T(firstDate, 9.5f, Muted, false)
                    T(lastDate, 9.5f, Muted, false)
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            T("Тип", 10.5f, Muted, false, Modifier.width(52.dp))
            T("Дата", 10.5f, Muted, false, Modifier.weight(1f))
            T("↓ Mbps", 10.5f, Muted, false, Modifier.width(68.dp))
            T("↑ Mbps", 10.5f, Muted, false, Modifier.width(68.dp))
            Spacer(Modifier.width(18.dp))
        }
        HorizontalDivider(color = Line)

        if (records.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                T("История тестов пуста", 12f, Muted, false)
            }
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(records, key = { it.id }) { r ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(r) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.width(52.dp)) {
                            Box(
                                Modifier
                                    .glass(999.dp, Color(0x22FFFFFF))
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                T(r.netBadge, 9.5f, Color(0xFFCBD5E1))
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            T(r.shortDate, 11.5f)
                            T(r.shortTime, 9.5f, Muted, false)
                        }
                        T(fmtMbps(r.downMbps), 17f, TextMain, false, Modifier.width(68.dp))
                        T(fmtMbps(r.upMbps), 17f, TextMain, false, Modifier.width(68.dp))
                        T("›", 18f, Muted, false, Modifier.width(18.dp))
                    }
                    HorizontalDivider(color = Color(0x0DFFFFFF))
                }
            }
        }
    }
}

@Composable
fun SpeedDetailScreen(
    record: SpeedRecord,
    accent: Color,
    onOpenRouteMap: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
    onCloseAll: () -> Unit
) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                Modifier
                    .size(32.dp)
                    .glass(10.dp)
                    .clickable { onBack() },
                contentAlignment = Alignment.Center
            ) { T("←", 15f) }
            T("РЕЗУЛЬТАТ", 14f)
            Box(
                Modifier
                    .size(32.dp)
                    .glass(10.dp)
                    .clickable { onCloseAll() },
                contentAlignment = Alignment.Center
            ) { T("×", 16f, Color(0xFFCBD5E1)) }
        }
        HorizontalDivider(color = Line)

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(14.dp, 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column {
                    T(record.fullDateTime, 12f)
                    T("ID теста ${record.id}", 10f, Muted, false)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier
                            .glass(9.dp, accent.copy(alpha = 0.45f))
                            .clickable {
                                clipboard.setText(AnnotatedString(SpeedHistoryStore.formatReport(record)))
                                Toast.makeText(ctx, "Скопировано", Toast.LENGTH_SHORT).show()
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) { T("Копия", 10f, accent) }
                    Box(
                        Modifier
                            .glass(9.dp, Color(0x28E5484D))
                            .clickable { onDelete() }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) { T("Удалить", 10f, PingRed) }
                    Box(
                        Modifier
                            .glass(9.dp)
                            .clickable {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, SpeedHistoryStore.formatReport(record))
                                }
                                try {
                                    ctx.startActivity(Intent.createChooser(intent, "Поделиться результатом"))
                                } catch (_: Exception) {
                                }
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp)
                    ) { T("Подел.", 10f, TextMain) }
                }
            }

            T("СКОРОСТЬ", 11.5f, TextMain, modifier = Modifier.align(Alignment.CenterHorizontally))

            Column(
                Modifier
                    .fillMaxWidth()
                    .glass(16.dp)
                    .padding(14.dp, 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    T("↓  СКАЧАТЬ", 11.5f, accent)
                    Column(horizontalAlignment = Alignment.End) {
                        T(fmtMbps(record.downMbps), 30f, TextMain, false)
                        T(String.format(Locale.US, "Mbps  ·  %.2f MB/s", record.downMbps / 8.0), 10f, Muted, false)
                    }
                }
            }
            T(
                String.format(Locale.US, "Использованные данные: %.1f MB", record.usedDownMB),
                10f,
                Muted,
                false,
                Modifier.align(Alignment.CenterHorizontally)
            )

            Column(
                Modifier
                    .fillMaxWidth()
                    .glass(16.dp)
                    .padding(14.dp, 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    T("↑  ЗАГРУЗИТЬ", 11.5f, Color(0xFFE06F24))
                    Column(horizontalAlignment = Alignment.End) {
                        T(fmtMbps(record.upMbps), 30f, TextMain, false)
                        T(String.format(Locale.US, "Mbps  ·  %.2f MB/s", record.upMbps / 8.0), 10f, Muted, false)
                    }
                }
            }
            T(
                String.format(Locale.US, "Использованные данные: %.1f MB", record.usedUpMB),
                10f,
                Muted,
                false,
                Modifier.align(Alignment.CenterHorizontally)
            )

            HorizontalDivider(color = Line)
            T("ЧУВСТВИТЕЛЬНОСТЬ  (PING мс)", 11.5f, TextMain, modifier = Modifier.align(Alignment.CenterHorizontally))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PingColumn("Неактивный", record.idlePing, record.idleMin, record.idleMax, record.idleJitter, Color(0xFFE6B245), Modifier.weight(1f))
                PingColumn("Скачать", record.dlPing, record.dlMin, record.dlMax, record.dlJitter, accent, Modifier.weight(1f))
                PingColumn("Загрузить", record.ulPing, record.ulMin, record.ulMax, record.ulJitter, Color(0xFFE06F24), Modifier.weight(1f))
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .glass(14.dp)
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                T("Потеря %", 10.5f, Muted, false)
                T(String.format(Locale.US, "%.1f", record.packetLossPct), 26f, TextMain, false)
            }

            HorizontalDivider(color = Line)
            T("СОЕДИНЕНИЯ", 11.5f, TextMain, modifier = Modifier.align(Alignment.CenterHorizontally))

            Column(
                Modifier
                    .fillMaxWidth()
                    .glass(16.dp)
                    .padding(14.dp, 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DetailRow("Тип соединения", "${record.netLabel} · ${record.operator}")
                DetailRow("Устройство", record.deviceModel)
                DetailRow("Сервер", if (record.serverCity.isNotBlank()) "${record.serverName} · ${record.serverCity}" else record.serverName)
                DetailRow("Соединения", "Множественное")
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    T("Местоположение пользователя", 11.5f, TextMain)
                    T(String.format(Locale.US, "Шир: %.4f  Долг: %.4f", record.userLat, record.userLng), 10.2f, Muted, false)
                    T(
                        "Посмотреть на карте",
                        11f,
                        accent,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .clickable { onOpenRouteMap() }
                    )
                }
                HorizontalDivider(color = Line)
                T("Внутренний IP: ${record.internalIp}", 10.5f, Muted, false)
                T("Внешний IP: ${record.externalIp}", 10.5f, Muted, false)
            }
        }
    }
}

@Composable
private fun PingColumn(
    label: String,
    avg: Int,
    minV: Int,
    maxV: Int,
    jitter: Int,
    dotColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .glass(14.dp)
            .padding(10.dp, 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        T(label, 9.8f, dotColor)
        T(if (avg > 0) "$avg" else "—", 24f, pingColor(if (avg > 0) avg else null), false)
        T("Низкая ${if (minV > 0) minV else "—"}", 9.5f, Muted, false)
        T("Высокая ${if (maxV > 0) maxV else "—"}", 9.5f, Muted, false)
        T("Jitter ${if (jitter > 0) jitter else "—"}", 9.5f, Color(0xFFCBD5E1))
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column {
        T(label, 11.5f, TextMain)
        T(value, 10.5f, Muted, false)
    }
}

private const val ROUTE_TILE_PX = 256

private fun routeLatLngToPx(lat: Double, lng: Double, zoom: Int): Pair<Double, Double> {
    val scale = (1 shl zoom) * ROUTE_TILE_PX.toDouble()
    val x = (lng + 180.0) / 360.0 * scale
    val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
    val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * scale
    return x to y
}

private suspend fun fetchRouteTile(z: Int, x: Int, y: Int): ImageBitmap? = withContext(Dispatchers.IO) {
    val sub = abs(x + y) % 4
    val url = "https://mt$sub.google.com/vt/lyrs=m&hl=ru&x=$x&y=$y&z=$z"
    var conn: HttpURLConnection? = null
    try {
        conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 6000
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) ENsignal/1.0")
        }
        if (conn.responseCode !in 200..299) return@withContext null
        conn.inputStream.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
    } catch (_: Exception) {
        null
    } finally {
        conn?.disconnect()
    }
}

@Composable
fun SpeedRouteMapScreen(
    record: SpeedRecord,
    accent: Color,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val midLat = (record.userLat + record.serverLat) / 2.0
    val midLng = (record.userLng + record.serverLng) / 2.0
    val latDiff = abs(record.userLat - record.serverLat)
    val lngDiff = abs(record.userLng - record.serverLng)
    val maxDiff = max(latDiff, lngDiff)
    val zoom = when {
        maxDiff < 0.05 -> 12
        maxDiff < 0.25 -> 10
        maxDiff < 1.0 -> 8
        maxDiff < 4.0 -> 6
        else -> 4
    }

    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val tileCache = remember { mutableStateMapOf<String, ImageBitmap>() }
    val loading = remember { mutableSetOf<String>() }
    val darkFilter = remember {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    -0.84f, 0f, 0f, 0f, 224f,
                    0f, -0.84f, 0f, 0f, 228f,
                    0f, 0f, -0.80f, 0f, 232f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    val tileSizePx = remember(density) { with(density) { 256.dp.roundToPx().coerceAtLeast(256) } }
    val scaleFactor = tileSizePx.toDouble() / ROUTE_TILE_PX.toDouble()
    val (centerWX, centerWY) = remember(midLat, midLng, zoom) { routeLatLngToPx(midLat, midLng, zoom) }
    val maxTile = (1 shl zoom)

    val visibleTiles = remember(centerWX, centerWY, zoom, viewSize, tileSizePx) {
        if (viewSize.width <= 0 || viewSize.height <= 0) emptyList()
        else {
            val halfW = viewSize.width / 2.0 / scaleFactor
            val halfH = viewSize.height / 2.0 / scaleFactor
            val minX = floor((centerWX - halfW) / ROUTE_TILE_PX).toInt()
            val maxX = floor((centerWX + halfW) / ROUTE_TILE_PX).toInt()
            val minY = floor((centerWY - halfH) / ROUTE_TILE_PX).toInt().coerceAtLeast(0)
            val maxY = floor((centerWY + halfH) / ROUTE_TILE_PX).toInt().coerceAtMost(maxTile - 1)
            buildList {
                for (ty in minY..maxY) {
                    for (tx in minX..maxX) {
                        val wx = ((tx % maxTile) + maxTile) % maxTile
                        add(Triple(tx, wx, ty))
                    }
                }
            }
        }
    }

    LaunchedEffect(visibleTiles, zoom) {
        visibleTiles.forEach { (_, wx, ty) ->
            val key = "${zoom}_${wx}_$ty"
            if (!tileCache.containsKey(key) && loading.add(key)) {
                scope.launch {
                    val bmp = fetchRouteTile(zoom, wx, ty)
                    if (bmp != null) tileCache[key] = bmp
                    loading.remove(key)
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                Modifier.size(32.dp).glass(10.dp).clickable { onBack() },
                contentAlignment = Alignment.Center
            ) { T("←", 15f) }
            T("МАРШРУТ ТЕСТА", 13.5f)
            Spacer(Modifier.size(32.dp))
        }
        HorizontalDivider(color = Line)

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .padding(12.dp)
                .border(1.dp, Color(0x29FFFFFF), RoundedCornerShape(16.dp))
                .background(Color(0xFF0A0C10))
                .onSizeChanged { viewSize = it }
        ) {
            visibleTiles.forEach { (tx, wx, ty) ->
                val bmp = tileCache["${zoom}_${wx}_$ty"]
                val sx = ((tx * ROUTE_TILE_PX - centerWX) * scaleFactor + viewSize.width / 2.0).roundToInt()
                val sy = ((ty * ROUTE_TILE_PX - centerWY) * scaleFactor + viewSize.height / 2.0).roundToInt()
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        colorFilter = darkFilter,
                        modifier = Modifier.offset { IntOffset(sx, sy) }.size(256.dp)
                    )
                }
            }

            Canvas(Modifier.fillMaxSize()) {
                val (ux, uy) = routeLatLngToPx(record.userLat, record.userLng, zoom)
                val (sx, sy) = routeLatLngToPx(record.serverLat, record.serverLng, zoom)
                val pUser = Offset(
                    ((ux - centerWX) * scaleFactor + size.width / 2.0).toFloat(),
                    ((uy - centerWY) * scaleFactor + size.height / 2.0).toFloat()
                )
                val pServer = Offset(
                    ((sx - centerWX) * scaleFactor + size.width / 2.0).toFloat(),
                    ((sy - centerWY) * scaleFactor + size.height / 2.0).toFloat()
                )
                drawLine(
                    color = accent,
                    start = pUser,
                    end = pServer,
                    strokeWidth = 3.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                )
                drawCircle(accent.copy(alpha = 0.25f), radius = 26f, center = pUser)
                drawCircle(accent, radius = 9f, center = pUser)
                drawCircle(Color.White, radius = 9f, center = pUser, style = Stroke(width = 2.5f))

                drawCircle(Color(0xFFE06F24).copy(alpha = 0.25f), radius = 24f, center = pServer)
                drawCircle(Color(0xFFE06F24), radius = 8.5f, center = pServer)
                drawCircle(Color.White, radius = 8.5f, center = pServer, style = Stroke(width = 2.5f))
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(14.dp, 4.dp, 14.dp, 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            T(String.format(Locale.US, "● Вы: %.3f, %.3f", record.userLat, record.userLng), 10f, accent)
            T("● ${record.serverName}${if (record.serverCity.isNotBlank()) " (${record.serverCity})" else ""}", 10f, Color(0xFFE06F24))
        }
    }
}
