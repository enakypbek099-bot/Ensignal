package kz.ensignal.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.Locale

enum class VpnSource(val label: String) {
    VPNGATE("VPN Gate"),
    WIREGUARD("WireGuard"),
    OPENVPN("OpenVPN")
}

data class VpnServerEntry(
    val id: String,
    val countryCode: String,
    val countryName: String,
    val hostName: String,
    val ip: String,
    val port: Int,
    val speedMbps: Double,
    val reportedPingMs: Int?,
    val livePingMs: Int? = null,
    val source: VpnSource,
    val ovpnBase64: String? = null,
    val rawConfig: String? = null
) {
    val displayPing: Int?
        get() = livePingMs ?: reportedPingMs
}

val PingGreen = Color(0xFF2EA46E)
val PingYellow = Color(0xFFE6B245)
val PingRed = Color(0xFFE5484D)

fun pingColor(ms: Int?): Color = when {
    ms == null || ms <= 0 -> Muted
    ms < 70 -> PingGreen
    ms <= 140 -> PingYellow
    else -> PingRed
}

fun pingPillBackground(ms: Int?): Color = when {
    ms == null || ms <= 0 -> Color(0x0FFFFFFF)
    ms < 70 -> PingGreen.copy(alpha = 0.16f)
    ms <= 140 -> PingYellow.copy(alpha = 0.18f)
    else -> PingRed
}

fun pingPillBorder(ms: Int?): Color = when {
    ms == null || ms <= 0 -> Color(0x1FFFFFFF)
    ms < 70 -> PingGreen.copy(alpha = 0.55f)
    ms <= 140 -> PingYellow.copy(alpha = 0.65f)
    else -> PingRed
}

fun pingPillText(ms: Int?): Color = when {
    ms == null || ms <= 0 -> Color(0xFFCBD5E1)
    ms < 70 -> Color(0xFF6EE7B7)
    ms <= 140 -> Color(0xFFFDE68A)
    else -> Color.White
}

private val COUNTRY_NAMES_RU = mapOf(
    "KZ" to "Казахстан",
    "UZ" to "Узбекистан",
    "RU" to "Россия",
    "KG" to "Кыргызстан",
    "TJ" to "Таджикистан",
    "TM" to "Туркменистан",
    "AZ" to "Азербайджан",
    "GE" to "Грузия",
    "AM" to "Армения",
    "BY" to "Беларусь",
    "TR" to "Турция",
    "CN" to "Китай",
    "JP" to "Япония",
    "KR" to "Южная Корея",
    "US" to "США",
    "DE" to "Германия",
    "NL" to "Нидерланды",
    "FR" to "Франция",
    "GB" to "Великобритания",
    "CA" to "Канада",
    "SG" to "Сингапур",
    "HK" to "Гонконг",
    "TW" to "Тайвань",
    "TH" to "Таиланд",
    "VN" to "Вьетнам",
    "ID" to "Индонезия",
    "MY" to "Малайзия",
    "IN" to "Индия",
    "AU" to "Австралия",
    "UA" to "Украина",
    "PL" to "Польша",
    "FI" to "Финляндия",
    "SE" to "Швеция",
    "NO" to "Норвегия",
    "CH" to "Швейцария",
    "IT" to "Италия",
    "ES" to "Испания",
    "PT" to "Португалия",
    "CZ" to "Чехия",
    "AT" to "Австрия",
    "RO" to "Румыния",
    "BG" to "Болгария",
    "AE" to "ОАЭ",
    "IL" to "Израиль",
    "BR" to "Бразилия",
    "MX" to "Мексика",
    "AR" to "Аргентина",
    "ZA" to "ЮАР",
    "EE" to "Эстония",
    "LV" to "Латвия",
    "LT" to "Литва",
    "MD" to "Молдова",
    "RS" to "Сербия",
    "HU" to "Венгрия",
    "SK" to "Словакия",
    "GR" to "Греция",
    "IE" to "Ирландия",
    "BE" to "Бельгия",
    "DK" to "Дания",
    "PH" to "Филиппины",
    "PE" to "Перу",
    "CL" to "Чили",
    "CO" to "Колумбия"
)

fun localizeCountry(code: String, fallback: String): String {
    val upper = code.uppercase(Locale.US)
    return COUNTRY_NAMES_RU[upper] ?: fallback.ifBlank { upper }
}

private fun parseOpenVpnRemotePort(configText: String): Pair<String?, Int> {
    val regex = Regex("""(?m)^\s*remote\s+(\S+)\s+(\d+)""")
    val m = regex.find(configText) ?: return null to 443
    val host = m.groupValues[1]
    val port = m.groupValues[2].toIntOrNull() ?: 443
    return host to port
}

private fun parseWireGuardEndpoint(configText: String): Pair<String?, Int> {
    val regex = Regex("""(?mi)^\s*Endpoint\s*=\s*\[?([^\]\s:]+)\]?:(\d+)""")
    val m = regex.find(configText) ?: return null to 51820
    val host = m.groupValues[1]
    val port = m.groupValues[2].toIntOrNull() ?: 51820
    return host to port
}

suspend fun fetchVpnGateServers(): Result<List<VpnServerEntry>> = withContext(Dispatchers.IO) {
    try {
        val conn = (URL("https://www.vpngate.net/api/iphone/").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "ENsignal-Android/1.0")
        }
        if (conn.responseCode !in 200..299) {
            return@withContext Result.failure(IllegalStateException("HTTP ${conn.responseCode}"))
        }
        val entries = mutableListOf<VpnServerEntry>()
        BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).useLines { lines ->
            for (line in lines) {
                if (line.isBlank() || line.startsWith("*") || line.startsWith("#")) continue
                val cols = line.split(",")
                if (cols.size < 15) continue
                val hostName = cols[0].trim()
                val ip = cols[1].trim()
                val pingVal = cols[3].trim().toIntOrNull()?.takeIf { it > 0 }
                val speedBps = cols[4].trim().toDoubleOrNull() ?: 0.0
                val countryLong = cols[5].trim()
                val countryShort = cols[6].trim().uppercase(Locale.US)
                val b64 = cols[14].trim()
                if (ip.isBlank() || countryShort.isBlank() || b64.isBlank()) continue

                val port = try {
                    val decoded = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
                    parseOpenVpnRemotePort(decoded).second
                } catch (_: Exception) {
                    443
                }

                entries.add(
                    VpnServerEntry(
                        id = "vg_${ip}_$port",
                        countryCode = countryShort,
                        countryName = localizeCountry(countryShort, countryLong),
                        hostName = hostName,
                        ip = ip,
                        port = port,
                        speedMbps = speedBps / 1_000_000.0,
                        reportedPingMs = pingVal,
                        source = VpnSource.VPNGATE,
                        ovpnBase64 = b64
                    )
                )
            }
        }
        conn.disconnect()

        val filtered = entries
            .sortedWith(compareBy<VpnServerEntry> { it.reportedPingMs ?: Int.MAX_VALUE }.thenByDescending { it.speedMbps })
            .groupBy { it.countryCode }
            .flatMap { (_, list) -> list.take(3) }
            .sortedWith(compareBy<VpnServerEntry> { it.reportedPingMs ?: Int.MAX_VALUE }.thenByDescending { it.speedMbps })

        if (filtered.isEmpty()) {
            Result.failure(IllegalStateException("Серверы не найдены"))
        } else {
            Result.success(filtered)
        }
    } catch (e: Exception) {
        Result.failure(e)
    }
}

suspend fun measureTcpPing(ip: String, port: Int, timeoutMs: Int = 1400): Int? = withContext(Dispatchers.IO) {
    if (ip.isBlank() || port !in 1..65535) return@withContext null
    try {
        val start = System.nanoTime()
        Socket().use { socket ->
            socket.connect(InetSocketAddress(ip, port), timeoutMs)
        }
        ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
    } catch (_: Exception) {
        null
    }
}

object ImportedVpnStore {
    private const val PREF_NAME = "ensignal_vpn_configs"
    private const val KEY_ITEMS = "items_json"
    private const val KEY_SELECTED_ID = "selected_id"

    fun loadAll(ctx: Context): List<VpnServerEntry> {
        val prefs = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ITEMS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val src = try {
                        VpnSource.valueOf(o.optString("source", VpnSource.WIREGUARD.name))
                    } catch (_: Exception) {
                        VpnSource.WIREGUARD
                    }
                    add(
                        VpnServerEntry(
                            id = o.optString("id"),
                            countryCode = o.optString("countryCode", if (src == VpnSource.WIREGUARD) "WG" else "OV"),
                            countryName = o.optString("countryName", "Импортированный"),
                            hostName = o.optString("hostName", "config"),
                            ip = o.optString("ip"),
                            port = o.optInt("port", if (src == VpnSource.WIREGUARD) 51820 else 443),
                            speedMbps = 0.0,
                            reportedPingMs = null,
                            source = src,
                            rawConfig = o.optString("rawConfig")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveAll(ctx: Context, list: List<VpnServerEntry>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("countryCode", item.countryCode)
                    put("countryName", item.countryName)
                    put("hostName", item.hostName)
                    put("ip", item.ip)
                    put("port", item.port)
                    put("source", item.source.name)
                    put("rawConfig", item.rawConfig ?: "")
                }
            )
        }
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, arr.toString())
            .apply()
    }

    fun delete(ctx: Context, id: String): List<VpnServerEntry> {
        val updated = loadAll(ctx).filterNot { it.id == id }
        saveAll(ctx, updated)
        return updated
    }

    fun importFromUri(ctx: Context, uri: Uri): Result<VpnServerEntry> {
        return try {
            val fileName = uri.lastPathSegment
                ?.substringAfterLast('/')
                ?.substringAfterLast(':')
                ?.trim()
                .orEmpty()
                .ifBlank { "vpn_config.conf" }
            val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?.trim()
                .orEmpty()
            if (text.isBlank()) return Result.failure(IllegalArgumentException("Файл пустой"))

            val isWireGuard = text.contains("[Interface]", ignoreCase = true) ||
                fileName.endsWith(".conf", ignoreCase = true)
            val isOpenVpn = text.contains("remote ", ignoreCase = true) ||
                fileName.endsWith(".ovpn", ignoreCase = true)
            if (!isWireGuard && !isOpenVpn) {
                return Result.failure(IllegalArgumentException("Нужен файл .conf (WireGuard) или .ovpn (OpenVPN)"))
            }

            val source = if (isWireGuard && !fileName.endsWith(".ovpn", ignoreCase = true)) {
                VpnSource.WIREGUARD
            } else {
                VpnSource.OPENVPN
            }
            val (host, port) = if (source == VpnSource.WIREGUARD) {
                parseWireGuardEndpoint(text)
            } else {
                parseOpenVpnRemotePort(text)
            }
            val title = fileName.substringBeforeLast('.').ifBlank { source.label }
            val entry = VpnServerEntry(
                id = "imp_${System.currentTimeMillis()}",
                countryCode = if (source == VpnSource.WIREGUARD) "WG" else "OV",
                countryName = title,
                hostName = host ?: fileName,
                ip = host.orEmpty(),
                port = port,
                speedMbps = 0.0,
                reportedPingMs = null,
                source = source,
                rawConfig = text
            )
            val current = loadAll(ctx)
            saveAll(ctx, listOf(entry) + current)
            Result.success(entry)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun loadSelectedId(ctx: Context): String? =
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_SELECTED_ID, null)

    fun saveSelectedId(ctx: Context, id: String?) {
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED_ID, id)
            .apply()
    }
}

fun resolveConfigText(entry: VpnServerEntry): String? {
    entry.rawConfig?.takeIf { it.isNotBlank() }?.let { return it }
    val b64 = entry.ovpnBase64?.takeIf { it.isNotBlank() } ?: return null
    return try {
        String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
    } catch (_: Exception) {
        null
    }
}

fun saveAndShareVpnConfig(ctx: Context, entry: VpnServerEntry) {
    val content = resolveConfigText(entry)
    if (content.isNullOrBlank()) {
        Toast.makeText(ctx, "Конфиг сервера недоступен", Toast.LENGTH_SHORT).show()
        return
    }
    val ext = if (entry.source == VpnSource.WIREGUARD) "conf" else "ovpn"
    val safeName = "ENsignal_${entry.countryCode}_${entry.ip.replace('.', '_').ifBlank { "cfg" }}.$ext"

    var savedUri: Uri? = null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ENsignal")
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                savedUri = uri
            }
        } catch (_: Exception) {
            savedUri = null
        }
    }

    if (savedUri != null) {
        Toast.makeText(ctx, "Сохранено: Downloads/ENsignal/$safeName", Toast.LENGTH_LONG).show()
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(savedUri, "*/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(viewIntent, "Открыть в WireGuard / OpenVPN")
        try {
            ctx.startActivity(chooser)
            return
        } catch (_: Exception) {
        }
    }

    val share = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, safeName)
        putExtra(Intent.EXTRA_TEXT, content)
    }
    try {
        ctx.startActivity(Intent.createChooser(share, "Передать конфиг ($safeName)"))
    } catch (_: Exception) {
        Toast.makeText(ctx, "Не найден клиент WireGuard или OpenVPN", Toast.LENGTH_SHORT).show()
    }
}
