package de.onemultimedia.oneenergie

import android.content.Context
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Verteilt die Differenzen aufeinanderfolgender Zählerstände gleichmäßig auf Zeitabschnitte.
 * Sinkt der Stand (Zählertausch), wird der Abschnitt übersprungen.
 */
private inline fun <K> spread(points: List<Pair<Long, Double>>, key: (Long) -> K, bucketEnd: (Long) -> Long): Map<K, Double> {
    val out = LinkedHashMap<K, Double>()
    val p = points.sortedBy { it.first }
    for (i in 1 until p.size) {
        val (t0, v0) = p[i - 1]; val (t1, v1) = p[i]
        if (t1 <= t0 || v1 < v0) continue
        var t = t0
        while (t < t1) {
            val e = minOf(bucketEnd(t), t1)
            out.merge(key(t), (v1 - v0) * (e - t) / (t1 - t0), Double::plus)
            t = e
        }
    }
    return out
}

fun spreadDays(points: List<Pair<Long, Double>>): Map<LocalDate, Double> =
    spread(points, { it.toDate() }, { it.toDate().plusDays(1).startSec() })

fun spreadHours(points: List<Pair<Long, Double>>): Map<Long, Double> =
    spread(points, { it - Math.floorMod(it, 3600L) }, { it - Math.floorMod(it, 3600L) + 3600 })

class Bar(val label: String, val long: String, val value: Double?)

class Summary(
    val kind: Kind, val total: Double?, val cost: Double?,
    /** Veränderung zum vorherigen Zeitraum, z. B. 0.12 = 12 % mehr. Null, wenn nicht fair vergleichbar. */
    val change: Double?,
    val bars: List<Bar>, val hasMeter: Boolean, val hint: String?
)

/** Voraussichtlicher Verbrauch der nächsten zwölf Monate. Ohne [total] sagt [basis], was noch fehlt. */
class Outlook(val kind: Kind, val total: Double?, val cost: Double?, val basis: String)

/** Vorläufiger Verbrauch des laufenden Monats bis zum Monatsende, [soFar] ist davon schon gemessen. Ohne [total] fehlen Werte. */
class MonthOutlook(val kind: Kind, val soFar: Double?, val total: Double?, val cost: Double?)

/** Ein Kalendermonat. [complete], wenn jeder Tag einen Wert hat; nur dann ist er mit anderen vergleichbar. */
class MonthValue(val month: YearMonth, val value: Double, val cost: Double?, val days: Int, val complete: Boolean)

object Stats {
    /** Mit einem ganzen Jahr an Werten zählt das letzte Jahr, sonst der Schnitt der letzten zwei Monate. Heizung schwankt dafür zu stark mit der Jahreszeit. */
    fun outlook(ctx: Context, kind: Kind, today: LocalDate = LocalDate.now()): Outlook? {
        val db = Db.get(ctx); val meters = db.meters().filter { it.kind == kind }
        if (meters.none { !it.old }) return null
        var total = 0.0; var year = true
        for (g in groups(meters)) {
            val d = days(db, g, today.minusDays(365), today.minusDays(1))
            val near = d.filterKeys { it >= today.minusDays(60) }.values
            total += when {
                d.size >= 330 -> d.values.average() * 365
                kind == Kind.HEIZUNG -> return Outlook(kind, null, null, "Dafür braucht die App Werte aus einem ganzen Jahr")
                near.size >= 14 -> near.average() * 365.also { year = false }
                else -> return Outlook(kind, null, null, "Dafür braucht die App Werte aus mindestens 14 Tagen")
            }
        }
        val s = Settings(ctx)
        val unit = if (kind == Kind.STROM && s.isDynamic(today)) meanPrice(db, s, today)
            else s.price(kind, today).perUnit.takeIf { it > 0 }
        return Outlook(kind, total, unit?.let { it * total + s.base(kind, today) * 12 }, if (year) "wie im letzten Jahr" else "nach den letzten Wochen")
    }

    /** Gibt es nur einen aktiven Zähler, setzt er die Reihe seiner ausgebauten Vorgänger fort. */
    private fun groups(meters: List<Meter>): List<List<Meter>> = meters.filter { !it.old }.let { a -> if (a.size == 1) listOf(meters) else a.map { listOf(it) } }
    private fun days(db: Db, g: List<Meter>, from: LocalDate, to: LocalDate): Map<LocalDate, Double> =
        HashMap<LocalDate, Double>().also { out -> g.forEach { m -> db.days(m, from, to).forEach { (d, v) -> out.merge(d, v, Double::plus) } } }

    /** Alle Monate mit Werten, älteste zuerst. */
    fun months(ctx: Context, kind: Kind, today: LocalDate = LocalDate.now()): List<MonthValue> {
        val db = Db.get(ctx); val meters = db.meters().filter { it.kind == kind }
        val price = meanPrice(db, Settings(ctx), today)
        return days(db, meters, LocalDate.of(1990, 1, 1), today).entries.groupBy { YearMonth.from(it.key) }.toSortedMap().map { (ym, l) ->
            val m = l.associate { it.key to it.value }
            MonthValue(ym, m.values.sum(), cost(ctx, kind, m, meters, price), m.size, m.size == ym.lengthOfMonth() && ym != YearMonth.from(today))
        }
    }

    /** Dieses Jahr bis gestern gegen dieselben Tage im Vorjahr. Null, wenn im Vorjahr Tage fehlen. */
    fun yearToDate(ctx: Context, kind: Kind, today: LocalDate = LocalDate.now()): Pair<Double, Double>? {
        val db = Db.get(ctx); val meters = db.meters().filter { it.kind == kind }; val end = today.minusDays(1)
        val now = days(db, meters, today.withDayOfYear(1), end)
        if (now.size < 28) return null
        val before = days(db, meters, today.withDayOfYear(1).minusYears(1), end.minusYears(1))
        var a = 0.0; var b = 0.0
        for ((d, v) in now) { if (d.monthValue == 2 && d.dayOfMonth == 29) continue; a += v; b += before[d.minusYears(1)] ?: return null }
        return if (b > 0) a to b else null
    }

    /** Verbrauch der letzten 365 Tage, wenn fast alle Tage bekannt sind. */
    fun lastYear(ctx: Context, kind: Kind, today: LocalDate = LocalDate.now()): Double? {
        val db = Db.get(ctx)
        return days(db, db.meters().filter { it.kind == kind }, today.minusDays(365), today.minusDays(1)).takeIf { it.size >= 330 }?.let { it.values.average() * 365 }
    }

    /** Durchschnittlicher Endpreis der letzten 30 Tage mit dynamischem Tarif. */
    private fun meanPrice(db: Db, s: Settings, today: LocalDate): Double? =
        db.prices(today.minusDays(30).startSec(), today.plusDays(1).startSec()).takeIf { it.isNotEmpty() }?.let { l -> s.endPrice(l.map { it.eur }.average(), today) }

    /**
     * Gemessene Tage zählen wie gemessen, alle anderen Tage des Monats mit dem Schnitt der letzten vier Wochen.
     * Heizung nimmt davon nur die jüngsten 14 Tage, weil sie dem Wetter folgt. Der laufende Tag zählt mindestens mit dem Schnitt.
     */
    fun month(ctx: Context, kind: Kind, today: LocalDate = LocalDate.now()): MonthOutlook? {
        val db = Db.get(ctx); val meters = db.meters().filter { it.kind == kind }
        if (meters.none { !it.old }) return null
        val (from, to) = Period.MONAT.range(today)
        val days = HashMap<LocalDate, Double>(); var soFar: Double? = null; var enough = true
        val groups = groups(meters)
        // Ausgebaute Zähler ohne eindeutigen Nachfolger zählen nur mit dem, was sie gemessen haben.
        for (m in meters.filter { it.old && groups.none { g -> it in g } }) db.days(m, from, today).takeIf { it.isNotEmpty() }?.let { soFar = (soFar ?: 0.0) + it.values.sum(); it.forEach { (d, v) -> days.merge(d, v, Double::plus) } }
        for (g in groups) {
            val d = days(db, g, minOf(from, today.minusDays(28)), today)
            d.filterKeys { it >= from }.values.takeIf { it.isNotEmpty() }?.let { soFar = (soFar ?: 0.0) + it.sum() }
            val near = d.filterKeys { it >= today.minusDays(28) && it < today }.toSortedMap().values.toList().takeLast(if (kind == Kind.HEIZUNG) 14 else 28)
            if (near.size < 7) { enough = false; continue }
            val mean = near.average()
            for (i in 0L..ChronoUnit.DAYS.between(from, to)) {
                val day = from.plusDays(i); val v = d[day]
                days.merge(day, if (v == null) mean else if (day == today) maxOf(v, mean) else v, Double::plus)
            }
        }
        if (!enough) return MonthOutlook(kind, soFar, null, null)
        return MonthOutlook(kind, soFar, days.values.sum(), cost(ctx, kind, days, meters, meanPrice(db, Settings(ctx), today)))
    }

    fun summary(ctx: Context, kind: Kind, period: Period, anchor: LocalDate, now: LocalDateTime = LocalDateTime.now()): Summary {
        val db = Db.get(ctx)
        val meters = db.meters().filter { it.kind == kind }
        val (from, to) = period.range(anchor)
        val today = now.toLocalDate()
        val per = meters.map { db.days(it, from, minOf(to, today)) }
        val days = HashMap<LocalDate, Double>()
        per.forEach { m -> m.forEach { (d, v) -> days.merge(d, v, Double::plus) } }
        val total = if (days.isEmpty()) null else days.values.sum()

        val bars = when (period) {
            Period.TAG -> {
                val hours = HashMap<Int, Double>()
                meters.forEach { m ->
                    db.hours(m.id, from).forEach { (k, v) ->
                        hours.merge(java.time.Instant.ofEpochSecond(k).atZone(zone).hour, v, Double::plus)
                    }
                }
                if (hours.isEmpty()) emptyList()
                else (0..23).map { Bar(if (it % 6 == 0) "$it" else "", "$it–${it + 1} Uhr", hours[it]) }
            }
            Period.JAHR -> (1..12).map { mo ->
                val v = days.filterKeys { it.monthValue == mo }.values
                val d = from.withMonth(mo)
                Bar(d.format(de("MMM")).take(1), d.format(de("MMMM yyyy")), if (v.isEmpty()) null else v.sum())
            }
            else -> (0..ChronoUnit.DAYS.between(from, to)).map { i ->
                val d = from.plusDays(i)
                val lab = if (period == Period.WOCHE) d.format(de("EE")).take(2) else if (i % 7 == 0L) "${d.dayOfMonth}." else ""
                Bar(lab, d.format(de("EEE, d. MMM")), days[d])
            }
        }

        return Summary(
            kind, total, total?.let { cost(ctx, kind, days, meters) },
            change(db, meters, per, period, anchor, now), bars, meters.isNotEmpty(),
            if (total == null) hint(db, meters) else null
        )
    }

    /** Rechnet Tag für Tag, weil sich Preise zu einem Datum ändern. Kennt die App für einen Tag keinen Preis, gibt es keine Summe. [fallback] springt für Tage ohne Börsenpreis ein. */
    private fun cost(ctx: Context, kind: Kind, days: Map<LocalDate, Double>, meters: List<Meter>, fallback: Double? = null): Double? {
        val s = Settings(ctx); val db = Db.get(ctx)
        val rules = CostRules(s, kind)
        return days.entries.sumOf { (day, v) ->
            val units = if (rules.dynamic(day)) dynamicCost(db, s, day, v, meters) ?: fallback?.times(v) ?: return null
            else rules.fixed(day).also { if (it <= 0) return null } * v
            units + rules.base(day) * 12 / 365
        }
    }

    /** Merkt sich die Preise je Monat: Preise ändern sich nur zum Monatsanfang, ein Jahr hat sonst Hunderte gleiche Abfragen. */
    private class CostRules(val s: Settings, val kind: Kind) {
        private val since = s.dynamicSince.takeIf { kind == Kind.STROM && s.boerse }
        private val prices = HashMap<Long, Double>(); private val bases = HashMap<Pair<Long, Boolean>, Double>()
        private fun month(d: LocalDate) = d.year * 12L + d.monthValue
        fun dynamic(d: LocalDate) = since != null && d >= since
        fun fixed(d: LocalDate) = prices.getOrPut(month(d)) { s.price(kind, d).perUnit }
        fun base(d: LocalDate) = bases.getOrPut(month(d) to dynamic(d)) { s.base(kind, d) }
    }

    /** Stunde für Stunde mit dem Preis dieser Stunde. Verbrauch ohne Stundenwert bekommt den Mittelpreis des Tages. */
    private fun dynamicCost(db: Db, s: Settings, day: LocalDate, total: Double, meters: List<Meter>): Double? {
        val price = hourly(db.prices(day.startSec(), day.plusDays(1).startSec())).ifEmpty { return null }
        val mean = price.values.average()
        var sum = 0.0; var known = 0.0
        for (m in meters) for ((h, v) in db.hours(m.id, day)) { sum += v * s.endPrice(price[h] ?: mean, day); known += v }
        return sum + (total - known) * s.endPrice(mean, day)
    }

    /** Vergleicht nur gleich lange Abschnitte: laufende Tage bis zur vollen Stunde, sonst nur abgeschlossene Tage. */
    private fun change(db: Db, meters: List<Meter>, cur: List<Map<LocalDate, Double>>, period: Period, anchor: LocalDate, now: LocalDateTime): Double? {
        val today = now.toLocalDate()
        val (from, to) = period.range(anchor)
        if (from > today) return null
        var a = 0.0; var b = 0.0
        if (period == Period.TAG && from == today) {
            for (m in meters) {
                val h = db.hours(m.id, today).filterKeys { k -> java.time.Instant.ofEpochSecond(k).atZone(zone).hour < now.hour }
                if (h.isEmpty()) continue
                val p = db.hours(m.id, today.minusDays(1)).mapKeys { java.time.Instant.ofEpochSecond(it.key).atZone(zone).hour }
                for ((k, v) in h) { a += v; b += p[java.time.Instant.ofEpochSecond(k).atZone(zone).hour] ?: return null }
            }
        } else {
            val end = minOf(to, today.minusDays(1))
            val prevFrom = period.range(period.shift(anchor, -1)).first
            meters.forEachIndexed { i, m ->
                val c = cur[i].filterKeys { it <= end }
                if (c.isEmpty()) return@forEachIndexed
                // Tage, die es im kürzeren Vormonat nicht gibt, bleiben auf beiden Seiten weg.
                val pairs = c.mapKeys { (d, _) ->
                    when (period) {
                        Period.JAHR -> d.minusYears(1)
                        Period.MONAT -> prevFrom.plusDays(d.dayOfMonth - 1L).takeIf { it < from }
                        else -> d.minusDays(if (period == Period.TAG) 1 else 7)
                    }
                }.filterKeys { it != null }
                val p = db.days(m, prevFrom, from.minusDays(1))
                for ((d, v) in pairs) { a += v; b += p[d] ?: return null }
            }
        }
        return if (b > 0) a / b - 1 else null
    }

    private fun hint(db: Db, meters: List<Meter>): String? {
        for (m in meters) {
            val r = db.readings(m.id)
            if (r.size == 1) return "Nach der zweiten Ablesung siehst du hier den Verbrauch."
            if (r.size >= 2) {
                val last = r.last()
                val avg = spreadDays(r.takeLast(2).map { it.ts to it.value }).values.sum() * m.factor /
                    ((last.ts - r[r.size - 2].ts) / 86400.0).coerceAtLeast(0.04)
                val (v, u) = amount(m.kind, avg)
                return "Letzte Ablesung ${last.ts.toDate().format(de("d.M."))} · Ø $v $u am Tag"
            }
        }
        return if (meters.isEmpty()) null else "Für diesen Zeitraum gibt es noch keine Daten."
    }
}
