package de.onemultimedia.oneenergie

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.util.Random
import kotlin.math.cos
import kotlin.math.exp

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "de-w400dp-h860dp-xhdpi")
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val dir = File("build/bilder").apply { mkdirs() }
    private val home = Account.own
    /** Tests fragen nie die echte Webseite, sonst zählten sie dort als Einblendung. */
    @org.junit.Before fun offline() { Account.own = "http://127.0.0.1:9/"; Account.forgetOffer() }
    @After fun close() { Account.own = home; Account.forgetOffer(); Db.reset() }

    private fun seed() {
        val db = Db.get(ctx); val s = Settings(ctx); val r = Random(4); val today = LocalDate.now()
        val con = db.addConnection(Provider.INEXOGY, "Inexogy", "x")
        val m = db.addMeter(Kind.STROM, "Stromzähler 1ESY1160000000", "kWh", 1.0, con, "a")
        val hours = HashMap<Long, Double>(); val days = HashMap<Long, Double>()
        for (d in 0L..420L) {
            val day = today.minusDays(d); val w = 1 + .25 * cos((day.dayOfYear - 15) / 58.0)
            for (h in 0 until if (d == 0L) java.time.LocalTime.now().hour + 1 else 24) {
                val v = w * (.12 + .5 * exp(-(h - 19.0) * (h - 19) / 8) + .25 * exp(-(h - 8.0) * (h - 8) / 4)) * (.6 + r.nextDouble() * .8)
                hours[day.startSec() + h * 3600L] = v; days.merge(day.toEpochDay(), v, Double::plus)
            }
        }
        db.putUsage(m, "H", hours); db.putUsage(m, "D", days); s.setLive(db.meters().first(), Live(System.currentTimeMillis() / 1000, 342.0, 18452.731)); s.setSynced(con, null)
        val g = db.addMeter(Kind.HEIZUNG, "Gastherme", "m³", 10.3); val w = db.addMeter(Kind.WASSER, "Kaltwasser", "m³", 1.0)
        var gv = 8123.0; var wv = 512.3
        for (d in 420L downTo 0L step 14) {
            val day = today.minusDays(d); val t = if (d == 0L) System.currentTimeMillis() / 1000 else day.atTime(12, 0).atZone(zone).toEpochSecond()
            db.addReading(g, t, gv); db.addReading(w, t, wv)
            gv += 14 * (3.2 + 2.8 * cos((day.dayOfYear - 15) / 58.0)); wv += 14 * (.18 + r.nextDouble() * .08)
        }
        db.putPrices(prices(today) + prices(today.plusDays(1), .9)); s.setPrice(Kind.STROM, Price(.34, 12.0)); s.setPrice(Kind.HEIZUNG, Price(.11, 10.0)); s.setPrice(Kind.WASSER, Price(4.6, 5.0))
    }

    /** Typischer Tag: mittags billig, abends teuer. */
    private fun prices(d: LocalDate, f: Double = 1.0) = (0 until 96).map { q -> val h = q / 4.0
        Slot(d.startSec() + q * 900L, 900, f * (.09 + .05 * exp(-(h - 8) * (h - 8) / 4) + .11 * exp(-(h - 19) * (h - 19) / 6) - .08 * exp(-(h - 13) * (h - 13) / 5))) }

    @Test fun jetztKarte() {
        seed(); rule.setContent { AppTheme(false) { Root() } }
        await("18.452,731 kWh"); await("Börsenpreis jetzt"); await("Verbrauch jetzt"); await("Am günstigsten")
        // Ein Tipp wählt die Stunde in allen Zeilen: Verbrauch und Preis stehen zusammen da
        rule.onNodeWithContentDescription("Diagramm Strom").performScrollTo().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * .02f, height / 2f)) }
        await("0–1 Uhr"); await("ct/kWh, "); rule.onNodeWithText("Verbrauch und Kosten").performScrollTo(); shot("18_tag_auswahl")
        rule.onNodeWithText("Auswahl aufheben").performScrollTo().performClick(); await("Balken antippen")
        rule.onNodeWithText("Dynamischen Tarif eintragen", substring = true).performScrollTo().performClick(); await("Deine Tarife")
        rule.onNodeWithText("Deine Tarife").performScrollTo(); shot("10_tarife")
        rule.onNode(hasText("Strom") and hasText("Eigener Preis")).performScrollTo().performClick(); await("Strom: Tarif"); shot("12_strom_tarif")
        rule.onNodeWithText("Tibber Smart Dynamic").performScrollTo().performClick(); shot("13_strom_liste")
        rule.onNodeWithText("Tarif speichern").performScrollTo().performClick(); await("Deine Tarife")
        for ((k, t, n) in listOf(Triple("Heizung", "GASAG Grundversorgung bis", "14_heizung"), Triple("Wasser", "Kaltwasser mit Abwasser, Wohnung", "15_wasser"))) {
            rule.onNode(hasText(k) and hasText("Eigener Preis")).performScrollTo().performClick(); await("$k: Tarif")
            rule.onNodeWithText(t, substring = true).performScrollTo().performClick(); shot(n)
            rule.onNodeWithText("Tarif speichern").performScrollTo().performClick(); await("Deine Tarife")
        }
        rule.onNodeWithText("Deine Tarife").performScrollTo(); shot("16_tarife_neu")
        rule.onNode(hasText("Strom") and hasText("Tibber Smart Dynamic")).performClick(); await("Strom: Tarif")
        rule.onNodeWithText("Eigener dynamischer Tarif").performScrollTo().performClick(); rule.onNodeWithText("Tarif speichern").assertIsNotEnabled()
        rule.onNodeWithText("Aufschlag").performScrollTo().performClick().performTextInput("18,5"); rule.onNodeWithText("Tarif speichern").assertIsEnabled()
        rule.onNodeWithText("Tarif speichern").performScrollTo().performClick(); await("Deine Tarife")
        assertEquals(.185, Settings(ctx).surcharge(LocalDate.now()), 1e-9)
        rule.onNodeWithText("Übersicht").performClick(); await("Dein Strompreis jetzt"); shot("11_dynamisch")
    }

    private fun save(b: Bitmap, n: String) = File(dir, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    private fun shot(n: String) {
        rule.waitForIdle()
        val v = (rule.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as androidx.compose.ui.platform.ViewRootForTest).view.rootView
        rule.runOnUiThread { save(Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }, n) }
    }
    private fun await(t: String) = rule.waitUntil(10_000) { rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun hell() {
        seed(); rule.setContent { AppTheme(false) { Root() } }
        await("342 W"); shot("1_tag")
        rule.onNodeWithText("Monat").performClick(); await("Vormonat"); Thread.sleep(300); shot("2_monat")
        rule.onNodeWithText("Vorläufig bis zum Monatsende", substring = true).performScrollTo(); shot("19_prognose_monat")
        rule.onNodeWithText("Vergleiche den Betrag", substring = true).performScrollTo(); shot("17_prognose")
        rule.onNode(hasText("Strom") and hasClickAction()).performScrollTo().performClick(); await("Balken antippen"); shot("3_strom_monat")
        rule.onNodeWithText("Jahr").performClick(); await("Januar"); shot("4_strom_jahr")
        rule.onNodeWithText("Zähler").performClick(); await("Meine Zähler"); await("Kaltwasser"); shot("5_zaehler")
        rule.onNodeWithText("Kaltwasser").performClick(); await("m³ am"); shot("5_ablesen")
        rule.onNodeWithText("Zählerstand").performTextInput("3")
        await("getauscht"); rule.onNodeWithText("Speichern").assertIsNotEnabled()
        rule.onNodeWithText("Zählerstand").performTextReplacement("9999,5")
        rule.onNodeWithText("Speichern").assertIsEnabled().performClick(); await("9999,5 m³")
        rule.onNodeWithText("Mehr").performClick(); await("Smarte Zähler"); shot("6_einstellungen")
    }

    @Test fun dunkel() {
        seed(); rule.setContent { AppTheme(true) { Root() } }
        await("342 W"); rule.onNodeWithText("Woche").performClick(); await("KW"); Thread.sleep(300); shot("8_dunkel_woche")
        rule.onNode(hasText("Wasser") and hasClickAction()).performScrollTo().performClick(); await("Balken antippen"); shot("9_dunkel_wasser")
    }

    @Test fun kameraAusschnitt() {
        // Quer aufgenommenes Bild, im Rahmen steht nach dem Drehen die Markierung
        val up = Bitmap.createBitmap(900, 1600, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) }
        val f = frameIn(900f, 1600f)
        android.graphics.Canvas(up).drawRect(f.left, f.top, f.right, f.bottom, android.graphics.Paint().apply { color = android.graphics.Color.RED })
        val side = Bitmap.createBitmap(up, 0, 0, 900, 1600, android.graphics.Matrix().apply { postRotate(-90f) }, true)
        val cut = cutFrame(side, android.graphics.Rect(0, 0, side.width, side.height), 90)
        assertEquals(android.graphics.Color.RED, cut.getPixel(cut.width / 2, cut.height / 2))
        assertEquals(android.graphics.Color.RED, cut.getPixel(cut.width / 2, cut.height * 85 / 100))
        assertEquals(android.graphics.Color.BLACK, cut.getPixel(cut.width / 2, 2))
        assertTrue(cut.width > cut.height * 2.5)
    }

    @Test fun symbol() {
        val d = androidx.core.content.ContextCompat.getDrawable(ctx, R.mipmap.ic_launcher)!!
        val b = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888); d.setBounds(0, 0, 432, 432); d.draw(android.graphics.Canvas(b)); save(b, "symbol")
        val m = androidx.core.content.ContextCompat.getDrawable(ctx, R.drawable.ic_mono)!!
        val c = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888); c.eraseColor(0xFF12302B.toInt()); m.setBounds(0, 0, 432, 432); m.draw(android.graphics.Canvas(c)); save(c, "symbol_mono")
        assertEquals("Zählerheld", ctx.applicationInfo.loadLabel(ctx.packageManager).toString())
    }

    @Test fun nebenkosten() {
        seed(); rule.setContent { AppTheme(false) { Root() } }
        rule.onNodeWithText("Zuhause").performClick(); await("Nebenkosten"); rule.onNodeWithText("Nebenkosten").performClick(); await("Was ist teurer geworden?"); shot("20_nebenkosten_leer")
        rule.onNodeWithText("Abrechnung eintragen").performClick(); await("Dein Anteil")
        rule.onNodeWithText("Speichern").assertIsNotEnabled()
        rule.onAllNodesWithText("Verbrauch")[0].performScrollTo().performClick().performTextInput("12500"); await("Heizung: Bitte auch die Kosten")
        rule.onNodeWithText("Speichern").assertIsNotEnabled()
        rule.onNodeWithText("Heizung").performScrollTo().performClick().performTextInput("1.480,50"); shot("21_nebenkosten_form")
        rule.onNodeWithText("Vorauszahlungen zusammen").performScrollTo().performClick().performTextInput("1400")
        rule.onNodeWithText("Speichern").performScrollTo().assertIsEnabled().performClick(); await("Nachzahlung 80,50 €")
        val y = LocalDate.now().year - 1
        fun old(n: Int, f: Double) = Bill(LocalDate.of(y - n, 1, 1), LocalDate.of(y - n, 12, 31), mapOf(Post.HEIZUNG to Item(1250 * f, 13100.0), Post.WASSER to Item(168.0 * f, 62.0), Post.MUELL to Item(96.0), Post.VERSICHERUNG to Item(210 * f), Post.HAUSWART to Item(185.0)), 1900.0)
        val db = Db.get(ctx); db.putBill(old(1, 1.0)); db.putBill(old(2, .9))
        db.putBill(db.bills().first().let { it.copy(items = it.items + mapOf(Post.WASSER to Item(181.0, 64.0), Post.MUELL to Item(96.2), Post.VERSICHERUNG to Item(268.0), Post.HAUSWART to Item(172.0)), prepaid = 1900.0) })
        await("Teurer geworden"); await("Günstiger geworden"); shot("22_nebenkosten"); rule.onNodeWithText("Alle Jahre").performScrollTo(); shot("23_nebenkosten_jahre")
        rule.onNodeWithText("Abrechnung $y bearbeiten").performScrollTo().performClick(); await("Abrechnung löschen")
        rule.onNodeWithText("Abrechnung löschen").performScrollTo().performClick(); await("Abrechnung $y löschen?"); rule.onNodeWithText("Löschen").performClick()
        rule.waitUntil(10_000) { db.bills().size == 2 }
    }

    @Test fun konto() {
        val web = okhttp3.mockwebserver.MockWebServer(); web.start(); val api = Account.api
        fun answer(s: String) = web.enqueue(okhttp3.mockwebserver.MockResponse().setBody(s))
        Account.api = web.url("/v1").toString(); Account.seal = { "z$it" }; Account.open = { it.drop(1) }
        try {
            rule.setContent { AppTheme(false) { Root() } }
            fun await(t: String) = rule.waitUntil(10_000) { rule.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Zuhause").performClick(); await("Nebenkosten"); rule.onNodeWithText("Nebenkosten").performClick(); await("Zum Konto"); rule.onNodeWithText("Zum Konto").performScrollTo().performClick()
            await("Dein Zählerheld-Konto"); shot("24_konto_aus")
            rule.onNodeWithText("E-Mail").performTextInput("a@example.com"); rule.onNodeWithText("Passwort").performTextInput("geheimes-wort")
            rule.onNodeWithText("Konto anlegen").assertIsNotEnabled(); rule.onNodeWithText("Ich habe die Datenschutz", substring = true).performScrollTo().performClick()
            web.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(400).setBody("""{"code":"zhk","message":"Zu dieser E-Mail-Adresse gibt es schon ein Konto. Bitte melde dich an."}"""))
            rule.onNodeWithText("Konto anlegen").performScrollTo().assertIsEnabled().performClick(); await("gibt es schon ein Konto")
            assertTrue(web.takeRequest().let { it.path!!.endsWith("/register") && "\"privacy\":true" in it.body.readUtf8() })
            rule.onNodeWithText("Anmelden").performScrollTo().performClick(); await("Jetzt anmelden"); rule.onNodeWithText("Passwort").performTextClearance(); rule.onNodeWithText("E-Mail").performTextClearance()
            rule.onNodeWithText("E-Mail").performTextInput("a@example.com"); rule.onNodeWithText("Passwort").performTextInput("geheim"); shot("25_anmelden")
            answer("""{"token":"1.x","email":"a@example.com"}"""); answer("""{"bills":[],"credits":1,"plus":"27.12.2099","offer":null}""")
            rule.onNodeWithText("Jetzt anmelden").performScrollTo().performClick(); await("Noch 1 Auslesung frei"); await("Zählerheld Plus bis 27.12.2099"); shot("26_konto_an")
            assertTrue(Account.banner("""{"ad":1,"label":"Anzeige","title":"a","url":"https://example.com/","seite":"${Account.own}b"}""") == null && Account.banner("""{"ad":0,"label":"Eigenwerbung","title":"a","text":"b","button":"c","url":"https://oneberlinmedia.de/","seite":""}""") == null && Account.banner(null) == null)
            // Gebuchtes Firmenbanner: Bannerseite, Kennzeichnung und eine gezählte Einblendung
            val own = Account.own; Account.own = web.url("/").toString()
            try {
                while (web.takeRequest(1, java.util.concurrent.TimeUnit.SECONDS) != null) { }
                web.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                    override fun dispatch(r: okhttp3.mockwebserver.RecordedRequest) = okhttp3.mockwebserver.MockResponse().apply { when { r.path!!.endsWith("/hit") -> setBody("""{"ok":true}"""); r.path!!.endsWith("/banner") -> setBody("""{"banner":{"ad":7,"label":"Anzeige","title":"Bäckerei Muster","url":"${Account.own}?obs_click=7","seite":"${Account.own}b"}}"""); else -> setBody("""{"bills":[],"credits":1}""") } }
                }
                // Mit Plus keine Werbung und keine Anfrage, ohne Plus auch ohne Konto
                Account.forgetOffer(); assertTrue(runBlocking { Account.offer(ctx) } == null && web.takeRequest(1, java.util.concurrent.TimeUnit.SECONDS) == null)
                Settings(ctx).accountPlus = ""; Db.changed()
                rule.waitUntil(5000) { rule.onAllNodesWithContentDescription("Bäckerei Muster").fetchSemanticsNodes().isNotEmpty() }; rule.onNodeWithContentDescription("Bäckerei Muster").performScrollTo(); page("hoehe:172"); await("Anzeige"); shot("27_konto_anzeige")
                val seen = generateSequence { web.takeRequest(1, java.util.concurrent.TimeUnit.SECONDS) }.filter { it.path!!.endsWith("/hit") }.toList()
                assertTrue(seen.size == 1 && seen[0].body.readUtf8().let { "\"id\":7" in it && "\"kind\":\"view\"" in it } && seen[0].getHeader("X-Zaehlerheld-Token") == null)
            } finally { Account.own = own }
            rule.onNodeWithText("Abrechnung hinzufügen").performScrollTo().performClick(); await("PDF oder Fotos wählen")
        } finally { web.shutdown(); Account.api = api; Account.seal = Vault::seal; Account.open = Vault::open }
    }

    /** Meldung der Bannerseite, wie sie im Browserfenster ankommt. */
    private fun title(v: android.view.View, t: String): Boolean {
        if (v is android.webkit.WebView) { org.robolectric.Shadows.shadowOf(v).webChromeClient!!.onReceivedTitle(v, t); return true }
        return v is android.view.ViewGroup && (0 until v.childCount).any { title(v.getChildAt(it), t) }
    }
    private fun page(t: String) = rule.runOnUiThread { assertTrue(title(rule.activity.window.decorView, t)) }

    /** Werbung erscheint auch ohne Konto auf der Übersicht. */
    @Test fun anzeigeOhneKonto() {
        seed(); val web = okhttp3.mockwebserver.MockWebServer(); web.start(); Account.own = web.url("/").toString()
        web.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = okhttp3.mockwebserver.MockResponse().apply {
                setBody("""{"banner":{"ad":9,"label":"Eigenwerbung","title":"Banner","url":"${Account.own}?zhk_klick=9","seite":"${Account.own}b"},"fenster":{"ad":8,"title":"Popup","url":"${Account.own}?zhk_klick=8","seite":"${Account.own}p","art":"popup","nach":1,"pause":1440}}""")
            }
        }
        try {
            rule.setContent { AppTheme(false) { Root() } }
            rule.waitUntil(10_000) { rule.onAllNodesWithContentDescription("Banner").fetchSemanticsNodes().isNotEmpty() }
            // Beschriftung und Höhe erst, wenn die Bannerseite da ist
            assertTrue(rule.onAllNodesWithText("Eigenwerbung").fetchSemanticsNodes().isEmpty())
            page("hoehe:172"); await("Eigenwerbung"); shot("28_start_anzeige")
            // Popup: kommt nach einer Sekunde, schließt sich selbst und erscheint an dem Tag nicht noch einmal
            val o = org.json.JSONObject("""{"ad":8,"title":"Popup","url":"${Account.own}?k=8","seite":"${Account.own}p","art":"popup","nach":1,"pause":1440}"""); val seen = ArrayList<Int>()
            fun open() = rule.runOnUiThread { org.robolectric.shadows.ShadowDialog.reset(); AdView.window(rule.activity, o, {}, seen::add); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3)); org.robolectric.shadows.ShadowDialog.getLatestDialog() }
            ctx.getSharedPreferences("werbefenster", 0).edit().clear().commit()
            var d = open()!!; assertTrue(d.isShowing && seen.isEmpty())
            rule.runOnUiThread { title(d.window!!.decorView, "hoehe:640"); title(d.window!!.decorView, "zu:1") }
            assertTrue(!d.isShowing && seen == listOf(8)); assertTrue(open() == null)
        } finally { web.shutdown() }
    }

    private fun tap(t: String) { rule.onNodeWithText(t).performScrollTo().performClick() }

    /** Temperaturen wie vom Wetterdienst, das Jahr davor etwas kälter. */
    private fun weather() { val e = ctx.getSharedPreferences("wetter", 0).edit(); val last = java.time.YearMonth.now().minusMonths(1)
        for (i in 0L..23L) { val m = last.minusMonths(i); e.putString("$m|Brandenburg/Berlin", "%.1f".format(java.util.Locale.US, 10 - 10 * cos((m.monthValue - 1) / 1.91) - if (i > 11) .8 else .0)); e.putString("$m|Deutschland", "1") }
        e.commit() }
    private fun longer() { val db = Db.get(ctx); val m = db.meters().first { it.type == Type.GAS }; val first = db.readings(m.id).first(); var v = first.value; var d = first.ts.toDate()
        repeat(28) { v -= 14 * 1.08 * (3.2 + 2.8 * cos((d.dayOfYear - 15) / 58.0)); d = d.minusDays(14); if (v > 0) db.addReading(m.id, d.atTime(12, 0).atZone(zone).toEpochSecond(), v) } }

    private fun plus() { Settings(ctx).setAccount("z1.x", "a@example.com"); Settings(ctx).accountPlus = "31.12.2099" }

    @Test fun ohnePlus() {
        seed(); longer(); rule.setContent { AppTheme(false) { Root() } }
        rule.onNodeWithText("Statistik").performClick(); await("Mit dem Vorjahr vergleichen"); await("Auf einen Blick"); shot("70_statistik_ohne_plus")
        assertTrue(rule.onAllNodesWithText("Kosten nach Jahren").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText("Zuhause").performClick(); tap("Wohnung und Verträge"); await("Weitere Wohnungen und Verträge"); shot("71_wohnung_ohne_plus")
        assertTrue(rule.onAllNodesWithText("Weitere Wohnung anlegen").fetchSemanticsNodes().isEmpty() && rule.onAllNodesWithText("Vertrag hinzufügen").fetchSemanticsNodes().isEmpty())
        // Einmal eingetragene Verträge bleiben ohne Plus sichtbar, mit Plus geht alles auf.
        Db.get(ctx).putContract(Contract(place = Place.HOME, branch = Branch.MIETE, name = "Hausverwaltung Muster", monthly = 780.0, number = "", cancelBy = null)); Db.changed(); await("Hausverwaltung Muster")
        plus(); Db.changed(); await("Vertrag hinzufügen"); await("Weitere Wohnung anlegen")
        Settings(ctx).accountPlus = LocalDate.now().format(de("dd.MM.yyyy")); assertTrue(Settings(ctx).plus)
        Settings(ctx).accountPlus = LocalDate.now().minusDays(1).format(de("dd.MM.yyyy")); assertTrue(!Settings(ctx).plus)
        plus(); Settings(ctx).setAccount(null, null); assertTrue(!Settings(ctx).plus)
    }

    @Test fun statistik() {
        seed(); plus(); longer(); rule.setContent { AppTheme(false) { Root() } }
        rule.onNodeWithText("Statistik").performClick(); await("Kosten nach Jahren"); await("Auf einen Blick"); shot("40_statistik_strom"); tap("Angaben ergänzen"); await("Wohnung und Verträge"); rule.onNodeWithContentDescription("Zurück").performClick(); await("Kosten nach Jahren")
        tap("Heizung"); await("Bundesland wählen"); shot("41_statistik_ohne_ort")
        Db.get(ctx).putPlace(Place(Place.HOME, "Altbauwohnung", 72.0, "Berlin", 2)); weather(); Db.changed(); await("Außentemperatur, Berlin"); shot("42_statistik_heizung")
        rule.onNodeWithContentDescription("Diagramm Verlauf Heizung").performScrollTo().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * .6f, height / 2f)) }
        await("als ein Jahr davor"); shot("43_statistik_auswahl"); rule.onNodeWithText("Auswahl aufheben").performScrollTo().performClick(); await("Monat antippen")
        await("Je Quadratmeter im Jahr"); rule.onNodeWithText("Je Quadratmeter im Jahr").performScrollTo(); shot("44_statistik_jahre"); rule.onNodeWithText("Strom").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick); await("Üblich für deinen Haushalt"); rule.onNodeWithText("Stromspiegel", substring = true).performScrollTo(); shot("45_statistik_einordnung")
    }

    @Test fun aussehenUndWohnung() {
        seed(); plus(); longer(); weather(); Db.get(ctx).putPlace(Place(Place.HOME, "Altbauwohnung", 72.0, "Berlin")); rule.setContent { AppTheme { Root() } }
        rule.onNodeWithText("Mehr").performClick(); await("Aussehen"); tap("Aussehen"); await("Beere"); shot("50_aussehen")
        rule.onNodeWithText("Dunkel").performClick(); rule.onNodeWithText("Beere").performClick(); rule.waitUntil(5000) { Settings(ctx).colors == Colors.BEERE && Settings(ctx).mode == Mode.DUNKEL }; shot("51_aussehen_beere_dunkel")
        rule.onNodeWithText("Statistik").performClick(); await("Kosten nach Jahren"); tap("Heizung"); await("Außentemperatur, Berlin"); shot("52_statistik_beere_dunkel")
        for ((o, m, n) in listOf(Triple(Colors.SONNE, Mode.HELL, "53_sonne"), Triple(Colors.MEER, Mode.HELL, "54_meer"), Triple(Colors.MEER, Mode.DUNKEL, "55_meer_dunkel"))) { Settings(ctx).colors = o; Settings(ctx).mode = m; rule.onNodeWithText("Übersicht").performClick(); await("Verbrauch jetzt"); rule.onNodeWithText("Monat").performClick(); await("Vormonat"); shot(n) }
        Settings(ctx).colors = Colors.ORIGINAL; Settings(ctx).mode = Mode.HELL
        rule.onNodeWithText("Altbauwohnung").performClick(); await("Vertrag hinzufügen"); rule.onNodeWithText("Vertrag hinzufügen").performScrollTo().performClick(); await("Neuer Vertrag")
        rule.onNodeWithText("Internet").performScrollTo().performClick(); rule.onNodeWithText("Anbieter").performTextInput("Beispielnetz"); rule.onNodeWithText("Kosten im Monat", substring = true).performTextInput("39,99"); shot("56_vertrag"); rule.onNodeWithText("Speichern").performScrollTo().performClick(); await("39,99 € im Monat")
        Db.get(ctx).putContract(Contract(place = Place.HOME, branch = Branch.MIETE, name = "Hausverwaltung Muster", monthly = 780.0, number = "4711", cancelBy = null)); Db.get(ctx).putContract(Contract(place = Place.HOME, branch = Branch.STROM, name = "Stadtstrom", monthly = 62.0, number = "", cancelBy = LocalDate.now().plusDays(20)))
        await("Kündigen bis"); shot("57_wohnung")
        rule.onNodeWithText("Weitere Wohnung anlegen").performScrollTo().performClick(); await("Neue Wohnung"); rule.onNodeWithText("Name").performTextInput("Gartenlaube"); tap("Eigenes Haus"); tap("3"); shot("58_neue_wohnung"); rule.onNodeWithText("Speichern").performScrollTo().performClick(); await("gehören immer zur gewählten")
        rule.waitUntil(5000) { Db.get(ctx).place().name == "Gartenlaube" }
        rule.onNodeWithText("Übersicht").performClick(); await("Womit möchtest du anfangen?"); rule.onNodeWithText("Gartenlaube").performClick(); await("Wohnung und Verträge"); rule.onNodeWithText("Altbauwohnung").performClick(); await("Verbrauch jetzt")
    }

    @Test fun zaehlerarten() {
        seed(); rule.setContent { AppTheme(false) { Root() } }
        rule.onNodeWithText("Zähler").performClick(); await("Neuer Zähler"); rule.onNodeWithText("Neuer Zähler", substring = true).performScrollTo().performClick(); await("Fernwärme"); shot("60_zaehlerarten")
        rule.onNodeWithText("Öl").performScrollTo().performClick(); await("wie viel im Tank ist"); rule.onNodeWithText("Name").performScrollTo().performTextInput("Heizöltank"); shot("61_oel"); rule.onNodeWithText("Anlegen").performScrollTo().performClick()
        await("Vorrat"); rule.onNodeWithText("Vorrat").performTextInput("1500"); rule.onNodeWithText("Speichern").performScrollTo().performClick(); await("1500 Liter"); rule.onNodeWithText("Vorrat").performTextInput("2500"); await("Ich habe aufgefüllt"); rule.onNodeWithText("Speichern").assertIsNotEnabled()
        val db = Db.get(ctx); db.addMeter(Kind.WASSER, "Beet und Rasen", "m³", 1.0, type = Type.GARTEN, credit = 2.2).let { g -> val t = LocalDate.now(); db.putUsage(g, "D", (1L..20L).associate { t.minusDays(it).toEpochDay() to .12 }) }
        rule.onNodeWithText("Übersicht").performClick(); await("Verbrauch jetzt"); rule.onNodeWithText("Jahr").performClick(); rule.onNode(hasText("Wasser") and hasClickAction()).performScrollTo().performClick(); await("Deine Zähler"); rule.onNodeWithText("Deine Zähler").performScrollTo(); shot("62_anteile")
        rule.onNodeWithText("Zähler").performClick(); await("Beet und Rasen"); rule.onNodeWithText("Beet und Rasen").performScrollTo(); shot("63_zaehlerliste"); tap("Beet und Rasen"); await("Keine Zählernummer"); rule.onNodeWithContentDescription("Zähler bearbeiten").performClick(); await("Abwasserpreis"); shot("64_zaehler_bearbeiten")
    }

    @Test fun zuhause() {
        seed(); plus(); rule.setContent { AppTheme(false) { Root() } }
        rule.onNodeWithText("Zuhause").performClick(); await("Räume"); shot("32_zuhause")
        tap("Tarife und Abschlag"); await("Dein Abschlag"); tap("Abschlag eintragen"); rule.onAllNodesWithText("Strom").onLast().performClick().performTextInput("10"); tap("Abschlag speichern")
        await("zu niedrig"); rule.onNodeWithText("Abschlag ändern").performScrollTo(); shot("33_abschlag")
        rule.onNodeWithContentDescription("Zurück").performScrollTo().performClick(); await("Aktivitäten")
        tap("Räume"); await("Raum anlegen"); rule.onNodeWithText("Raum anlegen", substring = true).performClick(); tap("Bad"); tap("Kaltwasser"); tap("Raum speichern"); await("1 Zähler")
        assertEquals(1, Db.get(ctx).meters().count { it.room == Db.get(ctx).rooms().single().uid })
        rule.onNodeWithContentDescription("Zurück").performClick(); await("Aktivitäten")
        tap("Wohnung und Verträge"); await("Vertrag hinzufügen"); rule.onNodeWithContentDescription("Wohnung bearbeiten").performClick(); await("Personen"); tap("2"); shot("34_haushalt"); tap("Speichern"); await("2 Personen"); assertEquals(2, Db.get(ctx).place().people)
        Db.get(ctx).putPlace(Place("0f0f0f0f-0000-4000-8000-000000000001", "Laube")); rule.onNodeWithContentDescription("Zurück").performClick(); await("Laube"); shot("34_zwei_wohnungen"); tap("Laube"); await("Zähler nach Räumen ordnen"); tap("Mein Zuhause"); await("1 Raum")
        rule.onNodeWithText("Zähler").performClick(); await("Ohne Raum"); shot("35_zaehler_raeume")
    }

    @Test fun aktivitaet() {
        seed(); rule.setContent { AppTheme(false) { Root() } }
        rule.onNodeWithText("Zuhause").performClick(); await("Aktivitäten"); tap("Aktivitäten"); await("Aktivität starten"); tap("Aktivität starten")
        await("Kaltwasser"); rule.onNodeWithText("Jetzt starten").assertIsNotEnabled()
        await("18452,731") // smarter Zähler trägt seinen frischen Stand selbst ein
        rule.onNodeWithText("Duschen").performScrollTo().performClick()
        rule.onNodeWithText("Kaltwasser").performScrollTo().performClick().performTextInput("600"); shot("36_aktivitaet_start"); tap("Jetzt starten")
        await("Duschen läuft"); tap("Beenden"); await("Am Anfang: 600 m³")
        rule.onNodeWithText("Fertig").performScrollTo(); rule.onNodeWithText("Kaltwasser").performScrollTo().performClick().performTextInput("599"); rule.onNodeWithText("Fertig").assertIsNotEnabled()
        rule.onNodeWithText("Kaltwasser").performTextReplacement("600,05"); tap("Fertig"); await("Verlauf"); await("50 Liter"); await("0,23 €"); shot("37_aktivitaet")
    }

    @Test fun mehr() {
        seed(); rule.setContent { AppTheme(false) { Root() } }
        rule.onNodeWithText("Mehr").performClick(); await("Ablese-Erinnerung"); shot("38_mehr")
        for ((row, text, name) in listOf(Triple("Daten sichern", "Sicherung speichern", "39_sicherung"), Triple("Aussehen", "Wie das Handy", "50_aussehen_hell"), Triple("Tipps zum Sparen", "Dauerläufer finden", "70_tipps"), Triple("Hilfe", "Neues Handy", "71_hilfe"), Triple("Ablese-Erinnerung", "Monatlich", "72_erinnerung"), Triple("Smarte Zähler", "Anbieter verbinden", "73_smart"))) {
            tap(row); await(text); shot(name); rule.onNodeWithContentDescription("Zurück").performScrollTo().performClick(); await("Ablese-Erinnerung")
        }
        // Von einer Unterseite führt der Reiter selbst zurück
        tap("Aussehen"); await("Wie das Handy"); tap("Dunkel"); rule.waitUntil(5000) { Settings(ctx).mode == Mode.DUNKEL }; rule.onNodeWithText("Mehr").performClick(); await("Ablese-Erinnerung")
    }

    @Test fun zaehlerBearbeiten() {
        seed(); rule.setContent { AppTheme(true) { Root() } }
        rule.onNodeWithText("Zähler").performClick(); await("Gastherme"); tap("Gastherme"); await("Keine Zählernummer")
        rule.onAllNodesWithText(LocalDate.now().format(de("d. MMM yyyy")))[0].performScrollTo().performClick(); await("An den Versorger gemeldet"); rule.onNodeWithText("Notiz").performTextInput("Winteranfang"); rule.onNodeWithText("An den Versorger gemeldet").performClick(); rule.onNodeWithText("Übernehmen").performClick(); await("Winteranfang · Gemeldet")
        rule.onNodeWithContentDescription("Zähler bearbeiten").performScrollTo().performClick(); await("Zähler ist ausgebaut"); rule.onNodeWithText("Zählernummer").performTextInput("4711"); tap("Zähler ist ausgebaut"); shot("47_zaehler_bearbeiten"); tap("Änderungen speichern"); await("Zählernummer 4711")
        rule.waitUntil(5000) { rule.onAllNodesWithText("Fotografieren").fetchSemanticsNodes().isEmpty() }; shot("46_zaehler_alt")
        rule.onNodeWithContentDescription("Zurück").performScrollTo().performClick(); await("Ausgebaut")
    }

    @Test fun leer() {
        rule.setContent { AppTheme(false) { Root() } }
        await("Womit"); shot("0_start")
        rule.onNodeWithText("Zähler von Hand ablesen").performClick(); await("Neuer Zähler")
    }

    @Test fun anmelden() {
        rule.setContent { AppTheme(false) { SettingsScreen() } }
        await("Inexogy (Discovergy)"); rule.onNodeWithText("Inexogy (Discovergy)").performClick(); await("Inexogy-Portal")
        rule.onNodeWithText("Verbinden").assertIsNotEnabled()
        rule.onNodeWithText("E-Mail").performClick().performTextInput("a@b.de"); rule.onNodeWithText("Passwort").performClick().performTextInput("geheim")
        rule.onNodeWithText("Verbinden").assertIsEnabled(); shot("7_verbinden")
        rule.onNodeWithContentDescription("Zurück").performClick(); await("Smarte Zähler")
    }

    @Test fun neuerGaszaehler() {
        rule.setContent { AppTheme(false) { ReadingScreen() } }
        await("Neuer Zähler"); rule.onNodeWithText("Neuer Zähler", substring = true).performClick(); await("Anlegen")
        rule.onNodeWithText("Gas").performClick(); await("Brennwert"); rule.onNodeWithText("Gas m³").assertExists()
        rule.onNodeWithText("Name").performClick().performTextInput("Therme"); shot("0_neuer_zaehler")
        rule.onNodeWithText("Anlegen").performScrollTo().performClick(); await("Fotografieren"); rule.onNodeWithText("Therme").assertExists()
        assertEquals(10.0, Db.get(ctx).meters().single().factor, 0.0)
    }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    private fun widget(n: String, w: Int, h: Int, content: @Composable () -> Unit) {
        val rv = runBlocking { GlanceRemoteViews().compose(ctx, DpSize(w.dp, h.dp), content = content) }.remoteViews
        rule.runOnUiThread {
            val a = rule.activity; val d = ctx.resources.displayMetrics.density
            val v = rv.apply(a, FrameLayout(a))
            v.measure(View.MeasureSpec.makeMeasureSpec((w * d).toInt(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec((h * d).toInt(), View.MeasureSpec.EXACTLY))
            v.layout(0, 0, v.measuredWidth, v.measuredHeight)
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(b); c.clipPath(android.graphics.Path().apply { addRoundRect(0f, 0f, v.width.toFloat(), v.height.toFloat(), 22 * d, 22 * d, android.graphics.Path.Direction.CW) })
            v.draw(c); save(b, n)
        }
    }

    @Test fun widgets() {
        seed()
        widget("w_overview", 340, 150) { OverviewContent(Period.MONAT) }
        widget("w_strom", 170, 170) { KindContent(Kind.STROM) }
        widget("w_heizung", 170, 170) { KindContent(Kind.HEIZUNG) }
        widget("w_wasser", 170, 170) { KindContent(Kind.WASSER) }
        widget("w_klein", 130, 110) { KindContent(Kind.STROM) }
        RuntimeEnvironment.setQualifiers("+night")
        widget("w_dunkel", 340, 150) { OverviewContent(Period.TAG) }
        widget("w_dunkel_strom", 170, 170) { KindContent(Kind.STROM) }
    }
}
