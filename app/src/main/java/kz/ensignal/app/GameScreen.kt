package kz.ensignal.app

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppInfo(val pkg: String, val name: String)

private fun installed(c: Context): List<AppInfo> {
    val pm = c.packageManager
    val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(main, 0)
        .map { AppInfo(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
        .filter { it.pkg != c.packageName }
        .distinctBy { it.pkg }
        .sortedBy { it.name.lowercase() }
}

@Composable
fun GameScreen(
    ping: Int?, floating: Boolean, wifi: Boolean,
    onFloating: (Boolean) -> Unit, onWifi: (Boolean) -> Unit, onShield: (Boolean) -> Unit
) {
    val ctx = LocalContext.current
    val apps by produceState(emptyList<AppInfo>()) { value = withContext(Dispatchers.IO) { installed(ctx) } }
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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(13.dp, 8.dp),
        Arrangement.spacedBy(10.dp)) {
        Column(Modifier.fillMaxWidth().glass(18.dp).padding(13.dp), Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { T("Регион / Сервер"); T("12 стран", 10.5f, Accent) }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column { T("KZ  Казахстан"); T("Шымкент · ALTEL 5G", 10f, Muted, false) }
                T("Сменить ▾", 11f, Muted)
            }
        }
        Column(Modifier.fillMaxWidth().glass(20.dp, if (on) Accent else Line, Color(0xFF14171D), Color(0xFF07080B)).padding(15.dp),
            Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Игровой щит (Белый список)", 14f)
                    T(if (on) "Активен · Интернет только выбранным ($count)" else "Выключен · Интернет доступен всем", 11f, Muted, false)
                }
                Sw(on) {
                    if (it && count == 0) toast("Выберите хотя бы одно приложение") else onShield(it)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Доступ открыт" to "$count из ${apps.size}", "Текущий пинг" to "${ping ?: "—"} мс").forEach {
                    Column(Modifier.weight(1f).glass(12.dp).padding(9.dp)) { T(it.first, 10f, Muted, false); T(it.second, 15f) }
                }
            }
        }
        Column(Modifier.fillMaxWidth().glass(18.dp).padding(13.dp), Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Плавающий мини-пинг", 12.5f); T("4 полоски сети или иконка Wi-Fi", 10f, Muted, false)
                }
                Sw(floating, onFloating)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("4 полоски (4G/5G)" to false, "Wi-Fi иконка" to true).forEach { (label, w) ->
                    Box(Modifier.weight(1f).glass(10.dp, if (wifi == w) Accent else Line).clickable { onWifi(w) }.padding(8.dp),
                        Alignment.Center) { T(label, 10.5f, if (wifi == w) TextMain else Muted) }
                }
            }
        }
        Column(Modifier.fillMaxWidth().glass(18.dp).padding(13.dp), Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                T("Разрешить интернет только"); T("Остальным 0 MB", 10f, Accent)
            }
            LazyColumn(Modifier.heightIn(max = 280.dp)) {
                items(found, key = { it.pkg }) { a ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            T(a.name)
                            T(if (a.pkg in selected) "Интернет разрешён" else "Без интернета при щите", 9.5f, Muted, false)
                        }
                        Sw(a.pkg in selected) { set(a.pkg, it) }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true,
                    placeholder = { T("Добавить игру или приложение...", 10.5f, Muted, false) })
                TextButton({
                    val a = found.firstOrNull { it.pkg !in selected }
                    if (query.isBlank()) toast("Введите название приложения")
                    else if (a == null) toast("Приложение не найдено")
                    else { set(a.pkg, true); query = ""; toast("Добавлено: ${a.name}") }
                }) { T("Добавить", 11f, Accent) }
            }
        }
        T("Без сервера (Android VpnService):\nОтметьте нужное приложение — весь интернет пойдёт только в него, остальные фоновые приложения не получат доступ.",
            10.5f, Muted, false)
    }
}
