package com.wifix.app.core.download

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

data class ByteSegmentSpec(
    val index: Int,
    val startByte: Long,
    val endByte: Long
)

object DownloadCategory {
    const val ALL = "All"
    const val VIDEO = "Video"
    const val AUDIO = "Audio"
    const val DOCUMENTS = "Documents"
    const val ARCHIVES = "Archives"
    const val APPS = "Apps"
    const val OTHER = "Other"

    val filterTabs = listOf(ALL, VIDEO, AUDIO, DOCUMENTS, ARCHIVES, APPS, OTHER)
}

object DownloadMath {

    private const val MIN_SEGMENT_BYTES = 512L * 1024L // 512 KB minimum chunk per thread

    /**
     * Computes contiguous, non-overlapping byte ranges [startByte, endByte] inclusive.
     * Falls back to a single segment when Range requests are unsupported, file size is unknown,
     * or file size is too small to benefit from parallel streams.
     */
    fun planSegments(
        totalBytes: Long,
        requestedThreads: Int,
        supportsRanges: Boolean
    ): List<ByteSegmentSpec> {
        if (!supportsRanges || totalBytes <= 0L) {
            val end = if (totalBytes > 0L) totalBytes - 1L else -1L
            return listOf(ByteSegmentSpec(index = 0, startByte = 0L, endByte = end))
        }

        val maxBySize = (totalBytes / MIN_SEGMENT_BYTES).toInt().coerceAtLeast(1)
        val count = requestedThreads.coerceIn(1, 16).coerceAtMost(maxBySize)
        if (count <= 1) {
            return listOf(ByteSegmentSpec(index = 0, startByte = 0L, endByte = totalBytes - 1L))
        }

        val baseSize = totalBytes / count
        val remainder = totalBytes % count
        val result = ArrayList<ByteSegmentSpec>(count)
        var cursor = 0L
        for (i in 0 until count) {
            val extra = if (i < remainder) 1L else 0L
            val length = baseSize + extra
            val end = cursor + length - 1L
            result.add(ByteSegmentSpec(index = i, startByte = cursor, endByte = end))
            cursor = end + 1L
        }
        return result
    }

    fun categorizeFile(fileName: String, mimeType: String? = null): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        val mime = mimeType?.lowercase(Locale.US).orEmpty()

        return when {
            ext in setOf("mp4", "mkv", "webm", "avi", "mov", "flv", "m4v", "3gp") || mime.startsWith("video/") ->
                DownloadCategory.VIDEO
            ext in setOf("mp3", "aac", "flac", "wav", "ogg", "m4a", "opus") || mime.startsWith("audio/") ->
                DownloadCategory.AUDIO
            ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "epub") ||
                mime.contains("pdf") || mime.startsWith("text/") ->
                DownloadCategory.DOCUMENTS
            ext in setOf("zip", "rar", "7z", "tar", "gz", "xz", "bz2", "iso", "img") ->
                DownloadCategory.ARCHIVES
            ext in setOf("apk", "apks", "xapk", "aab", "exe", "msi", "dmg", "deb", "bin") ->
                DownloadCategory.APPS
            else -> DownloadCategory.OTHER
        }
    }

    fun sanitizeFileName(rawName: String?, fallbackUrl: String): String {
        val candidate = rawName
            ?.trim()
            ?.removeSurrounding("\"")
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            .takeIf { !it.isNullOrBlank() }
            ?: fallbackUrl
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('/')
                .takeIf { it.isNotBlank() && it.contains('.') }
            ?: "wifix_download_${System.currentTimeMillis()}.bin"

        val cleaned = candidate.replace(Regex("[^a-zA-Z0-9._() -]"), "_").trim()
        return cleaned.ifBlank { "wifix_download_${System.currentTimeMillis()}.bin" }.take(120)
    }

    fun extractFileNameFromContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8Match = Regex("filename\\*=UTF-8''([^;\r\n]+)", RegexOption.IGNORE_CASE).find(header)
        if (utf8Match != null) {
            return runCatching {
                java.net.URLDecoder.decode(utf8Match.groupValues[1].trim(), "UTF-8")
            }.getOrNull()
        }
        val plainMatch = Regex("filename=\"?([^\";\r\n]+)\"?", RegexOption.IGNORE_CASE).find(header)
        return plainMatch?.groupValues?.getOrNull(1)?.trim()
    }

    /**
     * Checks whether a cached download can be safely resumed against the server's latest validators.
     */
    fun canSafelyResume(
        storedETag: String?,
        storedLastModified: String?,
        serverETag: String?,
        serverLastModified: String?,
        supportsRanges: Boolean
    ): Boolean {
        if (!supportsRanges) return false
        if (!storedETag.isNullOrBlank() && !serverETag.isNullOrBlank()) {
            return storedETag == serverETag
        }
        if (!storedLastModified.isNullOrBlank() && !serverLastModified.isNullOrBlank()) {
            return storedLastModified == serverLastModified
        }
        // If server never provided validators, only resume when Range is still supported
        return storedETag.isNullOrBlank() && storedLastModified.isNullOrBlank()
    }

    fun requiresMobileDataConsent(
        isMeteredConnection: Boolean,
        totalBytes: Long,
        thresholdMb: Int,
        alreadyApproved: Boolean
    ): Boolean {
        if (!isMeteredConnection || alreadyApproved) return false
        val thresholdBytes = thresholdMb.coerceAtLeast(1).toLong() * 1_048_576L
        // Unknown size on mobile data also prompts if threshold is low
        return totalBytes < 0L || totalBytes >= thresholdBytes
    }

    fun estimateEtaSeconds(totalBytes: Long, downloadedBytes: Long, speedBytesPerSec: Long): Long? {
        if (totalBytes <= 0L || speedBytesPerSec <= 0L) return null
        val remaining = (totalBytes - downloadedBytes).coerceAtLeast(0L)
        if (remaining == 0L) return 0L
        return remaining / speedBytesPerSec
    }

    fun formatEta(seconds: Long?): String {
        if (seconds == null) return "--"
        if (seconds <= 0L) return "0s"
        val hours = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return when {
            hours > 0 -> String.format(Locale.US, "%dh %02dm", hours, mins)
            mins > 0 -> String.format(Locale.US, "%dm %02ds", mins, secs)
            else -> String.format(Locale.US, "%ds", secs)
        }
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { b -> "%02x".format(b) }
    }

    fun verifySha256(actualHex: String, expectedHex: String?): Boolean? {
        val cleanExpected = expectedHex?.trim()?.lowercase(Locale.US).orEmpty()
        if (cleanExpected.isEmpty()) return null
        return actualHex.lowercase(Locale.US) == cleanExpected
    }
}
