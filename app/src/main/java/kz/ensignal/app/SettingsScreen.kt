package kz.ensignal.app

import android.content.Context
import android.net.TrafficStats
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("ensignal_prefs", Context.MODE_PRIVATE)

    fun loadUnit(): String = prefs.getString("unit", "auto") ?: "auto"
    fun saveUnit(v: String) = prefs.edit().putString("unit", v).apply()

    fun loadTheme(): String = prefs.getString("theme", "green") ?: "green"
    fun saveTheme(v: String) = prefs.edit().putString("theme", v).apply()

    fun loadLimitVal(): Double? = if (prefs.contains("limit_val")) prefs.getString("limit_val", null)?.toDoubleOrNull() else null
    fun loadLimitUnit(): String = prefs.getString("limit_unit", "GB") ?: "GB"
    fun saveLimit(v: Double, unit: String) = prefs.edit().putString("limit_val", v.toString()).putString("limit_unit", unit).apply()

    fun loadTariffDate(): String = prefs.getString("tariff_date", null) ?: nowDateStr()
    fun saveTariffDate(v: String) = prefs.edit().putString("tariff_date", v).apply()

    fun loadReminder(): Boolean = prefs.getBoolean("reminder", true)
    fun saveReminder(v: Boolean) = prefs.edit().putBoolean("reminder", v).apply()

    fun loadAutoScan(): Boolean = prefs.getBoolean("auto_scan", true)
    fun saveAutoScan(v: Boolean) = prefs.edit().putBoolean("auto_scan", v).apply()

    fun loadRegionCode(): String = prefs.getString("ensignal_region", "KZ") ?: "KZ"
    fun saveRegionCode(v: String) = prefs.edit().putString("ensignal_region", v).apply()

    fun loadWifiMB(): Double = prefs.getString("wifi_mb", null)?.toDoubleOrNull() ?: 0.0
    fun loadMobMB(): Double = prefs.getString("mob_mb", null)?.toDoubleOrNull() ?: 0.0

    fun saveTraffic(wifiMB: Double, mobMB: Double) {
        prefs.edit()
            .putString("wifi_mb", wifiMB.toString())
            .putString("mob_mb", mobMB.toString())
            .apply()
    }

    /**
     * Обновляет накопленный Wi-Fi и мобильный трафик из системных счётчиков TrafficStats.
     * Возвращает пару (wifiMB, mobMB).
     */
    fun syncTraffic(): Pair<Double, Double> {
        val totalRx = TrafficStats.getTotalRxBytes()
        val totalTx = TrafficStats.getTotalTxBytes()
        val mobRx = TrafficStats.getMobileRxBytes()
        val mobTx = TrafficStats.getMobileTxBytes()
        val unsupported = TrafficStats.UNSUPPORTED.toLong()

        var wifiMB = loadWifiMB()
        var mobMB = loadMobMB()

        if (totalRx == unsupported || totalTx == unsupported || mobRx == unsupported || mobTx == unsupported) {
            return wifiMB to mobMB
        }

        val curMob = (mobRx + mobTx).coerceAtLeast(0L)
        val curTotal = (totalRx + totalTx).coerceAtLeast(0L)
        val curWifi = (curTotal - curMob).coerceAtLeast(0L)

        val initialized = prefs.getBoolean("traffic_init", false)
        if (!initialized) {
            prefs.edit()
                .putBoolean("traffic_init", true)
                .putLong("last_mob_bytes", curMob)
                .putLong("last_wifi_bytes", curWifi)
                .apply()
            return wifiMB to mobMB
        }

        val lastMob = prefs.getLong("last_mob_bytes", curMob)
        val lastWifi = prefs.getLong("last_wifi_bytes", curWifi)

        val deltaMob = if (curMob >= lastMob) curMob - lastMob else curMob
        val deltaWifi = if (curWifi >= lastWifi) curWifi - lastWifi else curWifi

        mobMB += deltaMob / (1024.0 * 1024.0)
        wifiMB += deltaWifi / (1024.0 * 1024.0)

        prefs.edit()
            .putLong("last_mob_bytes", curMob)
            .putLong("last_wifi_bytes", curWifi)
            .putString("wifi_mb", wifiMB.toString())
            .putString("mob_mb", mobMB.toString())
            .apply()

        return wifiMB to mobMB
    }

    fun resetMobileTariff(): String {
        val mobRx = TrafficStats.getMobileRxBytes().coerceAtLeast(0L)
        val mobTx = TrafficStats.getMobileTxBytes().coerceAtLeast(0L)
        val curMob = mobRx + mobTx
        val dateStr = nowDateStr()
        prefs.edit()
            .putBoolean("traffic_init", true)
            .putLong("last_mob_bytes", curMob)
            .putString("mob_mb", "0.0")
            .putString("tariff_date", dateStr)
            .apply()
        return dateStr
    }
}

fun nowDateStr(): String = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date())

@Composable
fun SettingsScreen(
    unit: String,
    onUnitChange: (String) -> Unit,
    wifiMB: Double,
    mobMB: Double,
    limitVal: Double?,
    limitUnit: String,
    tariffDate: String,
    onSaveLimit: (Double, String) -> Unit,
    onResetTariff: () -> Unit,
    themeId: String,
    onThemeChange: (String) -> Unit,
    reminderOn: Boolean,
    onReminderChange: (Boolean) -> Unit,
    autoScan: Boolean,
    onAutoScanChange: (Boolean) -> Unit
) {
    val ctx = LocalContext.current
    val accent = THEME_OPTIONS.firstOrNull { it.id == themeId }?.accent ?: Accent
    var limitInput by remember { mutableStateOf("") }
    var selectedLimitUnit by remember { mutableStateOf(limitUnit) }

    fun toast(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(13.dp, 8.dp, 13.dp, 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glass(18.dp)
                .padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                T("Единица измерения", 12f)
                T(
                    if (unit == "auto") "Авто (KB/MB)" else unit.uppercase(Locale.getDefault()),
                    12f,
                    accent
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("auto" to "Авто", "kbs" to "KB/s", "mbs" to "MB/s").forEach { (id, label) ->
                    val active = unit == id
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .glass(11.dp, if (active) accent else Line, Color(0xFF050608), Color(0xFF0D0F13))
                            .clickable { onUnitChange(id) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        T(label, 11f, if (active) Color.White else Muted)
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glass(18.dp)
                .padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                T("Wi-Fi и Мобильный тариф", 12f)
                T("Отдельно", 10.5f, accent)
            }
            KvRow("Трафик Wi-Fi:", "%.2f MB".format(Locale.US, wifiMB))
            KvRow("Мобильный тариф:", "%.2f MB".format(Locale.US, mobMB))
            KvRow(
                "Текущий лимит:",
                if (limitVal != null) "$limitVal $limitUnit" else "Не задан"
            )
            KvRow("Дата старта:", tariffDate.ifBlank { "—" })

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = limitInput,
                    onValueChange = { limitInput = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { T("Напр: 25", 12f, Muted, false) },
                    textStyle = TextStyle(color = Color(0xFFF1F5F9), fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color(0xFF08090C),
                        unfocusedContainerColor = Color(0xFF08090C),
                        focusedBorderColor = Color(0x29FFFFFF),
                        unfocusedBorderColor = Color(0x29FFFFFF),
                        cursorColor = accent
                    )
                )
                Box(
                    modifier = Modifier
                        .width(64.dp)
                        .height(50.dp)
                        .background(Color(0xFF08090C), RoundedCornerShape(10.dp))
                        .border(1.dp, Color(0x29FFFFFF), RoundedCornerShape(10.dp))
                        .clickable {
                            selectedLimitUnit = if (selectedLimitUnit == "GB") "MB" else "GB"
                        },
                    contentAlignment = Alignment.Center
                ) {
                    T(selectedLimitUnit, 12f, Color(0xFFF1F5F9))
                }
                Box(
                    modifier = Modifier
                        .height(50.dp)
                        .background(
                            Brush.linearGradient(listOf(Color(0xFF161C19), Color(0xFF090B0C))),
                            RoundedCornerShape(11.dp)
                        )
                        .border(1.dp, accent, RoundedCornerShape(11.dp))
                        .clickable {
                            val parsed = limitInput.replace(',', '.').toDoubleOrNull()
                            if (parsed == null || parsed <= 0.0) {
                                toast("Введите корректное число")
                            } else {
                                onSaveLimit(parsed, selectedLimitUnit)
                                toast("Лимит сохранён: $parsed $selectedLimitUnit")
                            }
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    T("Сохранить", 12f, Color(0xFFF1F5F9))
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(listOf(Color(0xFF161C19), Color(0xFF090B0C))),
                        RoundedCornerShape(11.dp)
                    )
                    .border(1.dp, accent, RoundedCornerShape(11.dp))
                    .clickable {
                        onResetTariff()
                        toast("Тариф сброшен на 0.00 MB")
                    }
                    .padding(vertical = 10.dp, horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                T("Обновить (начать тариф с 0 MB)", 12f, Color(0xFFF1F5F9))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glass(18.dp)
                .padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            T("Цвет акцента", 12f)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                THEME_OPTIONS.forEach { opt ->
                    val active = themeId == opt.id
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .glass(10.dp, if (active) Color.White else Line, Color(0xFF050608), Color(0xFF0D0F13))
                            .clickable { onThemeChange(opt.id) }
                            .padding(vertical = 8.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .background(opt.accent, CircleShape)
                        )
                        Spacer(Modifier.width(6.dp))
                        T(opt.label, 11f, TextMain)
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glass(18.dp)
                .padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                T("Напоминание тарифа (27–30 дней)", 12f, TextMain, false, Modifier.weight(1f))
                Sw(reminderOn, onReminderChange)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                T("Автосканер антенн", 12f, TextMain, false, Modifier.weight(1f))
                Sw(autoScan, onAutoScanChange)
            }
        }
    }
}

@Composable
private fun KvRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        T(label, 11.5f, Muted, false)
        T(value, 11.5f, Color(0xFFF8FAFC))
    }
}
