package kz.ensignal.app

import android.Manifest
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) startShield()
    }
    private val notify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Accent)) { Shell() } }
    }

    private fun shield(on: Boolean) {
        if (!on) return ShieldVpnService.stop(this)
        val ask = VpnService.prepare(this)
        if (ask != null) vpnConsent.launch(ask) else startShield()
    }

    private fun startShield() {
        ShieldVpnService.start(this)
        if (!getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
    }

    private fun onWifi(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }

    @Composable
    private fun Shell() {
        val speed = remember { Speed() }
        var tab by remember { mutableIntStateOf(0) }
        var floating by remember { mutableStateOf(false) }
        var wifi by remember { mutableStateOf(onWifi()) }
        var ping by remember { mutableStateOf<Int?>(null) }
        var box by remember { mutableStateOf(IntSize.Zero) }
        var pill by remember { mutableStateOf(IntSize.Zero) }
        var pos by remember { mutableStateOf<Offset?>(null) }
        val on = ShieldVpnService.running

        LaunchedEffect(floating, on) {
            if (!floating && !on) { ping = null; return@LaunchedEffect }
            while (true) {
                ping = if (on) (15..29).random() else (26..70).random()
                delay(1100)
            }
        }

        Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().onSizeChanged { box = it }) {
            Column {
                Box(Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 14.dp)) {
                    T("ENsignal", 15f, modifier = Modifier.align(Alignment.Center))
                    Box(Modifier.align(Alignment.CenterEnd).size(32.dp)
                        .glass(10.dp, if (tab == 4) Accent else Line).clickable { tab = 4 }, Alignment.Center) { T("≡", 17f) }
                }
                HorizontalDivider(color = Color(0x0DFFFFFF))
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (tab) {
                        0 -> SpeedScreen(speed)
                        4 -> GameScreen(ping, floating, wifi, { floating = it }, { wifi = it }, ::shield)
                        else -> {}
                    }
                }
                HorizontalDivider(color = Line)
                Row(Modifier.height(72.dp).padding(6.dp, 5.dp)) {
                    listOf(
                        "Скорость" to R.drawable.nav_speed, "Настройка" to R.drawable.nav_settings,
                        "Антенны" to R.drawable.nav_towers, "Карта" to R.drawable.nav_map
                    ).forEachIndexed { i, (name, icon) ->
                        Column(Modifier.weight(1f).clickable { tab = i }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(painterResource(icon), null, Modifier.size(39.dp))
                            T(name, 9.5f, if (tab == i) TextMain else Color(0xFF5C6575))
                        }
                    }
                }
            }
            if (floating) {
                val d = LocalDensity.current
                fun px(v: Int) = with(d) { v.dp.toPx() }
                val p = pos ?: Offset(box.width - pill.width - px(12), px(54))
                Row(Modifier.offset { IntOffset(p.x.roundToInt(), p.y.roundToInt()) }
                    .onSizeChanged { pill = it }
                    .glass(20.dp, Color(0x29FFFFFF))
                    .pointerInput(box) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            val c = pos ?: Offset(box.width - pill.width - px(12), px(54))
                            pos = Offset(
                                (c.x + drag.x).coerceIn(px(6), maxOf(px(6), box.width - pill.width - px(6))),
                                (c.y + drag.y).coerceIn(px(48), maxOf(px(48), box.height - pill.height - px(76)))
                            )
                        }
                    }.padding(10.dp, 5.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    val ms = ping ?: 99
                    val n = if (ms <= 25) 4 else if (ms <= 45) 3 else if (ms <= 80) 2 else 1
                    val col = listOf(Color(0xFFC94242), Color(0xFFD96E2C), Color(0xFFD6A43E), Accent)[n - 1]
                    Canvas(Modifier.size(16.dp, 12.dp)) {
                        val u = size.width / 16
                        for (i in 0..3) {
                            val c = if (i < n) col else Color(0x2EFFFFFF)
                            if (wifi) {
                                val r = (2 + i * 3.2f) * u
                                drawArc(c, 225f, 90f, false, Offset(size.width / 2 - r, size.height - r),
                                    androidx.compose.ui.geometry.Size(r * 2, r * 2),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(2 * u))
                            } else {
                                val h = size.height * (i + 1) / 4
                                drawRect(c, Offset(i * 4.3f * u, size.height - h),
                                    androidx.compose.ui.geometry.Size(2.6f * u, h))
                            }
                        }
                    }
                    T("${ping ?: "—"} мс", 11f)
                }
            }
        }
    }
}
