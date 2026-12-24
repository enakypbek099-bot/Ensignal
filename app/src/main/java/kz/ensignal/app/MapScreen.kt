package kz.ensignal.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.*

private const val TILE_PX = 256

private fun latLngToWorldPx(lat: Double, lng: Double, zoom: Int): Pair<Double, Double> {
    val scale = (1 shl zoom) * TILE_PX.toDouble()
    val x = (lng + 180.0) / 360.0 * scale
    val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
    val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * scale
    return x to y
}

private fun worldPxToLatLng(x: Double, y: Double, zoom: Int): Pair<Double, Double> {
    val scale = (1 shl zoom) * TILE_PX.toDouble()
    val lng = x / scale * 360.0 - 180.0
    val n = PI - 2.0 * PI * y / scale
    val lat = Math.toDegrees(atan(sinh(n)))
    return lat.coerceIn(-85.0511, 85.0511) to lng.coerceIn(-180.0, 180.0)
}

@SuppressLint("MissingPermission")
private fun readLastKnownLocation(ctx: Context): Location? {
    val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
    val providers = listOf(
        LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER,
        LocationManager.PASSIVE_PROVIDER
    )
    var best: Location? = null
    for (p in providers) {
        val loc = try {
            lm.getLastKnownLocation(p)
        } catch (_: Exception) {
            null
        } ?: continue
        if (best == null || loc.time > best.time) best = loc
    }
    return best
}

private suspend fun fetchGoogleTile(z: Int, x: Int, y: Int, satellite: Boolean): ImageBitmap? =
    withContext(Dispatchers.IO) {
        val lyrs = if (satellite) "y" else "m"
        val sub = abs(x + y) % 4
        val url = "https://mt$sub.google.com/vt/lyrs=$lyrs&hl=ru&x=$x&y=$y&z=$z"
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) ENsignal/1.0")
            }
            if (conn.responseCode !in 200..299) return@withContext null
            conn.inputStream.use { stream ->
                BitmapFactory.decodeStream(stream)?.asImageBitmap()
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

@Composable
private fun PlusVectorIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = 2.dp.toPx()
        val p = size.minDimension * 0.25f
        drawLine(color, Offset(size.width / 2f, p), Offset(size.width / 2f, size.height - p), stroke, StrokeCap.Round)
        drawLine(color, Offset(p, size.height / 2f), Offset(size.width - p, size.height / 2f), stroke, StrokeCap.Round)
    }
}

@Composable
private fun MinusVectorIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = 2.dp.toPx()
        val p = size.minDimension * 0.25f
        drawLine(color, Offset(p, size.height / 2f), Offset(size.width - p, size.height / 2f), stroke, StrokeCap.Round)
    }
}

@Composable
private fun GpsTargetIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension * 0.26f
        val stroke = 1.7.dp.toPx()
        drawCircle(color, r, c, style = Stroke(stroke))
        drawCircle(color, r * 0.34f, c)
        val outer = size.minDimension * 0.42f
        val inner = r * 1.1f
        drawLine(color, Offset(c.x, c.y - outer), Offset(c.x, c.y - inner), stroke, StrokeCap.Round)
        drawLine(color, Offset(c.x, c.y + inner), Offset(c.x, c.y + outer), stroke, StrokeCap.Round)
        drawLine(color, Offset(c.x - outer, c.y), Offset(c.x - inner, c.y), stroke, StrokeCap.Round)
        drawLine(color, Offset(c.x + inner, c.y), Offset(c.x + outer, c.y), stroke, StrokeCap.Round)
    }
}

@Composable
fun MapScreen(
    region: Region,
    towers: List<Tower>,
    accent: Color
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var opFilter by remember(region.code) { mutableStateOf("all") }
    var satellite by remember { mutableStateOf(false) }
    var zoom by remember { mutableIntStateOf(14) }
    var pinchAccum by remember { mutableFloatStateOf(1f) }
    var hasLocPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }
    var gpsLat by remember { mutableStateOf<Double?>(null) }
    var gpsLng by remember { mutableStateOf<Double?>(null) }
    var centerLat by remember { mutableDoubleStateOf(region.lat) }
    var centerLng by remember { mutableDoubleStateOf(region.lng) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val tileCache = remember { mutableStateMapOf<String, ImageBitmap>() }
    val loadingKeys = remember { mutableSetOf<String>() }

    val latestCenterLat by rememberUpdatedState(centerLat)
    val latestCenterLng by rememberUpdatedState(centerLng)
    val latestZoom by rememberUpdatedState(zoom)

    fun refreshGps(recenter: Boolean) {
        val loc = readLastKnownLocation(ctx)
        if (loc != null) {
            gpsLat = loc.latitude
            gpsLng = loc.longitude
            if (recenter) {
                centerLat = loc.latitude
                centerLng = loc.longitude
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        hasLocPerm = res[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            res[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (hasLocPerm) refreshGps(recenter = true)
    }

    LaunchedEffect(hasLocPerm) {
        if (hasLocPerm) refreshGps(recenter = true)
    }

    // Re-anchor nearby operator tower markers around the user's real GPS when far from region center
    val displayTowers = remember(towers, region, gpsLat, gpsLng) {
        val uLat = gpsLat
        val uLng = gpsLng
        if (uLat == null || uLng == null) towers
        else {
            towers.map { t ->
                t.copy(
                    lat = uLat + (t.lat - region.lat),
                    lng = uLng + (t.lng - region.lng)
                )
            }
        }
    }

    val filtered = remember(displayTowers, opFilter) {
        if (opFilter == "all") displayTowers else displayTowers.filter { it.op == opFilter }
    }

    val darkTileFilter = remember {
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
    val scaleFactor = tileSizePx.toDouble() / TILE_PX.toDouble()
    val (centerWorldX, centerWorldY) = remember(centerLat, centerLng, zoom) {
        latLngToWorldPx(centerLat, centerLng, zoom)
    }
    val maxTile = (1 shl zoom)

    val visibleTiles = remember(centerWorldX, centerWorldY, zoom, viewSize, tileSizePx) {
        if (viewSize.width <= 0 || viewSize.height <= 0) emptyList()
        else {
            val halfW = viewSize.width / 2.0 / scaleFactor
            val halfH = viewSize.height / 2.0 / scaleFactor
            val minX = floor((centerWorldX - halfW) / TILE_PX).toInt()
            val maxX = floor((centerWorldX + halfW) / TILE_PX).toInt()
            val minY = floor((centerWorldY - halfH) / TILE_PX).toInt().coerceAtLeast(0)
            val maxY = floor((centerWorldY + halfH) / TILE_PX).toInt().coerceAtMost(maxTile - 1)
            buildList {
                for (ty in minY..maxY) {
                    for (tx in minX..maxX) {
                        val wrappedX = ((tx % maxTile) + maxTile) % maxTile
                        add(Triple(tx, wrappedX, ty))
                    }
                }
            }
        }
    }

    LaunchedEffect(visibleTiles, zoom, satellite) {
        visibleTiles.forEach { (_, wx, ty) ->
            val key = "${if (satellite) "y" else "m"}_${zoom}_${wx}_$ty"
            if (!tileCache.containsKey(key) && loadingKeys.add(key)) {
                scope.launch {
                    val bmp = fetchGoogleTile(zoom, wx, ty, satellite)
                    if (bmp != null) tileCache[key] = bmp
                    loadingKeys.remove(key)
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(13.dp, 8.dp, 13.dp, 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            (listOf("all" to "Все") + region.ops.map { it to it }).forEach { (id, label) ->
                val active = opFilter == id
                Box(
                    modifier = Modifier
                        .glass(999.dp, if (active) accent else Line)
                        .clickable { opFilter = id }
                        .padding(horizontal = 11.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    T(label, 10.5f, if (active) Color.White else Muted)
                }
            }
            Box(
                modifier = Modifier
                    .glass(999.dp, if (satellite) accent else Line)
                    .clickable { satellite = !satellite }
                    .padding(horizontal = 11.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                T(if (satellite) "Спутник" else "Карта", 10.5f, if (satellite) accent else TextMain)
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, Color(0x29FFFFFF), RoundedCornerShape(18.dp))
                .background(Color(0xFF0A0C10))
                .onSizeChanged { viewSize = it }
                .pointerInput(scaleFactor) {
                    detectTransformGestures { _, pan, gestureZoom, _ ->
                        val curZoom = latestZoom
                        val (wx, wy) = latLngToWorldPx(latestCenterLat, latestCenterLng, curZoom)
                        val newWx = wx - pan.x / scaleFactor
                        val newWy = wy - pan.y / scaleFactor
                        val (nLat, nLng) = worldPxToLatLng(newWx, newWy, curZoom)
                        centerLat = nLat
                        centerLng = nLng

                        pinchAccum *= gestureZoom
                        if (pinchAccum >= 1.35f && curZoom < 18) {
                            zoom = curZoom + 1
                            pinchAccum = 1f
                        } else if (pinchAccum <= 0.72f && curZoom > 3) {
                            zoom = curZoom - 1
                            pinchAccum = 1f
                        }
                    }
                }
        ) {
            visibleTiles.forEach { (tx, wx, ty) ->
                val key = "${if (satellite) "y" else "m"}_${zoom}_${wx}_$ty"
                val bmp = tileCache[key]
                val screenX = ((tx * TILE_PX - centerWorldX) * scaleFactor + viewSize.width / 2.0).roundToInt()
                val screenY = ((ty * TILE_PX - centerWorldY) * scaleFactor + viewSize.height / 2.0).roundToInt()
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        colorFilter = if (satellite) null else darkTileFilter,
                        modifier = Modifier
                            .offset { IntOffset(screenX, screenY) }
                            .size(256.dp)
                    )
                }
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val labelPaint = android.graphics.Paint().apply {
                    isAntiAlias = true
                    color = android.graphics.Color.WHITE
                    textSize = 10.dp.toPx()
                    setShadowLayer(4f, 0f, 1f, android.graphics.Color.BLACK)
                }
                filtered.forEach { t ->
                    val (wx, wy) = latLngToWorldPx(t.lat, t.lng, zoom)
                    val sx = ((wx - centerWorldX) * scaleFactor + size.width / 2.0).toFloat()
                    val sy = ((wy - centerWorldY) * scaleFactor + size.height / 2.0).toFloat()
                    if (sx in -80f..(size.width + 80f) && sy in -80f..(size.height + 80f)) {
                        drawCircle(t.color.copy(alpha = 0.20f), radius = 34f, center = Offset(sx, sy))
                        drawCircle(t.color, radius = 9.5f, center = Offset(sx, sy))
                        drawCircle(Color.Black, radius = 9.5f, center = Offset(sx, sy), style = Stroke(width = 2.5f))
                        drawContext.canvas.nativeCanvas.drawText(t.op, sx + 14f, sy + 4f, labelPaint)
                    }
                }

                val uLat = gpsLat
                val uLng = gpsLng
                if (uLat != null && uLng != null) {
                    val (wx, wy) = latLngToWorldPx(uLat, uLng, zoom)
                    val sx = ((wx - centerWorldX) * scaleFactor + size.width / 2.0).toFloat()
                    val sy = ((wy - centerWorldY) * scaleFactor + size.height / 2.0).toFloat()
                    drawCircle(accent.copy(alpha = 0.26f), radius = 32f, center = Offset(sx, sy))
                    drawCircle(accent, radius = 10f, center = Offset(sx, sy))
                    drawCircle(Color.White, radius = 10f, center = Offset(sx, sy), style = Stroke(width = 3f))
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    Modifier
                        .size(38.dp)
                        .glass(11.dp, Color(0x33FFFFFF))
                        .clickable { if (zoom < 18) zoom++ },
                    contentAlignment = Alignment.Center
                ) { PlusVectorIcon(TextMain, Modifier.size(20.dp)) }
                Box(
                    Modifier
                        .size(38.dp)
                        .glass(11.dp, Color(0x33FFFFFF))
                        .clickable { if (zoom > 3) zoom-- },
                    contentAlignment = Alignment.Center
                ) { MinusVectorIcon(TextMain, Modifier.size(20.dp)) }
                Box(
                    Modifier
                        .size(38.dp)
                        .glass(11.dp, if (gpsLat != null) accent.copy(alpha = 0.7f) else Color(0x33FFFFFF))
                        .clickable {
                            if (hasLocPerm) refreshGps(recenter = true)
                            else permLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        },
                    contentAlignment = Alignment.Center
                ) { GpsTargetIcon(if (gpsLat != null) accent else TextMain, Modifier.size(20.dp)) }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .glass(10.dp, accent.copy(alpha = 0.55f))
                    .clickable {
                        val targetLat = gpsLat ?: centerLat
                        val targetLng = gpsLng ?: centerLng
                        val coord = String.format(Locale.US, "%.5f,%.5f", targetLat, targetLng)
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:$coord?q=$coord"))
                        try {
                            ctx.startActivity(intent)
                        } catch (_: Exception) {
                            Toast.makeText(ctx, "Google Карты не установлены", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                T("Google Карты ↗", 10f, accent)
            }

            if (!hasLocPerm) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                        .glass(12.dp, accent.copy(alpha = 0.6f))
                        .clickable {
                            permLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    T("Включить GPS на карте", 10.5f, accent)
                }
            }
        }

        val coordText = if (gpsLat != null && gpsLng != null) {
            String.format(Locale.US, "GPS: %.4f, %.4f · Вышки: %d", gpsLat, gpsLng, filtered.size)
        } else {
            String.format(Locale.US, "Google Карты · %.4f, %.4f", centerLat, centerLng)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.Center) {
            T(coordText, 10f, Muted, false)
        }
    }
}
