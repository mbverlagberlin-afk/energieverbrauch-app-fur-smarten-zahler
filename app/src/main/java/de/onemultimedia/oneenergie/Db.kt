package de.onemultimedia.oneenergie

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDate

class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx, "energie.db", null, 3) {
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
        createPrices(db); createBills(db)
    }

    private fun createBills(db: SQLiteDatabase) = db.execSQL("CREATE TABLE bills(id INTEGER PRIMARY KEY AUTOINCREMENT, start INTEGER NOT NULL, data TEXT NOT NULL)")

    /** Neueste zuerst. */
    fun bills(): List<Bill> = readableDatabase.rawQuery("SELECT id,data FROM bills ORDER BY start DESC, id DESC", null).use { c -> buildList { while (c.moveToNext()) add(Bill.parse(c.getLong(0), c.getString(1))) } }
    fun putBill(b: Bill) {
        val v = ContentValues().apply { put("start", b.from.toEpochDay()); put("data", b.json()) }
        if (b.id == 0L) writableDatabase.insertOrThrow("bills", null, v) else writableDatabase.update("bills", v, "id=?", arrayOf("${b.id}"))
        changed()
    }
    fun deleteBill(id: Long) { writableDatabase.delete("bills", "id=?", arrayOf("$id")); changed() }

    // Börsenpreis in Euro je kWh, ohne Aufschläge
    private fun createPrices(db: SQLiteDatabase) = db.execSQL("CREATE TABLE prices(ts INTEGER PRIMARY KEY, secs INTEGER NOT NULL, eur REAL NOT NULL)")

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) { if (old < 2) createPrices(db); if (old < 3) createBills(db) }

    fun meters(): List<Meter> = readableDatabase.rawQuery("SELECT id,kind,name,unit,factor,connection_id,remote_id FROM meters ORDER BY id", null).use { c ->
        buildList {
            while (c.moveToNext()) add(
                Meter(c.getLong(0), Kind.valueOf(c.getString(1)), c.getString(2), c.getString(3), c.getDouble(4),
                    if (c.isNull(5)) null else c.getLong(5), c.getString(6))
            )
        }
    }

    fun addMeter(kind: Kind, name: String, unit: String, factor: Double, connectionId: Long? = null, remoteId: String? = null): Long =
        writableDatabase.insertOrThrow("meters", null, ContentValues().apply {
            put("kind", kind.name); put("name", name); put("unit", unit); put("factor", factor)
            put("connection_id", connectionId); put("remote_id", remoteId)
        }).also { changed() }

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
        for ((d, v) in spreadDays(readings(m.id).map { it.ts to it.value })) if (d in from..to) out[d] = v * m.factor
        for ((k, v) in usage(m.id, "D", from.toEpochDay(), to.toEpochDay())) out[LocalDate.ofEpochDay(k)] = v
        return out
    }
}
