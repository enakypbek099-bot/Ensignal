package kz.ensignal.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellIdentityNr
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private data class RealCellTower(
    val id: String,
    val title: String,
    val tech: String,
    val dbm: Int,
    val level: Int,
    val asu: Int,
    val registered: Boolean,
    val angle: Float,
    val rad: Float,
    val color: Color,
    val details: List<Pair<String, String>>
)

private fun hasLocationPermission(ctx: Context): Boolean =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

private fun signalColor(dbm: Int): Color = when {
    dbm >= -75 -> Color(0xFF2EA46E)
    dbm >= -88 -> Color(0xFF4D88AD)
    dbm >= -100 -> Color(0xFFD6A43E)
    dbm >= -110 -> Color(0xFFD96E2C)
    else -> Color(0xFFC94242)
}

private fun signalRadius(dbm: Int): Float =
    (((-dbm) - 55).coerceIn(10, 68) / 76f).coerceIn(0.18f, 0.88f)

private fun signalQualityLabel(dbm: Int): String = when {
    dbm >= -75 -> "Отличный"
    dbm >= -88 -> "Хороший"
    dbm >= -100 -> "Средний"
    dbm >= -110 -> "Слабый"
    else -> "Очень слабый"
}

private fun validInt(v: Int): String? =
    if (v != CellInfo.UNAVAILABLE && v != Int.MAX_VALUE && v != -1) v.toString() else null

private fun validLong(v: Long): String? =
    if (v != Long.MAX_VALUE && v != -1L && v != CellInfo.UNAVAILABLE.toLong()) v.toString() else null

@SuppressLint("MissingPermission")
private fun readRealCells(ctx: Context): Pair<String, List<RealCellTower>> {
    val tm = ctx.getSystemService(TelephonyManager::class.java) ?: return "Сеть" to emptyList()
    val operatorName = tm.networkOperatorName?.ifBlank { null } ?: "Сеть"
    val cells = try {
        tm.allCellInfo ?: emptyList()
    } catch (_: SecurityException) {
        emptyList()
    }

    val parsed = cells.mapIndexedNotNull { idx, info ->
        when {
            Build.VERSION.SDK_INT >= 29 && info is CellInfoNr -> {
                val id = info.cellIdentity as CellIdentityNr
                val sig = info.cellSignalStrength as CellSignalStrengthNr
                val dbm = sig.dbm
                if (dbm == CellInfo.UNAVAILABLE || dbm > 0 || dbm < -150) return@mapIndexedNotNull null
                val details = buildList {
                    add("Качество" to signalQualityLabel(dbm))
                    validInt(sig.ssRsrp)?.let { add("SS-RSRP" to "$it dBm") }
                    validInt(sig.ssRsrq)?.let { add("SS-RSRQ" to "$it dB") }
                    validInt(sig.ssSinr)?.let { add("SS-SINR" to "$it dB") }
                    validInt(sig.asuLevel)?.let { add("ASU" to it) }
                    validLong(id.nci)?.let { add("NCI" to it) }
                    validInt(id.tac)?.let { add("TAC" to it) }
                    validInt(id.pci)?.let { add("PCI" to it) }
                    validInt(id.nrarfcn)?.let { add("NR-ARFCN" to it) }
                }
                RealCellTower(
                    id = "nr_${id.pci}_${id.nci}_$idx",
                    title = if (info.isRegistered) "$operatorName · Активная" else "$operatorName · Соседняя",
                    tech = "5G NR",
                    dbm = dbm,
                    level = sig.level,
                    asu = sig.asuLevel,
                    registered = info.isRegistered,
                    angle = (((abs(id.pci * 73 + idx * 51) % 360) * PI / 180.0).toFloat()),
                    rad = if (info.isRegistered) (signalRadius(dbm) * 0.65f).coerceAtLeast(0.16f) else signalRadius(dbm),
                    color = signalColor(dbm),
                    details = details
                )
            }
            info is CellInfoLte -> {
                val id = info.cellIdentity
                val sig = info.cellSignalStrength
                val dbm = sig.dbm
                if (dbm == CellInfo.UNAVAILABLE || dbm > 0 || dbm < -150) return@mapIndexedNotNull null
                val details = buildList {
                    add("Качество" to signalQualityLabel(dbm))
                    validInt(sig.rsrq)?.let { add("RSRQ" to "$it dB") }
                    validInt(sig.rssnr)?.let { add("SINR" to "$it dB") }
                    validInt(sig.asuLevel)?.let { add("ASU" to it) }
                    validInt(id.ci)?.let { add("Cell ID" to it) }
                    validInt(id.tac)?.let { add("TAC" to it) }
                    validInt(id.pci)?.let { add("PCI" to it) }
                    validInt(id.earfcn)?.let { add("EARFCN" to it) }
                }
                RealCellTower(
                    id = "lte_${id.pci}_${id.ci}_$idx",
                    title = if (info.isRegistered) "$operatorName · Активная" else "$operatorName · Соседняя",
                    tech = "4G LTE",
                    dbm = dbm,
                    level = sig.level,
                    asu = sig.asuLevel,
                    registered = info.isRegistered,
                    angle = (((abs((id.pci.takeIf { it != Int.MAX_VALUE } ?: idx) * 67 + idx * 43) % 360) * PI / 180.0).toFloat()),
                    rad = if (info.isRegistered) (signalRadius(dbm) * 0.65f).coerceAtLeast(0.16f) else signalRadius(dbm),
                    color = signalColor(dbm),
                    details = details
                )
            }
            info is CellInfoWcdma -> {
                val id = info.cellIdentity
                val sig = info.cellSignalStrength
                val dbm = sig.dbm
                if (dbm == CellInfo.UNAVAILABLE || dbm > 0 || dbm < -150) return@mapIndexedNotNull null
                val details = buildList {
                    add("Качество" to signalQualityLabel(dbm))
                    validInt(sig.asuLevel)?.let { add("ASU" to it) }
                    validInt(id.cid)?.let { add("CID" to it) }
                    validInt(id.lac)?.let { add("LAC" to it) }
                    validInt(id.psc)?.let { add("PSC" to it) }
                    validInt(id.uarfcn)?.let { add("UARFCN" to it) }
                }
                RealCellTower(
                    id = "wcdma_${id.cid}_$idx",
                    title = if (info.isRegistered) "$operatorName · Активная" else "$operatorName · Соседняя",
                    tech = "3G WCDMA",
                    dbm = dbm,
                    level = sig.level,
                    asu = sig.asuLevel,
                    registered = info.isRegistered,
                    angle = (((abs((id.psc.takeIf { it != Int.MAX_VALUE } ?: idx) * 59 + idx * 37) % 360) * PI / 180.0).toFloat()),
                    rad = if (info.isRegistered) (signalRadius(dbm) * 0.65f).coerceAtLeast(0.16f) else signalRadius(dbm),
                    color = signalColor(dbm),
                    details = details
                )
            }
            info is CellInfoGsm -> {
                val id = info.cellIdentity
                val sig = info.cellSignalStrength
                val dbm = sig.dbm
                if (dbm == CellInfo.UNAVAILABLE || dbm > 0 || dbm < -150) return@mapIndexedNotNull null
                val details = buildList {
                    add("Качество" to signalQualityLabel(dbm))
                    validInt(sig.asuLevel)?.let { add("ASU" to it) }
                    validInt(id.cid)?.let { add("CID" to it) }
                    validInt(id.lac)?.let { add("LAC" to it) }
                    validInt(id.arfcn)?.let { add("ARFCN" to it) }
                }
                RealCellTower(
                    id = "gsm_${id.cid}_$idx",
                    title = if (info.isRegistered) "$operatorName · Активная" else "$operatorName · Соседняя",
                    tech = "2G GSM",
                    dbm = dbm,
                    level = sig.level,
                    asu = sig.asuLevel,
                    registered = info.isRegistered,
                    angle = (((abs((id.cid.takeIf { it != Int.MAX_VALUE } ?: idx) * 41 + idx * 61) % 360) * PI / 180.0).toFloat()),
                    rad = if (info.isRegistered) (signalRadius(dbm) * 0.65f).coerceAtLeast(0.16f) else signalRadius(dbm),
                    color = signalColor(dbm),
                    details = details
                )
            }
            else -> null
        }
    }.sortedWith(compareByDescending<RealCellTower> { it.registered }.thenByDescending { it.dbm })

    return operatorName to parsed
}

@Composable
fun AntennaScreen(
    region: Region,
    towers: List<Tower>,
    selectedTowerId: String,
    onSelectTower: (String) -> Unit,
    autoScan: Boolean,
    accent: Color
) {
    val ctx = LocalContext.current
    var radarAngle by remember { mutableFloatStateOf(0f) }
    var granted by remember { mutableStateOf(hasLocationPermission(ctx)) }
    var operatorName by remember { mutableStateOf("Сеть") }
    var realCells by remember { mutableStateOf<List<RealCellTower>>(emptyList()) }
    var expandedId by remember { mutableStateOf<String?>(null) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        granted = res[Manifest.permission.ACCESS_FINE_LOCATION] == true || hasLocationPermission(ctx)
        if (granted) {
            val (op, list) = readRealCells(ctx)
            operatorName = op
            realCells = list
            if (expandedId == null) expandedId = list.firstOrNull()?.id
        }
    }

    LaunchedEffect(autoScan) {
        while (autoScan) {
            withFrameNanos {
                radarAngle = (radarAngle + 1.146f) % 360f
            }
        }
    }

    LaunchedEffect(granted, autoScan) {
        if (!granted) return@LaunchedEffect
        while (true) {
            val (op, list) = readRealCells(ctx)
            operatorName = op
            realCells = list
            if (expandedId == null || list.none { it.id == expandedId }) {
                expandedId = list.firstOrNull()?.id
            }
            if (!autoScan) break
            delay(3000)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(13.dp, 8.dp, 13.dp, 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Radar Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF040507), RoundedCornerShape(20.dp))
                .border(1.dp, Line, RoundedCornerShape(20.dp))
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Canvas(modifier = Modifier.size(228.dp)) {
                val w = size.width
                val h = size.height
                val cx = w / 2f
                val cy = h / 2f
                val scale = w / 456f
                val radius = w / 2f - 14f * scale

                drawCircle(
                    color = Color(0xFF030406),
                    radius = radius,
                    center = Offset(cx, cy)
                )

                listOf(0.25f, 0.5f, 0.75f, 1f).forEach { f ->
                    drawCircle(
                        color = Color(0x14FFFFFF),
                        radius = radius * f,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.4f * scale)
                    )
                }

                rotate(degrees = radarAngle, pivot = Offset(cx, cy)) {
                    val sweepBrush = Brush.horizontalGradient(
                        colors = listOf(Color(0x002EA46E), Color(0x382EA46E)),
                        startX = cx,
                        endX = cx + radius
                    )
                    drawArc(
                        brush = sweepBrush,
                        startAngle = -20.6f,
                        sweepAngle = 20.6f,
                        useCenter = true,
                        topLeft = Offset(cx - radius, cy - radius),
                        size = Size(radius * 2f, radius * 2f)
                    )
                }

                // Центр — смартфон
                drawCircle(color = Color.White.copy(alpha = 0.8f), radius = 3.5f * scale, center = Offset(cx, cy))

                if (granted && realCells.isNotEmpty()) {
                    realCells.forEach { t ->
                        val tx = cx + cos(t.angle) * (radius * t.rad)
                        val ty = cy + sin(t.angle) * (radius * t.rad)
                        val selected = t.id == expandedId
                        val dotRadius = (if (selected || t.registered) 9f else 6.5f) * scale
                        if (t.registered) {
                            drawCircle(
                                color = t.color.copy(alpha = 0.25f),
                                radius = 15f * scale,
                                center = Offset(tx, ty)
                            )
                        }
                        drawCircle(color = t.color, radius = dotRadius, center = Offset(tx, ty))
                    }
                }
            }

            T(
                text = when {
                    !granted -> "Нужен доступ к местоположению для чтения вышек"
                    realCells.isEmpty() -> "Поиск базовых станций ($operatorName)..."
                    else -> "Базовые станции рядом ($operatorName · ${realCells.size})"
                },
                size = 10.5f,
                color = Muted,
                bold = false
            )
        }

        if (!granted) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(listOf(Color(0xFF161C19), Color(0xFF090B0C))),
                        RoundedCornerShape(14.dp)
                    )
                    .border(1.dp, accent, RoundedCornerShape(14.dp))
                    .clickable {
                        permLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                    .padding(vertical = 12.dp, horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                T("Разрешить доступ к антеннам", 12f, Color(0xFFF1F5F9))
            }
        } else if (realCells.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .glass(14.dp, Line)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                T("Нет данных о вышках", 12.5f)
                T("Проверьте SIM-карту и включённую геолокацию", 10f, Muted, false)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                realCells.forEach { t ->
                    val selected = t.id == expandedId
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .glass(14.dp, if (selected) accent else Line)
                            .clickable { expandedId = if (selected) null else t.id }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                T(t.title, 12.5f, TextMain)
                                T("${t.tech} · ${signalQualityLabel(t.dbm)}", 10f, Muted, false)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                T("${t.dbm} dBm", 12.5f, t.color)
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    repeat(4) { i ->
                                        val h = (4 + i * 2).dp
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .height(h)
                                                .align(Alignment.Bottom)
                                                .background(
                                                    if (i < t.level) t.color else Color(0xFF1F232C),
                                                    RoundedCornerShape(1.dp)
                                                )
                                        )
                                    }
                                }
                            }
                        }

                        if (selected && t.details.isNotEmpty()) {
                            HorizontalDivider(color = Line)
                            t.details.chunked(2).forEach { pair ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    pair.forEach { (k, v) ->
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            T(k, 10f, Muted, false)
                                            T(v, 10f, Color(0xFFE2E8F0))
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
