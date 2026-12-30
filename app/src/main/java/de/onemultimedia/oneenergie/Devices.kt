package de.onemultimedia.oneenergie

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.security.MessageDigest
import java.time.LocalDate
import java.time.YearMonth

/**
 * Gleicht Zähler, Stände, Tageswerte, Wohnungen, Verträge und Preise über das Konto mit anderen Geräten ab, wenn es dort eingeschaltet ist.
 * Zugangsdaten der Anbieter bleiben immer auf dem Gerät, ebenso Stundenwerte und Aktivitäten.
 *
 * Die Tabelle „abgleich“ hält je Eintrag die Prüfsumme der Fassung im Konto. Was davon abweicht, ist hier geändert worden, was fehlt, hier gelöscht.
 */
object Devices {
    private const val STAND = "stand"; private const val EPOCHE = "epoche"; private const val RESTORED = "sicherung"

    /** Kennung → Inhalt. Vorn steht die Art: o Wohnung, a Raum, z Zähler, r Ablesung, t Tageswerte eines Monats, v Vertrag, p Preise. */
    internal fun local(ctx: Context): Map<String, JSONObject> {
        val db = Db.get(ctx); val out = LinkedHashMap<String, JSONObject>(); val places = db.places()
        places.forEach { out["o:${it.uid}"] = json(it) }
        db.rooms(true).forEach { out["a:${it.uid}"] = json(it) }
        db.meters().forEach { m ->
            out["z:${m.uid}"] = json(m)
            if (m.manual) db.readings(m.id).forEach { out["r:${m.uid}:${it.ts}"] = json(it) }
            else db.days(m, LocalDate.of(2000, 1, 1), LocalDate.now()).entries.groupBy { YearMonth.from(it.key) }.forEach { (mo, d) -> out["t:${m.uid}:$mo"] = month(d.associate { it.key.dayOfMonth to it.value }) }
        }
        db.contracts().forEach { out["v:${it.uid}"] = json(it) }
        places.forEach { o -> Kind.entries.forEach { k -> Settings(ctx, o.uid).priceData(k).takeIf { it.length() > 0 }?.let { out["p:${o.uid}:$k"] = it } } }
        return out
    }
    private fun json(p: Place) = JSONObject().put("name", p.name).putOpt("area", p.area).putOpt("region", p.region).put("people", p.people).put("house", p.house).put("water", p.electricWater)
    private fun json(r: Room) = JSONObject().put("place", r.place).put("name", r.name)
    private fun json(r: CounterReading) = JSONObject().put("value", r.value).put("note", r.note).put("sent", r.sent)
    private fun json(m: Meter) = JSONObject().put("kind", m.kind.name).put("type", m.type.name).put("name", m.name).put("unit", m.unit).put("factor", m.factor).put("credit", m.credit).put("place", m.place).put("auto", !m.manual).put("number", m.number).putOpt("room", m.room).put("old", m.old)
    private fun json(k: Contract) = JSONObject().put("place", k.place).put("data", k.data())
    private fun month(d: Map<Int, Double>) = JSONObject().apply { d.toSortedMap().forEach { (k, v) -> put("$k", Math.round(v * 10_000) / 10_000.0) } }

    private fun hash(o: JSONObject) = MessageDigest.getInstance("SHA-256").digest(o.toString().toByteArray()).joinToString("") { "%02x".format(it) }
    private fun known(db: SQLiteDatabase) = db.rawQuery("SELECT uid,hash FROM abgleich", null).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) } }
    private fun set(db: SQLiteDatabase, uid: String, v: String) { db.replaceOrThrow("abgleich", null, ContentValues().apply { put("uid", uid); put("hash", v) }) }
    /** Danach gilt beim nächsten Mal wieder: erst alles holen, dann eigenes ergänzen. */
    fun forget(ctx: Context) { Db.get(ctx).writableDatabase.delete("abgleich", null, null) }

    /** Nach dem Einspielen einer Sicherung bleibt der Abgleich aus, damit alte Werte nicht ungefragt auf die anderen Geräte gehen. */
    fun restored(ctx: Context) { Settings(ctx).devices = false; forget(ctx); set(Db.get(ctx).writableDatabase, RESTORED, "1") }

    /** [send] ist der Aufruf beim Konto. */
    internal fun sync(ctx: Context, send: (JSONObject) -> JSONObject) {
        // Ein neues Gerät holt erst alles. Sonst überschriebe seine leere Wohnung die eingerichtete.
        if (known(Db.get(ctx).readableDatabase)[STAND] == null) round(ctx, false, send)
        round(ctx, true, send)
    }

    private fun round(ctx: Context, push: Boolean, send: (JSONObject) -> JSONObject) {
        val db = Db.get(ctx).writableDatabase; val known = known(db); val mine = local(ctx)
        val since = known[STAND]?.toLong() ?: 0L; var epoch = known[EPOCHE].orEmpty()
        fun call(from: Long, items: JSONArray) = send(JSONObject().put("epoch", epoch).put("since", from).put("items", items)).also { epoch = it.getString("epoch") }
        if (push) {
            val now = System.currentTimeMillis()
            val out = mine.filter { (k, v) -> known[k] != hash(v) }.map { (k, v) -> JSONObject().put("uid", k).put("updated", now).put("data", v) } +
                known.keys.filter { ":" in it && it !in mine }.map { JSONObject().put("uid", it).put("updated", now).put("deleted", true) }
            // Der Stand bleibt beim Senden stehen: Danach kommt auch das Eigene zurück und bestätigt damit, was im Konto liegt.
            out.chunked(300).forEach { call(since, JSONArray(it)) }
        }
        val got = ArrayList<JSONObject>(); var at = since
        do { val j = call(at, JSONArray()); got += j.getJSONArray("items").objects(); at = j.getLong("rev") } while (j.optBoolean("more"))
        db.beginTransaction()
        try {
            val now = local(ctx)
            // Zähler vor Ablesungen, Wohnungen und Räume vor allem anderen
            for (o in got.sortedBy { "oazrtvp".indexOf(it.getString("uid")[0]) }) {
                val uid = o.getString("uid")
                // Während des Abrufs hier geändert: bleibt stehen und geht beim nächsten Mal hinaus.
                if (now[uid]?.toString() != mine[uid]?.toString()) continue
                if (o.optBoolean("deleted")) {
                    // Was jemand gerade aus einer Sicherung zurückgeholt hat, verschwindet nicht gleich wieder.
                    if (known[RESTORED] != null && uid in now) continue
                    remove(ctx, uid); db.delete("abgleich", "uid=?", arrayOf(uid))
                }
                else try { put(ctx, uid, o.getJSONObject("data"))?.let { set(db, uid, hash(it)) } } catch (e: JSONException) { } catch (e: IllegalArgumentException) { }
            }
            if (push) db.delete("abgleich", "uid=?", arrayOf(RESTORED))
            set(db, STAND, "$at"); set(db, EPOCHE, epoch)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        Db.changed()
    }

    private fun remove(ctx: Context, uid: String) {
        val db = Db.get(ctx); val p = uid.split(":")
        fun meter() = db.meters().firstOrNull { it.uid == p[1] }
        when (p[0]) {
            "o" -> db.deletePlace(p[1])
            "a" -> db.deleteRoom(p[1])
            "z" -> meter()?.let { db.deleteMeter(it.id) }
            "r" -> meter()?.let { m -> db.readings(m.id).filter { it.ts == p[2].toLong() }.forEach { db.deleteReading(it.id) } }
            "v" -> db.deleteContract(p[1])
            "p" -> Settings(ctx, p[1]).setPriceData(Kind.valueOf(p[2]), null)
        }
    }

    /** Gibt zurück, was damit als Fassung im Konto gilt, oder null, wenn der Eintrag hier nicht zählt. */
    private fun put(ctx: Context, uid: String, d: JSONObject): JSONObject? {
        val db = Db.get(ctx); val p = uid.split(":")
        val meter = if (p[0] in "zrt") db.meters().firstOrNull { it.uid == p[1] } else null
        when (p[0]) {
            "o" -> db.putPlace(Place(p[1], d.getString("name"), if (d.has("area")) d.getDouble("area") else null, d.optString("region").ifEmpty { null }, d.optInt("people"), d.optBoolean("house"), d.optBoolean("water")))
            "a" -> db.putRoom(Room(p[1], d.getString("place"), d.getString("name")))
            "z" -> {
                val kind = Kind.valueOf(d.getString("kind")); val type = Type.find(d.getString("type")) ?: Type.of(kind)
                val m = meter ?: db.addMeter(kind, d.getString("name"), d.getString("unit"), d.getDouble("factor"), null, "konto".takeIf { d.getBoolean("auto") }, type, d.getDouble("credit"), p[1], d.getString("place")).let { id -> db.meters().first { it.id == id } }
                db.updateMeter(m.copy(name = d.getString("name"), place = d.getString("place"), factor = d.getDouble("factor"), credit = d.getDouble("credit"), number = d.optString("number"), room = d.optString("room").ifEmpty { null }, old = d.optBoolean("old")))
            }
            "r" -> {
                val ts = p[2].toLong(); val v = d.getDouble("value"); val old = db.readings((meter ?: return null).id).filter { it.ts == ts }
                if (old.none { it.value == v && it.note == d.optString("note") && it.sent == d.optBoolean("sent") }) { old.forEach { db.deleteReading(it.id) }; db.addReading(meter.id, ts, v, d.optString("note"), d.optBoolean("sent")) }
            }
            "t" -> {
                val m = YearMonth.parse(p[2]); val days = d.keys().asSequence().associate { it.toInt() to d.getDouble(it) }
                // Ein hier verbundener Zähler holt seine Werte selbst und übernimmt nur Tage, die er noch nicht hat.
                val own = if ((meter ?: return null).connectionId == null) emptySet() else db.days(meter, m.atDay(1), m.atEndOfMonth()).keys.map { it.dayOfMonth }.toSet()
                db.putUsage(meter.id, "D", days.filterKeys { it !in own }.entries.associate { m.atDay(it.key).toEpochDay() to it.value })
                // Fehlen im Konto Tage, geht der Monat beim nächsten Mal hinaus. Sonst hätten zwei verbundene Geräte sich ewig gegenseitig überschrieben.
                return if (days.keys.containsAll(own)) month(db.days(meter, m.atDay(1), m.atEndOfMonth()).mapKeys { it.key.dayOfMonth }) else month(days)
            }
            "v" -> db.putContract(Contract.parse(p[1], d.getString("place"), d.getJSONObject("data")))
            "p" -> Settings(ctx, p[1]).setPriceData(Kind.valueOf(p[2]), d)
            else -> return null
        }
        return local(ctx, uid)
    }
    /** Wie [local], aber nur für einen Eintrag. */
    private fun local(ctx: Context, uid: String): JSONObject? {
        val db = Db.get(ctx); val p = uid.split(":")
        return when (p[0]) {
            "o" -> db.places().firstOrNull { it.uid == p[1] }?.let { json(it) }
            "a" -> db.rooms(true).firstOrNull { it.uid == p[1] }?.let { json(it) }
            "z" -> db.meters().firstOrNull { it.uid == p[1] }?.let { json(it) }
            "r" -> db.meters().firstOrNull { it.uid == p[1] }?.let { m -> db.readings(m.id).firstOrNull { it.ts == p[2].toLong() } }?.let { json(it) }
            "v" -> db.contracts().firstOrNull { it.uid == p[1] }?.let { json(it) }
            "p" -> Settings(ctx, p[1]).priceData(Kind.valueOf(p[2]))
            else -> null
        }
    }
}
