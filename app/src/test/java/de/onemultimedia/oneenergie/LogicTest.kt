package de.onemultimedia.oneenergie

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class LogicTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val db get() = Db.get(ctx)
    @After fun close() = Db.reset()
    private fun noon(d: LocalDate) = d.atTime(12, 0).atZone(zone).toEpochSecond()

    @Test fun zaehlerstaendeVerteilen() {
        val a = LocalDate.of(2026, 11, 1)
        val r = spreadDays(listOf(noon(a) to 100.0, noon(a.plusDays(10)) to 200.0))
        assertEquals(5.0, r.getValue(a), 1e-9); assertEquals(10.0, r.getValue(a.plusDays(4)), 1e-9); assertEquals(100.0, r.values.sum(), 1e-9)
    }

    @Test fun verbrauchJetztVerschwindetNie() {
        val c = db.addConnection(Provider.INEXOGY, "x", "x"); val m = db.addMeter(Kind.STROM, "S", "kWh", 1.0, c, "r"); val s = Settings(ctx)
        val now = LocalDate.now().atTime(14, 20).atZone(zone).toEpochSecond(); val h = now - now % 3600
        fun p(t: Long = now) = power(ctx, db.meters(), t)!!
        // Noch gar nichts: die Karte sagt es und nennt den Fehler des Abrufs
        assertNull(p().watt); assertEquals("Noch kein Wert", p().text); s.setSynced(c, "Inexogy bremst."); assertEquals("Inexogy bremst.", p().note)
        // Nur Stundenwerte: letzte volle Stunde, nicht die laufende
        fun synced(t: Long) = ctx.getSharedPreferences("einstellungen", 0).edit().putLong("sync_$c", t).commit()
        synced(now)
        db.putUsage(m, "H", mapOf(h - 7200 to .3, h - 3600 to .45, h to .1))
        p().let { assertEquals(450.0, it.watt!!, 1e-9); assertFalse(it.current); assertEquals("Mittel der letzten gemessenen Stunde: 13:00 bis 14:00 Uhr", it.note) }
        // Frische Meldung gewinnt
        s.setLive(db.meters().single(), Live(now - 60, 320.0, 5.0)); p().let { assertEquals("320 W", it.text); assertTrue(it.current); assertNull(it.note) }
        // Ein Abruf ohne Leistung lässt den Wert stehen, nach über einer Stunde mit Uhrzeit
        s.setLive(db.meters().single(), Live(now, null, 5.0)); assertEquals("320 W", p().text)
        p(now + 7200).let { assertEquals("320 W", it.text); assertFalse(it.current); assertEquals("Letzte Meldung deines Zählers: 14:19 Uhr", it.note) }
        // Eine beim Abruf erst halb gemessene Stunde zählt auch später nicht
        assertEquals(450.0, p(now + 7200 - 1).let { s.setLive(db.meters().single(), Live(now, null, 5.0, silent = true)); p(now + 7200).watt!! }, 1e-9)
        // Zähler meldet keine Leistung mehr: wieder die Stundenwerte statt „keine Angabe“
        s.setLive(db.meters().single(), Live(now, null, 5.0, silent = true)); assertEquals(450.0, p().watt!!, 1e-9)
        assertNull(power(ctx, listOf(Meter(99, Kind.STROM, "Hand", "kWh", 1.0, null, null)), now))
    }

    @Test fun zeitumstellung() {
        val a = LocalDate.of(2026, 10, 25) // 25 Stunden
        val r = spreadDays(listOf(a.startSec() to 0.0, a.plusDays(2).startSec() to 49.0))
        assertEquals(25.0, r.getValue(a), 1e-9); assertEquals(24.0, r.getValue(a.plusDays(1)), 1e-9)
    }

    @Test fun zaehlertausch() {
        val a = LocalDate.of(2026, 11, 1)
        val r = spreadDays(listOf(noon(a) to 900.0, noon(a.plusDays(1)) to 910.0, noon(a.plusDays(1)) + 60 to 0.0, noon(a.plusDays(2)) to 5.0))
        assertEquals(15.0, r.values.sum(), 1e-6)
    }

    @Test fun kostenFaktorUndVergleich() {
        val gas = db.addMeter(Kind.HEIZUNG, "Gas", "m³", 10.0)
        val f = LocalDate.of(2026, 10, 1)
        db.addReading(gas, f.startSec(), 1000.0)
        db.addReading(gas, f.plusMonths(1).startSec(), 1310.0)   // Oktober: 10 m³ am Tag
        db.addReading(gas, f.plusMonths(2).startSec(), 1910.0)   // November: 20 m³ am Tag
        Settings(ctx).setPrice(Kind.HEIZUNG, Price(0.12, 0.0))
        val s = Stats.summary(ctx, Kind.HEIZUNG, Period.MONAT, LocalDate.of(2026, 11, 15), LocalDate.of(2026, 12, 20).atTime(10, 0))
        assertEquals(6000.0, s.total!!, 1e-6); assertEquals(720.0, s.cost!!, 1e-6)
        assertEquals(1.0, s.change!!, 0.01); assertEquals(30, s.bars.size)
    }

    @Test fun laufenderTagWirdFairVerglichen() {
        val m = db.addMeter(Kind.STROM, "S", "kWh", 1.0)
        val t = LocalDate.of(2026, 12, 20)
        fun hours(d: LocalDate, n: Int, v: Double) { db.putUsage(m, "H", (0 until n).associate { d.startSec() + it * 3600L to v }); db.putUsage(m, "D", mapOf(d.toEpochDay() to n * v)) }
        hours(t.minusDays(1), 24, 1.0); hours(t, 11, 1.5)
        val s = Stats.summary(ctx, Kind.STROM, Period.TAG, t, t.atTime(10, 30))
        assertEquals(0.5, s.change!!, 1e-9)
    }

    @Test fun prognose() {
        val t = LocalDate.of(2026, 12, 20); val s = Settings(ctx)
        val m = db.addMeter(Kind.STROM, "S", "kWh", 1.0); val h = db.addMeter(Kind.HEIZUNG, "H", "kWh", 1.0)
        fun days(id: Long, n: Long, v: Double) = db.putUsage(id, "D", (1..n).associate { t.minusDays(it).toEpochDay() to v })
        days(m, 10, 8.0); assertNull(Stats.outlook(ctx, Kind.STROM, t)!!.total)
        days(m, 30, 8.0); days(h, 90, 50.0); s.setPrice(Kind.STROM, Price(.3, 10.0))
        Stats.outlook(ctx, Kind.STROM, t)!!.let { assertEquals(2920.0, it.total!!, 1e-6); assertEquals(996.0, it.cost!!, 1e-6) }
        assertNull(Stats.outlook(ctx, Kind.HEIZUNG, t)!!.total); assertNull(Stats.outlook(ctx, Kind.WASSER, t))
        days(h, 365, 50.0); Stats.outlook(ctx, Kind.HEIZUNG, t)!!.let { assertEquals(18250.0, it.total!!, 1e-6); assertNull(it.cost) }
    }

    @Test fun prognoseFuerDenMonat() {
        val t = LocalDate.of(2026, 12, 11); val s = Settings(ctx)
        fun days(id: Long, n: LongRange, v: Double) = db.putUsage(id, "D", n.associate { t.minusDays(it).toEpochDay() to v })
        assertNull(Stats.month(ctx, Kind.STROM, t))
        val m = db.addMeter(Kind.STROM, "S", "kWh", 1.0)
        days(m, 1L..6L, 8.0); Stats.month(ctx, Kind.STROM, t)!!.let { assertNull(it.total); assertEquals(48.0, it.soFar!!, 1e-9) }
        // Zehn gemessene Tage mit 10, davor 18 Tage mit 3: Schnitt 5,5 für heute und die 20 Tage danach
        days(m, 1L..10L, 10.0); days(m, 11L..28L, 3.0); days(m, 0L..0L, 2.0)
        val total = 100 + 21 * 5.5
        Stats.month(ctx, Kind.STROM, t)!!.let { assertEquals(102.0, it.soFar!!, 1e-9); assertEquals(total, it.total!!, 1e-6); assertNull(it.cost) }
        s.setPrice(Kind.STROM, Price(.3, 10.0))
        assertEquals(total * .3 + 31 * 120.0 / 365, Stats.month(ctx, Kind.STROM, t)!!.cost!!, 1e-6)
        // Heute schon mehr als im Schnitt: der gemessene Wert zählt
        days(m, 0L..0L, 9.0); assertEquals(109 + 20 * 5.5, Stats.month(ctx, Kind.STROM, t)!!.total!!, 1e-6)
        // Am Monatsersten gibt es noch keinen fertigen Tag, die Wochen davor reichen
        val first = LocalDate.of(2027, 1, 1); db.putUsage(m, "D", (1L..28L).associate { first.minusDays(it).toEpochDay() to 4.0 })
        Stats.month(ctx, Kind.STROM, first)!!.let { assertNull(it.soFar); assertEquals(124.0, it.total!!, 1e-6) }
        // Heizung folgt nur den jüngsten 14 Tagen
        val h = db.addMeter(Kind.HEIZUNG, "H", "kWh", 1.0); days(h, 1L..14L, 50.0); days(h, 15L..28L, 10.0)
        assertEquals(1550.0, Stats.month(ctx, Kind.HEIZUNG, t)!!.total!!, 1e-6)
        // Zweiter Zähler ohne Werte: lieber keine Summe als eine zu kleine
        db.addMeter(Kind.HEIZUNG, "H2", "kWh", 1.0); Stats.month(ctx, Kind.HEIZUNG, t)!!.let { assertNull(it.total); assertEquals(500.0, it.soFar!!, 1e-6) }
    }

    @Test fun monatsprognoseMitDynamischemTarif() {
        val t = LocalDate.of(2026, 12, 11); val s = Settings(ctx); val m = db.addMeter(Kind.STROM, "S", "kWh", 1.0)
        db.putUsage(m, "D", (1L..28L).associate { t.minusDays(it).toEpochDay() to 10.0 })
        s.setOwnDynamic(.181, 0.0, t.minusDays(40)); assertNull(Stats.month(ctx, Kind.STROM, t)!!.cost)
        // Für kommende Tage gibt es noch keine Börsenpreise, dafür zählt der Durchschnitt
        db.putPrices((0L..30L).flatMap { d -> (0 until 24).map { Slot(t.minusDays(d).startSec() + it * 3600L, 3600, .1) } })
        assertEquals(310 * .3, Stats.month(ctx, Kind.STROM, t)!!.cost!!, 1e-6)
    }

    @Test fun abrechnungenVergleichen() {
        fun year(y: Int, h: Item, w: Item, trash: Double, prepaid: Double?) = Bill(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31), mapOf(Post.HEIZUNG to h, Post.WASSER to w, Post.MUELL to trash.let { Item(it) }), prepaid)
        val a = year(2024, Item(1000.0, 10000.0), Item(100.0, 50.0), 80.0, 1200.0); val b = year(2025, Item(1080.0, 9000.0), Item(90.0, 45.0), 80.5, 1200.0)
        db.putBill(a); db.putBill(b.copy(items = b.items + (Post.AUFZUG to Item(60.0))))
        val (n, o) = db.bills(); assertEquals("2025", n.title); assertEquals(110.5, n.due!!, 1e-9); assertEquals(a.items, o.items)
        val c = Bills.compare(n, o)
        val h = c.changes.first(); assertEquals(Post.HEIZUNG, h.post); assertEquals(80.0, h.diff, 1e-9); assertEquals(-.1, h.usage!!, 1e-9); assertEquals(.2, h.price!!, 1e-9)
        assertEquals(Post.WASSER, c.changes.last().post); assertTrue(c.changes[1].same); assertFalse(c.scaled); assertEquals(listOf(Post.AUFZUG), c.added)
        // Halbes Jahr gegen ganzes Jahr
        val half = Bill(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 6, 30), mapOf(Post.MUELL to Item(40.0)), null)
        Bills.compare(half, o).let { assertTrue(it.scaled); assertTrue(it.changes.single().same); assertNull(half.due) }
        // Eigene Zähler: erst mit lückenlosen Werten gibt es einen Vergleich
        val m = db.addMeter(Kind.HEIZUNG, "H", "kWh", 1.0)
        fun use(from: Long) = db.putUsage(m, "D", (from until 365L).associate { n.from.plusDays(it).toEpochDay() to 24.0 })
        use(60); assertTrue(Bills.check(ctx, n).isEmpty())
        use(0); Bills.check(ctx, n).single().let { assertEquals(9000.0, it.billed, 1e-9); assertEquals(8760.0, it.measured, 1e-6) }
        db.deleteBill(n.id); assertEquals(1, db.bills().size)
    }

    @Test fun nurEineAblesung() {
        val m = db.addMeter(Kind.WASSER, "W", "m³", 1.0); db.addReading(m, noon(LocalDate.now().minusDays(2)), 5.0)
        val s = Stats.summary(ctx, Kind.WASSER, Period.JAHR, LocalDate.now())
        assertNull(s.total); assertTrue(s.hint!!.contains("zweiten"))
    }

    @Test fun trennenLoeschtDaten() {
        val c = db.addConnection(Provider.TIBBER, "", ""); val m = db.addMeter(Kind.STROM, "S", "kWh", 1.0, c, "x")
        db.putUsage(m, "D", mapOf(1L to 1.0)); db.deleteConnection(c)
        assertTrue(db.meters().isEmpty()); assertNull(db.lastDay(m))
    }

    @Test fun zaehlerKommenVorDenPreisen() {
        val c = db.addConnection(Provider.TIBBER, "", "{}"); db.addMeter(Kind.STROM, "S", "kWh", 1.0, c, "x"); var asked = false
        // Der Abruf selbst scheitert hier am fehlenden Schlüsselspeicher, sein Ergebnis muss trotzdem schon feststehen.
        kotlinx.coroutines.runBlocking { Sync.run(ctx) { assertNotNull(Settings(ctx).error(c)); asked = true } }
        assertTrue(asked); assertFalse(Sync.running.value)
    }

    @Test fun fehlerBleibtSichtbar() {
        val c = db.addConnection(Provider.TIBBER, "", ""); val m = db.addMeter(Kind.STROM, "S", "kWh", 1.0, c, "x")
        Sync.syncConnection(ctx, db.connections().single(), db.meters()) { throw ProviderException("weg") }
        assertEquals("weg", Settings(ctx).error(c))
        Sync.syncConnection(ctx, db.connections().single(), db.meters()) {
            object : Source { override fun meters() = emptyList<RemoteMeter>(); override fun fetch(meterId: String, since: LocalDate) = Fetched(days = mapOf(LocalDate.now() to 3.0)) }
        }
        assertNull(Settings(ctx).error(c)); assertEquals(LocalDate.now(), db.lastDay(m))
    }

    @Test fun zahlen() {
        assertEquals(1234.56, parseNumber("1.234,56")!!, 1e-9); assertEquals(1234.5, parseNumber("1234.5")!!, 1e-9)
        assertEquals(6400.0, parseNumber("6.400", true)!!, 1e-9); assertEquals(6.4, parseNumber("6.400")!!, 1e-9); assertEquals(43.25, parseNumber("43.25", true)!!, 1e-9); assertEquals(0.125, parseNumber("0.125", true)!!, 1e-9)
        assertNull(parseNumber("abc")); assertNull(parseNumber("-3")); assertEquals("1234,567", plain(1234.567))
        assertEquals("120" to "Liter", amount(Kind.WASSER, .12))
    }

    /** Setzt eine Zeile in einzelne Wörter mit ihrer Lage um. */
    private fun row(text: String, h: Int, y: Int, x: Int = 100): List<Ocr.Word> {
        var l = x
        return text.split(' ').map { w -> val r = l + (w.length * h * .6).toInt(); Ocr.Word(w, l, y, r, y + h).also { l = r + h / 2 } }
    }

    @Test fun fotoErkennung() {
        // Acht Rollen ohne Komma, dazu Seriennummer und Einheit
        val water = row("00123456", 60, 200) + row("8SEN0112345678", 20, 50) + row("m³", 30, 300) + row("Qn 2,5", 15, 400)
        assertEquals(123.456, Ocr.pick(water, "m³", null).best!!, 1e-9)
        assertEquals(123.456, Ocr.pick(water, "m³", 120.0).best!!, 1e-9)
        assertEquals(12.345, Ocr.pick(row("00012345", 60, 200), "m³", null).best!!, 1e-9)
        assertEquals(14523.7, Ocr.pick(row("14523,7 kWh", 40, 200) + row("1.8.0", 20, 200, 20), "kWh", 14400.0).best!!, 1e-9)
        assertEquals(14523.0, Ocr.pick(row("O 1 4 5 2 3", 40, 200), "kWh", 14400.0).best!!, 1e-9)
        assertTrue(Ocr.pick(row("Wasserzähler", 40, 200), "m³", null).choices.isEmpty())
    }

    @Test fun fotoNimmtNichtDieZaehlernummer() {
        // Nummer größer gedruckt als die Anzeige, mit und ohne Beschriftung
        for (nr in listOf("Zähler-Nr. 40123456", "Nr. 4012345", "1 ESY 1160 0123", "40123456")) {
            val e = row(nr, 50, 50) + row("1.8.0 014523 kWh", 40, 300) + row("10000 Imp/kWh 230 V 50 Hz 2019", 18, 500)
            assertEquals(nr, 14523.0, Ocr.pick(e, "kWh", null).best!!, 1e-9)
            assertEquals(nr, 14523.0, Ocr.pick(e, "kWh", 14100.0).best!!, 1e-9)
        }
        val gas = row("Nr. 40123456", 60, 50) + row("0 9 5 5 5 4 1 1", 60, 300) + row("m³", 40, 420)
        assertEquals(9555.411, Ocr.pick(gas, "m³", null).best!!, 1e-9)
        assertEquals(9555.411, Ocr.pick(gas, "m³", 9478.0).best!!, 1e-9)
        // Nur die Nummer im Bild: nichts übernehmen, höchstens zur Auswahl anbieten
        assertNull(Ocr.pick(row("Nr. 40123456", 60, 50), "kWh", null).best)
        assertNull(Ocr.pick(row("40123456", 60, 50), "kWh", null, framed = true).best)
        assertEquals(listOf(40123456.0), Ocr.pick(row("40123456", 60, 50), "kWh", null).choices)
        // Passt eine kleinere Zahl zum letzten Stand, gewinnt sie
        assertEquals(812.0, Ocr.pick(row("4711", 60, 50) + row("0812", 40, 300), "kWh", 790.0).best!!, 1e-9)
    }

    private val day = LocalDate.of(2026, 12, 20)
    /** 1 kWh je Stunde an fünf Tagen davor, heute [today] kWh je Stunde bis 14 Uhr. */
    private fun strom(today: Double): Long {
        val m = db.addMeter(Kind.STROM, "S", "kWh", 1.0)
        for (d in 1L..5L) db.putUsage(m, "H", (0 until 24).associate { day.minusDays(d).startSec() + it * 3600L to 1.0 })
        db.putUsage(m, "H", (0 until 14).associate { day.startSec() + it * 3600L to today })
        db.putUsage(m, "D", mapOf(day.toEpochDay() to 14 * today))
        return m
    }
    private fun preise() = db.putPrices((0 until 24).map { Slot(day.startSec() + it * 3600L, 3600, if (it < 8) .05 else if (it < 16) .10 else .20) })

    @Test fun ampelNachUhrzeit() {
        strom(1.0); preise(); val n = NowCalc.load(ctx, day.atTime(14, 30))!!
        assertEquals(Level.GUT, n.level); assertEquals(14.0, n.used!!, 1e-9); assertEquals(14.0, n.usual!!, 1e-9); assertEquals(14, n.until)
        assertEquals(.10, n.price!!, 1e-9); assertEquals(Level.MITTEL, n.priceLevel); assertFalse(n.dynamic)
    }
    @Test fun ampelGelbUndRot() {
        val m = strom(1.2); assertEquals(Level.MITTEL, NowCalc.load(ctx, day.atTime(14, 30))!!.level)
        db.putUsage(m, "H", (0 until 14).associate { day.startSec() + it * 3600L to 1.5 })
        NowCalc.load(ctx, day.atTime(14, 30))!!.let { assertEquals(Level.SCHLECHT, it.level); assertEquals("Zu viel verbraucht", it.title); assertTrue(it.reason!!.startsWith("50 % mehr")) }
    }
    @Test fun ampelOhneVorgeschichte() {
        val m = db.addMeter(Kind.STROM, "S", "kWh", 1.0); db.putUsage(m, "H", mapOf(day.startSec() to 1.0))
        assertNull(NowCalc.load(ctx, day.atTime(14, 30))!!.level); db.deleteMeter(m); assertNull(NowCalc.load(ctx, day.atTime(14, 30)))
    }
    @Test fun teuerZaehltNurMitDynamischemTarif() {
        val m = strom(1.0); preise(); val at = day.atTime(18, 10)
        Settings(ctx).setLive(m, 3000.0, System.currentTimeMillis() / 1000)
        assertEquals(Level.GUT, NowCalc.load(ctx, at)!!.level)
        Settings(ctx).setOwnDynamic(.15, 0.0, day)
        NowCalc.load(ctx, at)!!.let {
            assertEquals(Level.MITTEL, it.level); assertEquals(Level.SCHLECHT, it.priceLevel)
            assertEquals(.20 * 1.19 + .15, it.price!!, 1e-9); assertEquals(3 * (.20 * 1.19 + .15), it.perHour!!, 1e-9)
        }
    }
    @Test fun dynamischeKosten() {
        strom(1.0); preise(); val s = Settings(ctx); s.setPrice(Kind.STROM, Price(.30, 0.0))
        fun cost() = Stats.summary(ctx, Kind.STROM, Period.TAG, day, day.atTime(15, 0)).cost
        assertEquals(4.2, cost()!!, 1e-9)
        s.setOwnDynamic(.15, 0.0, day); assertEquals((8 * .05 + 6 * .10) * 1.19 + 14 * .15, cost()!!, 1e-9)
        s.setPrice(Kind.STROM, Price(.30, 0.0)); s.setOwnDynamic(.15, 0.0, day.plusDays(1)); assertEquals(4.2, cost()!!, 1e-9)
    }
    @Test fun tarifWechseltZumStichtag() {
        val m = db.addMeter(Kind.WASSER, "W", "m³", 1.0); val s = Settings(ctx)
        val a = LocalDate.of(2026, 12, 31); db.putUsage(m, "D", mapOf(a.toEpochDay() to 1.0, a.toEpochDay() + 1 to 1.0))
        s.setTariff(Tariffs.byId("wasser_wohnung")!!)
        fun cost(d: LocalDate, p: Period = Period.TAG) = Stats.summary(ctx, Kind.WASSER, p, d, LocalDate.of(2027, 1, 10).atTime(9, 0)).cost!!
        assertEquals(3.968, cost(a), 1e-9); assertEquals(4.074, cost(a.plusDays(1)), 1e-9); assertEquals(3.968 + 4.074, cost(a, Period.WOCHE), 1e-9)
        s.setPrice(Kind.WASSER, Price(5.0, 0.0)); assertNull(s.tariff(Kind.WASSER)); assertEquals(5.0, cost(a), 1e-9)
    }
    @Test fun dynamischerTarifMerktSichDenAltenPreis() {
        val s = Settings(ctx); val d = LocalDate.of(2026, 12, 26)
        s.setTariff(Tariffs.byId("strom_bsw_24")!!, d); assertEquals(.355, s.price(Kind.STROM, d).perUnit, 1e-9)
        s.boerse = false; s.setTariff(Tariffs.byId("dyn_tibber")!!, d)
        assertTrue(s.boerse && s.isDynamic(d) && !s.isDynamic(d.minusDays(1)))
        assertEquals(.355, s.price(Kind.STROM, d.minusDays(1)).perUnit, 1e-9); assertEquals(12.5, s.base(Kind.STROM, d.minusDays(1)), 1e-9)
        assertEquals(5.99 + 69.7 / 12, s.base(Kind.STROM, d), 1e-9)
        // Berlin: 14,846 ct und 14,291 ct netto fester Teil, dazu der Aufschlag von Tibber
        assertEquals((14.846 * 1.19 + 2.15) / 100, s.surcharge(d), 1e-9); assertEquals((14.291 * 1.19 + 2.49) / 100, s.surcharge(d.plusDays(6)), 1e-9)
        s.setTariff(Tariffs.byId("dyn_ostrom")!!, d.plusDays(3)); assertEquals(d, s.dynamicSince)
        s.setTariff(Tariffs.byId("strom_grund")!!, d); assertNull(s.dynamicSince)
        assertEquals(.4244, s.price(Kind.STROM, LocalDate.of(2027, 2, 1)).perUnit, 1e-9); assertEquals(.3793, s.price(Kind.STROM, LocalDate.of(2027, 1, 31)).perUnit, 1e-9)
    }
    @Test fun tarifListe() {
        assertEquals(Tariffs.all.size, Tariffs.all.map { it.id }.toSet().size)
        for (t in Tariffs.all) {
            assertEquals(t.id, t.steps.sortedBy { it.from }, t.steps); assertTrue(t.id, t.steps.all { it.from.dayOfMonth == 1 })
            assertTrue(t.id, t.steps.all { it.perUnit in (if (t.kind == Kind.WASSER) 1.0..10.0 else .05..1.0) })
        }
        for (k in Kind.entries) assertTrue(Tariffs.all.any { it.kind == k })
    }
    @Test fun preisstufen() {
        val d = (1..24).map { it / 100.0 }
        assertEquals(Level.GUT, priceLevel(.01, d)); assertEquals(Level.MITTEL, priceLevel(.12, d)); assertEquals(Level.SCHLECHT, priceLevel(.24, d))
        assertEquals(Level.MITTEL, priceLevel(.10, listOf(.10, .105, .11)))
        assertEquals(3600L, cheapest(mapOf(0L to .3, 3600L to -.1, 7200L to .0, 10800L to .2))!!.first)
    }
    @Test fun viertelstundenErsetzenStunden() {
        db.putPrices(listOf(Slot(0, 3600, .1), Slot(3600, 3600, .2))); db.putPrices((0 until 4).map { Slot(it * 900L, 900, .3) })
        assertEquals(5, db.prices(0, 7200).size); assertEquals(.3, hourly(db.prices(0, 3600)).getValue(0), 1e-9)
    }
    @Test fun alteDatenbankBekommtPreise() {
        val f = ctx.getDatabasePath("energie.db").apply { parentFile!!.mkdirs() }
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(f, null).use { it.execSQL("CREATE TABLE meters(id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, name TEXT NOT NULL, unit TEXT NOT NULL, factor REAL NOT NULL, connection_id INTEGER, remote_id TEXT)"); it.execSQL("CREATE TABLE connections(id INTEGER PRIMARY KEY AUTOINCREMENT, provider TEXT NOT NULL, label TEXT NOT NULL, secret TEXT NOT NULL)"); it.execSQL("CREATE TABLE readings(id INTEGER PRIMARY KEY AUTOINCREMENT, meter_id INTEGER NOT NULL, ts INTEGER NOT NULL, value REAL NOT NULL)"); it.version = 1 }
        db.putPrices(listOf(Slot(0, 900, .1))); assertEquals(.1, db.lastPrice()!!.eur, 1e-9)
    }

    @Test fun achse() {
        assertEquals(listOf(0.0, 5.0, 10.0, 15.0), ticks(12.4)); assertTrue(ticks(0.0).size == 2)
        for (i in 1..500) ticks(i * .37).let { assertTrue(it.last() >= i * .37 - 1e-9 && it.size in 2..5) }
    }
}
