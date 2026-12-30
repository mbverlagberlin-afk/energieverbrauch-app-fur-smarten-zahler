package de.onemultimedia.oneenergie

import android.app.Application
import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.TimeUnit

class App : Application() {
    override fun onCreate() { super.onCreate(); Sync.schedule(this); Reminder.schedule(this) }
}

object Sync {
    val running = MutableStateFlow(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedule(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "abruf", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(30, TimeUnit.MINUTES).setConstraints(online).build()
        )
    }

    /** Für den Knopf im Widget: läuft auch, wenn die App geschlossen ist. */
    fun enqueue(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniqueWork("jetzt", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online).build())
    }

    fun now(ctx: Context) { val app = ctx.applicationContext; scope.launch { run(app) } }

    suspend fun run(ctx: Context, prices: (Context) -> Unit = { Boerse.update(it) }) = lock.withLock {
        running.value = true
        try {
            withContext(Dispatchers.IO) {
                val db = Db.get(ctx)
                val meters = db.meters()
                // Erst die Zähler: Eine träge Preisquelle soll die eigenen Werte nicht aufhalten.
                for (c in db.connections()) syncConnection(ctx, c, meters.filter { it.connectionId == c.id }) { sourceFor(c.provider, JSONObject(Vault.open(c.secret))) }
                prices(ctx)
                Weather.update(ctx)
                // Holt auch, ob Plus gekauft oder abgelaufen ist.
                Account.sync(ctx)
                if (Settings(ctx).plus) Account.devices(ctx)
            }
            Db.changed()
            updateWidgets(ctx)
        } finally { running.value = false }
    }

    private val pause = HashMap<Long, Long>()

    /** Solange die App offen ist: nur Leistung und Zählerstand, nicht der ganze Verlauf. Nach einem Fehler macht der Anbieter zwei Minuten Pause. Fehler zeigt erst der normale Abruf. */
    suspend fun live(ctx: Context) = lock.withLock {
        withContext(Dispatchers.IO) {
            val db = Db.get(ctx); val meters = db.meters()
            for (c in db.connections()) {
                val own = meters.filter { it.connectionId == c.id }
                if (own.isEmpty() || System.currentTimeMillis() < (pause[c.id] ?: 0)) continue
                try {
                    val source = sourceFor(c.provider, JSONObject(Vault.open(c.secret)))
                    for (m in own) source.live(m.remoteId!!)?.let { Settings(ctx).setLive(m, it) }
                } catch (e: ProviderException) { pause[c.id] = System.currentTimeMillis() + 120_000 }
            }
            Db.changed()
            Boerse.update(ctx)
        }
        Db.changed()
    }

    internal fun syncConnection(ctx: Context, c: Connection, meters: List<Meter>, open: () -> Source) {
        val db = Db.get(ctx); val settings = Settings(ctx)
        val error = try {
            val source = open()
            for (m in meters) {
                // Beim ersten Mal ab Januar des Vorjahres, danach nur die letzten Tage.
                val since = db.lastDay(m.id)?.minusDays(3) ?: LocalDate.now().minusYears(1).withDayOfYear(1)
                val f = source.fetch(m.remoteId!!, since)
                store(db, settings, m, f)
                // Home Assistant liefert Leistung und Zählerstand nur auf eigene Nachfrage. Fehlt sie, bleibt der Verbrauch trotzdem gültig.
                if (f.live == null) try { source.live(m.remoteId) } catch (e: ProviderException) { null }?.let { settings.setLive(m, it) }
            }
            null
        } catch (e: CancellationException) { throw e
        } catch (e: ProviderException) { e.message
        } catch (e: Exception) { "Unerwarteter Fehler: ${e.javaClass.simpleName}" }
        settings.setSynced(c.id, error)
    }

    private fun store(db: Db, settings: Settings, m: Meter, f: Fetched) {
        db.putUsage(m.id, "H", f.hours.mapValues { it.value * m.factor })
        db.putUsage(m.id, "D", f.days.entries.associate { it.key.toEpochDay() to it.value * m.factor })
        f.counter?.let { (t, v) -> db.putDailyReading(m.id, t, v) }
        f.live?.let { settings.setLive(m, it) }
    }

    suspend fun updateWidgets(ctx: Context) {
        OverviewWidget().updateAll(ctx)
        StromWidget().updateAll(ctx); HeizungWidget().updateAll(ctx); WasserWidget().updateAll(ctx)
    }

    fun refreshWidgets(ctx: Context) { val app = ctx.applicationContext; scope.launch { updateWidgets(app) } }
}

class SyncWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result { Sync.run(applicationContext); return Result.success() }
}
