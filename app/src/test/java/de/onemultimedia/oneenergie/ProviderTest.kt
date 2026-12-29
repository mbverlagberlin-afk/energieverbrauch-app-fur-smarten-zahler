package de.onemultimedia.oneenergie

import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Antwortformate stammen aus den Testdaten von pydiscovergy, python-powerfox, pyTibber und Home Assistant. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ProviderTest {
    private val server = MockWebServer()
    private val today = LocalDate.now()
    private val seen = java.util.Collections.synchronizedList(mutableListOf<RecordedRequest>())
    @After fun stop() = server.shutdown()

    private fun serve(f: (RecordedRequest) -> MockResponse) {
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { seen += request; return f(request) } }
        server.start()
    }
    private fun json(s: Any) = MockResponse().setHeader("Content-Type", "application/json").setBody(s.toString())

    /** Zähler läuft gleichmäßig mit 1 kWh je Stunde. */
    @Test fun inexogy() {
        val first = today.minusDays(70).startSec() * 1000
        fun counter(ms: Long) = 173123071191000 + (ms - first) * 10_000_000_000 / 3_600_000
        serve { r ->
            val u = r.requestUrl!!
            when (u.encodedPath) {
                "/public/v1/meters" -> json("""[{"meterId":"abc","serialNumber":"1","fullSerialNumber":"1ESY1","type":"EASYMETER","measurementType":"ELECTRICITY","firstMeasurementTime":$first},
                    {"meterId":"gas","fullSerialNumber":"7X","measurementType":"GAS"},{"meterId":"x","measurementType":"SONST"}]""")
                "/public/v1/readings" -> {
                    val from = u.queryParameter("from")!!.toLong(); val to = u.queryParameter("to")!!.toLong()
                    assertTrue(from >= first && to - from <= 30L * 86_400_000)
                    assertEquals("one_hour", u.queryParameter("resolution"))
                    json(JSONArray().apply {
                        var t = (from + 3_599_999) / 3_600_000 * 3_600_000
                        while (t < to) { put(JSONObject().put("time", t).put("values", JSONObject().put("energy", counter(t)))); t += 3_600_000 }
                    })
                }
                "/public/v1/last_reading" -> System.currentTimeMillis().let { json("""{"time":$it,"values":{"power":685190,"energyOut":11500000000,"energy":${counter(it)}}}""") }
                else -> MockResponse().setResponseCode(404)
            }
        }
        val s = Inexogy("a@b.de", "geheim", server.url("/public/v1/"))
        assertEquals(listOf(Kind.STROM, Kind.HEIZUNG), s.meters().map { it.kind })
        val f = s.fetch("abc", today.minusDays(300))
        assertEquals(24.0, f.days.getValue(today.minusDays(1)), 1e-6)
        assertEquals(24.0, f.days.getValue(today.minusDays(35)), 1e-6)
        assertEquals((System.currentTimeMillis() / 1000 - today.startSec()) / 3600.0, f.days.getValue(today), 0.02)
        assertEquals(1.0, f.hours.getValue(today.minusDays(1).startSec()), 1e-6)
        assertEquals(685.19, f.live!!.watt!!, 1e-6)
        s.live("abc")!!.let { assertEquals(685.19, it.watt!!, 1e-6); assertEquals(counter(System.currentTimeMillis()) / 1e10, it.counter!!, 0.01) }
        assertTrue(seen.all { it.getHeader("Authorization") == "Basic YUBiLmRlOmdlaGVpbQ==" })
        // Kurzer Folgeabruf: auch der erste Tag ist vollständig.
        assertEquals(24.0, s.fetch("abc", today.minusDays(3)).days.getValue(today.minusDays(3)), 1e-6)
    }

    /** Der Zähler meldet dauerhaft 0 W, der Zählerstand steigt aber. */
    @Test fun inexogyOhneLeistung() {
        val now = System.currentTimeMillis(); var moving = true
        serve { r ->
            val u = r.requestUrl!!
            if (u.encodedPath.endsWith("last_reading")) json("""{"time":$now,"values":{"power":0,"energy":50000000000}}""")
            else {
                assertEquals("three_minutes", u.queryParameter("resolution"))
                json(JSONArray().apply { for (i in 140 downTo 0) put(JSONObject().put("time", now - i * 180_000L).put("values", JSONObject().put("energy", 50000000000 - if (moving) i * 200_000_000L else 0))) })
            }
        }
        val s = Inexogy("a", "b", server.url("/v1/"))
        s.live("a")!!.let { assertEquals(400.0, it.watt!!, .5); assertNotNull(it.mean) }
        s.live("a"); assertEquals(1, seen.count { it.path!!.contains("readings") })
        moving = false
        s.live("b")!!.let { assertNull(it.watt); assertTrue(it.silent); assertEquals(5.0, it.counter!!, 1e-9) }
    }

    @Test fun leistungAusZaehlerstand() {
        // Zähler springt nur in ganzen kWh, alle 90 Minuten
        val grob = (0..140).map { it * 180L to Math.floor(it * 180 / 5400.0) }
        assertEquals(1000 / 1.5, meanWatt(grob, 140 * 180L)!!.watt, 1.0)
        // Alle vier Stunden ein Sprung: zu grob für ein ehrliches „jetzt“
        assertNull(meanWatt((0..200).map { it * 180L to Math.floor(it * 180 / 14400.0) }, 36000))
        assertNull(meanWatt(emptyList(), 0))
        // 400 W, danach kommen eine Stunde lang keine neuen Stände: Der Wert darf nicht sinken.
        val fein = (0..40).map { it * 180L to it * .02 }
        for (spaeter in longArrayOf(0, 600, 1800, 3600)) meanWatt(fein, 7200 + spaeter)!!.let { assertEquals(400.0, it.watt, 1e-6); assertEquals(7200L, it.to) }
        assertNull(meanWatt(fein, 7200 + 10_801L))
        // Meldet der Zähler aber wirklich eine Stunde Stillstand, ist es weniger.
        val still = fein + (1..20).map { 7200 + it * 180L to .8 }
        assertTrue(meanWatt(still, 10_800)!!.watt < 80)
        // Grobe Schritte: kurz nach und kurz vor dem nächsten Sprung derselbe Wert
        val stufe = (0..60).map { it * 180L to Math.floor(it * 180 / 1800.0) / 10 }
        for (n in 50..60) assertEquals(200.0, meanWatt(stufe.take(n + 1), n * 180L)!!.watt, 1e-6)
    }

    @Test fun falschesPasswort() {
        serve { MockResponse().setResponseCode(401) }
        val e = assertThrows(ProviderException::class.java) { Inexogy("a", "b", server.url("/")).meters() }
        assertTrue(e.message!!.contains("Zugangsdaten"))
    }

    @Test fun unerwarteteAntwort() {
        serve { MockResponse().setBody("<html>Wartung</html>") }
        assertThrows(ProviderException::class.java) { Inexogy("a", "b", server.url("/")).meters() }
    }

    @Test fun tibber() {
        val y = today.minusDays(1)
        serve { r ->
            val q = JSONObject(r.body.readUtf8()).getString("query")
            if ("homes" in q) json("""{"data":{"viewer":{"homes":[{"id":"h1","appNickname":null,"address":{"address1":"Weg 1"}}]}}}""")
            else {
                val hrs = (0 until 24).joinToString(",") { """{"from":"${y.atTime(it, 0).atZone(zone).toOffsetDateTime()}","consumption":0.5}""" }
                val t = """{"from":"${today.atStartOfDay(zone).toOffsetDateTime()}","consumption":0.7}"""
                json("""{"data":{"viewer":{"home":{"d":{"nodes":[{"from":"${y.atStartOfDay(zone).toOffsetDateTime()}","consumption":12.3},{"from":"${today.atStartOfDay(zone).toOffsetDateTime()}","consumption":null}]},"h":{"nodes":[$hrs,$t]}}}}}""")
            }
        }
        val s = Tibber("tok", server.url("/v1-beta/gql"))
        assertEquals("Weg 1", s.meters().single().name)
        val f = s.fetch("h1", today.minusDays(10))
        assertEquals(12.3, f.days.getValue(y), 1e-9)
        assertEquals(0.7, f.days.getValue(today), 1e-9)
        assertEquals("Bearer tok", seen.first().getHeader("Authorization"))
    }

    @Test fun tibberFehler() {
        serve { json("""{"errors":[{"message":"invalid token"}],"data":null}""") }
        assertThrows(ProviderException::class.java) { Tibber("x", server.url("/")).meters() }
    }

    @Test fun powerfox() {
        serve { r ->
            val u = r.requestUrl!!
            fun rv(ts: Long, d: Double) = """{"Consumption":{"ReportValues":[{"DeviceId":"p","Timestamp":$ts,"Delta":$d}]},"FeedIn":{"ReportValues":[{"Timestamp":$ts,"Delta":99}]}}"""
            when (u.encodedPath) {
                "/api/2.0/my/all/devices" -> json("""[{"DeviceId":"p","Name":"Wohnung","MainDevice":true,"Division":0},{"DeviceId":"w","Division":1},{"DeviceId":"h","Division":3}]""")
                "/api/2.0/my/p/report" -> LocalDate.of(u.queryParameter("year")!!.toInt(), u.queryParameter("month")!!.toInt(), u.queryParameter("day")?.toInt() ?: 1).let { json(rv(it.startSec() + 3600, if (u.queryParameter("day") == null) 8.5 else .4)) }
                "/api/2.0/my/p/current" -> json("""{"Outdated":false,"Watt":111,"Timestamp":1703069331,"A_Plus":1111.111,"A_Minus":111.111}""")
                "/api/2.0/my/w/current" -> json("""{"Outdated":false,"CubicMeterCold":1111.111,"CubicMeterWarm":0,"Timestamp":1703069107}""")
                "/api/2.0/my/h/current" -> json("""{"StatusCode":412,"ReasonPhrase":"Precondition Failed"}""")
                else -> MockResponse().setResponseCode(404)
            }
        }
        val s = Powerfox("a", "b", server.url("/api/2.0/my/"))
        assertEquals(listOf(Kind.STROM, Kind.WASSER, Kind.HEIZUNG), s.meters().map { it.kind })
        val f = s.fetch("S:p", today.minusMonths(2))
        assertEquals(3, f.days.size); assertEquals(8.5, f.days.getValue(today.withDayOfMonth(1)), 1e-9)
        assertEquals(111.0, f.live!!.watt!!, 0.0); assertEquals(1111.111, f.live!!.counter!!, 1e-9)
        assertEquals(1111.111, s.live("W:w")!!.counter!!, 1e-9)
        assertEquals(1111.111, s.fetch("W:w", today).counter!!.second, 1e-9)
        assertThrows(ProviderException::class.java) { s.fetch("H:h", today) }
    }

    @Test fun boerse() {
        val t = today.startSec(); var down = false
        serve { r ->
            val u = r.requestUrl!!
            if (u.encodedPath == "/price") {
                assertEquals("DE-LU", u.queryParameter("bzn"))
                if (down) MockResponse().setResponseCode(500) else json("""{"license_info":"","unix_seconds":[$t,${t + 900},${t + 1800}],"price":[102.5,null,-3.0],"unit":"EUR / MWh","deprecated":false}""")
            } else json("""{"object":"list","data":[{"start_timestamp":${t * 1000},"end_timestamp":${(t + 3600) * 1000},"marketprice":88.0,"unit":"Eur/MWh"}]}""")
        }
        val b = Boerse(server.url("/price"), server.url("/v1/marketdata"))
        assertEquals(listOf(.1025, -.003), b.fetch(today, today).map { it.eur })
        down = true; assertEquals(listOf(Slot(t, 3600, .088)), b.fetch(today, today))
    }

    /** Eine Quelle, die nie antwortet, darf den Abruf nur kurz aufhalten. */
    @Test fun boerseHaengt() {
        val t = today.startSec(); val hang = MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE); var both = false
        serve { r ->
            if (r.requestUrl!!.encodedPath == "/price" || both) hang
            else json("""{"data":[{"start_timestamp":${t * 1000},"end_timestamp":${(t + 3600) * 1000},"marketprice":88.0}]}""")
        }
        val b = Boerse(server.url("/price"), server.url("/v1/marketdata"), 1); val start = System.nanoTime()
        assertEquals(listOf(Slot(t, 3600, .088)), b.fetch(today, today))
        both = true; assertThrows(ProviderException::class.java) { b.fetch(today, today) }
        assertTrue((System.nanoTime() - start) / 1e9 < 10)
    }

    @Test fun homeAssistant() {
        serve {
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send("""{"type":"auth_required"}""") }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val m = JSONObject(text)
                    webSocket.send(when (m.getString("type")) {
                        "auth" -> if (m.getString("access_token") == "gut") """{"type":"auth_ok"}""" else """{"type":"auth_invalid","message":"no"}"""
                        "subscribe_entities" -> { webSocket.send("""{"id":1,"type":"result","success":true,"result":null}"""); """{"id":1,"type":"event","event":{"a":{"sensor.gas":{"s":"8123456","a":{"unit_of_measurement":"L"},"lc":1.5}}}}""" }
                        "recorder/list_statistic_ids" -> """{"id":1,"type":"result","success":true,"result":[{"statistic_id":"sensor.gas","name":null,"unit_class":"volume"},{"statistic_id":"sensor.kosten","name":null,"unit_class":null}]}"""
                        else -> if (m.getString("period") == "5minute") {
                            // Drei abgeschlossene Abschnitte zu 0,05 kWh, der laufende zählt nicht
                            val b = System.currentTimeMillis() / 300_000 * 300_000
                            """{"id":1,"type":"result","success":true,"result":{"sensor.gas":[${(3 downTo 0).joinToString(",") { """{"start":${b - it * 300_000},"change":${if (it == 0) 9 else 0.05}}""" }}]}}"""
                        } else """{"id":1,"type":"result","success":true,"result":{"sensor.gas":[{"start":${today.startSec() * 1000},"end":0,"change":2.5}]}}"""
                    })
                }
            })
        }
        val url = "http://${server.hostName}:${server.port}"
        val s = HomeAssistant(url, "gut")
        assertEquals(listOf("sensor.gas"), s.meters().map { it.id })
        assertEquals(2.5, s.fetch("sensor.gas", today.minusDays(400)).days.getValue(today), 1e-9)
        s.live("sensor.gas")!!.let { assertEquals(600.0, it.watt!!, 1e-6); assertEquals(8123.456, it.counter!!, 1e-9) }
        assertThrows(ProviderException::class.java) { HomeAssistant(url, "falsch").meters() }
        assertThrows(ProviderException::class.java) { HomeAssistant("http://", "x") }
    }
}
