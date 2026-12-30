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

/** Zählerwert × [factor] = Wert in der Basiseinheit (z. B. Gas: m³ × 10 = kWh). */
data class Meter(
    val id: Long, val kind: Kind, val name: String, val unit: String, val factor: Double,
    val connectionId: Long?, val remoteId: String?,
    /** Steht auf dem Zähler. */
    val number: String = "", val room: Long? = null,
    /** Ausgebaut: zählt in der Vergangenheit weiter mit, aber nicht mehr in Prognosen. */
    val old: Boolean = false
) { val manual get() = connectionId == null }

data class Room(val id: Long, val name: String)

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
