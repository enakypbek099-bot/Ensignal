package kz.ensignal.app

import androidx.compose.ui.graphics.Color

data class Region(
    val code: String,
    val name: String,
    val city: String,
    val server: String,
    val ops: List<String>,
    val lat: Double,
    val lng: Double,
    val pingMin: Int,
    val pingMax: Int
)

data class Tower(
    val id: String,
    val name: String,
    val op: String,
    val band: String,
    val distM: Int,
    val dbm: Int,
    val angle: Float,
    val rad: Float,
    val lat: Double,
    val lng: Double,
    val color: Color
)

data class ThemeOption(
    val id: String,
    val label: String,
    val accent: Color
)

val THEME_OPTIONS = listOf(
    ThemeOption("green", "Обычный", Color(0xFF2EA46E)),
    ThemeOption("steel", "Сталь", Color(0xFF4D88AD)),
    ThemeOption("silver", "Графит", Color(0xFFA3ABB8))
)

val REGIONS = listOf(
    Region("KZ", "Казахстан", "Шымкент", "ALTEL 5G", listOf("Kcell / activ", "ALTEL 5G", "Beeline"), 42.3167, 69.5958, 16, 32),
    Region("UZ", "Узбекистан", "Ташкент", "Uztelecom", listOf("Uztelecom", "Ucell", "Beeline UZ"), 41.2995, 69.2401, 26, 42),
    Region("RU", "Россия", "Москва", "МТС 5G", listOf("МТС", "МегаФон", "Билайн"), 55.7558, 37.6173, 52, 72),
    Region("KG", "Кыргызстан", "Бишкек", "O! 4G+", listOf("O!", "Mega", "Beeline KG"), 42.8746, 74.5698, 28, 44),
    Region("TJ", "Таджикистан", "Душанбе", "Tcell", listOf("Tcell", "MegaFon TJ", "ZET-Mobile"), 38.5598, 68.7870, 38, 56),
    Region("TM", "Туркменистан", "Ашхабад", "TMCell", listOf("TMCell", "Altyn Asyr", "AGTS"), 37.9601, 58.3261, 56, 80),
    Region("AZ", "Азербайджан", "Баку", "Azercell", listOf("Azercell", "Bakcell", "Nar"), 40.4093, 49.8671, 50, 70),
    Region("GE", "Грузия", "Тбилиси", "MagtiCom", listOf("MagtiCom", "Silknet", "Cellfie"), 41.7151, 44.8271, 58, 80),
    Region("AM", "Армения", "Ереван", "Ucom", listOf("Ucom", "Team Telecom", "Viva-MTS"), 40.1872, 44.5152, 60, 82),
    Region("BY", "Беларусь", "Минск", "A1 Belarus", listOf("A1", "МТС BY", "life:)"), 53.9006, 27.5590, 64, 86),
    Region("TR", "Турция", "Стамбул", "Turkcell 5G", listOf("Turkcell", "Vodafone TR", "Türk Telekom"), 41.0082, 28.9784, 68, 92),
    Region("CN", "Китай", "Урумчи", "China Mobile", listOf("China Mobile", "China Unicom", "China Telecom"), 43.8256, 87.6168, 74, 102)
)

fun buildTowersForRegion(r: Region): List<Tower> = listOf(
    Tower(
        id = "t1",
        name = "${r.ops[1]} · Центр",
        op = r.ops[1],
        band = "5G n78 / 3.5 GHz",
        distM = 280,
        dbm = -68,
        angle = 0.65f,
        rad = 0.25f,
        lat = r.lat + 0.0024,
        lng = r.lng + 0.0030,
        color = Color(0xFF2EA46E)
    ),
    Tower(
        id = "t2",
        name = "${r.ops[0]} · Север",
        op = r.ops[0],
        band = "LTE B3 / B7",
        distM = 540,
        dbm = -79,
        angle = 2.15f,
        rad = 0.45f,
        lat = r.lat + 0.0045,
        lng = r.lng - 0.0066,
        color = Color(0xFF4D88AD)
    ),
    Tower(
        id = "t3",
        name = "${r.ops[2]} · Запад",
        op = r.ops[2],
        band = "LTE B20 / 800 MHz",
        distM = 860,
        dbm = -88,
        angle = 4.10f,
        rad = 0.68f,
        lat = r.lat - 0.0053,
        lng = r.lng - 0.0078,
        color = Color(0xFFB89448)
    ),
    Tower(
        id = "t4",
        name = "${r.ops[0]} · Юг",
        op = r.ops[0],
        band = "LTE-A · 2xCA",
        distM = 1240,
        dbm = -94,
        angle = 5.25f,
        rad = 0.84f,
        lat = r.lat - 0.0047,
        lng = r.lng + 0.0117,
        color = Color(0xFF4D88AD)
    )
)
