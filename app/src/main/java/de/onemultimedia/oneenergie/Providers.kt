package de.onemultimedia.oneenergie

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class ProviderException(message: String) : Exception(message)

/** Ein beim Anbieter gefundener Zähler. [kind] ist null, wenn der Anbieter die Art nicht verrät. */
data class RemoteMeter(val id: String, val name: String, val kind: Kind?, val unit: String)

/** Was der Zähler gerade meldet: Leistung in Watt und Zählerstand in der Einheit des Zählers. Was der Anbieter nicht liefert, ist null.
 * [mean]: Die Leistung ist aus dem Zählerstand gerechnet, mit Zeitraum. [silent]: Der Zähler sollte seine Leistung melden, tut es aber nicht. */
class Live(val ts: Long, val watt: Double?, val counter: Double?, val mean: Mean? = null, val silent: Boolean = false)

/** Mittlere Leistung in Watt zwischen zwei Zeitpunkten (Epochensekunden). */
data class Mean(val watt: Double, val from: Long, val to: Long)

/**
 * Mittlere Leistung aus Zählerständen in kWh, möglichst über die letzten zehn Minuten.
 * Springt der Zähler nur in groben Schritten, zählt die Zeit zwischen zwei Sprüngen. Über drei Stunden wäre es kein „jetzt“ mehr.
 * Der Wert bleibt stehen, bis neue Stände etwas anderes zeigen. Verstrichene Zeit ohne neue Stände senkt ihn nicht.
 */
internal fun meanWatt(points: List<Pair<Long, Double>>, now: Long): Mean? {
    val p = points.sortedBy { it.first }
    val steps = p.indices.filter { it > 0 && p[it].second > p[it - 1].second }.map { p[it] }
    val last = steps.lastOrNull() ?: return null
    val start = steps.lastOrNull { it.first <= last.first - 600 } ?: return null
    // Erst wenn gemeldete Stände belegen, dass der Zähler viel länger stillsteht als zuvor, ist es wirklich weniger.
    val end = p.last().first.takeIf { it - last.first > 2 * (last.first - start.first) } ?: last.first
    return if (end - start.first > 10_800 || now - last.first > 10_800) null else Mean((last.second - start.second) * 3_600_000 / (end - start.first), start.first, end)
}

/** Ergebnis eines Abrufs. Verbrauch in der Einheit des Zählers, noch ohne Faktor. */
class Fetched(
    val hours: Map<Long, Double> = emptyMap(),
    val days: Map<LocalDate, Double> = emptyMap(),
    val counter: Pair<Long, Double>? = null,
    val live: Live? = null
)

interface Source {
    fun meters(): List<RemoteMeter>
    fun fetch(meterId: String, since: LocalDate): Fetched
    /** Aktueller Stand ohne Verlauf. Null, wenn der Anbieter nichts davon liefert. */
    fun live(meterId: String): Live? = null
}

fun sourceFor(p: Provider, secret: JSONObject): Source = when (p) {
    Provider.INEXOGY -> Inexogy(secret.getString("user"), secret.getString("password"))
    Provider.TIBBER -> Tibber(secret.getString("token"))
    Provider.POWERFOX -> Powerfox(secret.getString("user"), secret.getString("password"))
    Provider.HOMEASSISTANT -> HomeAssistant(secret.getString("url"), secret.getString("token"))
    Provider.MANUELL -> error("kein Anbieter")
}

internal val http: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

internal fun call(req: Request, service: String, client: OkHttpClient = http): String {
    try {
        client.newCall(req).execute().use { r ->
            val body = r.body?.string().orEmpty()
            when {
                r.code == 401 || r.code == 403 -> throw ProviderException("$service hat die Anmeldung abgelehnt. Bitte Zugangsdaten prüfen.")
                r.code == 429 -> throw ProviderException("$service bremst gerade wegen zu vieler Abfragen. Die App versucht es später wieder.")
                !r.isSuccessful -> throw ProviderException("$service meldet Fehler ${r.code}.")
            }
            return body
        }
    } catch (e: IOException) {
        throw ProviderException("$service ist gerade nicht erreichbar.")
    }
}

internal inline fun <T> parsing(service: String, block: () -> T): T = try { block() } catch (e: JSONException) {
    throw ProviderException("$service hat eine unerwartete Antwort geschickt.")
}

internal fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun JSONObject.number(k: String): Double? = if (has(k) && !isNull(k)) optDouble(k).takeIf { it.isFinite() } else null
private fun Map<Long, Double>.byDay(): Map<LocalDate, Double> =
    entries.groupBy { it.key.toDate() }.mapValues { (_, e) -> e.sumOf { it.value } }

/** inexogy, früher Discovergy. Energie kommt in 10⁻¹⁰ kWh, Leistung in mW, Gasvolumen in Litern. */
class Inexogy(user: String, password: String, private val base: HttpUrl = "https://api.inexogy.com/public/v1/".toHttpUrl()) : Source {
    private val auth = Credentials.basic(user, password, Charsets.UTF_8)
    private val name = "Inexogy"

    private fun get(path: String, vararg q: Pair<String, String>): String {
        val u = base.newBuilder().addPathSegment(path).apply { q.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        return call(Request.Builder().url(u).header("Authorization", auth).build(), name)
    }

    private fun raw() = parsing(name) { JSONArray(get("meters")).objects() }

    override fun meters() = parsing(name) {
        raw().mapNotNull { m ->
            val serial = m.optString("fullSerialNumber").ifEmpty { m.optString("serialNumber") }
            when (m.optString("measurementType")) {
                "ELECTRICITY" -> RemoteMeter(m.getString("meterId"), "Stromzähler $serial", Kind.STROM, "kWh")
                "GAS" -> RemoteMeter(m.getString("meterId"), "Gaszähler $serial", Kind.HEIZUNG, "m³")
                else -> null
            }
        }
    }

    override fun fetch(meterId: String, since: LocalDate): Fetched = parsing(name) {
        val meter = raw().firstOrNull { it.getString("meterId") == meterId } ?: throw ProviderException("Der Zähler ist im Inexogy-Konto nicht mehr vorhanden.")
        val gas = meter.optString("measurementType") == "GAS"
        val field = if (gas) "volume" else "energy"
        val scale = if (gas) 1e3 else 1e10
        val now = System.currentTimeMillis()
        val start = since.startSec()
        // Zwei Stunden Vorlauf, damit auch die erste Stunde einen Ausgangswert hat.
        var from = maxOf((start - 7200) * 1000, meter.optLong("firstMeasurementTime", 0))
        val points = sortedMapOf<Long, Double>()
        while (from < now) {
            val to = minOf(from + 30L * 86_400_000, now)
            val a = JSONArray(get("readings", "meterId" to meterId, "from" to "$from", "to" to "$to", "fields" to field, "resolution" to "one_hour"))
            for (r in a.objects()) r.getJSONObject("values").number(field)?.let { points[r.getLong("time") / 1000] = it / scale }
            from = to
        }
        val last = JSONObject(get("last_reading", "meterId" to meterId))
        val ts = last.getLong("time") / 1000
        val v = last.getJSONObject("values")
        // Der jüngste Stand ergänzt die laufende Stunde.
        if (points.isEmpty() || ts > points.lastKey()) v.number(field)?.let { points[ts] = it / scale }
        val hours = spreadHours(points.toList()).filterKeys { it >= start }
        Fetched(hours, hours.byDay(), live = live(meterId, ts, v))
    }

    override fun live(meterId: String) = parsing(name) {
        val last = JSONObject(get("last_reading", "meterId" to meterId))
        live(meterId, last.getLong("time") / 1000, last.getJSONObject("values"))
    }

    /** Fragt höchstens einmal in der Minute, die Übersicht erneuert sich viel öfter. */
    private fun recentWatt(meterId: String): Mean? {
        val now = System.currentTimeMillis()
        means["$base$meterId"]?.takeIf { now - it.first < 60_000 }?.let { return it.second }
        if (now < (quiet["$base$meterId"] ?: 0)) throw ProviderException("Inexogy macht eine Pause.")
        val mean = try {
            val a = JSONArray(get("readings", "meterId" to meterId, "from" to "${now - 7 * 3_600_000}", "to" to "$now", "fields" to "energy", "resolution" to "three_minutes"))
            meanWatt(a.objects().mapNotNull { r -> r.getJSONObject("values").number("energy")?.let { r.getLong("time") / 1000 to it / 1e10 } }, now / 1000)
        } catch (e: JSONException) { null }
        // Nach einer Störung nicht alle 15 Sekunden nachfragen, sonst bremst Inexogy erst recht.
        catch (e: ProviderException) { quiet["$base$meterId"] = now + 120_000; throw e }
        means["$base$meterId"] = now to mean
        return mean
    }

    private companion object { val means = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Mean?>>(); val quiet = java.util.concurrent.ConcurrentHashMap<String, Long>() }

    /** Gaszähler melden zusätzlich umgerechnete Energie, auf dem Zähler steht aber das Volumen. */
    private fun live(meterId: String, ts: Long, v: JSONObject): Live {
        val volume = v.number("volume")
        val watt = v.number("power")?.let { it / 1000 }
        // Manche Zähler melden keine Leistung oder dauerhaft 0, obwohl der Zählerstand steigt.
        if (volume == null && (watt == null || kotlin.math.abs(watt) < 1)) {
            val counter = v.number("energy")?.let { it / 1e10 }
            // Eine Störung beim Abruf sagt nichts über den Verbrauch, der letzte Wert bleibt dann stehen.
            val mean = try { recentWatt(meterId) } catch (e: ProviderException) { return Live(ts, null, counter) }
            return Live(ts, mean?.watt, counter, mean, silent = mean == null)
        }
        return if (volume != null) Live(ts, null, volume / 1e3) else Live(ts, watt, v.number("energy")?.let { it / 1e10 })
    }
}

class Tibber(private val token: String, private val url: HttpUrl = "https://api.tibber.com/v1-beta/gql".toHttpUrl()) : Source {
    private val name = "Tibber"

    private fun query(q: String): JSONObject = parsing(name) {
        val body = JSONObject().put("query", q).toString().toRequestBody("application/json".toMediaType())
        val r = JSONObject(call(Request.Builder().url(url).header("Authorization", "Bearer $token").post(body).build(), name))
        r.optJSONArray("errors")?.optJSONObject(0)?.let { throw ProviderException("Tibber: ${it.optString("message")}") }
        r.getJSONObject("data").getJSONObject("viewer")
    }

    override fun meters() = parsing(name) {
        query("{viewer{homes{id appNickname address{address1}}}}").getJSONArray("homes").objects().map { h ->
            val n = if (h.isNull("appNickname")) "" else h.optString("appNickname")
            RemoteMeter(h.getString("id"), n.ifBlank { h.optJSONObject("address")?.optString("address1").orEmpty().ifBlank { "Zuhause" } }, Kind.STROM, "kWh")
        }
    }

    override fun fetch(meterId: String, since: LocalDate): Fetched = parsing(name) {
        val days = (LocalDate.now().toEpochDay() - since.toEpochDay() + 1).coerceIn(2, 730)
        val hoursBack = (days * 24).coerceAtMost(744)
        val id = JSONObject.quote(meterId)
        val h = query("{viewer{home(id:$id){d:consumption(resolution:DAILY,last:$days){nodes{from consumption}} h:consumption(resolution:HOURLY,last:$hoursBack){nodes{from consumption}}}}}")
            .getJSONObject("home")
        fun nodes(k: String) = h.optJSONObject(k)?.optJSONArray("nodes")?.objects().orEmpty()
            .mapNotNull { n -> n.number("consumption")?.let { OffsetDateTime.parse(n.getString("from")) to it } }
        val hours = nodes("h").associate { (t, v) -> t.toEpochSecond() to v }
        val daily = nodes("d").associate { (t, v) -> t.toLocalDate() to v }
        // Der älteste Tag der Stundenliste kann angeschnitten sein.
        val fromHours = hours.byDay().let { m -> m - setOfNotNull(m.keys.minOrNull()) }
        Fetched(hours, fromHours + daily)
    }
}

/** Powerfox (poweropti). Strom und Gas liefern Tageswerte, Wasser und Wärme nur den aktuellen Zählerstand. */
class Powerfox(user: String, password: String, private val base: HttpUrl = "https://backend.powerfox.energy/api/2.0/my/".toHttpUrl()) : Source {
    private val auth = Credentials.basic(user, password, Charsets.UTF_8)
    private val name = "Powerfox"

    private fun get(path: String, vararg q: Pair<String, String>): String {
        val u = base.newBuilder().addPathSegments(path).apply { q.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val body = call(Request.Builder().url(u).header("Authorization", auth).build(), name)
        // Powerfox verpackt manche Fehler in eine Antwort mit Status 200.
        if (body.startsWith("{") && JSONObject(body).optInt("StatusCode", 0) >= 400)
            throw ProviderException("Powerfox gibt für diesen Zähler keine Daten frei.")
        return body
    }

    override fun meters() = parsing(name) {
        JSONArray(get("all/devices")).objects().mapNotNull { d ->
            val id = d.getString("DeviceId")
            val n = d.optString("Name")
            when (d.optInt("Division", -1)) {
                0 -> RemoteMeter("S:$id", n.ifBlank { "Stromzähler" }, Kind.STROM, "kWh")
                1, 2, 5 -> RemoteMeter("W:$id", n.ifBlank { "Wasserzähler" }, Kind.WASSER, "m³")
                3 -> RemoteMeter("H:$id", n.ifBlank { "Wärmezähler" }, Kind.HEIZUNG, "kWh")
                4 -> RemoteMeter("G:$id", n.ifBlank { "Gaszähler" }, Kind.HEIZUNG, "kWh")
                else -> null
            }
        }
    }

    override fun fetch(meterId: String, since: LocalDate): Fetched = parsing(name) {
        val type = meterId.substringBefore(':'); val id = meterId.substringAfter(':')
        if (type == "W" || type == "H") {
            val l = live(meterId)
            return@parsing Fetched(counter = l?.counter?.let { l.ts to it }, live = l)
        }
        fun report(vararg q: Pair<String, String>): Map<Long, Double> {
            val r = JSONObject(get("$id/report", *q))
            val section = r.optJSONObject(if (type == "G") "Gas" else "Consumption") ?: return emptyMap()
            return section.optJSONArray("ReportValues")?.objects().orEmpty().mapNotNull { e ->
                e.number(if (type == "G") "ConsumptionKWh" else "Delta")?.let { e.getLong("Timestamp") to it }
            }.toMap()
        }
        val today = LocalDate.now()
        val days = HashMap<LocalDate, Double>()
        var m = since.withDayOfMonth(1)
        while (m <= today) {
            days += report("year" to "${m.year}", "month" to "${m.monthValue}").byDay()
            m = m.plusMonths(1)
        }
        val hours = listOf(today.minusDays(1), today).flatMap { d ->
            report("year" to "${d.year}", "month" to "${d.monthValue}", "day" to "${d.dayOfMonth}").toList()
        }.toMap()
        Fetched(hours, days.filterKeys { it <= today }, live = live(meterId))
    }

    override fun live(meterId: String): Live? = parsing(name) {
        val type = meterId.substringBefore(':')
        if (type == "G") return@parsing null
        val c = JSONObject(get("${meterId.substringAfter(':')}/current", "unit" to "kwh"))
        Live(c.getLong("Timestamp"), c.number("Watt"), when (type) {
            "S" -> c.number("A_Plus")
            "H" -> c.number("KiloWattHour")
            else -> listOfNotNull(c.number("CubicMeterCold"), c.number("CubicMeterWarm")).takeIf { it.isNotEmpty() }?.sum()
        })
    }
}

/** Home Assistant über die WebSocket-Schnittstelle; nutzt die Langzeitstatistik des Energie-Dashboards. */
class HomeAssistant(url: String, private val token: String) : Source {
    private val name = "Home Assistant"
    private val base = (if ("://" in url) url else "http://$url").trim().trimEnd('/').toHttpUrlOrNull()
        ?: throw ProviderException("Die Adresse von Home Assistant ist ungültig.")

    /** Mit [event] kommt nicht die Bestätigung zurück, sondern die erste Meldung des Abos. */
    private fun command(cmd: JSONObject, event: Boolean = false): Any {
        val q = LinkedBlockingQueue<Any>()
        val ws = http.newWebSocket(Request.Builder().url(base.newBuilder().addPathSegments("api/websocket").build()).build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) { q.put(text) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { q.put(ProviderException("Home Assistant ist gerade nicht erreichbar.")) }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { q.put(ProviderException("Home Assistant hat die Verbindung beendet.")) }
        })
        try {
            while (true) {
                val m = when (val x = q.poll(if (event) 15 else 60, TimeUnit.SECONDS)) {
                    null -> throw ProviderException("Home Assistant antwortet nicht.")
                    is Exception -> throw x
                    else -> JSONObject(x as String)
                }
                when (m.optString("type")) {
                    "auth_required" -> ws.send(JSONObject().put("type", "auth").put("access_token", token).toString())
                    "auth_invalid" -> throw ProviderException("Home Assistant hat den Zugangstoken abgelehnt.")
                    "auth_ok" -> ws.send(cmd.put("id", 1).toString())
                    "result" -> {
                        if (!m.optBoolean("success")) throw ProviderException("Home Assistant: ${m.optJSONObject("error")?.optString("message")}")
                        if (!event) return m.get("result")
                    }
                    "event" -> return m.get("event")
                }
            }
        } finally { ws.cancel() }
    }

    override fun meters() = parsing(name) {
        (command(JSONObject().put("type", "recorder/list_statistic_ids").put("statistic_type", "sum")) as JSONArray).objects().mapNotNull { s ->
            val id = s.getString("statistic_id")
            val n = if (s.isNull("name")) id else s.optString("name", id)
            when (s.optString("unit_class")) {
                "energy" -> RemoteMeter(id, n, null, "kWh")
                "volume" -> RemoteMeter(id, n, null, "m³")
                else -> null
            }
        }
    }

    private fun stats(id: String, from: LocalDate, period: String) = stats(id, from.atStartOfDay(zone).toEpochSecond(), period)

    private fun stats(id: String, from: Long, period: String): Map<Long, Double> {
        val r = command(
            JSONObject().put("type", "recorder/statistics_during_period").put("start_time", java.time.Instant.ofEpochSecond(from).atZone(zone).toOffsetDateTime().toString())
                .put("statistic_ids", JSONArray().put(id)).put("period", period).put("types", JSONArray().put("change"))
                .put("units", JSONObject().put("energy", "kWh").put("volume", "m³"))
        ) as JSONObject
        return r.optJSONArray(id)?.objects().orEmpty().mapNotNull { e -> e.number("change")?.let { e.getLong("start") / 1000 to maxOf(it, 0.0) } }.toMap()
    }

    override fun fetch(meterId: String, since: LocalDate): Fetched = parsing(name) {
        val hours = stats(meterId, maxOf(since, LocalDate.now().minusDays(60)), "hour")
        Fetched(hours, stats(meterId, since, "day").byDay() + hours.byDay())
    }

    override fun live(meterId: String): Live? {
        val p = power(meterId)
        // Manche Sensoren sind nicht lesbar, die Leistung soll dann trotzdem kommen.
        val c = try { counter(meterId) } catch (e: ProviderException) { null }
        return if (p == null && c == null) null else Live(if (c != null) System.currentTimeMillis() / 1000 else p!!.second, p?.first, c)
    }

    /** Der Sensorwert von genau jetzt. Statistiken mit Doppelpunkt im Namen haben keinen Sensor. */
    private fun counter(id: String): Double? = parsing(name) {
        if (':' in id) return@parsing null
        val e = command(JSONObject().put("type", "subscribe_entities").put("entity_ids", JSONArray().put(id)), event = true) as JSONObject
        val s = e.optJSONObject("a")?.optJSONObject(id) ?: return@parsing null
        val v = s.optString("s").toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@parsing null
        when (s.optJSONObject("a")?.optString("unit_of_measurement")) {
            "kWh", "m³" -> v
            "Wh", "L" -> v / 1000
            "MWh" -> v * 1000
            else -> null
        }
    }

    /** Aus den Fünf-Minuten-Werten: mittlere Leistung der letzten abgeschlossenen Viertelstunde. */
    private fun power(meterId: String): Pair<Double, Long>? = parsing(name) {
        val now = System.currentTimeMillis() / 1000
        val v = stats(meterId, now - 1800, "5minute").filterKeys { it + 300 <= now }.toSortedMap().entries.toList().takeLast(3)
        if (v.isEmpty()) null else v.sumOf { it.value } * 3_600_000 / (v.size * 300) to v.last().key + 300
    }
}
