package com.aria.stream.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.aria.stream.MainActivity
import com.aria.stream.R
import com.aria.stream.ui.viewmodel.ActiveDownloadState
import com.aria.stream.ui.viewmodel.DownloadController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Keeps the process alive while a download runs and shows its progress.
 *
 * The queue itself lives in [DownloadController]; this service only watches the
 * controller's state, draws the ongoing notification with a cancel action, and
 * holds the process so the download keeps going when the app is in the
 * background or the screen is off.
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            DownloadController.current()?.pauseActiveFromNotification()
            return START_NOT_STICKY
        }
        // The platform requires a foreground notification within a few seconds.
        startInForeground(buildNotification(DownloadController.current()?.activeState?.value))
        watchProgress()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        watcher?.cancel()
        watcher = null
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Android 15 caps dataSync foreground services at six hours a day. Pause the
     * download cleanly instead of letting the system kill the process mid-file.
     */
    override fun onTimeout(startId: Int) {
        DownloadController.current()?.pauseActiveFromNotification()
        stopForegroundSafely()
        stopSelf()
    }

    private fun watchProgress() {
        if (watcher != null) return
        watcher = scope.launch {
            val controller = DownloadController.current()
            if (controller == null) {
                stopForegroundSafely()
                stopSelf()
                return@launch
            }
            controller.activeState.collect { state ->
                if (state == null) {
                    stopForegroundSafely()
                    // Say how it ended before the service goes away: the ongoing
                    // notification is removed here, so without this the user gets
                    // no sign of a download that finished in the background.
                    controller.lastFinished.value?.let { notifyFinished(it) }
                    stopSelf()
                } else {
                    notify(buildNotification(state))
                }
            }
        }
    }

    private fun startInForeground(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun stopForegroundSafely() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun notify(notification: Notification) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS was revoked while the download was running.
        }
    }

    private fun buildNotification(state: ActiveDownloadState?): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppIntent())

        if (state == null) {
            builder.setContentTitle("تنزيل")
                .setContentText("جاري التحضير…")
                .setProgress(0, 0, true)
        } else {
            val line = buildString {
                append("${state.progress}%")
                if (state.speed.isNotBlank()) append(" · ${state.speed}")
                if (state.queued > 0) append(" · ${state.queued} في الانتظار")
            }
            builder.setContentTitle(state.title.ifBlank { "تنزيل" })
                .setContentText(line)
                .setProgress(100, state.progress.coerceIn(0, 100), false)
                .addAction(0, "إيقاف", cancelIntent())
        }
        return builder.build()
    }

    /**
     * One normal, auto-cancelling notice on the same channel, so a download that
     * ended while the app was in the background still tells the user.
     */
    private fun notifyFinished(finished: DownloadController.FinishedDownload) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val title = if (finished.success) "تم التنزيل" else "فشل التنزيل"
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(title)
            .setContentText(finished.title)
            .setOngoing(false)
            .setAutoCancel(true)
            .setSilent(true)
            .setShowWhen(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent())
            .build()
        try {
            manager.notify(FINISHED_NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS was revoked while the download was running.
        }
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            REQUEST_OPEN,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cancelIntent(): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL)
        return PendingIntent.getService(
            this,
            REQUEST_CANCEL,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, "التنزيلات", NotificationManager.IMPORTANCE_LOW).apply {
            description = "تقدّم تنزيل الأفلام والحلقات"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID = 4201
        private const val FINISHED_NOTIFICATION_ID = 4204
        private const val REQUEST_OPEN = 4202
        private const val REQUEST_CANCEL = 4203
        private const val ACTION_CANCEL = "com.aria.stream.downloads.CANCEL"

        /** Starts (or nudges) the service; safe to call when it is already running. */
        fun start(context: Context) {
            val intent = Intent(context, DownloadService::class.java)
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException &&
                    t !is kotlinx.coroutines.TimeoutCancellationException) throw t
                // Android 12+ refuses a foreground service start from the background.
                android.util.Log.w("DownloadService", "Could not start the download service", t)
            }
        }
    }
}
