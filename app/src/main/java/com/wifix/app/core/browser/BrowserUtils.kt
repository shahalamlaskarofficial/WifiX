package com.wifix.app.core.browser

import com.wifix.app.core.router.RouterProtocolUtils
import com.wifix.app.data.prefs.BrowserSearchEngine
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

data class InterceptedDownload(
    val url: String,
    val suggestedFileName: String,
    val mimeType: String?,
    val contentLength: Long,
    val sourcePageUrl: String?,
    val isPrivateTab: Boolean,
    val canUseMultiThreadHttp: Boolean,
    val limitationNote: String
)

object BrowserUtils {

    private val DOWNLOAD_EXTENSIONS = setOf(
        "apk", "apks", "xapk", "zip", "rar", "7z", "tar", "gz", "xz", "bz2",
        "iso", "img", "dmg", "exe", "msi", "deb", "rpm", "bin",
        "pdf", "epub", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv",
        "mp4", "mkv", "webm", "avi", "mov", "mp3", "flac", "wav", "ogg", "m4a", "aac"
    )

    private val HOST_PATTERN = Regex("^[a-zA-Z0-9-]+(\\.[a-zA-Z0-9-]+)+(:\\d{1,5})?(/.*)?$")

    /**
     * Resolves omnibox text into either a navigable HTTPS URL or a search query on the chosen engine.
     */
    fun resolveNavigationInput(
        rawInput: String,
        searchEngine: BrowserSearchEngine,
        httpsOnlyMode: Boolean
    ): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return searchEngine.homeUrl

        val lower = trimmed.lowercase(Locale.US)
        if (lower.startsWith("https://")) {
            return trimmed
        }
        if (lower.startsWith("http://")) {
            val host = extractHost(trimmed)
            if (host != null && RouterProtocolUtils.isLocalLanHost(host)) {
                return trimmed
            }
            return if (httpsOnlyMode) {
                "https://" + trimmed.substring(7)
            } else {
                trimmed
            }
        }
        if (lower == "about:blank") return "about:blank"

        // If input has no spaces and looks like a domain/host, navigate directly via HTTPS
        if (!trimmed.contains(" ") && HOST_PATTERN.matches(trimmed)) {
            return "https://$trimmed"
        }

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        return searchEngine.queryTemplate.replace("%s", encoded)
    }

    fun extractHost(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return runCatching {
            URI(url).host?.lowercase(Locale.US)?.trimEnd('.')
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun isSecureHttps(url: String?): Boolean {
        return url?.startsWith("https://", ignoreCase = true) == true
    }

    fun isLikelyDownloadUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase(Locale.US)
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false
        val path = lower.substringBefore('?').substringBefore('#')
        val lastSegment = path.substringAfterLast('/', "")
        val ext = lastSegment.substringAfterLast('.', "")
        return ext.isNotEmpty() && ext in DOWNLOAD_EXTENSIONS
    }

    /**
     * Classifies a browser-detected download honestly, explaining technical limitations
     * of multi-network bonding and HTTP acceleration when applicable.
     */
    fun classifyInterceptedDownload(
        url: String,
        suggestedFileName: String,
        mimeType: String?,
        contentLength: Long,
        sourcePageUrl: String?,
        isPrivateTab: Boolean
    ): InterceptedDownload {
        val lower = url.lowercase(Locale.US)
        return when {
            lower.startsWith("blob:") || lower.startsWith("data:") -> {
                InterceptedDownload(
                    url = url,
                    suggestedFileName = suggestedFileName,
                    mimeType = mimeType,
                    contentLength = contentLength,
                    sourcePageUrl = sourcePageUrl,
                    isPrivateTab = isPrivateTab,
                    canUseMultiThreadHttp = false,
                    limitationNote = "This link uses a browser-memory blob:/data: URI instead of an HTTP URL. Multi-threaded acceleration and Wi-Fi + Mobile bonding cannot intercept in-memory JavaScript blobs."
                )
            }
            lower.startsWith("http://") -> {
                InterceptedDownload(
                    url = url,
                    suggestedFileName = suggestedFileName,
                    mimeType = mimeType,
                    contentLength = contentLength,
                    sourcePageUrl = sourcePageUrl,
                    isPrivateTab = isPrivateTab,
                    canUseMultiThreadHttp = false,
                    limitationNote = "Cleartext HTTP downloads are blocked by WiFiX HTTPS security policy. Switch to an https:// mirror to accelerate safely."
                )
            }
            else -> {
                val hasAuthHints = lower.contains("token=") ||
                    lower.contains("signature=") ||
                    lower.contains("expires=") ||
                    lower.contains("auth=")
                val note = if (hasAuthHints) {
                    "Signed/session URL detected. Multi-network Wi-Fi + Mobile bonding may be rejected by servers that lock signed links to a single IP address—use Auto (single network) if bonded segments return HTTP 403."
                } else {
                    "Multi-network Wi-Fi + Mobile bonding combines bandwidth only when the server supports HTTP Range requests and allows simultaneous connections from two IPs. Otherwise WiFiX falls back safely."
                }
                InterceptedDownload(
                    url = url,
                    suggestedFileName = suggestedFileName,
                    mimeType = mimeType,
                    contentLength = contentLength,
                    sourcePageUrl = sourcePageUrl,
                    isPrivateTab = isPrivateTab,
                    canUseMultiThreadHttp = true,
                    limitationNote = note
                )
            }
        }
    }
}
