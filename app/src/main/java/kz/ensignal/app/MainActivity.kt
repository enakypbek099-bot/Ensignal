package kz.ensignal.app

import android.Manifest
import android.content.Intent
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) startShield()
    }
    private val overlayConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Settings.canDrawOverlays(this)) startFloatingPing()
    }
    private val notify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        val prefs = AppPrefs(this)
        setContent {
            var themeId by remember { mutableStateOf(prefs.loadTheme()) }
            val accent = THEME_OPTIONS.firstOrNull { it.id == themeId }?.accent ?: Accent
            MaterialTheme(colorScheme = darkColorScheme(primary = accent)) {
                Shell(prefs, themeId, {
                    themeId = it
                    prefs.saveTheme(it)
                }, accent)
            }
        }
    }

    private fun requestBatteryIgnore() {
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        }
    }

    private fun shield(on: Boolean) {
        if (!on) return ShieldVpnService.stop(this)
        val ask = VpnService.prepare(this)
        if (ask != null) vpnConsent.launch(ask) else startShield()
    }

    private fun startShield() {
        ShieldVpnService.start(this)
        requestBatteryIgnore()
    }

    private fun floatingPing(on: Boolean) {
        if (!on) return FloatingPingService.stop(this)
        if (!Settings.canDrawOverlays(this)) {
            overlayConsent.launch(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        } else {
            startFloatingPing()
        }
    }

    private fun startFloatingPing() {
        requestBatteryIgnore()
        FloatingPingService.start(this)
    }

    private fun statusSpeed(on: Boolean) {
        if (!on) return StatusBarSpeedService.stop(this)
        requestBatteryIgnore()
        StatusBarSpeedService.start(this)
    }

    @Composable
    private fun Shell(
        prefs: AppPrefs,
        themeId: String,
        onThemeChange: (String) -> Unit,
        accent: Color
    ) {
        val speed = remember { Speed() }
        var tab by remember { mutableIntStateOf(0) }
        var unit by remember { mutableStateOf(prefs.loadUnit()) }
        val initialTraffic = remember { prefs.syncTraffic() }
        var wifiMB by remember { mutableDoubleStateOf(initialTraffic.first) }
        var mobMB by remember { mutableDoubleStateOf(initialTraffic.second) }
        var limitVal by remember { mutableStateOf(prefs.loadLimitVal()) }
        var limitUnit by remember { mutableStateOf(prefs.loadLimitUnit()) }
        var tariffDate by remember { mutableStateOf(prefs.loadTariffDate()) }
        var reminderOn by remember { mutableStateOf(prefs.loadReminder()) }
        var autoScan by remember { mutableStateOf(prefs.loadAutoScan()) }
        var regionCode by remember { mutableStateOf(prefs.loadRegionCode()) }
        var regionVpnOn by remember { mutableStateOf(false) }
        var showRegionModal by remember { mutableStateOf(false) }
        var selectedTowerId by remember { mutableStateOf("t1") }

        LaunchedEffect(tab) {
            if (tab == 1) {
                while (true) {
                    val (w, m) = prefs.syncTraffic()
                    wifiMB = w
                    mobMB = m
                    delay(2000)
                }
            } else {
                val (w, m) = prefs.syncTraffic()
                wifiMB = w
                mobMB = m
            }
        }

        val region = remember(regionCode) {
            REGIONS.firstOrNull { it.code == regionCode } ?: REGIONS.first()
        }
        val towers = remember(region) { buildTowersForRegion(region) }
        val floating = FloatingPingService.running
        val speedBarOn = StatusBarSpeedService.running
        val livePing = FloatingPingService.lastPingMs

        Box(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
            Column {
                Box(Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 14.dp)) {
                    T("ENsignal", 15f, modifier = Modifier.align(Alignment.Center))
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .size(32.dp)
                            .glass(10.dp, if (tab == 4) accent else Line)
                            .clickable { tab = 4 },
                        Alignment.Center
                    ) { T("≡", 17f) }
                }
                HorizontalDivider(color = Color(0x0DFFFFFF))
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (tab) {
                        0 -> SpeedScreen(
                            s = speed,
                            unit = unit,
                            region = region,
                            accent = accent,
                            onTrafficMB = {
                                val (w, m) = prefs.syncTraffic()
                                wifiMB = w
                                mobMB = m
                            },
                            onOpenRegionPicker = { showRegionModal = true }
                        )
                        1 -> SettingsScreen(
                            unit = unit,
                            onUnitChange = {
                                unit = it
                                prefs.saveUnit(it)
                            },
                            wifiMB = wifiMB,
                            mobMB = mobMB,
                            limitVal = limitVal,
                            limitUnit = limitUnit,
                            tariffDate = tariffDate,
                            onSaveLimit = { v, u ->
                                limitVal = v
                                limitUnit = u
                                prefs.saveLimit(v, u)
                            },
                            onResetTariff = {
                                val d = prefs.resetMobileTariff()
                                mobMB = 0.0
                                tariffDate = d
                            },
                            themeId = themeId,
                            onThemeChange = onThemeChange,
                            reminderOn = reminderOn,
                            onReminderChange = {
                                reminderOn = it
                                prefs.saveReminder(it)
                            },
                            autoScan = autoScan,
                            onAutoScanChange = {
                                autoScan = it
                                prefs.saveAutoScan(it)
                            }
                        )
                        2 -> AntennaScreen(
                            region = region,
                            towers = towers,
                            selectedTowerId = selectedTowerId,
                            onSelectTower = { selectedTowerId = it },
                            autoScan = autoScan,
                            accent = accent
                        )
                        3 -> MapScreen(
                            region = region,
                            towers = towers,
                            accent = accent
                        )
                        4 -> GameScreen(
                            region = region,
                            regionVpnOn = regionVpnOn,
                            onRegionVpnChange = { regionVpnOn = it },
                            onOpenRegionPicker = { showRegionModal = true },
                            ping = livePing,
                            floating = floating,
                            onFloating = ::floatingPing,
                            statusSpeed = speedBarOn,
                            onStatusSpeed = ::statusSpeed,
                            onShield = ::shield,
                            accent = accent
                        )
                    }
                }
                HorizontalDivider(color = Line)
                Row(Modifier.height(72.dp).padding(6.dp, 5.dp)) {
                    listOf(
                        "Скорость" to R.drawable.nav_speed,
                        "Настройка" to R.drawable.nav_settings,
                        "Антенны" to R.drawable.nav_towers,
                        "Карта" to R.drawable.nav_map
                    ).forEachIndexed { i, (name, icon) ->
                        Column(
                            Modifier.weight(1f).clickable { tab = i },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Image(painterResource(icon), null, Modifier.size(39.dp))
                            T(name, 9.5f, if (tab == i) TextMain else Color(0xFF5C6575))
                        }
                    }
                }
            }

            if (showRegionModal) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xB8000000))
                        .clickable { showRegionModal = false },
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                            .heightIn(max = 520.dp)
                            .background(
                                Brush.verticalGradient(listOf(Color(0xFF101318), Color(0xFF060709))),
                                RoundedCornerShape(24.dp)
                            )
                            .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(24.dp))
                            .clickable(enabled = false) {}
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp, 14.dp, 16.dp, 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                T("Выбор региона и сервера", 14f)
                                T("12 стран рядом · меняет сервер, карту и пинг", 10.5f, Muted, false)
                            }
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .glass(10.dp, Color(0x1AFFFFFF))
                                    .clickable { showRegionModal = false },
                                contentAlignment = Alignment.Center
                            ) {
                                T("×", 16f, Color(0xFFCBD5E1))
                            }
                        }
                        HorizontalDivider(color = Color(0x12FFFFFF))
                        LazyColumn(
                            modifier = Modifier.padding(12.dp, 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(REGIONS, key = { it.code }) { r ->
                                val active = r.code == region.code
                                val avgPing = (r.pingMin + r.pingMax) / 2
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (active) accent.copy(alpha = 0.12f) else Color(0x06FFFFFF),
                                            RoundedCornerShape(14.dp)
                                        )
                                        .border(
                                            1.dp,
                                            if (active) accent.copy(alpha = 0.45f) else Color(0x0FFFFFFF),
                                            RoundedCornerShape(14.dp)
                                        )
                                        .clickable {
                                            regionCode = r.code
                                            selectedTowerId = "t1"
                                            prefs.saveRegionCode(r.code)
                                            showRegionModal = false
                                        }
                                        .padding(11.dp, 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .glass(10.dp, if (active) accent.copy(alpha = 0.55f) else Color(0x1FFFFFFF)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            T(r.code, 11f, Color(0xFFEEF2F6))
                                        }
                                        Column {
                                            T(r.name, 12.5f)
                                            T("${r.city} · ${r.server}", 10.2f, Muted, false)
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .glass(999.dp, if (active) accent.copy(alpha = 0.35f) else Color(0x14FFFFFF))
                                            .padding(8.dp, 4.dp)
                                    ) {
                                        T("~$avgPing мс", 10f, if (active) Color(0xFF6EE7B7) else Color(0xFFCBD5E1))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
