package de.onemultimedia.oneenergie

import android.app.Activity
import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

data class Update(val version: String)

/** Updates in der Fassung für den Play Store: Gesucht wird in der App wie sonst auch, geladen und installiert wird über Googles eigene Update-Funktion. */
object Updater {
    val available = MutableStateFlow<Update?>(null)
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
                available.value = check(app)
                p.edit().putLong("gesucht", now).apply()
                if (manual) status.value = if (available.value == null) "Du hast die neueste Version." else null
            } catch (e: Exception) {
                if (manual) status.value = "Die Suche nach Updates hat nicht geklappt. Bitte später noch einmal versuchen."
            } finally { busy.value = false }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun start(ctx: Context, u: Update) {
        val act = ctx as? Activity ?: return
        if (!busy.compareAndSet(false, true)) return
        status.value = "Update wird vorbereitet …"
        scope.launch {
            try {
                flow(act) { e -> status.value = when (e) { null -> null; "" -> "Update abgebrochen."; else -> "Google Play konnte das Update nicht installieren." }; busy.value = false }
            } catch (e: Exception) {
                status.value = "Das Update hat nicht geklappt. Bitte später noch einmal versuchen."; busy.value = false
            }
        }
    }

    private fun name(code: Int) = "${code / 10000}.${code / 100 % 100}.${code % 100}"

    private fun info(ctx: Context): AppUpdateInfo = Tasks.await(AppUpdateManagerFactory.create(ctx).appUpdateInfo, 20, TimeUnit.SECONDS)

    private fun newer(i: AppUpdateInfo) = i.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE || i.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS

    /** Neuere Version im Play Store oder null. Wirft bei fehlender Verbindung. Nicht im UI-Thread aufrufen. */
    private fun check(ctx: Context): Update? = info(ctx).takeIf(::newer)?.let { Update(name(it.availableVersionCode())) }

    /** Öffnet Googles Update-Fenster. Google lädt, installiert und startet die App neu. */
    private fun flow(act: Activity, result: (String?) -> Unit) {
        val i = info(act)
        if (!newer(i)) { act.runOnUiThread { result(null) }; return }
        act.runOnUiThread {
            AppUpdateManagerFactory.create(act).startUpdateFlow(i, act, AppUpdateOptions.defaultOptions(AppUpdateType.IMMEDIATE)).addOnCompleteListener { t ->
                result(when {
                    !t.isSuccessful -> t.exception?.message ?: "Google Play"
                    t.result == Activity.RESULT_OK -> null
                    t.result == Activity.RESULT_CANCELED -> ""
                    else -> "Google Play ${t.result}"
                })
            }
        }
    }
}
