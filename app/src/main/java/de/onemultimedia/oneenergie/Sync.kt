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
    override fun onCreate() { super.onCreate(); Sync.schedule(this) }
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

    suspend fun run(ctx: Context) = lock.withLock {
        running.value = true
        try {
            withContext(Dispatchers.IO) {
                val db = Db.get(ctx)
                val meters = db.meters()
                for (c in db.connections()) syncConnection(ctx, c, meters.filter { it.connectionId == c.id }) { sourceFor(c.provider, JSONObject(Vault.open(c.secret))) }
            }
            updateWidgets(ctx)
        } finally { running.value = false }
    }

    internal fun syncConnection(ctx: Context, c: Connection, meters: List<Meter>, open: () -> Source) {
        val db = Db.get(ctx); val settings = Settings(ctx)
        val error = try {
            val source = open()
            for (m in meters) {
                // Beim ersten Mal ab Januar des Vorjahres, danach nur die letzten Tage.
                val since = db.lastDay(m.id)?.minusDays(3) ?: LocalDate.now().minusYears(1).withDayOfYear(1)
                store(db, settings, m, source.fetch(m.remoteId!!, since))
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
        f.live?.let { (w, t) -> settings.setLive(m.id, w, t) }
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
