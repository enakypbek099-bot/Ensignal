package kz.ensignal.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat

private fun hasGpsPerm(ctx: Context): Boolean =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

@SuppressLint("MissingPermission")
private fun getLastKnownGps(ctx: Context): Location? {
    val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
    val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
    return providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MapScreen(
    region: Region,
    towers: List<Tower>,
    accent: Color
) {
    val ctx = LocalContext.current
    var opFilter by remember(region.code) { mutableStateOf("all") }
    var granted by remember { mutableStateOf(hasGpsPerm(ctx)) }
    var gpsLoc by remember { mutableStateOf(if (granted) getLastKnownGps(ctx) else null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        granted = res[Manifest.permission.ACCESS_FINE_LOCATION] == true || hasGpsPerm(ctx)
        if (granted) gpsLoc = getLastKnownGps(ctx)
    }

    LaunchedEffect(granted) {
        if (granted && gpsLoc == null) {
            gpsLoc = getLastKnownGps(ctx)
        }
    }

    val centerLat = gpsLoc?.latitude ?: region.lat
    val centerLng = gpsLoc?.longitude ?: region.lng
    val filtered = remember(towers, opFilter) {
        if (opFilter == "all") towers else towers.filter { it.op == opFilter }
    }

    val html = remember(region.code, centerLat, centerLng, gpsLoc != null, filtered) {
        val userMarkerJs = if (gpsLoc != null) {
            """
            L.circle([$centerLat, $centerLng], { radius: 85, color: '#2ea46e', weight: 1.5, fillColor: '#2ea46e', fillOpacity: 0.18 }).addTo(map);
            L.circleMarker([$centerLat, $centerLng], { radius: 8, color: '#ffffff', weight: 2.5, fillColor: '#2ea46e', fillOpacity: 1 })
              .bindPopup('<b>Вы здесь</b><br>GPS')
              .addTo(map);
            """.trimIndent()
        } else ""

        val markersJs = filtered.joinToString("\n") { t ->
            val hex = String.format("#%06X", 0xFFFFFF and t.color.toArgb())
            val safeName = t.name.replace("'", "\\'")
            val safeBand = t.band.replace("'", "\\'")
            """
            L.circle([${t.lat}, ${t.lng}], { radius: 340, color: '$hex', weight: 1.2, fillOpacity: 0.14 }).addTo(map);
            L.circleMarker([${t.lat}, ${t.lng}], { radius: 7.5, color: '#000', weight: 2, fillColor: '$hex', fillOpacity: 1 })
              .bindPopup('<b>$safeName</b><br>$safeBand · ${t.distM} м')
              .addTo(map);
            """.trimIndent()
        }

        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
          <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css" />
          <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
          <style>
            html, body, #map { margin: 0; padding: 0; width: 100%; height: 100%; background: #0a0c10; }
            .leaflet-popup-content-wrapper { background: #0d1016; color: #f8fafc; border: 1px solid rgba(255,255,255,0.14); border-radius: 12px; }
            .leaflet-popup-tip { background: #0d1016; }
            .leaflet-control-zoom a { background: #0d1016 !important; color: #f8fafc !important; border-color: rgba(255,255,255,0.14) !important; }
          </style>
        </head>
        <body>
          <div id="map"></div>
          <script>
            var map = L.map('map', { center: [$centerLat, $centerLng], zoom: 13 });
            L.tileLayer('https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}{r}.png', {
              subdomains: 'abcd',
              maxZoom: 19,
              attribution: '&copy; OSM &copy; CARTO'
            }).addTo(map);
            $userMarkerJs
            $markersJs
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    LaunchedEffect(html, webViewRef) {
        webViewRef?.loadDataWithBaseURL("https://unpkg.com/", html, "text/html", "UTF-8", null)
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
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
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
        }

        if (!granted) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(listOf(Color(0xFF161C19), Color(0xFF090B0C))),
                        RoundedCornerShape(12.dp)
                    )
                    .border(1.dp, accent, RoundedCornerShape(12.dp))
                    .clickable {
                        permLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                    .padding(vertical = 9.dp, horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                T("Включить GPS на карте", 11.5f, Color(0xFFF1F5F9))
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, Color(0x29FFFFFF), RoundedCornerShape(18.dp))
                .background(Color(0xFF0A0C10))
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        settings.userAgentString = "ENsignal/1.0 Android WebView"
                        setBackgroundColor(android.graphics.Color.parseColor("#0A0C10"))
                        webChromeClient = WebChromeClient()
                        webViewClient = WebViewClient()
                        webViewRef = this
                        loadDataWithBaseURL("https://unpkg.com/", html, "text/html", "UTF-8", null)
                    }
                },
                onRelease = { it.destroy() }
            )
        }

        Row(Modifier.fillMaxWidth(), Arrangement.Center) {
            T(
                if (gpsLoc != null) "GPS: ${"%.4f".format(centerLat)}, ${"%.4f".format(centerLng)}"
                else "Карта · ${region.name}, ${region.city}",
                10f,
                Muted,
                false
            )
        }
    }
}
