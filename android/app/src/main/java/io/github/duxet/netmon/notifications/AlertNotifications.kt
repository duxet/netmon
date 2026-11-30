package io.github.duxet.netmon.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.duxet.netmon.MainActivity
import io.github.duxet.netmon.R
import io.github.duxet.netmon.container
import io.github.duxet.netmon.data.Alert
import java.util.concurrent.TimeUnit

/**
 * Notifies about alerts that start firing, by asking netmon every 15 minutes
 * (the shortest period Android allows for background work) while the phone is
 * online. netmon's own notification channels are quicker; this is for those
 * who want alerts on the phone without setting one up.
 */
object AlertNotifications {
    private const val CHANNEL_ID = "alerts"
    private const val WORK_NAME = "alert-check"
    const val EXTRA_ALERT_ID = "io.github.duxet.netmon.ALERT_ID"

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.alerts_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.alerts_channel_description) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<AlertCheckWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notify(context: Context, alert: Alert) {
        if (!canNotify(context)) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_ALERT_ID, alert.id)
        }
        val pending = PendingIntent.getActivity(
            context,
            alert.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(alert.title.ifEmpty { alert.ruleName })
            .setContentText(alert.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.body))
            .setSubText(alert.ruleName)
            .setPriority(if (alert.severity == "critical") NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .apply { alert.startedAt?.let { setWhen(it.toEpochMilli()).setShowWhen(true) } }
            .build()
        try {
            NotificationManagerCompat.from(context).notify("alert", alert.id.toInt(), notification)
        } catch (_: SecurityException) {
            // The permission was taken away since canNotify asked.
        }
    }
}

class AlertCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.container
        val settings = container.settings.current()
        val server = settings.server ?: return Result.success()
        if (!settings.alertNotifications) return Result.success()

        val firing = try {
            container.connect(server).api.alerts(state = "firing", limit = 100).items
        } catch (_: Exception) {
            // Away from home, netmon usually can't be reached: try at the next period.
            return Result.success()
        }

        val notified = container.settings.notifiedAlerts()
        firing.filter { it.id !in notified && it.acknowledgedAt == null }.forEach {
            AlertNotifications.notify(applicationContext, it)
        }
        // Keep only what still fires, so the set stays small.
        container.settings.setNotifiedAlerts(firing.map { it.id }.toSet())
        return Result.success()
    }
}
