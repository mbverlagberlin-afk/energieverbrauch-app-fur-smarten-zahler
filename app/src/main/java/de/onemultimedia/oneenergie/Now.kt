package de.onemultimedia.oneenergie

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime

/** Zählerstand mit Zeitpunkt, in der Einheit, die auf dem Zähler steht. */
class Stand(val name: String, val value: Double, val unit: String, val ts: Long, val id: Long = 0) {
    val time: String get() = java.time.Instant.ofEpochSecond(ts).atZone(zone).let {
        if (it.toLocalDate() == java.time.LocalDate.now()) it.format(de("HH:mm:ss")) + " Uhr" else it.format(de("d. MMM, HH:mm")) + " Uhr"
    }
}

/** Vom Anbieter gemeldet oder zuletzt selbst abgelesen, das Neuere gewinnt. */
fun stands(ctx: Context, meters: List<Meter>): List<Stand> = meters.mapNotNull { m ->
    val read = Db.get(ctx).readings(m.id).lastOrNull()?.let { it.value to it.ts }
    listOfNotNull(Settings(ctx).counter(m.id), read).maxByOrNull { it.second }?.let { (v, t) -> Stand(m.name, v, m.unit, t, m.id) }
}

class PriceHour(val hour: Int, val eur: Double, val level: Level, val current: Boolean)

/** Alles für die Karte „Jetzt“. Preise sind Endpreise, wenn ein dynamischer Tarif eingetragen ist, sonst reine Börsenpreise. */
class Now(
    val level: Level?, val title: String, val reason: String?,
    val used: Double?, val usual: Double?, val until: Int,
    val power: Power?, val perHour: Double?, val stands: List<Stand>, val noStand: String?,
    val price: Double?, val priceLevel: Level?, val dynamic: Boolean,
    val tip: String?, val error: String?
)

/** Verbrauch in Watt für die Kopfkarte. [watt] ist null, wenn es noch gar keinen Wert gibt. [current]: höchstens eine Stunde alt. */
class Power(val watt: Double?, val text: String, val note: String?, val current: Boolean)

/**
 * Der Verbrauch verschwindet nie einfach. Meldet der Zähler gerade nichts, zählt der jüngste bekannte Wert:
 * die letzte Meldung oder das Mittel der letzten abgerechneten Stunde, jeweils mit Uhrzeit.
 */
fun power(ctx: Context, meters: List<Meter>, sec: Long): Power? {
    val s = Settings(ctx); val db = Db.get(ctx)
    liveWatt(ctx, meters, sec)?.let { w ->
        val span = meters.mapNotNull { s.liveSpan(it.id) }.takeIf { it.isNotEmpty() }
        return Power(w, wattText(ctx, w, meters), span?.let { l -> "Mittel aus dem Zählerstand, ${clock(l.minOf { it.first })} bis ${clock(l.maxOf { it.second })} Uhr" }, true)
    }
    val smart = meters.filter { !it.manual }
    if (smart.isEmpty()) return null
    val today = sec.toDate()
    // Nur Stunden, die beim letzten Abruf ganz vorlagen. Eine angefangene Stunde wäre zu niedrig.
    val hours = HashMap<Long, Double>()
    for (m in smart) {
        val until = minOf(sec, s.lastSync(m.connectionId!!), s.counter(m.id)?.second ?: sec)
        for (d in 0L..2L) db.hours(m.id, today.minusDays(d)).forEach { (t, v) -> if (t + 3600 <= until) hours.merge(t, v, Double::plus) }
    }
    val hour = hours.maxByOrNull { it.key }
    val last = smart.mapNotNull { m -> s.live(m.id)?.let { m to it } }.maxByOrNull { it.second.second }
    fun day(t: Long) = when (t.toDate()) { today -> ""; today.minusDays(1) -> "gestern, "; else -> t.toDate().format(de("d. MMMM")) + ", " }
    if (last != null && (hour == null || last.second.second >= hour.key + 3600)) {
        val (w, t) = last.second
        return Power(w, wattText(ctx, w, listOf(last.first)), "Letzte Meldung deines Zählers: ${day(t)}${clock(t)} Uhr", false)
    }
    if (hour != null) return Power(hour.value * 1000, "ca. ${num(hour.value * 1000, 0)} W", "Mittel der letzten gemessenen Stunde: ${day(hour.key)}${clock(hour.key)} bis ${clock(hour.key + 3600)} Uhr", false)
    val error = db.connections().filter { c -> smart.any { it.connectionId == c.id } }.firstNotNullOfOrNull { s.error(it.id) }
    return Power(null, "Noch kein Wert", error ?: "Sobald dein Zähler Werte liefert, stehen sie hier.", false)
}

/** Verbrauch bis zur letzten vollen Stunde und das eigene Mittel für genau dieselben Stunden. */
class Pace(val used: Double, val usual: Double, val until: Int, val usualNow: Double?)

private fun clock(t: Long) = Instant.ofEpochSecond(t).atZone(zone).format(de("HH:mm"))
private fun Long.hour() = Instant.ofEpochSecond(this).atZone(zone).hour
private fun Map<Long, Double>.byHour() = entries.groupBy { it.key.hour() }.mapValues { (_, e) -> e.sumOf { it.value } }

object NowCalc {
    /** Preise eines Tages je Stunde, mit dynamischem Tarif als Endpreis. */
    fun prices(ctx: Context, day: LocalDate, sec: Long = System.currentTimeMillis() / 1000): List<PriceHour> {
        val s = Settings(ctx); if (!s.boerse) return emptyList()
        val h = hourly(Db.get(ctx).prices(day.startSec(), day.plusDays(1).startSec()))
        return h.toSortedMap().map { (t, v) -> PriceHour(t.hour(), if (s.isDynamic(day)) s.endPrice(v, day) else v, priceLevel(v, h.values), sec >= t && sec < t + 3600) }
    }

    /** Vergleicht mit den letzten [span] Tagen. Unter drei vollständigen Tagen gibt es kein ehrliches „üblich“. */
    fun pace(db: Db, meters: List<Meter>, now: LocalDateTime, span: Long = 28): Pace? {
        val today = now.toLocalDate()
        var used = 0.0; var usual = 0.0; var until = 0; var usualNow = 0.0; var any = false; var haveNow = true
        for (m in meters) {
            val cur = db.hours(m.id, today).byHour().filterKeys { it < now.hour }
            if (cur.isEmpty()) continue
            val past = (1..span).map { db.hours(m.id, today.minusDays(it)).byHour() }.filter { it.keys.containsAll(cur.keys) }
            if (past.size < 3) return null
            any = true; used += cur.values.sum(); until = maxOf(until, cur.keys.max() + 1)
            usual += past.sumOf { d -> cur.keys.sumOf { d.getValue(it) } } / past.size
            past.mapNotNull { it[now.hour] }.takeIf { it.isNotEmpty() }?.let { usualNow += it.average() } ?: run { haveNow = false }
        }
        return if (any) Pace(used, usual, until, usualNow.takeIf { haveNow }) else null
    }

    /** Kleine Mengen am frühen Morgen sollen nicht gleich Alarm schlagen, deshalb zählt auch der Abstand in kWh. */
    fun paceLevel(p: Pace): Level {
        val more = p.used - p.usual
        return when { more <= .2 || p.used <= p.usual * 1.1 -> Level.GUT; more <= .5 || p.used <= p.usual * 1.3 -> Level.MITTEL; else -> Level.SCHLECHT }
    }

    fun load(ctx: Context, now: LocalDateTime = LocalDateTime.now()): Now? {
        val db = Db.get(ctx); val s = Settings(ctx)
        val meters = db.meters().filter { it.kind == Kind.STROM && !it.old }
        if (meters.isEmpty()) return null
        val today = now.toLocalDate(); val sec = now.atZone(zone).toEpochSecond()
        val dynamic = s.isDynamic(today)
        fun shown(v: Double, day: LocalDate = today) = if (dynamic) s.endPrice(v, day) else v
        val slots = if (s.boerse) db.prices(today.startSec(), today.plusDays(2).startSec()) else emptyList()
        val end = today.plusDays(1).startSec()
        val hours = hourly(slots.filter { it.ts < end })
        val slot = slots.firstOrNull { sec >= it.ts && sec < it.ts + it.secs }
        val pl = slot?.let { priceLevel(it.eur, hours.values) }
        val price = slot?.let { shown(it.eur) }

        val power = power(ctx, meters, sec); val watt = power?.watt?.takeIf { power.current }; val stands = stands(ctx, meters)
        val pace = pace(db, meters, now)
        val rate = if (dynamic) price else s.price(Kind.STROM).perUnit.takeIf { it > 0 }
        val usageLevel = pace?.let(::paceLevel)
        // Teuer ist nur dann ein Problem, wenn der Preis auch wirklich auf der Rechnung landet.
        val heavy = watt != null && watt > maxOf(500.0, (pace?.usualNow ?: 0.0) * 1000 * 1.25)
        val badMoment = dynamic && pl == Level.SCHLECHT && heavy
        val level = if (badMoment) maxOf(usageLevel ?: Level.MITTEL, Level.MITTEL) else usageLevel
        val pct = pace?.takeIf { it.usual > 0 }?.let { Math.round((it.used / it.usual - 1) * 100).toInt() }
        val title = when {
            usageLevel == Level.SCHLECHT -> "Zu viel verbraucht"
            badMoment -> "Gerade teuer und viel an"
            usageLevel == Level.MITTEL -> "Etwas mehr als üblich"
            usageLevel == Level.GUT -> "Im grünen Bereich"
            else -> "Noch kein Vergleich"
        }
        val reason = when {
            pace == null -> if (now.hour == 0) "Der Tag hat gerade erst angefangen." else "Dafür braucht die App Stundenwerte von heute und von mindestens drei Tagen davor."
            pct == null || pct == 0 -> "Genau so viel wie üblich bis ${pace.until} Uhr."
            else -> "${Math.abs(pct)} % ${if (pct > 0) "mehr" else "weniger"} als üblich bis ${pace.until} Uhr."
        }
        return Now(
            level, title, reason, pace?.used, pace?.usual, pace?.until ?: 0, power,
            if (watt != null && rate != null) watt / 1000 * rate else null,
            stands, "Tibber liefert keinen Zählerstand.".takeIf { stands.isEmpty() && db.connections().any { c -> c.provider == Provider.TIBBER && meters.any { it.connectionId == c.id } } },
            price, pl, dynamic,
            tip(slots, sec, today) { v, d -> shown(v, d) }, s.boerseError.takeIf { s.boerse && slot == null }
        )
    }

    private fun tip(slots: List<Slot>, sec: Long, today: LocalDate, shown: (Double, LocalDate) -> Double): String? {
        val (t, v) = cheapest(hourly(slots).filterKeys { it + 3600 > sec }) ?: return null
        val word = if (t.toDate() == today) "heute" else "morgen"
        return if (sec >= t) "Jetzt ist die günstigste Zeit, noch bis ${(t + 7200).hour()} Uhr"
        else "Am günstigsten: $word ${t.hour()}–${(t + 7200).hour()} Uhr für ${cent(shown(v, t.toDate()))}"
    }
}

fun cent(eur: Double) = String.format(java.util.Locale.GERMANY, "%.1f ct", eur * 100)
