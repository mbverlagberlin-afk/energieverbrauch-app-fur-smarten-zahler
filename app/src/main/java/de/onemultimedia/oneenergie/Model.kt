package de.onemultimedia.oneenergie

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Basiseinheit: Strom und Heizung in kWh, Wasser in m³. */
enum class Kind(val title: String, val unit: String) {
    STROM("Strom", "kWh"), HEIZUNG("Heizung", "kWh"), WASSER("Wasser", "m³")
}

enum class Provider(val title: String) {
    MANUELL("Von Hand"),
    INEXOGY("Inexogy (Discovergy)"),
    TIBBER("Tibber"),
    POWERFOX("Powerfox"),
    HOMEASSISTANT("Home Assistant")
}

/** Was der Zähler anzeigt und wie viele Basiseinheiten eine Einheit davon ist. */
class MeterUnit(val unit: String, val title: String, val factor: Double)

/**
 * Zählerart. Die Namen stehen in der Datenbank und im Konto und dürfen sich nicht ändern.
 * [counts] = false: steckt schon in einem anderen Zähler oder ist kein Verbrauch, zählt deshalb nicht zur Summe.
 * [level] = true: Es wird der Vorrat abgelesen, Verbrauch ist, was davon fehlt.
 */
enum class Type(val kind: Kind, val title: String, val icon: Int, val units: List<MeterUnit>, val counts: Boolean = true, val level: Boolean = false, val hint: String? = null) {
    STROM(Kind.STROM, "Strom", R.drawable.i_bolt, kwh),
    SOLAR(Kind.STROM, "Solar", R.drawable.i_solar_power, kwh, counts = false, hint = "Für den Strom, den deine Anlage ins Netz abgibt. Er zählt nicht zu deinem Verbrauch."),
    GAS(Kind.HEIZUNG, "Gas", R.drawable.i_gas_meter, listOf(MeterUnit("m³", "Gas m³", 10.0), MeterUnit("kWh", "kWh", 1.0))),
    FERNWAERME(Kind.HEIZUNG, "Fernwärme", R.drawable.i_apartment, listOf(MeterUnit("MWh", "MWh", 1000.0), MeterUnit("kWh", "kWh", 1.0))),
    WAERMEPUMPE(Kind.HEIZUNG, "Wärmepumpe", R.drawable.i_heat_pump, kwh, hint = "Für einen eigenen Stromzähler der Wärmepumpe. Läuft sie über den normalen Stromzähler, ist ihr Verbrauch dort schon dabei."),
    HEIZUNG(Kind.HEIZUNG, "Wärmezähler", R.drawable.i_local_fire_department, listOf(MeterUnit("kWh", "kWh", 1.0), MeterUnit("MWh", "MWh", 1000.0))),
    OEL(Kind.HEIZUNG, "Öl", R.drawable.i_oil_barrel, listOf(MeterUnit("Liter", "Liter", 10.0)), level = true, hint = "Trage ein, wie viel im Tank ist. Lies beim Auffüllen einmal davor und einmal danach ab."),
    PELLETS(Kind.HEIZUNG, "Pellets", R.drawable.i_fireplace, listOf(MeterUnit("kg", "kg", 4.8)), level = true, hint = "Trage ein, wie viel im Lager ist. Lies beim Auffüllen einmal davor und einmal danach ab."),
    KALTWASSER(Kind.WASSER, "Kaltwasser", R.drawable.i_water_drop, m3),
    WARMWASSER(Kind.WASSER, "Warmwasser", R.drawable.i_shower, m3),
    GARTEN(Kind.WASSER, "Gartenwasser", R.drawable.i_yard, m3, counts = false, hint = "Für den Abzugszähler im Garten. Das Wasser ist im Hauptzähler schon dabei und zählt deshalb nicht doppelt.");

    /** Zieht Euro je Einheit von den Kosten ab: Einspeisevergütung oder gespartes Abwasser. */
    val creditTitle get() = when (this) { SOLAR -> "Vergütung"; GARTEN -> "Abwasserpreis"; else -> null }

    companion object {
        fun of(k: Kind) = when (k) { Kind.STROM -> STROM; Kind.HEIZUNG -> HEIZUNG; Kind.WASSER -> KALTWASSER }
        fun find(name: String?) = entries.firstOrNull { it.name == name }
    }
}
private val kwh = listOf(MeterUnit("kWh", "kWh", 1.0))
private val m3 = listOf(MeterUnit("m³", "m³", 1.0))

/** Eine Wohnung oder ein Haus. [HOME] gibt es immer, auf allen Geräten mit derselben Kennung. */
data class Place(
    val uid: String, val name: String, val area: Double? = null, val region: String? = null,
    /** Für den Vergleich mit anderen Haushalten. 0 heißt: nicht angegeben. */
    val people: Int = 0, val house: Boolean = false, val electricWater: Boolean = false
) {
    companion object { const val HOME = "haupt" }
}

/** Zählerwert × [factor] = Wert in der Basiseinheit (z. B. Gas: m³ × 10 = kWh). */
data class Meter(
    val id: Long, val kind: Kind, val name: String, val unit: String, val factor: Double,
    val connectionId: Long?, val remoteId: String?, val type: Type = Type.of(kind), val place: String = Place.HOME,
    /** Kennung für den Abgleich zwischen Geräten. */
    val uid: String = "", val credit: Double = 0.0,
    /** Steht auf dem Zähler. */
    val number: String = "", val room: String? = null,
    /** Ausgebaut: zählt in der Vergangenheit weiter mit, aber nicht mehr in Prognosen. */
    val old: Boolean = false
) {
    val manual get() = connectionId == null && remoteId == null
    /** Auf diesem Gerät nicht verbunden: Die Werte kommen über das Konto oder aus einer Sicherung. */
    val shared get() = connectionId == null && remoteId != null
}

data class Room(val uid: String, val place: String, val name: String)

data class Connection(val id: Long, val provider: Provider, val label: String, val secret: String)
data class CounterReading(val id: Long, val meterId: Long, val ts: Long, val value: Double, val note: String = "", val sent: Boolean = false)

enum class Period(val title: String) {
    TAG("Tag"), WOCHE("Woche"), MONAT("Monat"), JAHR("Jahr");

    fun range(a: LocalDate): Pair<LocalDate, LocalDate> = when (this) {
        TAG -> a to a
        WOCHE -> a.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).let { it to it.plusDays(6) }
        MONAT -> a.withDayOfMonth(1) to a.with(TemporalAdjusters.lastDayOfMonth())
        JAHR -> a.withDayOfYear(1) to a.with(TemporalAdjusters.lastDayOfYear())
    }

    fun shift(a: LocalDate, n: Long): LocalDate = when (this) {
        TAG -> a.plusDays(n)
        WOCHE -> a.plusWeeks(n)
        MONAT -> a.withDayOfMonth(1).plusMonths(n)
        JAHR -> a.withDayOfYear(1).plusYears(n)
    }

    fun label(a: LocalDate, today: LocalDate = LocalDate.now()): String = when (this) {
        TAG -> when (a) {
            today -> "Heute"
            today.minusDays(1) -> "Gestern"
            else -> a.format(de("EEE, d. MMM yyyy"))
        }
        WOCHE -> range(a).let { (f, t) -> "KW ${a.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)} · ${f.format(de("d.M."))} – ${t.format(de("d.M."))}" }
        MONAT -> a.format(de("MMMM yyyy"))
        JAHR -> a.year.toString()
    }

    val previousName get() = when (this) {
        TAG -> "Vortag"; WOCHE -> "Vorwoche"; MONAT -> "Vormonat"; JAHR -> "Vorjahr"
    }
}

fun de(p: String): DateTimeFormatter = DateTimeFormatter.ofPattern(p, Locale.GERMANY)
val zone: ZoneId get() = ZoneId.systemDefault()
fun LocalDate.startSec(): Long = atStartOfDay(zone).toEpochSecond()
fun Long.toDate(): LocalDate = java.time.Instant.ofEpochSecond(this).atZone(zone).toLocalDate()

fun num(v: Double, digits: Int = when { v >= 100 -> 0; v >= 10 -> 1; else -> 2 }): String =
    String.format(Locale.GERMANY, "%,.${digits}f", v)

/** Kleine Wassermengen in Litern, weil „0,12 m³“ niemandem etwas sagt. */
fun amount(kind: Kind, v: Double): Pair<String, String> =
    if (kind == Kind.WASSER && v < 1.0) num(v * 1000, 0) to "Liter" else num(v) to kind.unit

fun euro(v: Double): String = String.format(Locale.GERMANY, "%,.2f €", v)

private val grouped = Regex("""[1-9]\d{0,2}(\.\d{3})+""")

/** Liest „1.234,56“, „1234,56“ und „1234.56“. Mit [bill] ist „6.400“ wie auf einer Abrechnung sechstausendvierhundert, bei Zählern bleibt es 6,4. */
fun parseNumber(s: String, bill: Boolean = false): Double? {
    val t = s.trim().replace(" ", "")
    val u = if (',' in t || (bill && grouped.matches(t))) t.replace(".", "").replace(',', '.') else t
    return u.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
}
