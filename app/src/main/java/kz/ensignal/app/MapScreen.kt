package kz.ensignal.app

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MapScreen(
    region: Region,
    towers: List<Tower>,
    accent: Color
) {
    var opFilter by remember(region.code) { mutableStateOf("all") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val filtered = remember(towers, opFilter) {
        if (opFilter == "all") towers else towers.filter { it.op == opFilter }
    }

    val html = remember(region.code, filtered) {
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
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
          <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css" />
          <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
          <style>
            html, body, #map { margin: 0; padding: 0; width: 100%; height: 100%; background: #060709; }
            .leaflet-popup-content-wrapper { background: #0d1016; color: #f8fafc; border: 1px solid rgba(255,255,255,0.14); border-radius: 12px; }
            .leaflet-popup-tip { background: #0d1016; }
            .leaflet-control-zoom a { background: #0d1016 !important; color: #f8fafc !important; border-color: rgba(255,255,255,0.14) !important; }
          </style>
        </head>
        <body>
          <div id="map"></div>
          <script>
            var map = L.map('map', { center: [${region.lat}, ${region.lng}], zoom: 13 });
            L.tileLayer('https://server.arcgisonline.com/arcgis/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/{z}/{y}/{x}', { attribution: 'Esri', maxZoom: 18 }).addTo(map);
            L.tileLayer('https://server.arcgisonline.com/arcgis/rest/services/Canvas/World_Dark_Gray_Reference/MapServer/tile/{z}/{y}/{x}', { maxZoom: 18, opacity: 0.72 }).addTo(map);
            $markersJs
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    LaunchedEffect(html, webViewRef) {
        webViewRef?.loadDataWithBaseURL("https://unpkg.com", html, "text/html", "UTF-8", null)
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
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, Color(0x29FFFFFF), RoundedCornerShape(18.dp))
                .background(Color(0xFF060709))
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        setBackgroundColor(android.graphics.Color.parseColor("#060709"))
                        webViewClient = WebViewClient()
                        webViewRef = this
                        loadDataWithBaseURL("https://unpkg.com", html, "text/html", "UTF-8", null)
                    }
                },
                onRelease = { it.destroy() }
            )
        }

        Row(Modifier.fillMaxWidth(), Arrangement.Center) {
            T("Демо-карта расположения вышек · ${region.name}, ${region.city}", 10f, Muted, false)
        }
    }
}
