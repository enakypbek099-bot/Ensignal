package kz.ensignal.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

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
        val scope = rememberCoroutineScope()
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

        var importedServers by remember { mutableStateOf(ImportedVpnStore.loadAll(this@MainActivity)) }
        var vpnGateServers by remember { mutableStateOf<List<VpnServerEntry>>(emptyList()) }
        var loadingServers by remember { mutableStateOf(false) }
        var serverError by remember { mutableStateOf<String?>(null) }
        var serverFilter by remember { mutableStateOf("all") }
        var selectedServerId by remember { mutableStateOf(ImportedVpnStore.loadSelectedId(this@MainActivity)) }

        val allServers = remember(importedServers, vpnGateServers) { importedServers + vpnGateServers }
        val selectedServer = remember(allServers, selectedServerId) {
            allServers.firstOrNull { it.id == selectedServerId }
        }

        fun refreshLiveServers() {
            if (loadingServers) return
            loadingServers = true
            serverError = null
            scope.launch {
                val res = fetchVpnGateServers()
                res.onSuccess { list ->
                    vpnGateServers = list
                    loadingServers = false
                    val pinged = coroutineScope {
                        list.take(20).map { entry ->
                            async {
                                entry.id to measureTcpPing(entry.ip, entry.port)
                            }
                        }.awaitAll().toMap()
                    }
                    vpnGateServers = vpnGateServers.map { e ->
                        val ms = pinged[e.id]
                        if (ms != null) e.copy(livePingMs = ms) else e
                    }.sortedWith(
                        compareBy<VpnServerEntry> { it.livePingMs ?: Int.MAX_VALUE }
                            .thenByDescending { it.speedMbps }
                    )
                }.onFailure { err ->
                    loadingServers = false
                    serverError = err.message ?: "Ошибка загрузки VPN Gate"
                }

                if (importedServers.isNotEmpty()) {
                    val impPings = coroutineScope {
                        importedServers.map { entry ->
                            async {
                                entry.id to measureTcpPing(entry.ip, entry.port)
                            }
                        }.awaitAll().toMap()
                    }
                    importedServers = importedServers.map { e ->
                        val ms = impPings[e.id]
                        if (ms != null) e.copy(livePingMs = ms) else e
                    }
                }
            }
        }

        val importConfigLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                ImportedVpnStore.importFromUri(this@MainActivity, uri)
                    .onSuccess { added ->
                        importedServers = ImportedVpnStore.loadAll(this@MainActivity)
                        selectedServerId = added.id
                        ImportedVpnStore.saveSelectedId(this@MainActivity, added.id)
                        regionVpnOn = true
                        Toast.makeText(
                            this@MainActivity,
                            "Добавлен: ${added.countryName} (${added.source.label})",
                            Toast.LENGTH_SHORT
                        ).show()
                        scope.launch {
                            val ms = measureTcpPing(added.ip, added.port)
                            if (ms != null) {
                                importedServers = importedServers.map {
                                    if (it.id == added.id) it.copy(livePingMs = ms) else it
                                }
                            }
                        }
                    }
                    .onFailure { err ->
                        Toast.makeText(
                            this@MainActivity,
                            err.message ?: "Не удалось импортировать файл",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
            }
        }

        LaunchedEffect(showRegionModal) {
            if (showRegionModal && vpnGateServers.isEmpty() && !loadingServers) {
                refreshLiveServers()
            }
        }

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

        val filteredServers = remember(allServers, serverFilter) {
            when (serverFilter) {
                "vpngate" -> allServers.filter { it.source == VpnSource.VPNGATE }
                "wireguard" -> allServers.filter { it.source == VpnSource.WIREGUARD }
                "openvpn" -> allServers.filter { it.source == VpnSource.OPENVPN }
                else -> allServers
            }
        }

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
                            selectedServer = selectedServer,
                            regionVpnOn = regionVpnOn,
                            onRegionVpnChange = {
                                regionVpnOn = it
                                if (it && selectedServer == null) showRegionModal = true
                            },
                            onOpenRegionPicker = { showRegionModal = true },
                            onImportVpnConfig = { importConfigLauncher.launch(arrayOf("*/*")) },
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
                            .heightIn(max = 560.dp)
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
                                .padding(16.dp, 14.dp, 16.dp, 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                T("Серверы VPN", 14f)
                                T(
                                    if (loadingServers) "Загрузка доступных серверов..."
                                    else "Реальные серверы (${filteredServers.size})",
                                    10.2f,
                                    Muted,
                                    false
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .glass(10.dp, Color(0x22FFFFFF))
                                        .clickable { refreshLiveServers() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    RefreshIcon(if (loadingServers) Muted else TextMain, Modifier.size(18.dp))
                                }
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .glass(10.dp, Color(0x22FFFFFF))
                                        .clickable { showRegionModal = false },
                                    contentAlignment = Alignment.Center
                                ) {
                                    CloseIcon(Color(0xFFCBD5E1), Modifier.size(18.dp))
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "all" to "Все",
                                "vpngate" to "VPN Gate",
                                "wireguard" to "WireGuard",
                                "openvpn" to "OpenVPN"
                            ).forEach { (id, label) ->
                                val active = serverFilter == id
                                Box(
                                    Modifier
                                        .background(
                                            if (active) accent.copy(alpha = 0.16f) else Color(0x0AFFFFFF),
                                            RoundedCornerShape(999.dp)
                                        )
                                        .border(
                                            1.dp,
                                            if (active) accent.copy(alpha = 0.55f) else Color(0x14FFFFFF),
                                            RoundedCornerShape(999.dp)
                                        )
                                        .clickable { serverFilter = id }
                                        .padding(horizontal = 11.dp, vertical = 5.dp)
                                ) {
                                    T(label, 10.5f, if (active) TextMain else Muted)
                                }
                            }
                            Box(
                                Modifier
                                    .background(Color(0x0FFFFFFF), RoundedCornerShape(999.dp))
                                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                    .clickable { importConfigLauncher.launch(arrayOf("*/*")) }
                                    .padding(horizontal = 11.dp, vertical = 5.dp)
                            ) {
                                T("+ Импорт", 10.5f, accent)
                            }
                        }

                        HorizontalDivider(color = Color(0x12FFFFFF), modifier = Modifier.padding(top = 6.dp))

                        when {
                            loadingServers && filteredServers.isEmpty() -> {
                                Box(
                                    Modifier.fillMaxWidth().height(180.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        CircularProgressIndicator(color = accent, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                                        T("Получение списка VPN Gate...", 11f, Muted, false)
                                    }
                                }
                            }
                            filteredServers.isEmpty() -> {
                                Box(
                                    Modifier.fillMaxWidth().padding(20.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        T(
                                            serverError ?: "Нет доступных серверов в этой категории",
                                            11.5f,
                                            Muted,
                                            false
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Box(
                                                Modifier
                                                    .glass(11.dp, Color(0x1FFFFFFF))
                                                    .clickable { refreshLiveServers() }
                                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                                            ) { T("Обновить", 11f, TextMain) }
                                            Box(
                                                Modifier
                                                    .glass(11.dp, accent.copy(alpha = 0.45f))
                                                    .clickable { importConfigLauncher.launch(arrayOf("*/*")) }
                                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                                            ) { T("Импорт .conf/.ovpn", 11f, accent) }
                                        }
                                    }
                                }
                            }
                            else -> {
                                LazyColumn(
                                    modifier = Modifier.padding(12.dp, 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(filteredServers, key = { it.id }) { s ->
                                        val active = s.id == selectedServer?.id
                                        val ms = s.livePingMs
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
                                                    selectedServerId = s.id
                                                    ImportedVpnStore.saveSelectedId(this@MainActivity, s.id)
                                                    if (REGIONS.any { it.code == s.countryCode }) {
                                                        regionCode = s.countryCode
                                                        selectedTowerId = "t1"
                                                        prefs.saveRegionCode(s.countryCode)
                                                    }
                                                    regionVpnOn = true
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
                                                        .size(36.dp)
                                                        .glass(
                                                            10.dp,
                                                            if (active) accent.copy(alpha = 0.55f) else Color(0x1FFFFFFF)
                                                        ),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = isoToFlag(s.countryCode),
                                                        fontSize = if (s.countryCode.length == 2 && s.source == VpnSource.VPNGATE) 18.sp else 11.sp,
                                                        color = Color(0xFFEEF2F6)
                                                    )
                                                }
                                                Column(Modifier.weight(1f)) {
                                                    Text(
                                                        text = s.countryName,
                                                        color = TextMain,
                                                        fontSize = 12.5.sp,
                                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    val spd = if (s.speedMbps > 0.1) {
                                                        String.format(Locale.US, " · %.0f Мбит/с", s.speedMbps)
                                                    } else ""
                                                    Text(
                                                        text = "${s.source.label} · ${s.ip.ifBlank { s.hostName }}$spd",
                                                        color = Muted,
                                                        fontSize = 9.6.sp,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.width(6.dp))
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                if (s.rawConfig != null) {
                                                    Box(
                                                        Modifier
                                                            .size(24.dp)
                                                            .glass(7.dp, Color(0x1FFFFFFF))
                                                            .clickable {
                                                                importedServers = ImportedVpnStore.delete(this@MainActivity, s.id)
                                                                if (selectedServerId == s.id) {
                                                                    selectedServerId = null
                                                                    ImportedVpnStore.saveSelectedId(this@MainActivity, null)
                                                                }
                                                            },
                                                        contentAlignment = Alignment.Center
                                                    ) { CloseIcon(Muted, Modifier.size(13.dp)) }
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .background(pingPillBackground(ms), RoundedCornerShape(999.dp))
                                                        .border(1.dp, pingPillBorder(ms), RoundedCornerShape(999.dp))
                                                        .padding(8.dp, 4.dp)
                                                ) {
                                                    T(
                                                        if (ms != null) "$ms мс" else "—",
                                                        10f,
                                                        pingPillText(ms)
                                                    )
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
        }
    }
}
