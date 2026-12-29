package de.onemultimedia.oneenergie

import android.content.Context
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Börsenpreis in Euro je kWh, ohne Steuern und Aufschläge, gültig ab [ts] für [secs] Sekunden. */
data class Slot(val ts: Long, val secs: Long, val eur: Double)

enum class Level { GUT, MITTEL, SCHLECHT }

/**
 * Day-Ahead-Preise für Deutschland und Luxemburg. Die Preise für morgen gibt es ab etwa 13 Uhr.
 * Hauptquelle ist Energy-Charts (Daten: Bundesnetzagentur | SMARD.de, CC BY 4.0), Ersatz ist aWATTar.
 * Antwortet eine Quelle nicht innerhalb von [seconds], geht es ohne sie weiter.
 */
class Boerse(
    private val charts: HttpUrl = "https://api.energy-charts.info/price".toHttpUrl(),
    private val awattar: HttpUrl = "https://api.awattar.de/v1/marketdata".toHttpUrl(),
    seconds: Long = 10
) {
    private val client: OkHttpClient = http.newBuilder().callTimeout(seconds, TimeUnit.SECONDS).build()

    fun fetch(from: LocalDate, to: LocalDate): List<Slot> {
        val a = try { energyCharts(from, to) } catch (e: ProviderException) { emptyList() }
        return a.ifEmpty { awattar(from, to) }
    }

    private fun energyCharts(from: LocalDate, to: LocalDate): List<Slot> = parsing("Energy-Charts") {
        val u = charts.newBuilder().addQueryParameter("bzn", "DE-LU").addQueryParameter("start", "$from").addQueryParameter("end", "$to").build()
        val o = JSONObject(call(Request.Builder().url(u).build(), "Energy-Charts", client))
        val t = o.getJSONArray("unix_seconds"); val p = o.getJSONArray("price")
        val points = (0 until minOf(t.length(), p.length())).filter { !p.isNull(it) }.map { t.getLong(it) to p.getDouble(it) / 1000 }.sortedBy { it.first }
        points.mapIndexed { i, (ts, v) ->
            // Bis September 2025 galt ein Preis eine Stunde, seitdem eine Viertelstunde.
            val gap = (points.getOrNull(i + 1)?.first ?: Long.MAX_VALUE).minus(ts).takeIf { it <= 3600 } ?: points.getOrNull(i - 1)?.let { ts - it.first } ?: 3600
            Slot(ts, gap.coerceIn(900, 3600), v)
        }
    }

    private fun awattar(from: LocalDate, to: LocalDate): List<Slot> = parsing("aWATTar") {
        val u = awattar.newBuilder().addQueryParameter("start", "${from.startSec() * 1000}").addQueryParameter("end", "${to.plusDays(1).startSec() * 1000}").build()
        JSONObject(call(Request.Builder().url(u).build(), "aWATTar", client)).getJSONArray("data").objects().map {
            val s = it.getLong("start_timestamp") / 1000
            Slot(s, it.getLong("end_timestamp") / 1000 - s, it.getDouble("marketprice") / 1000)
        }
    }

    companion object {
        /** Holt nur, was fehlt, damit die kostenlosen Dienste nicht unnötig gefragt werden. */
        fun update(ctx: Context, now: LocalDateTime = LocalDateTime.now(), source: Boerse = Boerse()) {
            val db = Db.get(ctx); val s = Settings(ctx); val today = now.toLocalDate()
            if (!s.boerse || db.meters().none { it.kind == Kind.STROM }) return
            val have = db.lastPrice()?.let { (it.ts + it.secs - 1).toDate() }
            if (have != null && have >= (if (now.hour >= 13) today.plusDays(1) else today)) return
            val sec = System.currentTimeMillis() / 1000
            // Fehlen nur die Preise für morgen, reicht eine Nachfrage alle 30 Minuten.
            if (sec - s.boerseTried in 0 until if (have != null && have >= today) 1800 else 60) return
            s.boerseTried = sec
            try {
                db.putPrices(source.fetch(maxOf(have ?: today, today.minusDays(60)), today.plusDays(1)))
                s.boerseError = null
            } catch (e: ProviderException) { s.boerseError = "Börsenpreise: ${e.message}" }
        }
    }
}

/** Mittlerer Preis je Stunde, Schlüssel ist der Stundenbeginn. */
fun hourly(slots: List<Slot>): Map<Long, Double> =
    slots.groupBy { it.ts - Math.floorMod(it.ts, 3600L) }.mapValues { (_, l) -> l.sumOf { it.eur * it.secs } / l.sumOf { it.secs } }

/**
 * Drittel des Tages: günstig, normal, teuer.
 * Liegen alle Preise eines Tages eng beieinander, lohnt sich Verschieben nicht und alles gilt als normal.
 */
fun priceLevel(v: Double, day: Collection<Double>): Level {
    if (day.size < 3) return Level.MITTEL
    val s = day.sorted()
    if (s.last() - s.first() < .02) return Level.MITTEL
    return when { v <= s[(s.size - 1) / 3] -> Level.GUT; v >= s[s.size - 1 - (s.size - 1) / 3] -> Level.SCHLECHT; else -> Level.MITTEL }
}

/** Die zusammenhängenden Stunden mit dem kleinsten Mittelpreis. */
fun cheapest(hours: Map<Long, Double>, count: Int = 2): Pair<Long, Double>? =
    hours.keys.mapNotNull { h -> (0 until count).map { hours[h + it * 3600L] ?: return@mapNotNull null }.let { h to it.average() } }.minByOrNull { it.second }
