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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class AppInfo(val pkg: String, val name: String, val icon: ImageBitmap?)

private fun installed(c: Context): List<AppInfo> {
    val pm = c.packageManager
    val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(main, 0)
        .filter { it.activityInfo.packageName != c.packageName }
        .distinctBy { it.activityInfo.packageName }
        .map {
            val bmp = runCatching { it.loadIcon(pm).toBitmap(72, 72).asImageBitmap() }.getOrNull()
            AppInfo(it.activityInfo.packageName, it.loadLabel(pm).toString(), bmp)
        }
        .sortedBy { it.name.lowercase() }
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
    region: Region,
    regionVpnOn: Boolean,
    onRegionVpnChange: (Boolean) -> Unit,
    onOpenRegionPicker: () -> Unit,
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
                        if (regionVpnOn) "Выбран сервер (требуется конфиг VPN)"
                        else "Авто по антенне · VPN выключен",
                        10f,
                        Muted,
                        false
                    )
                }
                Sw(regionVpnOn) {
                    onRegionVpnChange(it)
                    if (it) toast("Для смены IP нужен конфиг WireGuard/VPN")
                }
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
                Column {
                    if (regionVpnOn) {
                        T("${region.code}  ${region.name}")
                        T("${region.city} · ${region.server}", 10f, Muted, false)
                    } else {
                        T("$detectedIso  Автоопределение")
                        T("Оператор: $detectedOp", 10f, Muted, false)
                    }
                }
                T(
                    if (regionVpnOn) "Сменить ▾" else "Авто",
                    11f,
                    if (regionVpnOn) accent else Muted
                )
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
                        T(it.second, 15f)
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
            LazyColumn(Modifier.heightIn(max = 300.dp)) {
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
                                modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp))
                            )
                        } else {
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .background(Color(0xFF1A1D24), RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                T(a.name.take(1).uppercase(), 12f, Muted)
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
