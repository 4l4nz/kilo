package app.kilo.sources

import app.kilo.i18n.tr
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.kilo.data.AppClock
import app.kilo.data.BodyRepository
import app.kilo.data.SourceSettings
import app.kilo.data.localDateOf
import app.kilo.data.today
import app.kilo.shared.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import java.util.concurrent.TimeUnit

class AndroidReminders(context: Context, private val clock: AppClock) : Reminders {
    private val app = context.applicationContext
    private val work get() = WorkManager.getInstance(app)

    override fun notificationPermission(): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null

    override fun canNotify(): Boolean {
        val permission = notificationPermission()
        val granted = permission == null || app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        return granted && app.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }

    override fun scheduleWeighReminder(time: LocalTime?) {
        if (time == null) {
            work.cancelUniqueWork(WEIGH_WORK)
            return
        }
        val delayMs = millisUntil(time)
        work.enqueueUniqueWork(
            WEIGH_WORK,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<WeighReminderWorker>().setInitialDelay(delayMs, TimeUnit.MILLISECONDS).build(),
        )
    }

    override fun scheduleReminder(kind: String, time: LocalTime?) {
        val name = "kilo-reminder-$kind"
        if (time == null) {
            work.cancelUniqueWork(name)
            return
        }
        work.enqueueUniqueWork(
            name,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(millisUntil(time), TimeUnit.MILLISECONDS)
                .setInputData(androidx.work.workDataOf(ReminderWorker.KIND to kind))
                .build(),
        )
    }

    override fun schedulePeriodicSync() {
        work.enqueueUniquePeriodicWork(
            SYNC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build(),
        )
    }

    internal fun notifyWeigh(title: String, text: String) = post(CHANNEL_REMINDER, tr("称重提醒", "Weigh-in reminders"), NOTIFY_WEIGH, title, text)

    /** One notification slot per reminder kind, so a day's reminders do not replace each other. */
    internal fun notifyReminder(kind: app.kilo.data.ReminderKind, title: String, text: String) =
        post(CHANNEL_DAILY, tr("每日提醒", "Daily reminders"), NOTIFY_BASE + kind.ordinal, title, text)

    private fun post(channel: String, channelName: String, id: Int, title: String, text: String) {
        if (!canNotify()) return
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(channel, channelName, NotificationManager.IMPORTANCE_DEFAULT))
        val launch = app.packageManager.getLaunchIntentForPackage(app.packageName)
        val content = launch?.let { PendingIntent.getActivity(app, id, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        val notification = Notification.Builder(app, channel)
            .setSmallIcon(R.drawable.ic_stat_kilo)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .apply { content?.let(::setContentIntent) }
            .build()
        manager.notify(id, notification)
    }

    internal fun millisUntil(time: LocalTime): Long {
        val zone: TimeZone = clock.zone
        val now = clock.now()
        val today = clock.today()
        var target: LocalDateTime = today.atTime(time)
        if (target.toInstant(zone) <= now) target = today.plus(1, DateTimeUnit.DAY).atTime(time)
        return (target.toInstant(zone) - now).inWholeMilliseconds
    }

    companion object {
        const val WEIGH_WORK = "kilo-weigh-reminder"
        const val SYNC_WORK = "kilo-sync"
        private const val CHANNEL_REMINDER = "reminder"
        private const val CHANNEL_DAILY = "daily"
        private const val NOTIFY_WEIGH = 2
        private const val NOTIFY_BASE = 20
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val sync: SyncService by inject()

    override suspend fun doWork(): Result {
        sync.syncAll(background = true)
        return Result.success()
    }
}

/** Fires once at the reminder time, skips when today already has a weigh-in, then books tomorrow. */
class WeighReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val body: BodyRepository by inject()
    private val settings: SourceSettings by inject()
    private val reminders: Reminders by inject()
    private val sync: SyncService by inject()
    private val clock: AppClock by inject()

    override suspend fun doWork(): Result {
        val time = settings.weighReminderNow() ?: return Result.success()
        runCatching { sync.syncAll(background = true) }
        val latest = body.latest.first()
        val weighedToday = latest != null && clock.localDateOf(latest.at) == clock.today()
        if (!weighedToday) {
            val text = if (settings.scaleNow() != null) tr("站上体重秤即可自动记录", "Step on the scale and it logs itself") else tr("记录今天的体重", "Log today's weight")
            (reminders as? AndroidReminders)?.notifyWeigh(tr("晨起称重", "Morning weigh-in"), text)
        }
        reminders.scheduleWeighReminder(time)
        return Result.success()
    }
}

/** Fires once at a meal, training or water reminder's time, stays quiet when there is nothing to say, then books tomorrow. */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    private val repo: app.kilo.data.ReminderRepository by inject()
    private val reader: app.kilo.data.ReminderDayReader by inject()
    private val reminders: Reminders by inject()

    override suspend fun doWork(): Result {
        val kind = inputData.getString(KIND)?.let { runCatching { app.kilo.data.ReminderKind.valueOf(it) }.getOrNull() } ?: return Result.success()
        val time = repo.timesNow()[kind] ?: return Result.success()
        app.kilo.data.ReminderCheck.message(kind, reader.read())?.let { (title, text) ->
            (reminders as? AndroidReminders)?.notifyReminder(kind, title, text)
        }
        reminders.scheduleReminder(kind.name, time)
        return Result.success()
    }

    companion object {
        const val KIND = "kind"
    }
}

/** Re-arms the background scale scan and the reminders after a reboot. */
class BootReceiver : BroadcastReceiver(), KoinComponent {
    private val setup: BackgroundSetup by inject()
    private val repo: app.kilo.data.ReminderRepository by inject()
    private val scope: AppScope by inject()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        setup.ensure()
        val pending = goAsync()
        scope.launch {
            try {
                repo.rescheduleAll()
            } finally {
                pending.finish()
            }
        }
    }
}

class AndroidSystemActions(context: Context) : SystemActions {
    private val app = context.applicationContext

    override fun openAppSettings() {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { app.startActivity(intent) }
    }

    override fun openBluetoothSettings() {
        runCatching { app.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
