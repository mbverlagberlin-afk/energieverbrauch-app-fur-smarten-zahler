package de.onemultimedia.oneenergie

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDate

class Db private constructor(private val ctx: Context) : SQLiteOpenHelper(ctx, "energie.db", null, 5) {
    companion object {
        @Volatile private var instance: Db? = null
        fun get(ctx: Context) = instance ?: synchronized(this) { instance ?: Db(ctx.applicationContext).also { instance = it } }
        /** Zählt bei jeder Änderung hoch, damit die Oberfläche neu lädt. */
        val version = MutableStateFlow(0)
        fun changed() = version.update { it + 1 }
        /** Nur für Tests. Schließt nicht, weil die Oberfläche im Hintergrund noch lesen kann. */
        internal fun reset() { instance = null }
    }

    override fun onConfigure(db: SQLiteDatabase) = db.setForeignKeyConstraintsEnabled(true)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE connections(id INTEGER PRIMARY KEY AUTOINCREMENT, provider TEXT NOT NULL, label TEXT NOT NULL, secret TEXT NOT NULL)")
        db.execSQL(
            "CREATE TABLE meters(id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, name TEXT NOT NULL, unit TEXT NOT NULL, factor REAL NOT NULL, " +
                "connection_id INTEGER REFERENCES connections(id) ON DELETE CASCADE, remote_id TEXT)"
        )
        // res: 'H' = Stunde (key = Epochensekunde), 'D' = Tag (key = Epochentag). value in Basiseinheit.
        db.execSQL(
            "CREATE TABLE usage(meter_id INTEGER NOT NULL REFERENCES meters(id) ON DELETE CASCADE, res TEXT NOT NULL, key INTEGER NOT NULL, value REAL NOT NULL, " +
                "PRIMARY KEY(meter_id, res, key)) WITHOUT ROWID"
        )
        db.execSQL("CREATE TABLE readings(id INTEGER PRIMARY KEY AUTOINCREMENT, meter_id INTEGER NOT NULL REFERENCES meters(id) ON DELETE CASCADE, ts INTEGER NOT NULL, value REAL NOT NULL)")
        db.execSQL("CREATE INDEX readings_ts ON readings(meter_id, ts)")
        createPrices(db); createBills(db); addSync(db); addPlaces(db)
    }

    private fun createBills(db: SQLiteDatabase) = db.execSQL("CREATE TABLE bills(id INTEGER PRIMARY KEY AUTOINCREMENT, start INTEGER NOT NULL, data TEXT NOT NULL)")

    /** Neueste zuerst. */
    fun bills(): List<Bill> = readableDatabase.rawQuery("SELECT id,data,uid,updated FROM bills WHERE deleted=0 ORDER BY start DESC, id DESC", null).use { c ->
        buildList { while (c.moveToNext()) add(Bill.parse(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3))) }
    }
    fun putBill(b: Bill) {
        val v = ContentValues().apply { put("start", b.from.toEpochDay()); put("data", b.json()); put("uid", b.uid); put("updated", later(b.updated)) }
        if (b.id == 0L) writableDatabase.insertOrThrow("bills", null, v) else writableDatabase.update("bills", v, "id=?", arrayOf("${b.id}"))
        changed()
    }
    /** Es bleibt ein Vermerk ohne Inhalt, damit der Abgleich mit dem Konto die Abrechnung nicht zurückbringt. */
    fun deleteBill(id: Long) {
        val old = bills().firstOrNull { it.id == id } ?: return
        writableDatabase.update("bills", ContentValues().apply { put("data", ""); put("deleted", 1); put("updated", later(old.updated)) }, "id=?", arrayOf("$id")); changed()
    }
    /** Auch mit einer zurückgestellten Uhr ist die neue Fassung jünger als die alte. */
    private fun later(old: Long) = maxOf(System.currentTimeMillis(), old + 1)

    private fun addSync(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE bills ADD COLUMN uid TEXT NOT NULL DEFAULT ''"); db.execSQL("ALTER TABLE bills ADD COLUMN updated INTEGER NOT NULL DEFAULT 1"); db.execSQL("ALTER TABLE bills ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
        val ids = db.rawQuery("SELECT id FROM bills", null).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
        ids.forEach { db.execSQL("UPDATE bills SET uid=? WHERE id=?", arrayOf<Any>(java.util.UUID.randomUUID().toString(), it)) }
        db.execSQL("CREATE UNIQUE INDEX bills_uid ON bills(uid)")
    }

    /** Alle Abrechnungen samt Löschvermerken, so wie das Konto sie erwartet. */
    fun billsOut(): org.json.JSONArray = org.json.JSONArray().apply {
        bills().forEach { put(it.data().put("uid", it.uid).put("updated", it.updated)) }
        readableDatabase.rawQuery("SELECT uid,updated FROM bills WHERE deleted=1", null).use { c -> while (c.moveToNext()) put(org.json.JSONObject().put("uid", c.getString(0)).put("updated", c.getLong(1)).put("deleted", true)) }
    }

    /** Übernimmt aus dem Konto nur, was jünger ist als die Fassung auf dem Handy. */
    fun billsIn(list: List<org.json.JSONObject>) {
        var any = false; val db = writableDatabase
        db.beginTransaction()
        try {
            for (o in list) {
                val uid = o.getString("uid"); val updated = o.getLong("updated"); val gone = o.optBoolean("deleted")
                val mine = db.rawQuery("SELECT updated FROM bills WHERE uid=?", arrayOf(uid)).use { if (it.moveToFirst()) it.getLong(0) else null }
                if (mine != null && mine >= updated) continue
                val b = if (gone) null else Bill.parse(0, o.toString(), uid, updated)
                val v = ContentValues().apply { put("uid", uid); put("updated", updated); put("deleted", if (gone) 1 else 0); put("data", b?.json() ?: ""); if (b != null || mine == null) put("start", b?.from?.toEpochDay() ?: 0) }
                if (mine == null) db.insertOrThrow("bills", null, v) else db.update("bills", v, "uid=?", arrayOf(uid))
                any = true
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        if (any) changed()
    }

    // Börsenpreis in Euro je kWh, ohne Aufschläge
    private fun createPrices(db: SQLiteDatabase) = db.execSQL("CREATE TABLE prices(ts INTEGER PRIMARY KEY, secs INTEGER NOT NULL, eur REAL NOT NULL)")

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) { if (old < 2) createPrices(db); if (old < 3) createBills(db); if (old < 4) addSync(db); if (old < 5) addPlaces(db) }

    /** Wohnungen, Verträge und Zählerarten. „abgleich“ merkt sich je Eintrag die Fassung, die zuletzt im Konto stand. */
    private fun addPlaces(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE places(uid TEXT PRIMARY KEY, name TEXT NOT NULL, area REAL, region TEXT)")
        db.execSQL("INSERT INTO places(uid,name) VALUES(?,?)", arrayOf(Place.HOME, "Mein Zuhause"))
        db.execSQL("CREATE TABLE contracts(uid TEXT PRIMARY KEY, place TEXT NOT NULL, data TEXT NOT NULL)")
        db.execSQL("CREATE TABLE abgleich(uid TEXT PRIMARY KEY, hash TEXT NOT NULL)")
        db.execSQL("ALTER TABLE meters ADD COLUMN type TEXT"); db.execSQL("ALTER TABLE meters ADD COLUMN place TEXT NOT NULL DEFAULT '${Place.HOME}'")
        db.execSQL("ALTER TABLE meters ADD COLUMN uid TEXT NOT NULL DEFAULT ''"); db.execSQL("ALTER TABLE meters ADD COLUMN credit REAL NOT NULL DEFAULT 0")
        // Gas ist an der Einheit zu erkennen, alles andere bleibt Strom, Wärmezähler und Kaltwasser.
        db.execSQL("UPDATE meters SET type=CASE WHEN kind='HEIZUNG' AND unit='m³' THEN 'GAS' WHEN kind='WASSER' THEN 'KALTWASSER' ELSE kind END")
        val rows = db.rawQuery("SELECT m.id,c.provider,m.remote_id FROM meters m LEFT JOIN connections c ON c.id=m.connection_id ORDER BY m.id", null).use { c -> buildList { while (c.moveToNext()) add(Triple(c.getLong(0), c.getString(1), c.getString(2))) } }
        val used = HashSet<String>()
        rows.forEach { (id, provider, remote) ->
            val uid = remoteUid(provider, remote)?.takeIf(used::add) ?: java.util.UUID.randomUUID().toString()
            db.execSQL("UPDATE meters SET uid=? WHERE id=?", arrayOf<Any>(uid, id))
        }
        db.execSQL("CREATE UNIQUE INDEX meters_uid ON meters(uid)")
    }
    /** Derselbe Zähler beim selben Anbieter hat auf jedem Gerät dieselbe Kennung, so entsteht er beim Abgleich nicht doppelt. */
    private fun remoteUid(provider: String?, remote: String?) = if (provider == null || remote == null) null else java.util.UUID.nameUUIDFromBytes("$provider:$remote".toByteArray()).toString()

    fun places(): List<Place> = readableDatabase.rawQuery("SELECT uid,name,area,region FROM places ORDER BY uid<>'${Place.HOME}', name COLLATE NOCASE", null).use { c ->
        buildList { while (c.moveToNext()) add(Place(c.getString(0), c.getString(1), if (c.isNull(2)) null else c.getDouble(2), c.getString(3))) }
    }
    fun place(): Place = Settings(ctx).place.let { now -> places().let { l -> l.firstOrNull { it.uid == now } ?: l.first() } }
    fun putPlace(p: Place) {
        writableDatabase.replaceOrThrow("places", null, ContentValues().apply { put("uid", p.uid); put("name", p.name); put("area", p.area); put("region", p.region) }); changed()
    }
    /** Mit allem, was dazugehört. Die erste Wohnung bleibt immer. */
    fun deletePlace(uid: String) {
        if (uid == Place.HOME) return
        meters().filter { it.place == uid }.forEach { deleteMeter(it.id) }
        bills().filter { it.place == uid }.forEach { deleteBill(it.id) }
        writableDatabase.delete("contracts", "place=?", arrayOf(uid)); writableDatabase.delete("places", "uid=?", arrayOf(uid))
        Kind.entries.forEach { Settings(ctx, uid).setPriceData(it, null) }
        if (Settings(ctx).place == uid) Settings(ctx).place = Place.HOME else changed()
    }

    fun contracts(place: String? = null): List<Contract> = readableDatabase.rawQuery("SELECT uid,place,data FROM contracts", null).use { c ->
        buildList { while (c.moveToNext()) add(Contract.parse(c.getString(0), c.getString(1), org.json.JSONObject(c.getString(2)))) }
    }.filter { place == null || it.place == place }.sortedWith(compareBy({ it.sort }, { it.name.lowercase() }))
    fun putContract(k: Contract) { writableDatabase.replaceOrThrow("contracts", null, ContentValues().apply { put("uid", k.uid); put("place", k.place); put("data", k.data().toString()) }); changed() }
    fun deleteContract(uid: String) { writableDatabase.delete("contracts", "uid=?", arrayOf(uid)); changed() }

    /** Zähler der gewählten Wohnung, die zum Verbrauch dieser Art zählen. */
    fun here(kind: Kind): List<Meter> = here().filter { it.kind == kind && it.type.counts }
    fun here(): List<Meter> { val all = places().map { it.uid }; val now = place().uid; return meters().filter { it.place == now || (now == Place.HOME && it.place !in all) } }

    fun meters(): List<Meter> = readableDatabase.rawQuery("SELECT id,kind,name,unit,factor,connection_id,remote_id,type,place,uid,credit FROM meters ORDER BY id", null).use { c ->
        buildList {
            while (c.moveToNext()) add(
                Meter(c.getLong(0), Kind.valueOf(c.getString(1)), c.getString(2), c.getString(3), c.getDouble(4),
                    if (c.isNull(5)) null else c.getLong(5), c.getString(6), Type.find(c.getString(7)) ?: Type.of(Kind.valueOf(c.getString(1))), c.getString(8), c.getString(9), c.getDouble(10))
            )
        }
    }

    fun addMeter(kind: Kind, name: String, unit: String, factor: Double, connectionId: Long? = null, remoteId: String? = null, type: Type = if (kind == Kind.HEIZUNG && unit == "m³") Type.GAS else Type.of(kind), credit: Double = 0.0, uid: String? = null, place: String = place().uid): Long {
        val same = uid ?: remoteUid(connections().firstOrNull { it.id == connectionId }?.provider?.name, remoteId)
        val old = meters().firstOrNull { it.uid == same }
        val v = ContentValues().apply {
            put("kind", kind.name); put("name", name); put("unit", unit); put("factor", factor)
            put("connection_id", connectionId); put("remote_id", remoteId); put("type", type.name); put("credit", credit)
        }
        // Über das Konto schon da und jetzt auch hier verbunden: Verlauf und Wohnung bleiben.
        if (old != null && old.connectionId == null) { writableDatabase.update("meters", v, "id=?", arrayOf("${old.id}")); changed(); return old.id }
        v.put("place", place); v.put("uid", if (same == null || old != null) java.util.UUID.randomUUID().toString() else same)
        return writableDatabase.insertOrThrow("meters", null, v).also { changed() }
    }

    fun updateMeter(id: Long, name: String, place: String, factor: Double, credit: Double) {
        writableDatabase.update("meters", ContentValues().apply { put("name", name); put("place", place); put("factor", factor); put("credit", credit) }, "id=?", arrayOf("$id")); changed()
    }

    fun deleteMeter(id: Long) { writableDatabase.delete("meters", "id=?", arrayOf("$id")); changed() }

    fun connections(): List<Connection> = readableDatabase.rawQuery("SELECT id,provider,label,secret FROM connections ORDER BY id", null).use { c ->
        buildList { while (c.moveToNext()) add(Connection(c.getLong(0), Provider.valueOf(c.getString(1)), c.getString(2), c.getString(3))) }
    }

    fun addConnection(provider: Provider, label: String, secret: String): Long =
        writableDatabase.insertOrThrow("connections", null, ContentValues().apply {
            put("provider", provider.name); put("label", label); put("secret", secret)
        }).also { changed() }

    fun updateSecret(id: Long, label: String, secret: String) {
        writableDatabase.update("connections", ContentValues().apply { put("label", label); put("secret", secret) }, "id=?", arrayOf("$id")); changed()
    }

    fun deleteConnection(id: Long) { writableDatabase.delete("connections", "id=?", arrayOf("$id")); changed() }

    fun readings(meterId: Long): List<CounterReading> =
        readableDatabase.rawQuery("SELECT id,meter_id,ts,value FROM readings WHERE meter_id=? ORDER BY ts", arrayOf("$meterId")).use { c ->
            buildList { while (c.moveToNext()) add(CounterReading(c.getLong(0), c.getLong(1), c.getLong(2), c.getDouble(3))) }
        }

    fun addReading(meterId: Long, ts: Long, value: Double) {
        writableDatabase.insertOrThrow("readings", null, ContentValues().apply { put("meter_id", meterId); put("ts", ts); put("value", value) }); changed()
    }

    /** Automatisch gelesene Zählerstände: höchstens einer pro Tag, der jüngste gewinnt. */
    fun putDailyReading(meterId: Long, ts: Long, value: Double) {
        val d = ts.toDate()
        writableDatabase.delete("readings", "meter_id=? AND ts>=? AND ts<?", arrayOf("$meterId", "${d.startSec()}", "${d.plusDays(1).startSec()}"))
        addReading(meterId, ts, value)
    }

    fun deleteReading(id: Long) { writableDatabase.delete("readings", "id=?", arrayOf("$id")); changed() }

    fun putUsage(meterId: Long, res: String, values: Map<Long, Double>) {
        if (values.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.compileStatement("INSERT OR REPLACE INTO usage(meter_id,res,key,value) VALUES(?,?,?,?)").use { s ->
                for ((k, v) in values) { s.bindLong(1, meterId); s.bindString(2, res); s.bindLong(3, k); s.bindDouble(4, v); s.executeInsert() }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        changed()
    }

    private fun usage(meterId: Long, res: String, from: Long, toIncl: Long): Map<Long, Double> =
        readableDatabase.rawQuery("SELECT key,value FROM usage WHERE meter_id=? AND res=? AND key BETWEEN ? AND ?", arrayOf("$meterId", res, "$from", "$toIncl")).use { c ->
            buildMap { while (c.moveToNext()) put(c.getLong(0), c.getDouble(1)) }
        }

    fun putPrices(slots: List<Slot>) {
        if (slots.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (s in slots) {
                // Ersetzt auch Stundenpreise der Ersatzquelle, sonst lägen sie neben den Viertelstunden.
                db.delete("prices", "ts<? AND ts+secs>CAST(? AS INTEGER)", arrayOf("${s.ts + s.secs}", "${s.ts}"))
                db.insertOrThrow("prices", null, ContentValues().apply { put("ts", s.ts); put("secs", s.secs); put("eur", s.eur) })
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        changed()
    }

    fun prices(from: Long, until: Long): List<Slot> =
        readableDatabase.rawQuery("SELECT ts,secs,eur FROM prices WHERE ts>=? AND ts<? ORDER BY ts", arrayOf("$from", "$until")).use { c ->
            buildList { while (c.moveToNext()) add(Slot(c.getLong(0), c.getLong(1), c.getDouble(2))) }
        }

    fun lastPrice(): Slot? = readableDatabase.rawQuery("SELECT ts,secs,eur FROM prices ORDER BY ts DESC LIMIT 1", null).use { c ->
        if (c.moveToFirst()) Slot(c.getLong(0), c.getLong(1), c.getDouble(2)) else null
    }

    fun hours(meterId: Long, day: LocalDate) = usage(meterId, "H", day.startSec(), day.plusDays(1).startSec() - 1)
    fun lastDay(meterId: Long): LocalDate? = readableDatabase.rawQuery("SELECT MAX(key) FROM usage WHERE meter_id=? AND res='D'", arrayOf("$meterId")).use { c ->
        if (c.moveToFirst() && !c.isNull(0)) LocalDate.ofEpochDay(c.getLong(0)) else null
    }

    /** Tagesverbrauch in Basiseinheit: vom Anbieter oder aus Zählerständen gemittelt. */
    fun days(m: Meter, from: LocalDate, to: LocalDate): Map<LocalDate, Double> {
        val out = HashMap<LocalDate, Double>()
        for ((d, v) in spreadDays(readings(m.id).map { it.ts to if (m.type.level) -it.value else it.value })) if (d in from..to) out[d] = v * m.factor
        for ((k, v) in usage(m.id, "D", from.toEpochDay(), to.toEpochDay())) out[LocalDate.ofEpochDay(k)] = v
        return out
    }
}
