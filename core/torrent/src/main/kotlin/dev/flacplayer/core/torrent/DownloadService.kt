package dev.flacplayer.core.torrent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private const val CHANNEL = "downloads"
private const val NOTIFICATION = 2001

/** Keeps the process alive, with a notification, while something is downloading. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        val torrents = Torrents.get(this)
        startForeground(NOTIFICATION, notification(torrents.downloads.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        scope.launch {
            torrents.downloads.collect { list ->
                if (!torrents.busy) stopSelf()
                else getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(list))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY

    // Android limits how long this kind of service may run.
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(list: List<Download>): Notification {
        val active = list.filter { it.state == DownloadState.Downloading }
        val percent = if (active.isEmpty()) 0 else (active.sumOf { it.progress.toDouble() } / active.size * 100).toInt()
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading music")
            .setContentText(if (active.size == 1) "${active[0].name} · $percent%" else "$percent%")
            .setProgress(100, percent, active.isEmpty())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            builder.setContentIntent(PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE))
        }
        return builder.build()
    }
}
