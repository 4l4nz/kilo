package app.kilo.training

import app.kilo.i18n.tr
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import app.kilo.shared.R
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * The ongoing workout notification (PRD NT-01), held by a foreground service so the rest timer
 * and its vibration survive the screen turning off.
 */
class AndroidWorkoutNotifier(context: Context) : WorkoutNotifier {
    private val app = context.applicationContext
    private val manager get() = app.getSystemService(NotificationManager::class.java)

    override fun show(notice: WorkoutNotice) {
        latest = notice
        ensureChannel(app)
        if (!WorkoutService.running) {
            // Allowed while Kilo is on screen; from the background the plain notification still shows.
            val started = runCatching { app.startForegroundService(Intent(app, WorkoutService::class.java)) }.isSuccess
            if (started) return
        }
        if (canPost()) manager.notify(NOTIFY_ID, build(app, notice))
    }

    override fun hide() {
        latest = null
        app.stopService(Intent(app, WorkoutService::class.java))
        manager.cancel(NOTIFY_ID)
    }

    override fun restFinished(vibrate: Boolean, sound: Boolean) {
        if (vibrate) {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                app.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                app.getSystemService(Vibrator::class.java)
            }
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 350, 180, 350, 180, 500), -1))
        }
        if (sound) {
            runCatching {
                val uri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
                android.media.RingtoneManager.getRingtone(app, uri)?.play()
            }
        }
    }

    private fun canPost(): Boolean = manager.areNotificationsEnabled()

    companion object {
        const val NOTIFY_ID = 7
        private const val CHANNEL = "workout"
        const val EXTRA_OPEN = "app.kilo.OPEN"
        const val OPEN_WORKOUT = "workout"

        @Volatile
        internal var latest: WorkoutNotice? = null

        fun ensureChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL, tr("训练中", "Workout in progress"), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) }
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        internal fun build(context: Context, notice: WorkoutNotice): Notification {
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?.putExtra(EXTRA_OPEN, OPEN_WORKOUT)
                ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val content = launch?.let { PendingIntent.getActivity(context, 1, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
            val resting = notice.restEndsAtMs != null
            return Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_kilo)
                .setContentTitle(if (resting) tr("休息 · ${notice.title}", "Rest · ${notice.title}") else notice.title)
                .setContentText(notice.text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_WORKOUT)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(resting)
                .setWhen(notice.restEndsAtMs ?: notice.startedAtMs)
                .apply { content?.let(::setContentIntent) }
                .apply {
                    if (notice.canCompleteSet) addAction(action(context, WorkoutActionReceiver.COMPLETE, tr("完成一组", "Complete set")))
                    if (resting) addAction(action(context, WorkoutActionReceiver.SKIP, tr("跳过休息", "Skip rest")))
                }
                .build()
        }

        private fun action(context: Context, action: String, label: String): Notification.Action {
            val intent = Intent(context, WorkoutActionReceiver::class.java).setAction(action)
            val pending = PendingIntent.getBroadcast(context, action.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return Notification.Action.Builder(null, label, pending).build()
        }
    }
}

class WorkoutService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notice = AndroidWorkoutNotifier.latest
        if (notice == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        AndroidWorkoutNotifier.ensureChannel(this)
        val notification = AndroidWorkoutNotifier.build(this, notice)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(AndroidWorkoutNotifier.NOTIFY_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(AndroidWorkoutNotifier.NOTIFY_ID, notification)
        }
        running = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        @Volatile
        var running = false
            private set
    }
}

/** 「完成一组」 and 「跳过休息」 from the notification. */
class WorkoutActionReceiver : BroadcastReceiver(), KoinComponent {
    private val controller: WorkoutController by inject()

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            COMPLETE -> controller.completeNextSet()
            SKIP -> controller.skipRest()
        }
    }

    companion object {
        const val COMPLETE = "app.kilo.workout.COMPLETE"
        const val SKIP = "app.kilo.workout.SKIP"
    }
}
