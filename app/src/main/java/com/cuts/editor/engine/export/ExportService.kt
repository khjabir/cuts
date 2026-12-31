package com.cuts.editor.engine.export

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
import com.cuts.editor.MainActivity
import com.cuts.editor.R
import com.cuts.editor.cuts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Keeps an export running when Cuts is not on screen. The rendering itself belongs to
 * [ExportController]; this service only tells Android the process is busy, shows progress in the
 * notification shade and offers a Cancel button there.
 */
class ExportService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching = false
    private var lastShown = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = cuts.exports
        if (intent?.action == ACTION_CANCEL) controller.cancel()

        // Must happen within seconds of being started, whatever the export is doing by now.
        val type = if (Build.VERSION.SDK_INT >= 35) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        ensureChannel(this)
        runCatching { ServiceCompat.startForeground(this, PROGRESS_ID, progressNotification(controller.state.value), type) }

        if (!watching) {
            watching = true
            scope.launch {
                controller.state.collect { state ->
                    when (state) {
                        is ExportState.Running -> {
                            val percent = (state.fraction * 100).roundToInt()
                            if (percent != lastShown) {
                                lastShown = percent
                                notifications().notify(PROGRESS_ID, progressNotification(state))
                            }
                        }
                        else -> finish(state)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    /** Android 15 caps how long this kind of service may run in a day. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        cuts.exports.stopBySystem()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun finish(state: ExportState) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        when (state) {
            is ExportState.Done -> notifications().notify(
                RESULT_ID,
                resultNotification(
                    title = if (state.files.size > 1) "${state.files.size} parts saved" else "Video saved",
                    text = "${state.projectName} is in Movies/Cuts. Tap to share it.",
                    projectId = state.projectId,
                ),
            )
            is ExportState.Failed -> notifications().notify(
                RESULT_ID,
                resultNotification("Export didn't finish", state.message, state.projectId),
            )
            else -> Unit
        }
        stopSelf()
    }

    private fun notifications() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun progressNotification(state: ExportState): Notification {
        val running = state as? ExportState.Running
        val percent = ((running?.fraction ?: 0f) * 100).roundToInt().coerceIn(0, 100)
        val cancel = PendingIntent.getService(
            this, 1,
            Intent(this, ExportService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = when {
            running == null -> "Finishing export"
            running.parts > 1 -> "Exporting part ${running.part + 1} of ${running.parts}"
            else -> "Exporting ${running.projectName}"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_export)
            .setContentTitle(title)
            .setContentText("$percent%")
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(running?.projectId))
            .addAction(0, "Cancel", cancel)
            .build()
    }

    private fun resultNotification(title: String, text: String, projectId: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_export)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(projectId))
            .build()

    /**
     * Brings the existing task forward exactly as the launcher icon would; if the task is gone,
     * the fresh activity reads the project id and opens that draft.
     */
    private fun openApp(projectId: String?): PendingIntent {
        val intent = (packageManager.getLaunchIntentForPackage(packageName) ?: Intent(this, MainActivity::class.java))
            .apply { if (projectId != null) putExtra(MainActivity.EXTRA_PROJECT_ID, projectId) }
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    companion object {
        const val ACTION_CANCEL = "com.cuts.editor.CANCEL_EXPORT"
        private const val CHANNEL_ID = "exports"
        private const val PROGRESS_ID = 41
        private const val RESULT_ID = 42

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Exports", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Progress while a video is being exported, and a note when it is saved"
                    setShowBadge(false)
                },
            )
        }

        /** Removes the "saved" note once the person is looking at the result in the app. */
        fun clearResult(context: Context) {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(RESULT_ID)
        }
    }
}
