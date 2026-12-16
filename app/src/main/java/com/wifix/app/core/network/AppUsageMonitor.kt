package com.wifix.app.core.network

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppBandwidthUsage(
    val packageName: String,
    val appLabel: String,
    val wifiBytes: Long,
    val mobileBytes: Long
) {
    val totalBytes: Long get() = wifiBytes + mobileBytes
}

/**
 * Reads genuine per-app Wi-Fi and Mobile Data consumption over the last 24 hours
 * using Android's NetworkStatsManager when the user has granted Usage Access (PACKAGE_USAGE_STATS).
 */
class AppUsageMonitor(context: Context) {

    private val appContext = context.applicationContext

    fun hasUsageAccessPermission(): Boolean {
        val appOps = appContext.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                appContext.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                appContext.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    @Suppress("DEPRECATION")
    suspend fun queryLast24HoursTopApps(limit: Int = 8): List<AppBandwidthUsage> = withContext(Dispatchers.IO) {
        if (!hasUsageAccessPermission()) return@withContext emptyList()
        val nsm = appContext.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
            ?: return@withContext emptyList()

        val now = System.currentTimeMillis()
        val start = now - (24L * 60L * 60L * 1000L)

        val wifiByUid = HashMap<Int, Long>()
        val mobileByUid = HashMap<Int, Long>()

        fun accumulate(networkType: Int, target: HashMap<Int, Long>) {
            runCatching {
                nsm.querySummary(networkType, null, start, now).use { stats ->
                    val bucket = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(bucket)
                        val uid = bucket.uid
                        if (uid >= Process.FIRST_APPLICATION_UID) {
                            val total = bucket.rxBytes + bucket.txBytes
                            if (total > 0L) {
                                target[uid] = (target[uid] ?: 0L) + total
                            }
                        }
                    }
                }
            }
        }

        accumulate(ConnectivityManager.TYPE_WIFI, wifiByUid)
        accumulate(ConnectivityManager.TYPE_MOBILE, mobileByUid)

        val allUids = (wifiByUid.keys + mobileByUid.keys).toSet()
        val pm = appContext.packageManager

        allUids.mapNotNull { uid ->
            val wifiBytes = wifiByUid[uid] ?: 0L
            val mobileBytes = mobileByUid[uid] ?: 0L
            if (wifiBytes + mobileBytes <= 0L) return@mapNotNull null

            val pkgs = pm.getPackagesForUid(uid)
            val pkgName = pkgs?.firstOrNull() ?: "uid.$uid"
            val label = runCatching {
                val info = pm.getApplicationInfo(pkgName, 0)
                pm.getApplicationLabel(info).toString()
            }.getOrDefault(pkgName)

            AppBandwidthUsage(
                packageName = pkgName,
                appLabel = label,
                wifiBytes = wifiBytes,
                mobileBytes = mobileBytes
            )
        }
            .sortedByDescending { it.totalBytes }
            .take(limit)
    }
}
