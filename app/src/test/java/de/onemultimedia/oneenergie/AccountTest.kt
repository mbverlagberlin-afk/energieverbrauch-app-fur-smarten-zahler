package de.onemultimedia.oneenergie

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AccountTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val web = MockWebServer()
    private val db get() = Db.get(ctx)
    private fun bill(y: Int, trash: Double) = Bill(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31), mapOf(Post.MUELL to Item(trash), Post.HEIZUNG to Item(900.0, 6400.0)), 1000.0)
    private fun answer(j: JSONObject, code: Int = 200) = web.enqueue(MockResponse().setResponseCode(code).setBody(j.toString()))
    private fun state(vararg b: JSONObject) = JSONObject().put("bills", JSONArray(b.toList())).put("credits", 1)

    @Before fun start() { web.start(); Account.api = web.url("/v1").toString(); Account.seal = { "z$it" }; Account.open = { it.drop(1) } }
    @After fun stop() { web.shutdown(); Db.reset(); Account.api = BuildConfig.ACCOUNT_API; Account.seal = Vault::seal; Account.open = Vault::open }

    private fun login() = runBlocking { answer(JSONObject().put("token", "7.abc").put("email", "a@b.de")); Account.login(ctx, "a@b.de", "geheim"); web.takeRequest() }

    @Test fun ohneAnmeldungGehtNichtsHinaus() = runBlocking { db.putBill(bill(2024, 90.0)); assertNull(Account.sync(ctx)); assertEquals(0, web.requestCount) }

    @Test fun gleichtBeideSeitenAb() = runBlocking {
        login(); assertEquals("z7.abc", Settings(ctx).account)
        db.putBill(bill(2024, 90.0)); val mine = db.bills().single()
        val other = bill(2025, 110.0)
        answer(state(mine.data().put("uid", mine.uid).put("updated", mine.updated), other.data().put("uid", other.uid).put("updated", 5)))
        assertNull(Account.sync(ctx))
        val r = web.takeRequest(); assertEquals("7.abc", r.getHeader("X-Zaehlerheld-Token")); assertEquals("POST", r.method)
        JSONObject(r.body.readUtf8()).getJSONArray("bills").getJSONObject(0).let { assertEquals(mine.uid, it.getString("uid")); assertEquals("2024-01-01", it.getString("from")); assertEquals(6400.0, it.getJSONObject("items").getJSONObject("HEIZUNG").getDouble("usage"), 0.0) }
        assertEquals(listOf("2025", "2024"), db.bills().map { it.title }); assertEquals(1, Settings(ctx).accountCredits)

        // Ältere Fassung vom Konto ändert nichts, ein jüngerer Löschvermerk schon
        db.billsIn(listOf(bill(2024, 1.0).data().put("uid", mine.uid).put("updated", mine.updated - 1))); assertEquals(90.0, db.bills()[1].items.getValue(Post.MUELL).cost, 0.0)
        db.billsIn(listOf(JSONObject().put("uid", mine.uid).put("updated", mine.updated + 1).put("deleted", true))); assertEquals("2025", db.bills().single().title)

        // Löschen auf dem Handy schickt einen Vermerk ohne Inhalt
        db.deleteBill(db.bills().single().id); assertTrue(db.bills().isEmpty())
        val out = db.billsOut(); assertEquals(2, out.length()); for (i in 0..1) { assertTrue(out.getJSONObject(i).getBoolean("deleted")); assertFalse(out.getJSONObject(i).has("items")) }
    }

    @Test fun bearbeitenBehaeltDieKennung() {
        db.putBill(bill(2024, 90.0)); val a = db.bills().single(); db.putBill(a.copy(prepaid = 5.0)); val b = db.bills().single()
        assertEquals(a.uid, b.uid); assertTrue(b.updated > a.updated)
    }

    @Test fun abgelaufeneAnmeldungMeldetAb() = runBlocking {
        login(); db.putBill(bill(2024, 90.0)); answer(JSONObject().put("code", "zhk_login"), 401)
        assertTrue(Account.sync(ctx)!!.contains("abgelaufen")); assertNull(Settings(ctx).account); assertEquals(1, db.bills().size)
    }

    @Test fun falschesPasswortZeigtDieMeldung() = runBlocking {
        answer(JSONObject().put("code", "zhk").put("message", "E-Mail-Adresse oder Passwort stimmt nicht."), 401)
        try { Account.login(ctx, "a@b.de", "x"); fail() } catch (e: Account.Refused) { assertEquals("E-Mail-Adresse oder Passwort stimmt nicht.", e.message) }
        assertNull(Settings(ctx).account)
    }

    @Test fun ausgelesenesOhneZeitraum() {
        val f = Account.found(JSONObject("""{"from":null,"to":null,"items":{"MUELL":{"cost":150,"usage":null},"WASSER":{"cost":98.7,"usage":42}},"prepaid":1800}"""))
        assertNull(f.from); assertEquals(150.0, f.items.getValue(Post.MUELL).cost, 0.0); assertEquals(42.0, f.items.getValue(Post.WASSER).usage!!, 0.0); assertEquals(1800.0, f.prepaid!!, 0.0)
    }

    @Test fun zeilenTrotzSchieflage() {
        // Rechts 40 Punkte tiefer als links, Zeilenabstand 30
        fun w(t: String, x: Int, y: Int) = Ocr.Word(t, x, y + x / 25, x + 80, y + x / 25 + 22)
        val words = listOf(w("Heizkosten", 0, 100), w("1.004,", 1000, 100), w("55", 1085, 100), w("Kaltwasser", 0, 130), w("98,70", 1000, 130), w("Müll", 0, 160), w("150,00", 1000, 160))
        assertEquals("Heizkosten 1.004,55\nKaltwasser 98,70\nMüll 150,00", Ocr.rows(words.shuffled(java.util.Random(1)), .04))
    }

    @Test fun alteDatenbankBehaeltAbrechnungen() {
        Db.reset(); ctx.deleteDatabase("energie.db")
        val f = ctx.getDatabasePath("energie.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(f, null).use { d ->
            d.execSQL("CREATE TABLE bills(id INTEGER PRIMARY KEY AUTOINCREMENT, start INTEGER NOT NULL, data TEXT NOT NULL)")
            for (y in 2023..2024) d.execSQL("INSERT INTO bills(start,data) VALUES(?,?)", arrayOf<Any>(LocalDate.of(y, 1, 1).toEpochDay(), bill(y, 90.0).json()))
            d.execSQL("CREATE TABLE meters(id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, name TEXT NOT NULL, unit TEXT NOT NULL, factor REAL NOT NULL, connection_id INTEGER, remote_id TEXT)"); d.execSQL("CREATE TABLE connections(id INTEGER PRIMARY KEY AUTOINCREMENT, provider TEXT NOT NULL, label TEXT NOT NULL, secret TEXT NOT NULL)"); d.execSQL("CREATE TABLE readings(id INTEGER PRIMARY KEY AUTOINCREMENT, meter_id INTEGER NOT NULL, ts INTEGER NOT NULL, value REAL NOT NULL)"); d.version = 3
        }
        val b = db.bills(); assertEquals(listOf("2024", "2023"), b.map { it.title }); assertEquals(36, b[0].uid.length); assertNotEquals(b[0].uid, b[1].uid)
    }
}
