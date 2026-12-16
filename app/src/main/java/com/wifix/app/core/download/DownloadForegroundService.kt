package com.wifix.app.core.download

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
import com.wifix.app.MainActivity
import com.wifix.app.R
import com.wifix.app.core.network.NetworkMath
import com.wifix.app.data.db.DownloadStatus
import com.wifix.app.data.db.WiFiXDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val initialNotification = buildNotification(
            title = "WiFiX Download Engine",
            text = "Preparing parallel download streams...",
            progressPercent = -1
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                initialNotification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }

        val dao = WiFiXDatabase.getInstance(applicationContext).downloadDao()
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        serviceScope.launch {
            dao.observeAllTasks().collectLatest { tasks ->
                val active = tasks.filter {
                    it.status == DownloadStatus.DOWNLOADING ||
                        it.status == DownloadStatus.PROBING ||
                        it.status == DownloadStatus.VERIFYING
                }

                if (active.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@collectLatest
                }

                val totalSpeedBps = active.sumOf { it.speedBytesPerSec }
                val mbps = NetworkMath.bytesPerSecToMbps(totalSpeedBps)
                val mBps = NetworkMath.bytesPerSecToMBps(totalSpeedBps)

                val knownTotal = active.filter { it.totalBytes > 0L }.sumOf { it.totalBytes }
                val knownDone = active.filter { it.totalBytes > 0L }.sumOf { it.downloadedBytes }
                val pct = if (knownTotal > 0L) {
                    ((knownDone * 100L) / knownTotal).toInt().coerceIn(0, 100)
                } else {
                    -1
                }

                val title = if (active.size == 1) {
                    active.first().fileName
                } else {
                    "${active.size} Active Parallel Downloads"
                }
                val text = String.format(
                    Locale.US,
                    "%.1f Mbps (%.2f MB/s) - %s",
                    mbps,
                    mBps,
                    if (pct >= 0) "$pct%" else NetworkMath.formatByteSize(active.sumOf { it.downloadedBytes })
                )

                manager.notify(NOTIFICATION_ID, buildNotification(title, text, pct))
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(title: String, text: String, progressPercent: Int): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_wifix_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)

        if (progressPercent >= 0) {
            builder.setProgress(100, progressPercent, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "WiFiX Active Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Live progress for active WiFiX parallel downloads"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "wifix_downloads_channel"
        private const val NOTIFICATION_ID = 3001

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, DownloadForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.applicationContext.startForegroundService(intent)
            } else {
                context.applicationContext.startService(intent)
            }
        }
    }
}
