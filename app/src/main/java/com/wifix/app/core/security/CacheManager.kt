package com.wifix.app.core.security

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class CacheBreakdown(
    val appCacheBytes: Long = 0L,
    val webViewCacheBytes: Long = 0L,
    val incompleteDownloadPartBytes: Long = 0L,
    val filterCacheBytes: Long = 0L
) {
    val totalReclaimableBytes: Long
        get() = appCacheBytes + webViewCacheBytes
}

/**
 * Pure utility + Android Cache Manager to keep WiFiX lightweight on RAM and storage.
 * Enforces an automatic soft ceiling on WebView/app cache and lets users wipe caches cleanly.
 */
object CacheSizeMath {
    fun directorySizeBytes(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var total = 0L
        val children = dir.listFiles() ?: return 0L
        for (child in children) {
            total += if (child.isDirectory) directorySizeBytes(child) else child.length()
        }
        return total
    }

    fun deleteDirectoryContents(dir: File?): Long {
        if (dir == null || !dir.exists() || !dir.isDirectory) return 0L
        var freed = 0L
        val children = dir.listFiles() ?: return 0L
        for (child in children) {
            if (child.isDirectory) {
                freed += deleteDirectoryContents(child)
                runCatching { child.delete() }
            } else {
                val len = child.length()
                if (runCatching { child.delete() }.getOrDefault(false)) {
                    freed += len
                }
            }
        }
        return freed
    }

    fun shouldAutoTrimCache(totalCacheBytes: Long, maxAllowedBytes: Long = 40L * 1_048_576L): Boolean {
        return totalCacheBytes > maxAllowedBytes
    }
}

class CacheManager(context: Context) {

    private val appContext = context.applicationContext

    suspend fun inspectCaches(): CacheBreakdown = withContext(Dispatchers.IO) {
        val webViewDir = File(appContext.cacheDir, "WebView")
        val codeCacheDir = appContext.codeCacheDir
        val totalCache = CacheSizeMath.directorySizeBytes(appContext.cacheDir)
        val webViewCache = CacheSizeMath.directorySizeBytes(webViewDir) +
            CacheSizeMath.directorySizeBytes(File(appContext.dataDir, "app_webview/Default/Cache")) +
            CacheSizeMath.directorySizeBytes(File(appContext.dataDir, "app_webview/Default/Code Cache"))
        val appCache = (totalCache - CacheSizeMath.directorySizeBytes(webViewDir)).coerceAtLeast(0L) +
            CacheSizeMath.directorySizeBytes(codeCacheDir)

        val filterCache = CacheSizeMath.directorySizeBytes(File(appContext.filesDir, "filters"))

        val dlBase = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        val partBytes = calculatePartFilesBytes(dlBase)

        CacheBreakdown(
            appCacheBytes = appCache,
            webViewCacheBytes = webViewCache,
            incompleteDownloadPartBytes = partBytes,
            filterCacheBytes = filterCache
        )
    }

    suspend fun clearBrowserCache(): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        freed += CacheSizeMath.deleteDirectoryContents(File(appContext.cacheDir, "WebView"))
        freed += CacheSizeMath.deleteDirectoryContents(File(appContext.dataDir, "app_webview/Default/Cache"))
        freed += CacheSizeMath.deleteDirectoryContents(File(appContext.dataDir, "app_webview/Default/Code Cache"))
        freed += CacheSizeMath.deleteDirectoryContents(File(appContext.dataDir, "app_webview/Default/GPUCache"))
        freed
    }

    suspend fun clearAllAppCaches(): Long = withContext(Dispatchers.IO) {
        var freed = clearBrowserCache()
        freed += CacheSizeMath.deleteDirectoryContents(appContext.cacheDir)
        freed += CacheSizeMath.deleteDirectoryContents(appContext.externalCacheDir)
        freed
    }

    suspend fun trimIfExceedsCap(maxMb: Int = 35): Long = withContext(Dispatchers.IO) {
        val info = inspectCaches()
        val capBytes = maxMb.coerceAtLeast(10).toLong() * 1_048_576L
        if (CacheSizeMath.shouldAutoTrimCache(info.totalReclaimableBytes, capBytes)) {
            clearBrowserCache()
        } else {
            0L
        }
    }

    private fun calculatePartFilesBytes(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile && f.name.endsWith(".part")) {
                total += f.length()
            }
        }
        return total
    }
}
