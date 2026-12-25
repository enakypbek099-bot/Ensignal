package kz.ensignal.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import kotlin.math.abs

private val QmBg = Color(0xFF000000)
private val QmSurface = Color(0xFF0E1215)
private val QmBorder = Color(0xFF1E262B)
private val QmGreen = Color(0xFF2EA46E)
private val QmAmber = Color(0xFFE6B245)
private val QmRed = Color(0xFFE5484D)
private val QmText = Color(0xFFEFF3F5)
private val QmMuted = Color(0xFF8B98A1)

enum class QuickModeType(val title: String) {
    SITE("ADBLOCK VPN"),
    GAMES("ОПТИМИЗАЦИЯ ИГРЫ"),
    VIDEO("УСКОРЕНИЕ И DNS"),
    ZOOM("СТАБИЛЬНОСТЬ ЗВОНКОВ")
}

data class DnsProfileItem(
    val name: String,
    val ip: String,
    val host: String,
    val description: String,
    val pingMs: Int? = null
)

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?
)

data class ZoomProbeStats(
    val minPingMs: Int?,
    val avgPingMs: Int?,
    val jitterMs: Int?,
    val lossPercent: Int,
    val checking: Boolean = false
)

object QuickModePrefs {
    private const val NAME = "ensignal_quick_modes"

    private fun prefs(c: Context) = c.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    // Сайт (AdBlock)
    fun isAdBlockOn(c: Context) = prefs(c).getBoolean("ab_on", false)
    fun setAdBlockOn(c: Context, v: Boolean) = prefs(c).edit().putBoolean("ab_on", v).apply()
    fun getAdBlockMode(c: Context) = prefs(c).getString("ab_mode", "hard") ?: "hard"
    fun setAdBlockMode(c: Context, v: String) = prefs(c).edit().putString("ab_mode", v).apply()
    fun isAbBanners(c: Context) = prefs(c).getBoolean("ab_banners", true)
    fun setAbBanners(c: Context, v: Boolean) = prefs(c).edit().putBoolean("ab_banners", v).apply()
    fun isAbPopups(c: Context) = prefs(c).getBoolean("ab_popups", true)
    fun setAbPopups(c: Context, v: Boolean) = prefs(c).edit().putBoolean("ab_popups", v).apply()
    fun isAbTrackers(c: Context) = prefs(c).getBoolean("ab_trackers", true)
    fun setAbTrackers(c: Context, v: Boolean) = prefs(c).edit().putBoolean("ab_trackers", v).apply()
    fun isAbMiners(c: Context) = prefs(c).getBoolean("ab_miners", true)
    fun setAbMiners(c: Context, v: Boolean) = prefs(c).edit().putBoolean("ab_miners", v).apply()

    // Игры (Оптимизация игры)
    fun isGameOptOn(c: Context) = prefs(c).getBoolean("gm_on", false)
    fun setGameOptOn(c: Context, v: Boolean) = prefs(c).edit().putBoolean("gm_on", v).apply()
    fun isAutoOnVpn(c: Context) = prefs(c).getBoolean("gm_auto_vpn", true)
    fun setAutoOnVpn(c: Context, v: Boolean) = prefs(c).edit().putBoolean("gm_auto_vpn", v).apply()
    fun isCallBlockEnabled(c: Context) = prefs(c).getBoolean("gm_call_block", true)
    fun setCallBlockEnabled(c: Context, v: Boolean) = prefs(c).edit().putBoolean("gm_call_block", v).apply()
    fun getCallMode(c: Context) = prefs(c).getString("gm_call_mode", "reject") ?: "reject"
    fun setCallMode(c: Context, v: String) = prefs(c).edit().putString("gm_call_mode", v).apply()
    fun getBlockedCalls(c: Context) = prefs(c).getInt("gm_blocked_calls", 0)
    fun incrementBlockedCalls(c: Context) {
        val next = getBlockedCalls(c) + 1
        prefs(c).edit().putInt("gm_blocked_calls", next).apply()
    }
    fun getLastCleanedMB(c: Context) = prefs(c).getFloat("gm_cleaned_mb", 0f)
    fun setLastCleanedMB(c: Context, v: Float) = prefs(c).edit().putFloat("gm_cleaned_mb", v).apply()
    fun getLastStoppedCount(c: Context) = prefs(c).getInt("gm_stopped_count", 0)
    fun setLastStoppedCount(c: Context, v: Int) = prefs(c).edit().putInt("gm_stopped_count", v).apply()
    fun getAutoLog(c: Context) = prefs(c).getString("gm_auto_log", "Ожидание включения") ?: "Ожидание включения"
    fun setAutoLog(c: Context, v: String) = prefs(c).edit().putString("gm_auto_log", v).apply()

    fun getAllowedPackages(c: Context): Set<String> =
        prefs(c).getStringSet("gm_allowed_pkgs", emptySet())?.toSet() ?: emptySet()

    fun setAllowedPackages(c: Context, pkgs: Set<String>) {
        prefs(c).edit().putStringSet("gm_allowed_pkgs", pkgs).apply()
    }

    // Видео (Ускорение и DNS)
    fun isVideoBoostOn(c: Context) = prefs(c).getBoolean("vd_on", false)
    fun setVideoBoostOn(c: Context, v: Boolean) = prefs(c).edit().putBoolean("vd_on", v).apply()
    fun getVideoDns(c: Context) = prefs(c).getString("vd_dns", "1.1.1.1") ?: "1.1.1.1"
    fun setVideoDns(c: Context, v: String) = prefs(c).edit().putString("vd_dns", v).apply()
    fun getVideoProfile(c: Context) = prefs(c).getString("vd_prof", "1080p") ?: "1080p"
    fun setVideoProfile(c: Context, v: String) = prefs(c).edit().putString("vd_prof", v).apply()
    fun isVideoPreload(c: Context) = prefs(c).getBoolean("vd_preload", true)
    fun setVideoPreload(c: Context, v: Boolean) = prefs(c).edit().putBoolean("vd_preload", v).apply()

    // Zoom (Стабильность звонков)
    fun isZoomOn(c: Context) = prefs(c).getBoolean("zm_on", false)
    fun setZoomOn(c: Context, v: Boolean) = prefs(c).edit().putBoolean("zm_on", v).apply()
    fun getZoomMode(c: Context) = prefs(c).getString("zm_mode", "voice") ?: "voice"
    fun setZoomMode(c: Context, v: String) = prefs(c).edit().putString("zm_mode", v).apply()
    fun isZoomAntiSpike(c: Context) = prefs(c).getBoolean("zm_antispike", true)
    fun setZoomAntiSpike(c: Context, v: Boolean) = prefs(c).edit().putBoolean("zm_antispike", v).apply()
    fun isZoomLimitBg(c: Context) = prefs(c).getBoolean("zm_limit_bg", true)
    fun setZoomLimitBg(c: Context, v: Boolean) = prefs(c).edit().putBoolean("zm_limit_bg", v).apply()
}

private val DEFAULT_DNS_PROFILES = listOf(
    DnsProfileItem("Cloudflare", "1.1.1.1", "one.one.one.one", "Минимальная задержка для потоков"),
    DnsProfileItem("Google DNS", "8.8.8.8", "dns.google", "Стабильная маршрутизация видео"),
    DnsProfileItem("Quad9", "9.9.9.9", "dns.quad9.net", "Защита от вредоносных доменов"),
    DnsProfileItem("AdGuard DNS", "94.140.14.14", "dns.adguard-dns.com", "Фильтрация рекламы и трекеров")
)

private fun openPrivateDnsSettings(context: Context, dnsHost: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText("DNS", dnsHost))
    Toast.makeText(
        context,
        "Скопировано: $dnsHost · вставьте в «Частный DNS»",
        Toast.LENGTH_LONG
    ).show()
    try {
        val intent = Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
    }
}

private suspend fun pingTcpMs(host: String, port: Int = 53, timeoutMs: Int = 1800): Int? =
    withContext(Dispatchers.IO) {
        try {
            val start = System.nanoTime()
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            }
            ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
        } catch (_: Exception) {
            null
        }
    }

private suspend fun measureZoomStability(): ZoomProbeStats = withContext(Dispatchers.IO) {
    val samples = mutableListOf<Int>()
    var failed = 0
    val total = 8
    for (i in 0 until total) {
        val ms = pingTcpMs("1.1.1.1", 443, 1500)
        if (ms != null) samples.add(ms) else failed++
        delay(120)
    }
    if (samples.isEmpty()) {
        return@withContext ZoomProbeStats(null, null, null, 100, false)
    }
    val jitter = if (samples.size >= 2) {
        var sumDiff = 0
        for (i in 1 until samples.size) {
            sumDiff += abs(samples[i] - samples[i - 1])
        }
        sumDiff / (samples.size - 1)
    } else 0
    ZoomProbeStats(
        minPingMs = samples.minOrNull(),
        avgPingMs = samples.average().toInt(),
        jitterMs = jitter,
        lossPercent = (failed * 100) / total,
        checking = false
    )
}

private suspend fun loadInstalledApps(context: Context): List<InstalledAppItem> =
    withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        } catch (_: Exception) {
            emptyList()
        }
        resolved
            .map { it.activityInfo.packageName }
            .distinct()
            .filter { it != context.packageName }
            .mapNotNull { pkg ->
                try {
                    val info = pm.getApplicationInfo(pkg, 0)
                    val label = pm.getApplicationLabel(info).toString()
                    val bmp = try {
                        pm.getApplicationIcon(info).toBitmap(64, 64).asImageBitmap()
                    } catch (_: Exception) {
                        null
                    }
                    InstalledAppItem(pkg, label, bmp)
                } catch (_: Exception) {
                    null
                }
            }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }
    }

@Composable
fun QuickModeOverlay(
    mode: QuickModeType,
    onClose: () -> Unit,
    onOpenVpnWhitelist: (() -> Unit)? = null
) {
    BackHandler(enabled = true) {
        onClose()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(QmBg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = mode.title,
                color = QmText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp
            )
        }

        Box(modifier = Modifier.fillMaxSize()) {
            when (mode) {
                QuickModeType.SITE -> SiteAdBlockPanel()
                QuickModeType.GAMES -> GameOptimizationPanel(onOpenVpnWhitelist = onOpenVpnWhitelist)
                QuickModeType.VIDEO -> VideoBoostPanel()
                QuickModeType.ZOOM -> ZoomQosPanel()
            }
        }
    }
}

@Composable
private fun SiteAdBlockPanel() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(QuickModePrefs.isAdBlockOn(ctx)) }
    var level by remember { mutableStateOf(QuickModePrefs.getAdBlockMode(ctx)) }
    var banners by remember { mutableStateOf(QuickModePrefs.isAbBanners(ctx)) }
    var popups by remember { mutableStateOf(QuickModePrefs.isAbPopups(ctx)) }
    var trackers by remember { mutableStateOf(QuickModePrefs.isAbTrackers(ctx)) }
    var miners by remember { mutableStateOf(QuickModePrefs.isAbMiners(ctx)) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        QmCard(active = on) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("AdBlock DNS (AdGuard)", color = QmText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (on) "Выбран dns.adguard-dns.com" else "Нажмите кнопку ниже для включения в Android",
                        color = if (on) QmGreen else QmMuted,
                        fontSize = 11.5.sp
                    )
                }
                QmSwitch(on) {
                    on = it
                    QuickModePrefs.setAdBlockOn(ctx, it)
                    if (it) {
                        openPrivateDnsSettings(ctx, "dns.adguard-dns.com")
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QmChip("Жёсткий", level == "hard") {
                    level = "hard"; QuickModePrefs.setAdBlockMode(ctx, "hard")
                }
                QmChip("Средний", level == "balanced") {
                    level = "balanced"; QuickModePrefs.setAdBlockMode(ctx, "balanced")
                }
                QmChip("Обычный", level == "basic") {
                    level = "basic"; QuickModePrefs.setAdBlockMode(ctx, "basic")
                }
            }
            Spacer(Modifier.height(10.dp))
            QmActionButton("Применить dns.adguard-dns.com в Android") {
                on = true
                QuickModePrefs.setAdBlockOn(ctx, true)
                openPrivateDnsSettings(ctx, "dns.adguard-dns.com")
            }
        }

        QmCard {
            Text("Что блокирует AdGuard DNS", color = QmText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            QmToggleRow("Рекламные баннеры", "Скрытие блоков на сайтах и в играх", banners) {
                banners = it; QuickModePrefs.setAbBanners(ctx, it)
            }
            QmToggleRow("Всплывающие окна", "Блокировка popup и редиректов", popups) {
                popups = it; QuickModePrefs.setAbPopups(ctx, it)
            }
            QmToggleRow("Счётчики и трекеры", "Аналитика и слежка", trackers) {
                trackers = it; QuickModePrefs.setAbTrackers(ctx, it)
            }
            QmToggleRow("Криптомайнеры", "Фоновые скрипты нагрузки", miners) {
                miners = it; QuickModePrefs.setAbMiners(ctx, it)
            }
        }

        QmCard {
            Text("Как включить за 5 секунд", color = QmAmber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(
                "Откройте «Дополнительные настройки» → «Частный DNS» → «Имя хоста провайдера» → вставьте скопированный dns.adguard-dns.com и сохраните. Это реально режет рекламу без VPN и Root.",
                color = QmMuted,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun GameOptimizationPanel(
    onOpenVpnWhitelist: (() -> Unit)?
) {
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val scope = rememberCoroutineScope()

    var optOn by remember { mutableStateOf(QuickModePrefs.isGameOptOn(ctx) || ShieldVpnService.running) }
    var autoVpn by remember { mutableStateOf(QuickModePrefs.isAutoOnVpn(ctx)) }
    var callBlock by remember { mutableStateOf(QuickModePrefs.isCallBlockEnabled(ctx)) }
    var callMode by remember { mutableStateOf(QuickModePrefs.getCallMode(ctx)) }
    var cleanedMB by remember { mutableStateOf(QuickModePrefs.getLastCleanedMB(ctx)) }
    var stoppedCount by remember { mutableStateOf(QuickModePrefs.getLastStoppedCount(ctx)) }
    var autoLog by remember { mutableStateOf(QuickModePrefs.getAutoLog(ctx)) }
    var blockedCalls by remember { mutableStateOf(QuickModePrefs.getBlockedCalls(ctx)) }

    var allowedPkgs by remember {
        mutableStateOf((QuickModePrefs.getAllowedPackages(ctx) + ShieldVpnService.allowed(ctx)).toSet())
    }
    var apps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
    var loadingApps by remember { mutableStateOf(true) }
    var search by remember { mutableStateOf("") }

    fun finishEnable() {
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                QuickModeServiceHelper.activateGameOptimization(ctx, allowedPkgs)
            }
            cleanedMB = (res.cleanedBytes / (1024.0 * 1024.0)).toFloat()
            stoppedCount = res.stoppedCount
            autoLog = "VPN щит активен · звонки: ${if (callBlock) "тихий" else "обычный"}"
            QuickModePrefs.setAutoLog(ctx, autoLog)
            ShieldVpnService.save(ctx, allowedPkgs)
            ShieldVpnService.start(ctx)
            optOn = true
            onOpenVpnWhitelist?.invoke()
        }
    }

    val vpnLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            finishEnable()
        } else {
            optOn = false
            QuickModePrefs.setGameOptOn(ctx, false)
            autoLog = "Разрешение VPN не выдано"
            Toast.makeText(ctx, "Нужно разрешить VPN для блокировки фонового трафика", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        apps = loadInstalledApps(ctx)
        loadingApps = false
    }

    val filteredApps = remember(apps, search, allowedPkgs) {
        val q = search.trim().lowercase(Locale.getDefault())
        apps
            .filter { q.isEmpty() || it.label.lowercase(Locale.getDefault()).contains(q) || it.packageName.contains(q) }
            .sortedByDescending { it.packageName in allowedPkgs }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            QmCard(active = optOn) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Оптимизация игры", color = QmText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (ShieldVpnService.running || optOn)
                                "Активна · VPN щит + звонки + фон"
                            else
                                "Нажмите, чтобы включить VPN щит сразу",
                            color = if (optOn) QmGreen else QmMuted,
                            fontSize = 11.5.sp
                        )
                    }
                    QmSwitch(optOn) { enable ->
                        if (enable) {
                            if (allowedPkgs.isEmpty()) {
                                Toast.makeText(
                                    ctx,
                                    "Сначала отметьте хотя бы 1 игру в белом списке ниже",
                                    Toast.LENGTH_SHORT
                                ).show()
                                return@QmSwitch
                            }
                            val prep = VpnService.prepare(ctx)
                            if (prep != null) {
                                vpnLauncher.launch(prep)
                            } else {
                                finishEnable()
                            }
                        } else {
                            optOn = false
                            ShieldVpnService.stop(ctx)
                            QuickModeServiceHelper.deactivateGameOptimization(ctx)
                            cleanedMB = 0f
                            stoppedCount = 0
                            autoLog = "Обычный режим телефона"
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QmKpi(modifier = Modifier.weight(1f), value = "${allowedPkgs.size}", label = "Белый список", color = QmText)
                    QmKpi(
                        modifier = Modifier.weight(1f),
                        value = if (ShieldVpnService.running) "VPN" else "ВЫКЛ",
                        label = "Статус щита",
                        color = if (ShieldVpnService.running) QmGreen else QmAmber
                    )
                    QmKpi(modifier = Modifier.weight(1f), value = "$stoppedCount", label = "Процессы", color = QmAmber)
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF0A0D10))
                        .border(1.dp, QmBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Статус алгоритма", color = QmMuted, fontSize = 11.sp)
                    Text(
                        autoLog,
                        color = if (optOn) QmGreen else QmMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }

                Spacer(Modifier.height(8.dp))
                QmToggleRow(
                    title = "Автозапуск при включении VPN",
                    subtitle = "При выключении всё возвращается обратно",
                    checked = autoVpn
                ) {
                    autoVpn = it
                    QuickModePrefs.setAutoOnVpn(ctx, it)
                }
            }
        }

        item {
            QmCard(active = optOn && callBlock) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Тихий режим звонков", color = QmText, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        val roleOk = QuickModeServiceHelper.hasCallScreeningRole(ctx)
                        Text(
                            if (roleOk) "Роль фильтрации выдана · отклонено: $blockedCalls"
                            else "Требуется выдать роль фильтрации звонков",
                            color = if (roleOk) QmGreen else QmAmber,
                            fontSize = 11.sp
                        )
                    }
                    QmSwitch(callBlock) {
                        callBlock = it
                        QuickModePrefs.setCallBlockEnabled(ctx, it)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QmChip("Отклонять все", callMode == "reject") {
                        callMode = "reject"; QuickModePrefs.setCallMode(ctx, "reject")
                    }
                    QmChip("Тихо", callMode == "dnd") {
                        callMode = "dnd"; QuickModePrefs.setCallMode(ctx, "dnd")
                    }
                    QmChip("Кроме контактов", callMode == "vip") {
                        callMode = "vip"; QuickModePrefs.setCallMode(ctx, "vip")
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !QuickModeServiceHelper.hasCallScreeningRole(ctx)) {
                    Spacer(Modifier.height(8.dp))
                    QmActionButton("Выдать разрешение на звонки") {
                        activity?.let { QuickModeServiceHelper.requestCallScreeningRole(it) }
                    }
                }
            }
        }

        item {
            QmCard {
                Text("Белый список приложений", color = QmText, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                Text("Только выбранные приложения получают интернет при активном щите", color = QmMuted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Поиск приложения...", color = QmMuted, fontSize = 12.sp) },
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = QmGreen,
                        unfocusedBorderColor = QmBorder,
                        focusedTextColor = QmText,
                        unfocusedTextColor = QmText,
                        focusedContainerColor = Color(0xFF090C0F),
                        unfocusedContainerColor = Color(0xFF090C0F)
                    )
                )
            }
        }

        if (loadingApps) {
            item {
                Text("Загрузка списка приложений...", color = QmMuted, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
            }
        } else {
            items(filteredApps, key = { it.packageName }) { app ->
                val isAllowed = app.packageName in allowedPkgs
                fun togglePkg(nextAllowed: Boolean) {
                    val next = allowedPkgs.toMutableSet()
                    if (nextAllowed) next.add(app.packageName) else next.remove(app.packageName)
                    allowedPkgs = next
                    ShieldVpnService.save(ctx, next)
                    if (ShieldVpnService.running) {
                        if (next.isEmpty()) {
                            ShieldVpnService.stop(ctx)
                            optOn = false
                            QuickModeServiceHelper.deactivateGameOptimization(ctx)
                        } else {
                            ShieldVpnService.start(ctx)
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(QmSurface)
                        .border(1.dp, if (isAllowed) QmGreen.copy(alpha = 0.6f) else QmBorder, RoundedCornerShape(14.dp))
                        .clickable { togglePkg(!isAllowed) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (app.icon != null) {
                        Image(
                            bitmap = app.icon,
                            contentDescription = app.label,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF1A2228)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                app.label.take(1).uppercase(Locale.getDefault()),
                                color = QmText,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(app.label, color = QmText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (isAllowed) "Доступ открыт" else app.packageName,
                            color = if (isAllowed) QmGreen else QmMuted,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    QmSwitch(isAllowed) { checked -> togglePkg(checked) }
                }
            }
        }
    }
}

@Composable
private fun VideoBoostPanel() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var boostOn by remember { mutableStateOf(QuickModePrefs.isVideoBoostOn(ctx)) }
    var selectedDns by remember { mutableStateOf(QuickModePrefs.getVideoDns(ctx)) }
    var profile by remember { mutableStateOf(QuickModePrefs.getVideoProfile(ctx)) }
    var preload by remember { mutableStateOf(QuickModePrefs.isVideoPreload(ctx)) }
    var dnsItems by remember { mutableStateOf(DEFAULT_DNS_PROFILES) }
    var pinging by remember { mutableStateOf(false) }

    val selectedHost = remember(selectedDns, dnsItems) {
        dnsItems.firstOrNull { it.ip == selectedDns }?.host ?: "one.one.one.one"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        QmCard(active = boostOn) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ускорение загрузки видео", color = QmText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (boostOn) "Выбран $selectedHost ($selectedDns)" else "Обычный системный DNS",
                        color = if (boostOn) QmGreen else QmMuted,
                        fontSize = 11.5.sp
                    )
                }
                QmSwitch(boostOn) {
                    boostOn = it
                    QuickModePrefs.setVideoBoostOn(ctx, it)
                }
            }
            Spacer(Modifier.height(10.dp))
            QmActionButton("Применить $selectedHost в «Частный DNS»") {
                boostOn = true
                QuickModePrefs.setVideoBoostOn(ctx, true)
                openPrivateDnsSettings(ctx, selectedHost)
            }
        }

        QmCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Профиль DNS", color = QmText, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                QmChip(if (pinging) "Проверка..." else "Проверить пинг", !pinging) {
                    if (!pinging) {
                        pinging = true
                        scope.launch {
                            val updated = dnsItems.map { item ->
                                item.copy(pingMs = pingTcpMs(item.ip, 53))
                            }
                            dnsItems = updated
                            pinging = false
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            dnsItems.forEach { d ->
                val isSel = selectedDns == d.ip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSel) Color(0xFF121C18) else Color(0xFF090C0F))
                        .border(1.dp, if (isSel) QmGreen else QmBorder, RoundedCornerShape(12.dp))
                        .clickable {
                            selectedDns = d.ip
                            QuickModePrefs.setVideoDns(ctx, d.ip)
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${d.name} · ${d.ip}", color = QmText, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                        Text("${d.host} · ${d.description}", color = QmMuted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val p = d.pingMs
                    val pillColor = when {
                        p == null -> QmMuted
                        p < 50 -> QmGreen
                        p <= 120 -> QmAmber
                        else -> QmRed
                    }
                    Text(
                        text = if (p != null) "$p мс" else "—",
                        color = pillColor,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        QmCard {
            Text("Буфер и поток", color = QmText, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Стандарт", "1080p", "4K Макс").forEach { p ->
                    QmChip(p, profile == p) {
                        profile = p
                        QuickModePrefs.setVideoProfile(ctx, p)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            QmToggleRow("Приоритет предзагрузки", "Быстрый старт роликов и стримов", preload) {
                preload = it
                QuickModePrefs.setVideoPreload(ctx, it)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ZoomQosPanel() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var zoomOn by remember { mutableStateOf(QuickModePrefs.isZoomOn(ctx)) }
    var mode by remember { mutableStateOf(QuickModePrefs.getZoomMode(ctx)) }
    var antiSpike by remember { mutableStateOf(QuickModePrefs.isZoomAntiSpike(ctx)) }
    var limitBg by remember { mutableStateOf(QuickModePrefs.isZoomLimitBg(ctx)) }
    var stats by remember { mutableStateOf(ZoomProbeStats(null, null, null, 0, false)) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        QmCard(active = zoomOn) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Стабильность звонков (QoS)", color = QmText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (zoomOn) "Мониторинг стабильности активен" else "Стандартный сетевой режим",
                        color = if (zoomOn) QmGreen else QmMuted,
                        fontSize = 12.sp
                    )
                }
                QmSwitch(zoomOn) {
                    zoomOn = it
                    QuickModePrefs.setZoomOn(ctx, it)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QmKpi(
                    modifier = Modifier.weight(1f),
                    value = stats.jitterMs?.let { "$it мс" } ?: "—",
                    label = "Jitter",
                    color = QmGreen
                )
                QmKpi(
                    modifier = Modifier.weight(1f),
                    value = if (stats.avgPingMs != null) "${stats.lossPercent}%" else "—",
                    label = "Потеря",
                    color = if (stats.lossPercent == 0) QmGreen else QmRed
                )
                QmKpi(
                    modifier = Modifier.weight(1f),
                    value = stats.avgPingMs?.let { "$it мс" } ?: "—",
                    label = "Отклик",
                    color = QmAmber
                )
            }
        }

        QmCard {
            Text("Профиль конференции", color = QmText, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QmChip("Голос", mode == "voice") { mode = "voice"; QuickModePrefs.setZoomMode(ctx, "voice") }
                QmChip("Видео", mode == "video") { mode = "video"; QuickModePrefs.setZoomMode(ctx, "video") }
                QmChip("Стабильный", mode == "stable") { mode = "stable"; QuickModePrefs.setZoomMode(ctx, "stable") }
            }
            Spacer(Modifier.height(10.dp))
            QmToggleRow("Защита от скачков пинга", "Отслеживание резких просадок канала", antiSpike) {
                antiSpike = it; QuickModePrefs.setZoomAntiSpike(ctx, it)
            }
            QmToggleRow("Ограничить фоновые загрузки", "Снижает нагрузку во время созвона", limitBg) {
                limitBg = it; QuickModePrefs.setZoomLimitBg(ctx, it)
            }
        }

        QmCard {
            Text("Реальная проверка линии", color = QmText, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            QmActionButton(if (stats.checking) "Проверка (8 пакетов)..." else "Проверить стабильность линии") {
                if (!stats.checking) {
                    stats = stats.copy(checking = true)
                    scope.launch {
                        stats = measureZoomStability()
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun QmCard(active: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(QmSurface)
            .border(1.dp, if (active) QmGreen.copy(alpha = 0.65f) else QmBorder, RoundedCornerShape(18.dp))
            .padding(14.dp),
        content = content
    )
}

@Composable
private fun QmKpi(modifier: Modifier = Modifier, value: String, label: String, color: Color) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF090C0F))
            .border(1.dp, QmBorder, RoundedCornerShape(12.dp))
            .padding(vertical = 9.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, color = QmMuted, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun QmChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) QmGreen.copy(alpha = 0.18f) else Color(0xFF0B0F12))
            .border(1.dp, if (selected) QmGreen else QmBorder, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) QmGreen else QmText,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun QmActionButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(QmGreen.copy(alpha = 0.16f))
            .border(1.dp, QmGreen.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = QmGreen, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun QmToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = QmText, fontSize = 12.5.sp)
            Text(subtitle, color = QmMuted, fontSize = 10.5.sp)
        }
        QmSwitch(checked, onChange)
    }
}

@Composable
private fun QmSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = QmGreen,
            uncheckedThumbColor = QmMuted,
            uncheckedTrackColor = Color(0xFF1A2126),
            uncheckedBorderColor = QmBorder
        )
    )
}
