package de.onemultimedia.oneenergie

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth

/** Statistik, Zählerarten, Wohnungen und Abgleich zwischen Geräten. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class StageTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val db get() = Db.get(ctx)
    @After fun stop() { Db.reset() }
    private fun noon(d: LocalDate) = d.atTime(12, 0).atZone(zone).toEpochSecond()
    private fun fill(m: Long, from: LocalDate, to: LocalDate, v: (LocalDate) -> Double) = db.putUsage(m, "D", generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.associate { it.toEpochDay() to v(it) })

    @Test fun verlaufGegenVorjahr() {
        val today = LocalDate.of(2026, 7, 10); val m = db.addMeter(Kind.HEIZUNG, "Gas", "m³", 10.0)
        fill(m, LocalDate.of(2024, 9, 20), today) { if (it < LocalDate.of(2025, 7, 1)) 10.0 else 8.0 }
        val t = Trends.trend(ctx, Kind.HEIZUNG, today)!!
        assertEquals(YearMonth.of(2025, 7), t.months.first()); assertEquals(YearMonth.of(2026, 6), t.months.last())
        assertEquals(31 * 8.0, t.now[0]!!, 1e-6)
        // Juli bis September 2024 fehlen oder sind nur halb gemessen
        assertNull(t.before[0]); assertNull(t.before[2]); assertEquals(310.0, t.before[3]!!, 1e-6)
        assertEquals(9, t.compared); assertEquals(-.2, t.change!!, 1e-9); assertNull(t.warmer)
        assertEquals("20 % weniger als im Jahr davor (9 Monate verglichen).", summary(t))
    }

    @Test fun jahreMitGleichenTagen() {
        val today = LocalDate.of(2026, 7, 10); val m = db.addMeter(Kind.STROM, "S", "kWh", 1.0); Settings(ctx).setPrice(Kind.STROM, Price(.5, 0.0))
        fill(m, LocalDate.of(2024, 3, 1), today) { if (it.year == 2026) 11.0 else 10.0 }
        val y = Trends.years(ctx, Kind.STROM, today)
        assertEquals(listOf(2026, 2025, 2024), y.map { it.year })
        // Der laufende Tag zählt nicht, verglichen wird bis gestern
        assertEquals(190 * 11.0, y[0].total, 1e-6); assertEquals(.1, y[0].change!!, 1e-9); assertTrue(y[0].byCost); assertEquals("bis heute", y[0].note)
        // 2024 beginnt erst im März, damit ist 2025 nicht fair vergleichbar
        assertNull(y[1].change); assertEquals(365 * 5.0, y[1].cost!!, 1e-6); assertEquals("ab 1. März", y[2].note)
        Settings(ctx).setPrice(Kind.STROM, Price(0.0, 0.0)); Trends.years(ctx, Kind.STROM, today)[0].let { assertNull(it.cost); assertFalse(it.byCost); assertEquals(.1, it.change!!, 1e-9) }
    }

    @Test fun vorratSinktUndWirdAufgefuellt() {
        val m = db.addMeter(Kind.HEIZUNG, "Tank", "Liter", 10.0, type = Type.OEL); val d = LocalDate.of(2026, 1, 1)
        db.addReading(m, noon(d), 1000.0); db.addReading(m, noon(d.plusDays(10)), 900.0); db.addReading(m, noon(d.plusDays(10)) + 1, 3000.0); db.addReading(m, noon(d.plusDays(20)), 2800.0)
        val days = db.days(db.meters().single(), d, d.plusDays(30))
        assertEquals(3000.0, days.values.sum(), 1e-6); assertEquals(100.0, days.getValue(d.plusDays(5)), .01); assertEquals(200.0, days.getValue(d.plusDays(15)), .01)
    }

    @Test fun gartenwasserZaehltNichtDoppelt() {
        val today = LocalDate.of(2026, 7, 10); val now = today.atTime(12, 0)
        val a = db.addMeter(Kind.WASSER, "Haupt", "m³", 1.0); val g = db.addMeter(Kind.WASSER, "Garten", "m³", 1.0, type = Type.GARTEN, credit = 2.0)
        fill(a, today.minusDays(20), today) { 1.0 }; fill(g, today.minusDays(20), today) { .5 }; Settings(ctx).setPrice(Kind.WASSER, Price(4.0, 0.0))
        val s = Stats.summary(ctx, Kind.WASSER, Period.MONAT, today, now)
        assertEquals(10.0, s.total!!, 1e-9); assertEquals(10 * 4.0 - 5 * 2.0, s.cost!!, 1e-9)
    }

    @Test fun wohnungenSindGetrennt() {
        val today = LocalDate.of(2026, 7, 10); val a = db.addMeter(Kind.STROM, "A", "kWh", 1.0); Settings(ctx).setPrice(Kind.STROM, Price(.3, 0.0))
        val p = Place("0f0f0f0f-0000-4000-8000-000000000001", "Ferienwohnung", 40.0, "Bayern"); db.putPlace(p); Settings(ctx).place = p.uid
        assertTrue(db.here().isEmpty()); assertEquals(0.0, Settings(ctx).price(Kind.STROM).perUnit, 0.0)
        val b = db.addMeter(Kind.STROM, "B", "kWh", 1.0); Settings(ctx).setPrice(Kind.STROM, Price(.4, 0.0)); fill(a, today, today) { 1.0 }; fill(b, today, today) { 5.0 }
        assertEquals(2.0, Stats.summary(ctx, Kind.STROM, Period.WOCHE, today, today.atTime(12, 0)).cost!!, 1e-9)
        db.putContract(Contract(place = p.uid, branch = Branch.INTERNET, name = "Netz", monthly = 30.0, number = "1", cancelBy = today))
        db.deletePlace(p.uid)
        assertEquals(Place.HOME, Settings(ctx).place); assertEquals("A", db.meters().single().name); assertTrue(db.contracts().isEmpty()); assertEquals(.3, Settings(ctx).price(Kind.STROM).perUnit, 0.0); assertEquals(0.0, Settings(ctx, p.uid).price(Kind.STROM).perUnit, 0.0)
        db.deletePlace(Place.HOME); assertEquals(1, db.places().size)
    }

    @Test fun alteDatenBleibenNachDerUmstellung() {
        val o = db; o.writableDatabase.use { d ->
            listOf("places", "contracts", "abgleich", "rooms", "activities", "readings", "meters").forEach { d.execSQL("DROP TABLE $it") }
            d.execSQL("CREATE TABLE meters(id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, name TEXT NOT NULL, unit TEXT NOT NULL, factor REAL NOT NULL, connection_id INTEGER REFERENCES connections(id) ON DELETE CASCADE, remote_id TEXT)")
            d.execSQL("CREATE TABLE readings(id INTEGER PRIMARY KEY AUTOINCREMENT, meter_id INTEGER NOT NULL REFERENCES meters(id) ON DELETE CASCADE, ts INTEGER NOT NULL, value REAL NOT NULL)")
            d.execSQL("INSERT INTO connections VALUES(1,'INEXOGY','x','y')")
            d.execSQL("INSERT INTO meters VALUES(1,'STROM','S','kWh',1,1,'abc'),(2,'HEIZUNG','G','m³',10,null,null),(3,'HEIZUNG','W','MWh',1000,null,null),(4,'WASSER','K','m³',1,null,null),(5,'STROM','S2','kWh',1,1,'abc')")
            d.execSQL("INSERT INTO readings(meter_id,ts,value) VALUES(4,1000,5)"); d.version = 4
        }
        Db.reset(); val m = db.meters()
        assertEquals(listOf(Type.STROM, Type.GAS, Type.HEIZUNG, Type.KALTWASSER, Type.STROM), m.map { it.type }); assertEquals(5, m.map { it.uid }.toSet().size)
        assertTrue(m.all { it.place == Place.HOME }); assertEquals("Mein Zuhause", db.place().name); assertEquals(5.0, db.readings(4).single().value, 0.0); assertEquals(5, db.here().size)
    }

    @Test fun wetterdatei() {
        val v = Weather.parse("erstellt: 20260702\nJahr;Monat;Brandenburg/Berlin;Bayern;Deutschland;\n2025;06;   18.90;   17.10;   18.50;\n2026;06;   17.30; -999.00;   16.90;\n", YearMonth.of(2026, 1))
        assertEquals(mapOf("2026-06|Brandenburg/Berlin" to 17.3, "2026-06|Deutschland" to 16.9), v)
        val web = MockWebServer(); web.start(); val old = Weather.url; Weather.url = web.url("/").toString()
        try {
            db.putPlace(Place(Place.HOME, "Z", null, "Berlin"))
            web.dispatcher = object : okhttp3.mockwebserver.Dispatcher() { override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                val mo = request.path!!.removeSuffix(".txt").takeLast(2)
                return MockResponse().setBody("x\nJahr;Monat;Brandenburg/Berlin;Deutschland;\n2024;$mo;1.0;1.0;\n2025;$mo;2.0;1.0;\n2026;$mo;${if (mo.toInt() < 7) "5.0" else "-999"};${if (mo.toInt() < 7) "1.0" else "-999"};\n") } }
            Weather.update(ctx, LocalDate.of(2026, 7, 10)); assertEquals(12, web.requestCount)
            assertEquals(5.0, Weather.temperature(ctx, "Berlin", YearMonth.of(2026, 6))!!, 0.0); assertEquals(2.0, Weather.temperature(ctx, "Berlin", YearMonth.of(2025, 6))!!, 0.0); assertNull(Weather.temperature(ctx, null, YearMonth.of(2026, 6)))
            Weather.retry(ctx); Weather.update(ctx, LocalDate.of(2026, 7, 10)); assertEquals("nichts fehlt mehr", 12, web.requestCount)
        } finally { web.shutdown(); Weather.url = old }
    }

    /** Verhält sich wie zhk_data_sync im Plugin. */
    private class Server { val rows = LinkedHashMap<String, Triple<Long, Long, JSONObject?>>(); var rev = 0L; var calls = 0
        fun send(q: JSONObject): JSONObject { calls++; val since = q.getLong("since"); val l = q.getJSONArray("items")
            for (i in 0 until l.length()) { val o = l.getJSONObject(i); val u = o.getString("uid"); val old = rows[u]; val gone = o.optBoolean("deleted")
                if (old == null && gone || old != null && old.first > since && old.second > o.getLong("updated")) continue
                rows[u] = Triple(++rev, o.getLong("updated"), if (gone) null else JSONObject(o.getJSONObject("data").toString())) }
            val out = rows.entries.filter { it.value.first > since }.sortedBy { it.value.first }; val page = out.take(3)
            return JSONObject().put("epoch", "e").put("rev", page.lastOrNull()?.value?.first ?: since).put("more", out.size > 3).put("items", JSONArray(page.map { (u, r) -> JSONObject().put("uid", u).apply { r.third?.let { put("data", it) } ?: put("deleted", true) } })) }
    }
    private fun device(n: String) { Db.reset(); ctx.deleteDatabase("energie.db"); ctx.getSharedPreferences("einstellungen", 0).edit().clear().commit(); assertTrue(n, db.meters().isEmpty()) }
    private fun state() = Devices.local(ctx).mapValues { it.value.toString() }

    @Test fun zweiGeraete() {
        val web = Server(); val d = LocalDate.now().minusDays(40)
        // Gerät A: verbundener Stromzähler, Wasser von Hand, zweite Wohnung mit Vertrag und Preis
        val con = db.addConnection(Provider.INEXOGY, "Inexogy", "geheim"); val s = db.addMeter(Kind.STROM, "Strom", "kWh", 1.0, con, "abc"); fill(s, d, LocalDate.now()) { 3.25 }
        val w = db.addMeter(Kind.WASSER, "Kalt", "m³", 1.0); db.addReading(w, noon(d), 10.0); db.addReading(w, noon(d.plusDays(9)), 12.0, "Einzug", true)
        db.putRoom(Room("0a0a0a0a-0000-4000-8000-000000000001", Place.HOME, "Bad")); db.updateMeter(db.meters().first { it.id == w }.copy(room = "0a0a0a0a-0000-4000-8000-000000000001", number = "0815"))
        val p = Place("0f0f0f0f-0000-4000-8000-000000000001", "Garten", 12.5, "Hessen"); db.putPlace(p); db.putContract(Contract(place = p.uid, branch = Branch.MIETE, name = "Pacht", monthly = 20.0, number = "", cancelBy = d))
        Settings(ctx, p.uid).setPrice(Kind.STROM, Price(.31, 9.5)); db.putPlace(Place(Place.HOME, "Altbau", 70.0, "Berlin", 3, true, true))
        Devices.sync(ctx, web::send); val a = state(); assertTrue(a.size > 8); assertFalse(web.rows.values.any { "geheim" in it.third.toString() })
        val writes = web.rev; Devices.sync(ctx, web::send); assertEquals("ohne Änderung geht nichts hinaus", writes, web.rev)

        // Gerät B ist neu und bekommt alles, seine leere Wohnung überschreibt nichts
        device("B"); Devices.sync(ctx, web::send); assertEquals(a, state()); assertEquals(writes, web.rev)
        assertEquals(3, db.place().people); db.meters().first { it.kind == Kind.WASSER }.let { m -> assertEquals("0815", m.number); assertEquals("Bad", db.rooms().single { it.uid == m.room }.name); assertEquals("Einzug", db.readings(m.id).last().note) }; assertEquals("Altbau", db.place().name); assertTrue(db.meters().first { it.kind == Kind.STROM }.shared); assertEquals(3.25, db.days(db.meters().first { it.kind == Kind.STROM }, d, d).getValue(d), 0.0); assertEquals(.31, Settings(ctx, p.uid).price(Kind.STROM).perUnit, 0.0)
        // B liest ab, löscht den Vertrag und verbindet denselben Anbieter: kein doppelter Zähler
        val bw = db.meters().first { it.kind == Kind.WASSER }; db.addReading(bw.id, noon(d.plusDays(20)), 15.0); db.deleteReading(db.readings(bw.id).first().id); db.deleteContract(db.contracts().single().uid)
        val c2 = db.addConnection(Provider.INEXOGY, "Inexogy", "x"); db.addMeter(Kind.STROM, "Strom", "kWh", 1.0, c2, "abc"); assertEquals(2, db.meters().size); assertFalse(db.meters().any { it.shared })
        Devices.sync(ctx, web::send); val b = state()
        device("C"); Devices.sync(ctx, web::send); assertEquals(b, state()); assertTrue(db.contracts().isEmpty()); assertEquals(listOf(12.0, 15.0), db.readings(db.meters().first { it.kind == Kind.WASSER }.id).map { it.value })
        // Löschen eines Zählers und einer Wohnung kommt an
        db.deleteMeter(db.meters().first { it.kind == Kind.WASSER }.id); db.deletePlace(p.uid); Devices.sync(ctx, web::send)
        device("D"); Devices.sync(ctx, web::send); assertEquals("Strom", db.meters().single().name); assertEquals(1, db.places().size)
        // Änderung kommt auch auf einem Gerät an, das schon abgeglichen war
        val o = web.rows.getValue("o:haupt"); web.send(JSONObject().put("since", web.rev).put("items", JSONArray().put(JSONObject().put("uid", "o:haupt").put("updated", o.second + 5).put("data", JSONObject().put("name", "Neubau")))))
        Devices.sync(ctx, web::send); assertEquals("Neubau", db.place().name); assertNull(db.place().area)
    }

    @Test fun abgleichNurNachEinschalten() = kotlinx.coroutines.runBlocking {
        val web = MockWebServer(); web.start(); val api = Account.api; Account.api = web.url("/v1").toString(); Account.seal = { "z$it" }; Account.open = { it.drop(1) }
        try {
            val s = Settings(ctx); s.setAccount("z1.x", "a@b.de"); assertFalse(s.devices); assertNull(Account.devices(ctx)); assertEquals(0, web.requestCount)
            repeat(3) { web.enqueue(MockResponse().setBody("""{"epoch":"q","rev":0,"more":false,"items":[]}""")) }
            assertNull(Account.enableDevices(ctx)); assertTrue(s.devices); assertEquals("/v1/data", web.takeRequest().path)
            // Anderes Konto auf demselben Handy: bleibt aus
            s.setAccount("z2.x", "c@d.de"); assertFalse(s.devices); s.setAccount("z1.x", "a@b.de"); assertTrue(s.devices)
            web.enqueue(MockResponse().setResponseCode(409).setBody("""{"code":"zhk_off","message":"Gelöscht"}""")); db.addMeter(Kind.WASSER, "K", "m³", 1.0)
            assertEquals("Gelöscht", Account.devices(ctx)); assertFalse(s.devices); assertEquals(1, db.meters().size)
        } finally { web.shutdown(); Account.api = api; Account.seal = Vault::seal; Account.open = Vault::open }
    }
}
