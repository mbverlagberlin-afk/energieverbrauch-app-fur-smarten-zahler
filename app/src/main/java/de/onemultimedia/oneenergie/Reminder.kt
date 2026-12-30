package de.onemultimedia.oneenergie

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Instant
import java.util.concurrent.TimeUnit

/** Erinnert an Zähler, die von Hand abgelesen werden. Wer schon abgelesen hat, bekommt keine Nachricht. */
object Reminder {
    private const val CHANNEL = "ablesen"
    private const val DAY = 86400L

    fun schedule(ctx: Context) {
        val w = WorkManager.getInstance(ctx)
        if (Settings(ctx).remind == Remind.AUS) w.cancelUniqueWork("erinnerung")
        else w.enqueueUniquePeriodicWork("erinnerung", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<ReminderWorker>(6, TimeUnit.HOURS).build())
    }

    fun allowed(ctx: Context) = NotificationManagerCompat.from(ctx).areNotificationsEnabled() &&
        (android.os.Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    /** Zähler, deren letzte Ablesung zu lange her ist. Nur am Tag und höchstens einmal in der Woche. */
    fun due(ctx: Context, sec: Long): List<Meter> {
        val s = Settings(ctx); val days = s.remind.days
        if (days == 0 || Instant.ofEpochSecond(sec).atZone(zone).hour !in 9..19 || sec - s.reminded < 7 * DAY - 3 * 3600) return emptyList()
        val db = Db.get(ctx)
        return db.meters().filter { m -> m.manual && !m.old && (db.readings(m.id).lastOrNull()?.let { sec.toDate().toEpochDay() - it.ts.toDate().toEpochDay() >= days } ?: true) }
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun check(ctx: Context, sec: Long = System.currentTimeMillis() / 1000): Boolean {
        val list = due(ctx, sec)
        if (list.isEmpty() || !allowed(ctx)) return false
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Zähler ablesen", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        NotificationManagerCompat.from(ctx).notify(1, NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.i_speed).setContentTitle("Zeit zum Ablesen")
            .setContentText(list.joinToString(", ") { it.name }).setContentIntent(open).setAutoCancel(true).build())
        Settings(ctx).reminded = sec
        return true
    }
}

class ReminderWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result { Reminder.check(applicationContext); return Result.success() }
}
