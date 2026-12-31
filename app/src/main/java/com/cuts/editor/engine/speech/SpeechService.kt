package com.cuts.editor.engine.speech

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.cuts.editor.MainActivity
import com.cuts.editor.R
import com.cuts.editor.cuts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Something long-running that should carry on, and be seen to, when Cuts is not on screen. */
data class SpeechWork(val title: String, val fraction: Float)

/**
 * Keeps a language-pack download or a captioning run alive when the app is left, with progress
 * and a Cancel button in the notification shade. The work itself lives elsewhere; this only
 * tells Android the process is busy.
 */
class SpeechService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching = false
    private var lastShown = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            cuts.downloads.cancel()
            cuts.captioner.cancel()
        }
        ensureChannel(this)
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(current()), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        }
        if (!watching) {
            watching = true
            scope.launch {
                combine(cuts.downloads.state, cuts.captioner.work) { _, _ -> current() }.collect { work ->
                    if (work == null) {
                        ServiceCompat.stopForeground(this@SpeechService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        val shown = "${work.title} ${(work.fraction * 100).roundToInt()}"
                        if (shown != lastShown) {
                            lastShown = shown
                            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, notification(work))
                        }
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        cuts.downloads.cancel()
        cuts.captioner.cancel()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun current(): SpeechWork? {
        val download = cuts.downloads.state.value
        if (download is DownloadState.Running) {
            val name = SpeechCatalogue.byId(download.packId)?.title ?: "language pack"
            return SpeechWork("Downloading $name", download.fraction)
        }
        return cuts.captioner.work.value
    }

    private fun notification(work: SpeechWork?): Notification {
        val percent = ((work?.fraction ?: 0f) * 100).roundToInt().coerceIn(0, 100)
        val cancel = PendingIntent.getService(
            this, 2,
            Intent(this, SpeechService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            this, 3,
            packageManager.getLaunchIntentForPackage(packageName) ?: Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_export)
            .setContentTitle(work?.title ?: "Finishing")
            .setContentText("$percent%")
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(open)
            .addAction(0, "Cancel", cancel)
            .build()
    }

    companion object {
        const val ACTION_CANCEL = "com.cuts.editor.CANCEL_SPEECH"
        private const val CHANNEL_ID = "speech"
        private const val NOTIFICATION_ID = 43

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, SpeechService::class.java)) }
        }

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Captions and language packs", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Progress while a language pack downloads or captions are being made"
                    setShowBadge(false)
                },
            )
        }
    }
}
