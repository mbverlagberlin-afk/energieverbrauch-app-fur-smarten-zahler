package de.onemultimedia.oneenergie

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate

/** Vorschlag aus dem Auslesen. Wird vor dem Speichern zur Kontrolle gezeigt. */
class Found(val from: LocalDate?, val to: LocalDate?, val items: Map<Post, Item>, val prepaid: Double?)

/** Zählerheld-Konto auf oneberlinmedia.de (Plugin in webseite/zaehlerheld-konto). Ohne Anmeldung verlässt keine Abrechnung das Handy. */
object Account {
    const val PAGE = "https://oneberlinmedia.de/zaehlerheld/"
    const val PRIVACY = "https://oneberlinmedia.de/app-store/zaehlerheld-datenschutz-2/"
    internal var api = BuildConfig.ACCOUNT_API
    /** Im Test gibt es keinen Android-Keystore. */
    internal var seal: (String) -> String = Vault::seal
    internal var open: (String) -> String = Vault::open
    private val lock = Mutex()

    class Refused(val code: String, message: String) : Exception(message)

    private fun request(ctx: Context, path: String, method: String, body: JSONObject? = null, token: Boolean = true): JSONObject {
        val s = Settings(ctx)
        val sealed = s.account
        val r = Request.Builder().url("$api/$path").method(method, body?.toString()?.toRequestBody("application/json".toMediaType()))
        if (token) r.header("X-Zaehlerheld-Token", open(sealed ?: throw ProviderException("Bitte melde dich zuerst an.")))
        try {
            http.newCall(r.build()).execute().use { a ->
                val j = try { JSONObject(a.body?.string().orEmpty()) } catch (e: JSONException) { null }
                if (a.isSuccessful && j != null) return j
                if (a.code == 401 && token) {
                    // Nur abmelden, wenn sich nicht inzwischen jemand neu angemeldet hat.
                    if (s.account == sealed) s.setAccount(null, null)
                    throw ProviderException("Deine Anmeldung ist abgelaufen. Bitte melde dich neu an.")
                }
                throw Refused(j?.optString("code").orEmpty(), j?.optString("message")?.takeIf { a.code < 500 && it.isNotBlank() } ?: "Das Konto antwortet gerade nicht richtig (Fehler ${a.code}). Bitte versuch es später noch einmal.")
            }
        } catch (e: IOException) { throw ProviderException("Keine Verbindung zum Konto. Bitte prüfe dein Internet.") }
    }

    suspend fun login(ctx: Context, mail: String, password: String) = withContext(Dispatchers.IO) {
        val j = request(ctx, "login", "POST", JSONObject().put("email", mail).put("password", password), token = false)
        Settings(ctx).setAccount(seal(j.getString("token")), j.getString("email"))
    }

    /** Legt ein Konto an und meldet gleich an. */
    suspend fun register(ctx: Context, mail: String, password: String) = withContext(Dispatchers.IO) {
        val j = request(ctx, "register", "POST", JSONObject().put("email", mail).put("password", password).put("privacy", true), token = false)
        Settings(ctx).setAccount(seal(j.getString("token")), j.getString("email"))
    }

    /** Die Abrechnungen bleiben auf dem Handy. Ohne Internet läuft der Zugang auf dem Server von allein ab. */
    suspend fun logout(ctx: Context) = withContext(Dispatchers.IO) {
        try { request(ctx, "logout", "POST", JSONObject()) } catch (e: Exception) { }
        Settings(ctx).setAccount(null, null)
    }

    /** Gleicht beide Seiten ab, die jüngere Fassung gewinnt. Gibt eine Meldung zurück, wenn etwas nicht geklappt hat. */
    suspend fun sync(ctx: Context): String? = withContext(Dispatchers.IO) {
        if (Settings(ctx).account == null) return@withContext null
        lock.withLock {
            try {
                val db = Db.get(ctx); val out = db.billsOut()
                val j = if (out.length() == 0) request(ctx, "bills", "GET") else request(ctx, "bills", "POST", JSONObject().put("bills", out))
                db.billsIn(j.getJSONArray("bills").objects())
                Settings(ctx).accountCredits = j.getInt("credits"); Settings(ctx).accountPlus = j.optString("plus"); Db.changed(); null
            } catch (e: ProviderException) { e.message } catch (e: Refused) { e.message } catch (e: JSONException) { "Das Konto hat eine unerwartete Antwort geschickt." }
        }
    }

    /** Zählerdaten auf allen Geräten, nur nach ausdrücklichem Einschalten. Gibt wie [sync] eine Meldung zurück, wenn etwas nicht geklappt hat. */
    suspend fun devices(ctx: Context): String? = withContext(Dispatchers.IO) {
        if (!Settings(ctx).devices) return@withContext null
        lock.withLock {
            try { Devices.sync(ctx) { request(ctx, "data", "POST", it) }; null }
            catch (e: ProviderException) { e.message }
            catch (e: Refused) {
                // Auf einem anderen Gerät wurden die Zählerdaten im Konto gelöscht. Hier bleibt alles, geht aber nicht von selbst wieder hinaus.
                if (e.code == "zhk_off") { Settings(ctx).devices = false; Devices.forget(ctx) }
                e.message
            } catch (e: JSONException) { "Das Konto hat eine unerwartete Antwort geschickt." }
        }
    }
    /** Schaltet den Abgleich ein. Gehört der gemerkte Stand zu einem anderen Konto, beginnt er von vorn. */
    suspend fun enableDevices(ctx: Context): String? {
        withContext(Dispatchers.IO) { val s = Settings(ctx); if (s.devicesMail != s.accountMail) { Devices.forget(ctx); s.devicesMail = s.accountMail }; s.devices = true }
        return devices(ctx)
    }
    /** Löscht die Zählerdaten im Konto. Auf den Geräten bleibt alles. */
    suspend fun clearDevices(ctx: Context) = withContext(Dispatchers.IO) { lock.withLock { request(ctx, "data", "DELETE"); Settings(ctx).devices = false; Devices.forget(ctx) } }

    class Banner(val ad: Int, val label: String, val title: String, val url: String, val page: String)

    /** Links und Banner kommen nur von der eigenen Webseite. Auch die Banner der Firmen laufen über sie. */
    internal fun banner(json: String?): Banner? = try {
        json?.let { JSONObject(it) }?.run { Banner(getInt("ad"), getString("label"), getString("title"), getString("url"), getString("seite")) }?.takeIf { it.url.startsWith(own) && it.page.startsWith(own) }
    } catch (e: JSONException) { null }

    internal var own = "https://oneberlinmedia.de/"

    private val adLock = Mutex()
    private var adUntil = 0L
    private var ad: Banner? = null
    private var window: JSONObject? = null
    /** Popup, Einschub oder Leiste, je Abruf einmal. */
    internal fun takeWindow(): JSONObject? = window.also { window = null }
    /** Für Tests: nächstes Mal neu fragen. */
    internal fun forgetOffer() { adUntil = 0; window = null }

    /** Laufendes Banner, auch ohne Anmeldung. Es wird 10 Minuten gemerkt, nach einem Fehler 5. Zum Server gehen keine Daten. Mit HolDir Plus kommt keins. */
    suspend fun offer(ctx: Context): Banner? = withContext(Dispatchers.IO) {
        if (Settings(ctx).run { account != null && accountPlus.isNotEmpty() }) return@withContext null
        adLock.withLock {
            if (System.currentTimeMillis() < adUntil) return@withLock ad
            var minutes = 5
            ad = try {
                http.newCall(Request.Builder().url(own + "wp-json/holdir-plus/v1/banner").post("""{"form":"handy","live":true}""".toRequestBody("application/json".toMediaType())).build()).execute().use { a ->
                    if (!a.isSuccessful) null else { val j = JSONObject(a.body?.string().orEmpty()); minutes = 10; window = j.optJSONObject("fenster"); banner(j.optJSONObject("banner")?.toString()) }
                }
            } catch (e: IOException) { null } catch (e: JSONException) { null }
            adUntil = System.currentTimeMillis() + minutes * 60_000L
            ad
        }
    }

    /** Einblendung eines gebuchten Banners für die Statistik der Firma. Es geht nur die Nummer des Banners mit. */
    suspend fun seen(ad: Int) = withContext(Dispatchers.IO) {
        try { http.newCall(Request.Builder().url(own + "wp-json/onestream/v1/hit").post(JSONObject().put("kind", "view").put("id", ad).toString().toRequestBody("application/json".toMediaType())).build()).execute().close() } catch (e: IOException) { }
    }

    /** Wie [seen], für Fenster außerhalb der Oberfläche. */
    fun count(ad: Int) { CoroutineScope(Dispatchers.IO).launch { seen(ad) } }

    /** Gibt true zurück, wenn das ganze Konto weg ist, sonst nur die Daten von Zählerheld. */
    suspend fun delete(ctx: Context, password: String): Boolean = withContext(Dispatchers.IO) {
        val j = request(ctx, "account", "DELETE", JSONObject().put("password", password))
        Settings(ctx).setAccount(null, null); j.optString("deleted") == "account"
    }

    /** Erkennt den Text auf dem Handy. Zum Konto geht nur dieser Text, nicht die Datei. */
    suspend fun read(ctx: Context, files: List<Uri>): Found = withContext(Dispatchers.IO) {
        val text = StringBuilder()
        try {
            for (f in files.take(MAX_PAGES)) {
                if (ctx.contentResolver.getType(f) == "application/pdf") pdf(ctx, f, text) else text.append(Ocr.page(InputImage.fromFilePath(ctx, f))).append('\n')
            }
        } catch (e: IOException) { throw ProviderException("Die Datei konnte nicht geöffnet werden.") } catch (e: SecurityException) { throw ProviderException("Die Datei ist geschützt und lässt sich nicht öffnen.") }
        if (text.count { !it.isWhitespace() } < 100) throw ProviderException("Auf dem Dokument war kaum Text zu erkennen. Fotografiere es möglichst gerade und bei gutem Licht oder trage die Werte von Hand ein.")
        val j = request(ctx, "read", "POST", JSONObject().put("text", text.toString().take(200_000)))
        Settings(ctx).accountCredits = j.optInt("credits")
        found(j.getJSONObject("bill"))
    }

    internal fun found(b: JSONObject): Found {
        fun day(k: String) = if (b.isNull(k)) null else LocalDate.parse(b.getString(k))
        return Found(day("from"), day("to"), Bill.items(b.getJSONObject("items")), if (b.isNull("prepaid")) null else b.getDouble("prepaid"))
    }

    private const val MAX_PAGES = 12

    private suspend fun pdf(ctx: Context, f: Uri, out: StringBuilder) {
        val fd = ctx.contentResolver.openFileDescriptor(f, "r") ?: throw IOException()
        fd.use {
            PdfRenderer(it).use { r ->
                for (i in 0 until minOf(r.pageCount, MAX_PAGES)) {
                    val bmp = r.openPage(i).use { p ->
                        // Breit genug für kleine Schrift, aber begrenzt, damit der Speicher reicht
                        val w = 1800; val h = (w.toLong() * p.height / p.width).toInt().coerceIn(1, 3600)
                        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b -> b.eraseColor(Color.WHITE); p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
                    }
                    try { out.append(Ocr.page(InputImage.fromBitmap(bmp, 0))).append('\n') } finally { bmp.recycle() }
                }
            }
        }
    }
}
