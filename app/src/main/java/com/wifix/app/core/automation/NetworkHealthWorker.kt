package com.wifix.app.core.automation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.wifix.app.MainActivity
import com.wifix.app.R
import com.wifix.app.core.network.ActiveTransportType
import com.wifix.app.core.network.TcpLatencyProbe
import com.wifix.app.data.prefs.AutomationPrefsStore
import kotlinx.coroutines.flow.first
import java.util.Locale

/**
 * Battery-friendly periodic background network health check (WorkManager, min 15 min interval).
 * Checks active network validation and real TCP RTT; emits an outage alert notification only if
 * the user enabled Outage Alerts and connectivity is actually lost or severely degraded.
 */
class NetworkHealthWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = AutomationPrefsStore(applicationContext)
        val config = prefs.configFlow.first()
        if (!config.healthMonitorEnabled) return Result.success()

        val cm = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = cm.activeNetwork
        val caps = active?.let { cm.getNetworkCapabilities(it) }
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true

        if (active == null || !validated) {
            val status = "Outage detected: No validated internet route."
            prefs.recordHealthCheck(status)
            if (config.outageAlertsEnabled) {
                postAlert("WiFiX Network Outage Alert", status)
            }
            return Result.success()
        }

        val probe = TcpLatencyProbe().measure(
            host = "1.1.1.1",
            port = 443,
            samples = 3,
            timeoutMs = 2_000,
            network = active,
            transport = if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                ActiveTransportType.WIFI
            } else {
                ActiveTransportType.CELLULAR
            }
        )

        val avg = probe.averageRttMs
        val status = when {
            avg == null -> "Connectivity degraded: TCP probes to 1.1.1.1 timed out."
            probe.lossPercent >= 50f -> String.format(Locale.US, "High probe loss (%.0f%%), RTT %.0f ms.", probe.lossPercent, avg)
            avg > 220.0 -> String.format(Locale.US, "High latency detected: %.0f ms (jitter %.0f ms).", avg, probe.jitterMs ?: 0.0)
            else -> String.format(Locale.US, "Healthy: %.0f ms RTT, %.0f%% loss.", avg, probe.lossPercent)
        }
        prefs.recordHealthCheck(status)

        if (config.outageAlertsEnabled && (avg == null || probe.lossPercent >= 50f)) {
            postAlert("WiFiX Connectivity Alert", status)
        }
        return Result.success()
    }

    private fun postAlert(title: String, body: String) {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                ALERT_CHANNEL_ID,
                "WiFiX Network Outage Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            nm.createNotificationChannel(ch)
        }
        val openIntent = Intent(applicationContext, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            applicationContext,
            10,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(applicationContext, ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_wifix_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(ALERT_NOTIF_ID, notif) }
    }

    companion object {
        private const val ALERT_CHANNEL_ID = "wifix_outage_alerts"
        private const val ALERT_NOTIF_ID = 7001
    }
}
