package de.onemultimedia.oneenergie

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

data class Update(val version: String, val url: String, val sha256: String?)

/** Fragt im Zweig „updates“ auf GitHub nach der neuesten Version (Aufbau wie bei GitHub-Releases), prüft die geladene APK und übergibt sie an Android. */
object Updater {
    /** Gefundene neuere Version, sonst null. */
    val available = MutableStateFlow<Update?>(null)
    /** Text zum laufenden Vorgang oder zum Ergebnis. */
    val status = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Automatisch höchstens alle zwölf Stunden und ohne Fehlermeldung, auf Knopfdruck sofort. */
    fun search(ctx: Context, manual: Boolean) {
        val app = ctx.applicationContext
        val p = app.getSharedPreferences("update", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!manual && now - p.getLong("gesucht", 0) < 12 * 3_600_000L) return
        if (!busy.compareAndSet(false, true)) return
        if (manual) status.value = "Es wird nach Updates gesucht …"
        scope.launch {
            try {
                available.value = find(BuildConfig.UPDATE_API, BuildConfig.VERSION_NAME)
                p.edit().putLong("gesucht", now).apply()
                if (manual) status.value = if (available.value == null) "Du hast die neueste Version." else null
            } catch (e: IOException) {
                if (manual) status.value = "Die Suche nach Updates hat nicht geklappt. Bitte später noch einmal versuchen."
            } finally { busy.value = false }
        }
    }

    private fun get(url: String): Response {
        if (!url.startsWith("https://") && !BuildConfig.UPDATE_API.startsWith("http://")) throw IOException("https")
        return http.newCall(Request.Builder().url(url).header("Accept", "application/vnd.github+json, application/octet-stream").build()).execute()
    }

    internal fun find(api: String, current: String): Update? = get(api).use { r ->
        // Solange noch nichts veröffentlicht ist, antwortet GitHub mit 404.
        if (r.code == 404) return null
        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
        try {
            val json = JSONObject(r.body!!.string())
            val version = json.getString("tag_name").removePrefix("v")
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") }
            if (apk == null || !isNewer(version, current)) null
            else Update(version, apk.getString("browser_download_url"), apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"))
        } catch (e: JSONException) { throw IOException(e) }
    }

    fun isNewer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }; val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val p = x.getOrElse(i) { 0 }; val q = y.getOrElse(i) { 0 }
            if (p != q) return p > q
        }
        return false
    }

    fun start(ctx: Context, u: Update) {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            status.value = "Erlaube Zählerheld die Installation und tippe danach noch einmal auf „Aktualisieren“."
            ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        if (!busy.compareAndSet(false, true)) return
        val app = ctx.applicationContext
        status.value = "Update wird geladen …"
        scope.launch {
            try {
                val file = File(File(app.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }, "update.apk")
                download(u, file) { status.value = "Update wird geladen … $it %" }
                verify(app, file)
                status.value = "Update wird installiert …"
                commit(app, file)
            } catch (e: Exception) {
                status.value = "Das Update hat nicht geklappt. Bitte später noch einmal versuchen."
            } finally { busy.value = false }
        }
    }

    internal fun download(u: Update, file: File, progress: (Long) -> Unit) = get(u.url).use { r ->
        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
        val md = MessageDigest.getInstance("SHA-256")
        val total = r.body!!.contentLength(); var done = 0L; var shown = -1L
        file.outputStream().use { out ->
            val input = r.body!!.byteStream(); val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf); if (n < 0) break
                out.write(buf, 0, n); md.update(buf, 0, n); done += n
                if (total > 0 && done * 100 / total != shown) { shown = done * 100 / total; progress(shown) }
            }
        }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        if (u.sha256 != null && !u.sha256.equals(sha, ignoreCase = true)) { file.delete(); throw IOException("SHA-256") }
    }

    /** Nur dieselbe App mit derselben Signatur und einer höheren Versionsnummer darf installiert werden. */
    @Suppress("DEPRECATION")
    private fun verify(ctx: Context, apk: File) {
        val pm = ctx.packageManager; val flag = PackageManager.GET_SIGNATURES
        val new = pm.getPackageArchiveInfo(apk.path, flag) ?: throw IOException("APK")
        val cur = pm.getPackageInfo(ctx.packageName, flag)
        fun sig(p: PackageInfo) = p.signatures?.map { it.toCharsString() }?.toSet()
        if (new.packageName != ctx.packageName || new.versionCode <= cur.versionCode) throw IOException("Version")
        if (sig(new) != null && sig(new) != sig(cur)) throw IOException("Signatur")
    }

    private fun commit(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(ctx.packageName)
        params.setSize(apk.length())
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apk.inputStream().use { input -> session.openWrite("base.apk", 0, apk.length()).use { out -> input.copyTo(out); session.fsync(out) } }
            // Android trägt das Ergebnis in den Intent ein, deshalb muss er ab Android 12 ausdrücklich veränderbar sein.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallResultReceiver::class.java).setPackage(ctx.packageName), flags).intentSender)
        }
    }
}

/** Empfängt das Ergebnis der Installation und zeigt bei Bedarf Androids Bestätigungsfenster. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.status.value = null
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.status.value = "Update abgebrochen."
            else -> Updater.status.value = "Android konnte das Update nicht installieren."
        }
    }
}
