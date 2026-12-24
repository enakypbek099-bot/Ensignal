package kz.ensignal.app

import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class AppInfo(
    val pkg: String,
    val name: String,
    val icon: ImageBitmap?
)

private fun installed(c: Context): List<AppInfo> {
    val pm = c.packageManager
    val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(main, 0)
        .filter { it.activityInfo.packageName != c.packageName }
        .distinctBy { it.activityInfo.packageName }
        .map { ri ->
            val iconBmp = try {
                ri.loadIcon(pm).toBitmap(72, 72).asImageBitmap()
            } catch (_: Exception) {
                null
            }
            AppInfo(
                pkg = ri.activityInfo.packageName,
                name = ri.loadLabel(pm).toString(),
                icon = iconBmp
            )
        }
        .sortedBy { it.name.lowercase(Locale.getDefault()) }
}

private fun detectAntennaInfo(c: Context): Pair<String, String> {
    return try {
        val tm = c.getSystemService(TelephonyManager::class.java)
        val iso = (tm?.networkCountryIso?.ifBlank { null } ?: tm?.simCountryIso ?: "kz")
            .uppercase(Locale.getDefault())
        val op = tm?.networkOperatorName?.ifBlank { null } ?: "Сеть"
        iso to op
    } catch (_: Exception) {
        "KZ" to "Сеть"
    }
}

@Composable
fun GameScreen(
    selectedServer: VpnServerEntry?,
    regionVpnOn: Boolean,
    onRegionVpnChange: (Boolean) -> Unit,
    onOpenRegionPicker: () -> Unit,
    onImportVpnConfig: () -> Unit,
    ping: Int?,
    floating: Boolean,
    onFloating: (Boolean) -> Unit,
    statusSpeed: Boolean,
    onStatusSpeed: (Boolean) -> Unit,
    onShield: (Boolean) -> Unit,
    accent: Color = Accent
) {
    val ctx = LocalContext.current
    val apps by produceState(emptyList<AppInfo>()) { value = withContext(Dispatchers.IO) { installed(ctx) } }
    val (detectedIso, detectedOp) = remember { detectAntennaInfo(ctx) }
    var selected by remember { mutableStateOf(ShieldVpnService.allowed(ctx)) }
    var query by remember { mutableStateOf("") }
    val on = ShieldVpnService.running
    val count = apps.count { it.pkg in selected }

    fun toast(m: String) = Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show()
    fun set(pkg: String, allow: Boolean) {
        selected = if (allow) selected + pkg else selected - pkg
        ShieldVpnService.save(ctx, selected)
        if (on) ShieldVpnService.start(ctx)
    }

    val found = apps.filter { it.name.contains(query.trim(), true) }
        .sortedByDescending { it.pkg in selected }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(13.dp, 8.dp),
        Arrangement.spacedBy(10.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .glass(18.dp, if (regionVpnOn) accent else Line)
                .padding(13.dp),
            Arrangement.spacedBy(9.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    T("Регион / Сервер")
                    T(
                        if (regionVpnOn) {
                            selectedServer?.let { "${it.source.label} · ${it.ip.ifBlank { it.hostName }}" }
                                ?: "Выберите сервер VPN Gate или импорт"
                        } else {
                            "Авто по антенне · VPN выключен"
                        },
                        10f,
                        Muted,
                        false
                    )
                }
                Sw(regionVpnOn) { onRegionVpnChange(it) }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .glass(14.dp, if (regionVpnOn) accent.copy(alpha = 0.55f) else Line)
                    .clickable(enabled = regionVpnOn) { onOpenRegionPicker() }
                    .padding(12.dp, 10.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    if (regionVpnOn) {
                        if (selectedServer != null) {
                            T("${selectedServer.countryCode}  ${selectedServer.countryName}")
                            val speedTxt = if (selectedServer.speedMbps > 0.1) {
                                String.format(Locale.US, " · %.1f Мбит/с", selectedServer.speedMbps)
                            } else ""
                            T("${selectedServer.source.label}$speedTxt", 10f, Muted, false)
                        } else {
                            T("Выбрать сервер")
                            T("VPN Gate · WireGuard · OpenVPN", 10f, Muted, false)
                        }
                    } else {
                        T("$detectedIso  Автоопределение")
                        T("Оператор: $detectedOp", 10f, Muted, false)
                    }
                }
                if (regionVpnOn && selectedServer?.displayPing != null) {
                    val ms = selectedServer.displayPing
                    Box(
                        Modifier
                            .background(pingPillBackground(ms), RoundedCornerShape(999.dp))
                            .border(1.dp, pingPillBorder(ms), RoundedCornerShape(999.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        T("$ms мс", 10f, pingPillText(ms))
                    }
                } else {
                    T(
                        if (regionVpnOn) "Открыть ▾" else "Авто",
                        11f,
                        if (regionVpnOn) accent else Muted
                    )
                }
            }

            if (regionVpnOn) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .glass(11.dp, Color(0x1FFFFFFF))
                            .clickable { onImportVpnConfig() }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        T("Импорт .conf / .ovpn", 10.5f, TextMain)
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .background(
                                if (selectedServer != null) accent.copy(alpha = 0.16f) else Color(0x0AFFFFFF),
                                RoundedCornerShape(11.dp)
                            )
                            .border(
                                1.dp,
                                if (selectedServer != null) accent.copy(alpha = 0.5f) else Line,
                                RoundedCornerShape(11.dp)
                            )
                            .clickable(enabled = selectedServer != null) {
                                selectedServer?.let { saveAndShareVpnConfig(ctx, it) }
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        T("Открыть в VPN", 10.5f, if (selectedServer != null) accent else Muted)
                    }
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .glass(20.dp, if (on) accent else Line, Color(0xFF14171D), Color(0xFF07080B))
                .padding(15.dp),
            Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Игровой щит (Белый список)", 14f)
                    T(
                        if (on) "Активен · Интернет только выбранным ($count)"
                        else "Выключен · Интернет доступен всем",
                        11f,
                        Muted,
                        false
                    )
                }
                Sw(on) {
                    if (it && count == 0) toast("Выберите хотя бы одно приложение")
                    else onShield(it)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "Доступ открыт" to "$count из ${apps.size}",
                    "Текущий пинг" to "${ping ?: "—"} мс"
                ).forEach {
                    Column(Modifier.weight(1f).glass(12.dp).padding(9.dp)) {
                        T(it.first, 10f, Muted, false)
                        T(it.second, 15f, if (it.first == "Текущий пинг") pingColor(ping) else TextMain)
                    }
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .glass(18.dp)
                .padding(13.dp),
            Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Плавающий мини-пинг", 12.5f)
                    T("Поверх приложений · автоопределение сети", 10f, Muted, false)
                }
                Sw(floating, onFloating)
            }
            HorizontalDivider(color = Line)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Скорость в строке состояния", 12.5f)
                    T("Текущий трафик: B / KB / MB", 10f, Muted, false)
                }
                Sw(statusSpeed, onStatusSpeed)
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .glass(18.dp)
                .padding(13.dp),
            Arrangement.spacedBy(9.dp)
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                T("Разрешить интернет только")
                T("Остальным 0 MB", 10f, accent)
            }
            LazyColumn(Modifier.heightIn(max = 280.dp)) {
                items(found, key = { it.pkg }) { a ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (a.icon != null) {
                            Image(
                                bitmap = a.icon,
                                contentDescription = a.name,
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .glass(8.dp, Color(0x1FFFFFFF)),
                                contentAlignment = Alignment.Center
                            ) {
                                T(a.name.take(1).uppercase(Locale.getDefault()), 12f, Muted)
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            T(a.name)
                            T(
                                if (a.pkg in selected) "Интернет разрешён" else "Без интернета при щите",
                                9.5f,
                                Muted,
                                false
                            )
                        }
                        Sw(a.pkg in selected) { set(a.pkg, it) }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    query,
                    { query = it },
                    Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { T("Поиск игры или приложения...", 10.5f, Muted, false) }
                )
                TextButton({
                    val a = found.firstOrNull { it.pkg !in selected }
                    if (query.isBlank()) toast("Введите название приложения")
                    else if (a == null) toast("Приложение не найдено")
                    else {
                        set(a.pkg, true)
                        query = ""
                        toast("Добавлено: ${a.name}")
                    }
                }) { T("Добавить", 11f, accent) }
            }
        }
    }
}
