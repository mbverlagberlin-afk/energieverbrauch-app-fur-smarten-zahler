package de.onemultimedia.oneenergie

import android.content.Context
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Zwölf volle Monate, darunter dieselben Monate ein Jahr davor. Null heißt: Der Monat ist nicht vollständig gemessen. */
class Trend(val kind: Kind, val months: List<YearMonth>, val now: List<Double?>, val before: List<Double?>, val warm: List<Double?>, val warmBefore: List<Double?>) {
    private val pairs = months.indices.filter { now[it] != null && before[it] != null }
    /** Nur Monate, die in beiden Jahren gemessen sind. */
    val change = pairs.takeIf { it.isNotEmpty() }?.let { l -> l.sumOf { before[it]!! }.takeIf { it > 0 }?.let { b -> l.sumOf { now[it]!! } / b - 1 } }
    val compared get() = pairs.size
    /** Wie viel Grad wärmer es in genau diesen Monaten war. */
    val warmer = pairs.takeIf { l -> l.isNotEmpty() && l.all { warm[it] != null && warmBefore[it] != null } }?.let { l -> l.map { warm[it]!! - warmBefore[it]!! }.average() }
}

/** [change] vergleicht mit denselben Tagen des Vorjahres: Kosten, oder ohne Preis den Verbrauch. */
class YearRow(val year: Int, val total: Double, val cost: Double?, val change: Double?, val byCost: Boolean, val note: String?)

object Trends {
    /** Nach einem Zählertausch laufen alter und neuer Zähler als eine Reihe weiter. */
    private fun all(db: Db, meters: List<Meter>, from: LocalDate, to: LocalDate) = Stats.groups(meters).let { g -> g + meters.filter { m -> g.none { m in it } }.map { listOf(it) } }.map { Stats.days(db, it, from, to) }

    fun trend(ctx: Context, kind: Kind, today: LocalDate = LocalDate.now()): Trend? {
        val db = Db.get(ctx); val meters = db.here(kind).ifEmpty { return null }
        val last = YearMonth.from(today).minusMonths(1); val months = (11L downTo 0L).map { last.minusMonths(it) }
        val per = all(db, meters, months.first().minusYears(1).atDay(1), last.atEndOfMonth())
        fun month(m: YearMonth): Double? {
            var sum: Double? = null
            for (d in per) {
                val v = (1..m.lengthOfMonth()).mapNotNull { d[m.atDay(it)] }
                if (v.isEmpty()) continue
                // Halb gemessene Monate sähen aus wie gespart.
                if (v.size < m.lengthOfMonth() * .9) return null
                sum = (sum ?: 0.0) + v.average() * m.lengthOfMonth()
            }
            return sum
        }
        val region = db.place().region.takeIf { kind == Kind.HEIZUNG }
        return Trend(kind, months, months.map(::month), months.map { month(it.minusYears(1)) }, months.map { Weather.temperature(ctx, region, it) }, months.map { Weather.temperature(ctx, region, it.minusYears(1)) })
    }

    /** Jüngstes Jahr zuerst. */
    fun years(ctx: Context, kind: Kind, today: LocalDate = LocalDate.now()): List<YearRow> {
        val db = Db.get(ctx); val meters = db.here(kind).ifEmpty { return emptyList() }
        // Der laufende Tag ist noch nicht vorbei.
        val end = today.minusDays(1)
        val days = HashMap<LocalDate, Double>(); all(db, meters, LocalDate.of(2000, 1, 1), end).forEach { m -> m.forEach { (d, v) -> days.merge(d, v, Double::plus) } }
        fun cost(d: Map<LocalDate, Double>, from: LocalDate, to: LocalDate) = Stats.cost(ctx, kind, d, meters)?.minus(Stats.credit(db, kind, from, to))
        return days.keys.map { it.year }.distinct().sortedDescending().map { y ->
            val d = days.filterKeys { it.year == y }; val first = d.keys.min(); val start = LocalDate.of(y, 1, 1); val stop = minOf(end, LocalDate.of(y, 12, 31))
            val euro = cost(d, start, stop)
            val same = d.filterKeys { it.minusYears(1) in days && !(it.monthValue == 2 && it.dayOfMonth == 29) }
            val fair = same.size >= (ChronoUnit.DAYS.between(start, stop) + 1) * .9 && same.size >= 14
            var byCost = false
            val change = if (!fair) null else {
                val old = same.keys.associate { it.minusYears(1).let { o -> o to days.getValue(o) } }
                val a = cost(same, start, stop); val b = cost(old, start.minusYears(1), stop.minusYears(1))
                byCost = a != null && b != null && b > 0
                if (byCost) a!! / b!! - 1 else old.values.sum().takeIf { it > 0 }?.let { same.values.sum() / it - 1 }
            }
            val notes = listOfNotNull(if (ChronoUnit.DAYS.between(start, first) > 3) "ab ${first.format(de("d. MMM"))}" else null, if (y == today.year) "bis heute" else null)
            YearRow(y, d.values.sum(), euro, change, byCost, notes.joinToString(" ").ifEmpty { null })
        }
    }
}
