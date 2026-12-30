package de.onemultimedia.oneenergie

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Posten einer Betriebskostenabrechnung. Mit [unit] lässt sich auch der Verbrauch eintragen. Die Namen stehen in gespeicherten Daten und dürfen sich nicht ändern. */
enum class Post(val title: String, val unit: String? = null) {
    HEIZUNG("Heizung", "kWh"), WARMWASSER("Warmwasser", "m³"), WASSER("Kaltwasser", "m³"), ABWASSER("Abwasser"),
    MUELL("Müllabfuhr"), GRUNDSTEUER("Grundsteuer"), VERSICHERUNG("Versicherungen"), HAUSWART("Hausmeister"), REINIGUNG("Gebäudereinigung"),
    WINTER("Straßenreinigung und Winterdienst"), GARTEN("Gartenpflege"), AUFZUG("Aufzug"), LICHT("Allgemeinstrom"), SONSTIGES("Sonstiges")
}

data class Item(val cost: Double, val usage: Double? = null)

/** Eine Abrechnung mit dem eigenen Anteil in Euro. [prepaid] ist die Summe der Vorauszahlungen. */
data class Bill(val from: LocalDate, val to: LocalDate, val items: Map<Post, Item>, val prepaid: Double?, val id: Long = 0,
    /** Kennung und Zeitpunkt der letzten Änderung (ms) für den Abgleich mit dem Konto. */
    val uid: String = UUID.randomUUID().toString(), val updated: Long = 0, val place: String = Place.HOME, /** Name der Wohnung, nur für die Anzeige im Konto auf der Webseite. */ val placeName: String? = null) {
    val total get() = items.values.sumOf { it.cost }
    val days get() = ChronoUnit.DAYS.between(from, to) + 1
    /** Positiv heißt Nachzahlung, negativ Guthaben. */
    val due get() = prepaid?.let { total - it }
    val title get() = if (from.dayOfYear == 1 && to == from.withDayOfYear(from.lengthOfYear())) "${from.year}" else "${from.format(de("MM/yy"))} – ${to.format(de("MM/yy"))}"

    fun json(): String = data().toString()
    fun data(): JSONObject = JSONObject().put("from", "$from").put("to", "$to").put("prepaid", prepaid ?: JSONObject.NULL)
        .apply { if (place != Place.HOME) { put("place", place); put("placeName", placeName.orEmpty()) } }
        .put("items", JSONObject().apply { items.forEach { (p, i) -> put(p.name, JSONObject().put("cost", i.cost).put("usage", i.usage ?: JSONObject.NULL)) } })

    companion object {
        private fun JSONObject.num(k: String) = if (isNull(k)) null else getDouble(k)
        fun items(i: JSONObject) = Post.entries.filter { i.has(it.name) }.associateWith { p -> i.getJSONObject(p.name).let { Item(it.getDouble("cost"), it.num("usage")) } }
        fun parse(id: Long, s: String, uid: String, updated: Long): Bill {
            val o = JSONObject(s)
            return Bill(LocalDate.parse(o.getString("from")), LocalDate.parse(o.getString("to")),
                items(o.getJSONObject("items")), o.num("prepaid"), id, uid, updated, o.optString("place").ifEmpty { Place.HOME }, o.optString("placeName").ifEmpty { null })
        }
    }
}

/** Veränderung eines Postens gegenüber der Abrechnung davor, [old] ist auf gleich viele Tage umgerechnet. */
class Change(val post: Post, val old: Double, val new: Double, val usage: Double?, val price: Double?) {
    val diff get() = new - old
    /** Unter einem Prozent oder einem Euro gilt es als gleich geblieben. */
    val same get() = Math.abs(diff) < 1 || (old > 0 && Math.abs(diff / old) < .01)
}

/** Abgerechneter Verbrauch gegen das, was die eigenen Zähler im selben Zeitraum gemessen haben. */
class Check(val title: String, val unit: String, val billed: Double, val measured: Double)

class Comparison(val new: Bill, val old: Bill, val changes: List<Change>, val added: List<Post>, val gone: List<Post>, val scaled: Boolean) {
    val oldTotal get() = old.total * new.days / old.days
}

object Bills {
    fun compare(new: Bill, old: Bill): Comparison {
        // Zwei oder drei Tage Unterschied (Schaltjahr) lohnen keine Umrechnung.
        val scaled = Math.abs(new.days - old.days) > 3
        val f = if (scaled) new.days.toDouble() / old.days else 1.0
        val both = new.items.keys.filter { it in old.items }
        val changes = both.map { p ->
            val n = new.items.getValue(p); val o = old.items.getValue(p)
            fun rel(a: Double?, b: Double?) = if (a != null && b != null && b > 0) a / b - 1 else null
            fun unit(i: Item) = i.usage?.takeIf { it > 0 }?.let { i.cost / it }
            Change(p, o.cost * f, n.cost, rel(n.usage, o.usage?.times(f)), rel(unit(n), unit(o)))
        }.sortedByDescending { it.diff }
        return Comparison(new, old, changes, (new.items.keys - old.items.keys).toList(), (old.items.keys - new.items.keys).toList(), scaled)
    }

    /** Nur wenn die App den Zeitraum fast lückenlos kennt, sonst wäre der Vergleich unfair. */
    fun check(ctx: Context, b: Bill): List<Check> {
        val db = Db.get(ctx)
        fun measured(k: Kind): Double? {
            val m = db.here(k).ifEmpty { return null }
            return m.sumOf { x -> db.days(x, b.from, b.to).values.also { if (it.size < b.days * .95) return null }.let { v -> v.average() * b.days } }
        }
        val water = listOf(Post.WARMWASSER, Post.WASSER).mapNotNull { b.items[it]?.usage }.takeIf { it.isNotEmpty() }?.sum()
        return listOfNotNull(
            b.items[Post.HEIZUNG]?.usage?.let { u -> measured(Kind.HEIZUNG)?.let { Check("Heizung", "kWh", u, it) } },
            water?.let { u -> measured(Kind.WASSER)?.let { Check("Wasser", "m³", u, it) } }
        )
    }
}
