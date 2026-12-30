package de.onemultimedia.oneenergie

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HomeTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val db get() = Db.get(ctx)
    @After fun close() = Db.reset()
    private val P = "0f0f0f0f-0000-4000-8000-000000000001"
    private fun at(d: LocalDate, h: Int = 0) = d.atTime(h, 0).atZone(zone).toEpochSecond()

    /** Wer von 1.8.1 kommt, behält Zähler, Ablesungen und Abrechnungen. */
    @Test fun umstieg() {
        val f = ctx.getDatabasePath("energie.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(f, null).use { o ->
            o.execSQL("CREATE TABLE connections(id INTEGER PRIMARY KEY AUTOINCREMENT, provider TEXT NOT NULL, label TEXT NOT NULL, secret TEXT NOT NULL)")
            o.execSQL("CREATE TABLE meters(id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, name TEXT NOT NULL, unit TEXT NOT NULL, factor REAL NOT NULL, connection_id INTEGER REFERENCES connections(id) ON DELETE CASCADE, remote_id TEXT)")
            o.execSQL("CREATE TABLE usage(meter_id INTEGER NOT NULL REFERENCES meters(id) ON DELETE CASCADE, res TEXT NOT NULL, key INTEGER NOT NULL, value REAL NOT NULL, PRIMARY KEY(meter_id, res, key)) WITHOUT ROWID")
            o.execSQL("CREATE TABLE readings(id INTEGER PRIMARY KEY AUTOINCREMENT, meter_id INTEGER NOT NULL REFERENCES meters(id) ON DELETE CASCADE, ts INTEGER NOT NULL, value REAL NOT NULL)")
            o.execSQL("CREATE TABLE prices(ts INTEGER PRIMARY KEY, secs INTEGER NOT NULL, eur REAL NOT NULL)")
            o.execSQL("CREATE TABLE bills(id INTEGER PRIMARY KEY AUTOINCREMENT, start INTEGER NOT NULL, data TEXT NOT NULL, uid TEXT NOT NULL DEFAULT '', updated INTEGER NOT NULL DEFAULT 1, deleted INTEGER NOT NULL DEFAULT 0)")
            o.execSQL("INSERT INTO meters(kind,name,unit,factor) VALUES('WASSER','Bad','m³',1)"); o.execSQL("INSERT INTO readings(meter_id,ts,value) VALUES(1,1000,5.5)")
            o.version = 4
        }
        val m = db.meters().single(); assertEquals("Bad", m.name); assertEquals("", m.number); assertNull(m.room); assertFalse(m.old)
        assertEquals(5.5, db.readings(m.id).single().value, 0.0); assertTrue(db.rooms().isEmpty() && db.activities().isEmpty())
    }

    private fun fill() {
        val room = "0a0a0a0a-0000-4000-8000-000000000001"; db.putRoom(Room(room, Place.HOME, "Bad")); val con = db.addConnection(Provider.POWERFOX, "P", "geheimes-kennwort")
        val w = db.addMeter(Kind.WASSER, "Kalt", "m³", 1.0); val s = db.addMeter(Kind.STROM, "Smart", "kWh", 1.0, con, "gerät-1")
        db.updateMeter(db.meters().first { it.id == w }.copy(room = room, number = "0815"))
        db.addReading(w, 1000, 5.0, "Einzug", true); db.addReading(w, 900000, 9.0); db.putUsage(s, "H", mapOf(3600L to .4)); db.putUsage(s, "D", mapOf(0L to 7.5))
        db.putActivity(Activity(0, "Duschen", 5000, 5600, listOf(Span(w, "Kalt", Kind.WASSER, "m³", 1.0, 5.0, 5.05))))
        db.putBill(Bill(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31), mapOf(Post.HEIZUNG to Item(900.0)), null))
        db.putPrices(listOf(Slot(0, 900, .1))); Settings(ctx).apply { setPrice(Kind.WASSER, Price(4.6, 5.0)); setAdvance(Kind.STROM, 80.0); colors = Colors.MEER }
        db.putPlace(Place(Place.HOME, "Haus", 120.5, "Berlin", 4, true, true)); db.putPlace(Place(P, "Laube")); Settings(ctx, P).setPrice(Kind.STROM, Price(.5, 1.0)); db.addMeter(Kind.HEIZUNG, "Tank", "Liter", 9.5, type = Type.OEL, place = P); db.putContract(Contract(place = P, branch = Branch.MIETE, name = "Pacht", monthly = 20.0, number = "", cancelBy = null))
    }

    @Test fun sicherungHinUndZurueck() {
        fill(); val text = Backup.export(ctx)
        assertFalse("geheimes-kennwort" in text)
        // Neues Handy: alles leer, nichts verbunden
        db.connections().forEach { db.deleteConnection(it.id) }; db.meters().forEach { db.deleteMeter(it.id) }; db.deleteRoom(db.rooms().single().uid); db.deletePlace(P); db.putPlace(Place(Place.HOME, "neu")); db.deleteActivity(db.activities().single().id); db.deleteBill(db.bills().single().id)
        Settings(ctx).apply { setPrice(Kind.WASSER, Price(1.0, 0.0)); setAdvance(Kind.STROM, null); setPrice(Kind.HEIZUNG, Price(.1, 0.0)) }
        Backup.import(ctx, text)
        val w = db.meters().single { it.kind == Kind.WASSER }; val s = db.meters().single { it.kind == Kind.STROM }
        assertEquals("Bad", db.rooms().single { it.uid == w.room }.name); assertEquals("0815", w.number)
        assertEquals(listOf("Einzug" to true, "" to false), db.readings(w.id).map { it.note to it.sent })
        assertEquals(mapOf(LocalDate.ofEpochDay(0) to 7.5), db.days(s, LocalDate.ofEpochDay(0), LocalDate.ofEpochDay(1)))
        assertEquals(w.id, db.activities().single().steps.single().meterId); assertEquals(900.0, db.bills().single().total, 0.0); assertEquals(.1, db.prices(0, 10).single().eur, 0.0)
        Settings(ctx).run { assertEquals(4.6, price(Kind.WASSER).perUnit, 0.0); assertEquals(80.0, advance(Kind.STROM)!!, 0.0); assertEquals(0.0, price(Kind.HEIZUNG).perUnit, 0.0); assertEquals(Colors.MEER, colors); assertEquals(.5, Settings(ctx, P).price(Kind.STROM).perUnit, 0.0) }
        assertEquals(Place(Place.HOME, "Haus", 120.5, "Berlin", 4, true, true), db.place()); db.meters().single { it.place == P }.let { assertEquals(Type.OEL, it.type); assertEquals(9.5, it.factor, 0.0) }; assertEquals("Pacht", db.contracts(P).single().name)
        // Neu verbunden findet der smarte Zähler zu seinen Werten zurück, statt doppelt da zu sein
        val con = db.addConnection(Provider.POWERFOX, "P", "x"); db.updateMeter(s.copy(name = "Mein Name")); assertEquals(s.id, db.addMeter(Kind.STROM, "Smart", "kWh", 1.0, con, "gerät-1"))
        db.meters().single { it.id == s.id }.let { assertEquals(con, it.connectionId); assertEquals("Mein Name", it.name) }
        // Auf demselben Handy bleibt die Verbindung bestehen
        Backup.import(ctx, Backup.export(ctx)); assertEquals(con, db.meters().single { it.kind == Kind.STROM }.connectionId); assertEquals(1, db.bills().size)
    }

    @Test fun kaputteSicherungAendertNichts() {
        fill(); val before = Backup.export(ctx)
        fun broken(t: String) = assertThrows(Backup.Invalid::class.java) { Backup.import(ctx, t) }
        broken("kein json"); broken("{}"); broken("""{"app":"zaehlerheld","version":2}"""); broken("""{"app":"zaehlerheld","version":1}""")
        broken(before.replace("\"WASSER\"", "\"UNSINN\"")); broken(before.replace("\"settings\":{", "\"settings\":{\"dyn_seit\":\"gestern\","))
        assertEquals(before, Backup.export(ctx))
    }

    @Test fun aktivitaetKosten() {
        val s = Settings(ctx); val today = LocalDate.now(); val t = at(today, 12)
        val a = Activity(0, "Wäsche", t, t + 7200, listOf(Span(1, "S", Kind.STROM, "kWh", 1.0, 100.0, 101.0), Span(2, "W", Kind.WASSER, "m³", 1.0, 10.0, 10.05)))
        s.setPrice(Kind.STROM, Price(.3, 12.0)); assertNull(a.cost(ctx)) // Wasserpreis fehlt
        s.setPrice(Kind.WASSER, Price(4.0, 5.0)); assertEquals(.3 + .2, a.cost(ctx)!!, 1e-9)
        assertNull(a.copy(end = null).cost(ctx)); assertEquals(a, Activity.parse(0, a.json().toString()))
        // Dynamisch: nur die Preise während der Aktivität
        s.setOwnDynamic(.2, 5.0, today); db.putPrices(listOf(Slot(t - 3600, 3600, 9.0), Slot(t, 3600, .1), Slot(t + 3600, 3600, .3), Slot(t + 7200, 3600, 9.0)))
        assertEquals(.2 * 1.19 + .2 + .2, a.cost(ctx)!!, 1e-9)
    }

    @Test fun monateUndVorjahr() {
        val today = LocalDate.of(2026, 3, 11); val m = db.addMeter(Kind.STROM, "S", "kWh", 1.0)
        db.putUsage(m, "D", generateSequence(LocalDate.of(2025, 1, 1)) { it.plusDays(1) }.takeWhile { it < today }.associate { it.toEpochDay() to if (it.year == 2025) 10.0 else 8.0 })
        val l = Stats.months(ctx, Kind.STROM, today); assertEquals(15, l.size); assertEquals(280.0, l[1].value, 1e-9)
        assertTrue(l[0].complete); assertFalse(l.last().complete); assertEquals(10, l.last().days)
        assertTrue(Stats.lastYear(ctx, Kind.STROM, today)!! in 3400.0..3600.0)
    }

    /** Nach einem Zählertausch läuft die Prognose weiter, statt mit dem neuen Zähler bei null anzufangen. */
    @Test fun prognoseNachTausch() {
        val today = LocalDate.of(2026, 3, 20); val a = db.addMeter(Kind.WASSER, "alt", "m³", 1.0); val b = db.addMeter(Kind.WASSER, "neu", "m³", 1.0); val swap = LocalDate.of(2026, 3, 17)
        db.addReading(a, at(LocalDate.of(2026, 1, 1)), 0.0); db.addReading(a, at(swap), 75.0 * .1); db.addReading(b, at(swap), 0.0); db.addReading(b, at(today), .3)
        assertNull(Stats.month(ctx, Kind.WASSER, today)!!.total)
        db.updateMeter(db.meters().first().copy(old = true))
        Stats.month(ctx, Kind.WASSER, today)!!.let { assertEquals(3.1, it.total!!, 1e-6); assertEquals(1.9, it.soFar!!, 1e-6) }
        assertEquals(36.5, Stats.outlook(ctx, Kind.WASSER, today)!!.total!!, 1e-6)
        db.updateMeter(db.meters().last().copy(old = true)); assertNull(Stats.month(ctx, Kind.WASSER, today)); assertNull(Stats.outlook(ctx, Kind.WASSER, today))
    }

    @Test fun erinnerung() {
        val s = Settings(ctx); val today = LocalDate.of(2026, 5, 20); val noon = at(today, 12); val m = db.addMeter(Kind.WASSER, "W", "m³", 1.0)
        db.addReading(m, at(today.minusDays(29), 18), 1.0)
        assertTrue(Reminder.due(ctx, noon).isEmpty()) // ausgeschaltet
        s.remind = Remind.MONAT; assertTrue(Reminder.due(ctx, noon).isEmpty()); assertEquals(1, Reminder.due(ctx, noon + 86400).size)
        assertTrue("nachts nie", Reminder.due(ctx, at(today.plusDays(1), 3)).isEmpty())
        s.reminded = noon + 86400; assertTrue(Reminder.due(ctx, noon + 3 * 86400).isEmpty()); assertEquals(1, Reminder.due(ctx, noon + 8 * 86400).size)
        db.updateMeter(db.meters().single().copy(old = true)); assertTrue(Reminder.due(ctx, noon + 8 * 86400).isEmpty())
    }

    @Test fun nachricht() {
        db.addMeter(Kind.WASSER, "Bad", "m³", 1.0); Settings(ctx).remind = Remind.WOCHE; val noon = at(LocalDate.now(), 12)
        val shadow = org.robolectric.Shadows.shadowOf(ctx.getSystemService(android.app.NotificationManager::class.java))
        assertFalse("ohne Erlaubnis nichts", Reminder.check(ctx, noon))
        org.robolectric.Shadows.shadowOf(ctx as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(Reminder.check(ctx, noon)); assertEquals(1, shadow.allNotifications.size); assertFalse(Reminder.check(ctx, noon + 3600))
    }

    @Test fun abschlagUndRichtwert() {
        val o = Outlook(Kind.STROM, 2400.0, 1200.0, "")
        assertNull(balance(o, null)); assertEquals("Dein Abschlag passt.", balance(o, 100.0)); assertTrue("120 € zurück" in balance(o, 110.0)!!); assertTrue("10 € im Monat zu niedrig" in balance(o, 90.0)!!)
        assertEquals(1900.0, Typical.year(Kind.STROM, Place("x", "x", null, null, 2, false, false))!!, 0.0); assertNull(Typical.year(Kind.STROM, Place("x", "x", null, null, 2, false, true))); assertNull(Typical.year(Kind.STROM, Place("x", "x", null, null, 6, true, false)))
        assertEquals(89.06, Typical.year(Kind.WASSER, Place("x", "x", null, null, 2, false, true))!!, 1e-6); assertNull(Typical.year(Kind.WASSER, Place("x", "x", null, null, 0, false, false)))
    }

    @Test fun abschlagAusVertrag() {
        db.putPlace(Place(P, "Laube")); db.putContract(Contract(place = P, branch = Branch.WAERME, name = "Gas", monthly = 90.0, number = "", cancelBy = null))
        assertNull(Settings(ctx).advance(Kind.HEIZUNG)); val s = Settings(ctx, P); assertEquals(90.0, s.advance(Kind.HEIZUNG)!!, 0.0); assertNull(s.advance(Kind.STROM))
        s.setAdvance(Kind.HEIZUNG, 75.0); assertEquals(75.0, s.advance(Kind.HEIZUNG)!!, 0.0)
    }

    /** Läuft nach dem Tausch nur noch ein Zähler, fehlt der Wechselmonat nicht im Verlauf. */
    @Test fun verlaufNachTausch() {
        val today = LocalDate.of(2026, 3, 20); val a = db.addMeter(Kind.WASSER, "alt", "m³", 1.0); val b = db.addMeter(Kind.WASSER, "neu", "m³", 1.0); val swap = LocalDate.of(2026, 1, 15)
        db.addReading(a, at(LocalDate.of(2025, 12, 1)), 0.0); db.addReading(a, at(swap), 4.5); db.addReading(b, at(swap), 0.0); db.addReading(b, at(today), 6.4)
        assertNull(Trends.trend(ctx, Kind.WASSER, today)!!.now[10])
        db.updateMeter(db.meters().first().copy(old = true)); assertEquals(3.1, Trends.trend(ctx, Kind.WASSER, today)!!.now[10]!!, 1e-6)
    }

    /** Nach dem Einspielen geht nichts ungefragt ins Konto, und Zurückgeholtes überlebt den nächsten Abgleich. */
    @Test fun sicherungUndAbgleich() {
        val w = db.addMeter(Kind.WASSER, "Kalt", "m³", 1.0); val uid = db.meters().single().uid; val text = Backup.export(ctx); Settings(ctx).setAccount("z", "a@b.de"); Settings(ctx).devices = true
        db.deleteMeter(w); Backup.import(ctx, text); assertFalse(Settings(ctx).devices); assertEquals(uid, db.meters().single().uid)
        val sent = ArrayList<org.json.JSONObject>(); var rev = 5L
        Devices.sync(ctx) { q -> val l = q.getJSONArray("items"); (0 until l.length()).forEach { sent += l.getJSONObject(it) }
            val first = q.getLong("since") == 0L; if (l.length() > 0) rev++
            org.json.JSONObject().put("epoch", "e").put("rev", rev).put("more", false).put("items", org.json.JSONArray().apply { if (first) put(org.json.JSONObject().put("uid", "z:$uid").put("deleted", true)) }) }
        assertEquals("Kalt", db.meters().single().name); assertTrue(sent.any { it.getString("uid") == "z:$uid" && !it.optBoolean("deleted") })
    }
}
