package de.onemultimedia.oneenergie

import android.content.ContentValues
import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate

/** Zählerstand vor und nach einer Aktivität. Name und Art stehen dabei, damit der Eintrag auch ohne den Zähler lesbar bleibt. */
data class Span(val meterId: Long, val name: String, val kind: Kind, val unit: String, val factor: Double, val from: Double, val to: Double?) {
    /** In der Basiseinheit. Null, solange die Aktivität läuft. */
    val used get() = to?.let { (it - from) * factor }
}

/** Zum Beispiel eine Waschmaschine oder einmal Duschen. Ohne [end] läuft sie noch. */
data class Activity(val id: Long, val name: String, val start: Long, val end: Long?, val steps: List<Span>, val place: String = Place.HOME) {
    fun json(): JSONObject = JSONObject().put("name", name).put("start", start).put("place", place).put("end", end ?: JSONObject.NULL).put("steps", JSONArray().apply {
        steps.forEach { put(JSONObject().put("meter", it.meterId).put("name", it.name).put("kind", it.kind.name).put("unit", it.unit).put("factor", it.factor).put("from", it.from).put("to", it.to ?: JSONObject.NULL)) }
    })

    /** Kosten ohne Grundpreis, denn der fällt auch ohne die Aktivität an. Null, wenn ein Preis fehlt. */
    fun cost(ctx: Context): Double? {
        val s = Settings(ctx, place); val day = start.toDate(); val stop = end ?: return null
        if (steps.isEmpty()) return null
        return steps.sumOf { st ->
            val unit = if (st.kind == Kind.STROM && s.isDynamic(day)) {
                // Eine Stunde früher anfangen: Das Preisfenster, in dem die Aktivität beginnt, zählt mit.
                val slots = Db.get(ctx).prices(start - 3600, maxOf(stop, start + 1)).filter { it.ts + it.secs > start }
                if (slots.isEmpty()) return null
                s.endPrice(slots.map { it.eur }.average(), day)
            } else s.price(st.kind, day).perUnit.also { if (it <= 0) return null }
            unit * (st.used ?: return null)
        }
    }

    companion object {
        val names = listOf("Waschmaschine", "Trockner", "Spülmaschine", "Duschen", "Baden", "Kochen", "Backen", "Auto laden")
        fun parse(id: Long, s: String) = parse(id, JSONObject(s))
        fun parse(id: Long, o: JSONObject) = Activity(id, o.getString("name"), o.getLong("start"), if (o.isNull("end")) null else o.getLong("end"), o.getJSONArray("steps").objects().map {
            Span(it.getLong("meter"), it.getString("name"), Kind.valueOf(it.getString("kind")), it.getString("unit"), it.getDouble("factor"), it.getDouble("from"), if (it.isNull("to")) null else it.getDouble("to"))
        }, o.optString("place").ifEmpty { Place.HOME })
    }
}

private fun JSONArray.arrays() = (0 until length()).map(::getJSONArray)

/** Richtwerte zum Einordnen. Strom: Mittelwerte aus dem Stromspiegel von co2online, ohne elektrisches Warmwasser. Wasser: BDEW 2024, 122 Liter je Person und Tag. */
object Typical {
    private val flat = listOf(1200.0, 1900.0, 2400.0, 2600.0, 3100.0)
    private val house = listOf(1800.0, 2700.0, 3500.0, 3800.0, 4500.0)
    fun year(kind: Kind, h: Place): Double? = when {
        h.people <= 0 -> null
        kind == Kind.STROM -> if (h.electricWater || h.people > 5) null else (if (h.house) house else flat)[h.people - 1]
        kind == Kind.WASSER -> .122 * 365 * h.people
        else -> null
    }
}

/** Alles in einer Datei, zum Aufbewahren oder für ein neues Handy. Zugangsdaten der Anbieter sind nie dabei. */
object Backup {
    private const val APP = "zaehlerheld"
    class Invalid(message: String) : Exception(message)

    fun export(ctx: Context): String {
        val db = Db.get(ctx); val providers = db.connections().associate { it.id to it.provider.name }
        return JSONObject().put("app", APP).put("version", 1).put("erstellt", "${LocalDate.now()}")
            .put("places", JSONArray().apply { db.places().forEach { put(JSONObject().put("uid", it.uid).put("name", it.name).putOpt("area", it.area).putOpt("region", it.region).put("people", it.people).put("house", it.house).put("water", it.electricWater)) } })
            .put("rooms", JSONArray().apply { db.rooms(true).forEach { put(JSONObject().put("uid", it.uid).put("place", it.place).put("name", it.name)) } })
            .put("contracts", JSONArray().apply { db.contracts().forEach { put(JSONObject().put("uid", it.uid).put("place", it.place).put("data", it.data())) } })
            .put("meters", JSONArray().apply {
                db.meters().forEach { m ->
                    put(JSONObject().put("id", m.id).put("kind", m.kind.name).put("name", m.name).put("unit", m.unit).put("factor", m.factor).put("number", m.number).put("old", m.old).put("type", m.type.name).put("place", m.place).put("uid", m.uid).put("credit", m.credit)
                        .put("room", m.room ?: JSONObject.NULL).put("provider", providers[m.connectionId] ?: JSONObject.NULL).put("remote", m.remoteId ?: JSONObject.NULL)
                        .put("readings", JSONArray().apply { db.readings(m.id).forEach { put(JSONArray().put(it.ts).put(it.value).put(it.note).put(it.sent)) } })
                        .put("hours", pairs(db.usage(m.id, "H", 0, Long.MAX_VALUE))).put("days", pairs(db.usage(m.id, "D", 0, Long.MAX_VALUE))))
                }
            })
            .put("activities", JSONArray().apply { db.activities().forEach { put(it.json()) } })
            .put("bills", JSONArray().apply { db.bills().forEach { put(it.data().put("uid", it.uid).put("updated", it.updated)) } })
            .put("prices", JSONArray().apply { db.prices(0, Long.MAX_VALUE).forEach { put(JSONArray().put(it.ts).put(it.secs).put(it.eur)) } })
            .put("settings", Settings(ctx).export()).toString()
    }
    private fun pairs(m: Map<Long, Double>) = JSONArray().apply { m.toSortedMap().forEach { (k, v) -> put(JSONArray().put(k).put(v)) } }

    /** Ersetzt Wohnungen, Verträge, Zähler, Ablesungen, Räume, Aktivitäten und Tarife. Abrechnungen werden ergänzt. Bei einer beschädigten Datei bleibt alles, wie es war. */
    fun import(ctx: Context, text: String) {
        val o = try { JSONObject(text.removePrefix("\uFEFF")) } catch (e: JSONException) { throw Invalid("Das ist keine Sicherung von Zählerheld.") }
        if (o.optString("app") != APP) throw Invalid("Das ist keine Sicherung von Zählerheld.")
        if (o.optInt("version") > 1) throw Invalid("Die Sicherung stammt aus einer neueren Version. Bitte aktualisiere zuerst die App.")
        val h = Db.get(ctx); val db = h.writableDatabase; val connections = h.connections()
        val before = Settings(ctx).export()
        db.beginTransaction()
        try {
            for (t in listOf("activities", "meters", "rooms", "contracts")) db.delete(t, null, null)
            val places = o.getJSONArray("places").objects().map { Place(it.getString("uid"), it.getString("name"), if (it.isNull("area")) null else it.getDouble("area"), it.optString("region").ifEmpty { null }, it.getInt("people").coerceIn(0, 20), it.getBoolean("house"), it.getBoolean("water")) }
            if (places.none { it.uid == Place.HOME }) throw JSONException("places")
            db.delete("places", null, null); places.forEach(h::putPlace)
            o.getJSONArray("rooms").objects().forEach { h.putRoom(Room(it.getString("uid"), it.getString("place"), it.getString("name"))) }
            o.getJSONArray("contracts").objects().forEach { h.putContract(Contract.parse(it.getString("uid"), it.getString("place"), it.getJSONObject("data"))) }
            val ids = HashMap<Long, Long>()
            for (m in o.getJSONArray("meters").objects()) {
                val connection = connections.firstOrNull { it.provider.name == m.optString("provider") }?.id
                val factor = m.getDouble("factor").also { if (it <= 0) throw JSONException("factor") }
                val id = db.insertOrThrow("meters", null, ContentValues().apply {
                    put("kind", Kind.valueOf(m.getString("kind")).name); put("name", m.getString("name")); put("unit", m.getString("unit")); put("factor", factor)
                    put("number", m.optString("number")); put("old", if (m.optBoolean("old")) 1 else 0); put("room", if (m.isNull("room")) null else m.getString("room"))
                    put("type", (Type.find(m.getString("type")) ?: throw JSONException("type")).name); put("place", m.getString("place")); put("uid", m.getString("uid")); put("credit", m.getDouble("credit"))
                    put("connection_id", connection); put("remote_id", if (m.isNull("remote")) null else m.getString("remote"))
                })
                ids[m.getLong("id")] = id
                for (r in m.getJSONArray("readings").arrays()) db.insertOrThrow("readings", null, ContentValues().apply { put("meter_id", id); put("ts", r.getLong(0)); put("value", r.getDouble(1)); put("note", r.optString(2)); put("sent", if (r.optBoolean(3)) 1 else 0) })
                for ((res, key) in listOf("H" to "hours", "D" to "days")) for (u in m.getJSONArray(key).arrays())
                    db.insertOrThrow("usage", null, ContentValues().apply { put("meter_id", id); put("res", res); put("key", u.getLong(0)); put("value", u.getDouble(1)) })
            }
            for (a in o.getJSONArray("activities").objects().map { Activity.parse(0, it) }) db.insertOrThrow("activities", null, ContentValues().apply {
                put("start", a.start); put("data", a.copy(steps = a.steps.map { it.copy(meterId = ids[it.meterId] ?: 0) }).json().toString())
            })
            h.putPrices(o.getJSONArray("prices").arrays().map { Slot(it.getLong(0), it.getLong(1), it.getDouble(2)) })
            // Was hier inzwischen gelöscht wurde, soll aus der Sicherung wiederkommen und gilt deshalb als neu.
            val there = h.bills().map { it.uid }.toSet(); val now = System.currentTimeMillis()
            h.billsIn(o.getJSONArray("bills").objects().onEach { if (it.getString("uid") !in there) it.put("updated", now) })
            Settings(ctx).import(o.getJSONObject("settings"))
            Devices.restored(ctx)
            db.setTransactionSuccessful()
        } catch (e: Exception) {
            Settings(ctx).import(before)
            throw Invalid("Die Sicherung ist beschädigt. Deine Daten sind unverändert.")
        } finally { db.endTransaction() }
        Db.changed()
    }
}
