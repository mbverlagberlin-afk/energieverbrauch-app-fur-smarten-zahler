package de.onemultimedia.oneenergie

import android.content.Context
import okhttp3.Request
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.TimeUnit

/**
 * Monatsmittel der Lufttemperatur je Bundesland vom Deutschen Wetterdienst.
 * Abgerufen werden immer die Dateien für ganz Deutschland, die Wohnung oder das Bundesland erfährt der Dienst nicht.
 */
object Weather {
    /** Name in der App und Spalte in den Dateien des Wetterdienstes. */
    val regions = listOf(
        "Baden-Württemberg" to "Baden-Wuerttemberg", "Bayern" to "Bayern", "Berlin" to "Brandenburg/Berlin", "Brandenburg" to "Brandenburg", "Bremen" to "Niedersachsen/Hamburg/Bremen",
        "Hamburg" to "Niedersachsen/Hamburg/Bremen", "Hessen" to "Hessen", "Mecklenburg-Vorpommern" to "Mecklenburg-Vorpommern", "Niedersachsen" to "Niedersachsen",
        "Nordrhein-Westfalen" to "Nordrhein-Westfalen", "Rheinland-Pfalz" to "Rheinland-Pfalz", "Saarland" to "Saarland", "Sachsen" to "Sachsen", "Sachsen-Anhalt" to "Sachsen-Anhalt",
        "Schleswig-Holstein" to "Schleswig-Holstein", "Thüringen" to "Thueringen"
    )
    internal var url = "https://opendata.dwd.de/climate_environment/CDC/regional_averages_DE/monthly/air_temperature_mean/"
    private val client by lazy { http.newBuilder().callTimeout(15, TimeUnit.SECONDS).build() }
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("wetter", Context.MODE_PRIVATE)

    fun temperature(ctx: Context, region: String?, m: YearMonth): Double? =
        regions.firstOrNull { it.first == region }?.let { prefs(ctx).getString("$m|${it.second}", null)?.toDoubleOrNull() }

    /** Kopfzeile „Jahr;Monat;Land;…“, davor steht das Datum der Datei. Fehlende Werte sind -999. */
    internal fun parse(text: String, from: YearMonth): Map<String, Double> {
        val lines = text.lines(); val h = lines.indexOfFirst { it.startsWith("Jahr;") }.takeIf { it >= 0 } ?: return emptyMap()
        val names = lines[h].split(";").map { it.trim() }
        return buildMap {
            for (l in lines.drop(h + 1)) {
                val f = l.split(";").map { it.trim() }
                val m = try { YearMonth.of(f[0].toInt(), f[1].toInt()) } catch (e: Exception) { continue }
                if (m < from) continue
                for (i in 2 until minOf(f.size, names.size)) f[i].toDoubleOrNull()?.takeIf { it > -90 && names[i].isNotEmpty() }?.let { put("$m|${names[i]}", it) }
            }
        }
    }

    /** Höchstens alle zwölf Stunden und nur für Monate, die noch fehlen. */
    fun update(ctx: Context, today: LocalDate = LocalDate.now()) {
        if (Db.get(ctx).places().none { it.region != null }) return
        val p = prefs(ctx); val now = System.currentTimeMillis()
        if (now - p.getLong("versuch", 0) in 0 until 12 * 3600_000L) return
        val last = YearMonth.from(today).minusMonths(1); val from = last.minusMonths(23)
        val missing = (0L..23L).map { from.plusMonths(it) }.filter { !p.contains("$it|Deutschland") }.map { it.monthValue }.distinct()
        if (missing.isEmpty()) return
        val e = p.edit().putLong("versuch", now)
        try {
            for (m in missing) client.newCall(Request.Builder().url(url + "regional_averages_tm_%02d.txt".format(m)).build()).execute().use { a ->
                if (a.isSuccessful) parse(a.body?.string().orEmpty(), from).forEach { (k, v) -> e.putString(k, "$v") }
            }
        } catch (x: IOException) { /* Beim nächsten Abruf noch einmal. Die Statistik zeigt solange keine Temperatur. */ }
        e.apply(); Db.changed()
    }

    /** Nach der Wahl des Bundeslands sofort holen. */
    fun retry(ctx: Context) = prefs(ctx).edit().remove("versuch").apply()
}
