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
        assertNull(parseNumber("abc")); assertNull(parseNumber("-3")); assertEquals("1234,567", plain(1234.567))
        assertEquals("120" to "Liter", amount(Kind.WASSER, .12))
    }

    @Test fun fotoErkennung() {
        // Acht Rollen ohne Komma, dazu Seriennummer und Einheit
        val water = listOf("00123456" to 60, "8SEN0112345678" to 20, "m³" to 30, "Qn 2,5" to 15)
        assertEquals(123.456, Ocr.pick(water, "m³", null)!!, 1e-9)
        assertEquals(123.456, Ocr.pick(water, "m³", 120.0)!!, 1e-9)
        assertEquals(14523.7, Ocr.pick(listOf("14523,7 kWh" to 40, "1.8.0" to 20), "kWh", 14400.0)!!, 1e-9)
        assertEquals(14523.0, Ocr.pick(listOf("0 1 4 5 2 3" to 40), "kWh", 14400.0)!!, 1e-9)
        assertNull(Ocr.pick(listOf("Wasserzähler" to 40), "m³", null))
    }

    @Test fun achse() {
        assertEquals(listOf(0.0, 5.0, 10.0, 15.0), ticks(12.4)); assertTrue(ticks(0.0).size == 2)
        for (i in 1..500) ticks(i * .37).let { assertTrue(it.last() >= i * .37 - 1e-9 && it.size in 2..5) }
    }
}
