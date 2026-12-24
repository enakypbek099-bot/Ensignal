package kz.ensignal.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun AntennaScreen(
    region: Region,
    towers: List<Tower>,
    selectedTowerId: String,
    onSelectTower: (String) -> Unit,
    autoScan: Boolean,
    accent: Color
) {
    var radarAngle by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(autoScan) {
        while (autoScan) {
            withFrameNanos {
                radarAngle = (radarAngle + 1.146f) % 360f
            }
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

                towers.forEach { t ->
                    val tx = cx + cos(t.angle) * (radius * t.rad)
                    val ty = cy + sin(t.angle) * (radius * t.rad)
                    val dotRadius = (if (t.id == selectedTowerId) 9f else 6.5f) * scale
                    drawCircle(
                        color = t.color,
                        radius = dotRadius,
                        center = Offset(tx, ty)
                    )
                }
            }

            T("Ближайшие базовые станции (${region.city} · Демо)", 10.5f, Muted, false)
        }

        // Tower List
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            towers.forEach { t ->
                val selected = t.id == selectedTowerId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glass(14.dp, if (selected) accent else Line)
                        .clickable { onSelectTower(t.id) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        T(t.name, 12.5f, TextMain)
                        T(t.band, 10f, Muted, false)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        T("${t.distM} м", 12.5f, t.color)
                        T("${t.dbm} dBm", 9.5f, Muted, false)
                    }
                }
            }
        }
    }
}
