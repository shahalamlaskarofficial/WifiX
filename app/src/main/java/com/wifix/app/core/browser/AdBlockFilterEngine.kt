package com.wifix.app.core.browser

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class MaintainedFilterSource(
    val id: String,
    val name: String,
    val url: String,
    val description: String
)

object MaintainedFilterSources {
    val defaults = listOf(
        MaintainedFilterSource(
            id = "peter_lowe",
            name = "Peter Lowe Ad & Tracker List",
            url = "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext",
            description = "Compact, well-maintained ad & tracking server blocklist (~3.5k domains)"
        ),
        MaintainedFilterSource(
            id = "stevenblack",
            name = "StevenBlack Unified Hosts",
            url = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts",
            description = "Broad adware & malware hosts list (larger RAM footprint)"
        )
    )
}

data class FilterUpdateResult(
    val success: Boolean,
    val ruleCount: Int,
    val sourceName: String,
    val message: String
)

/**
 * Pure parser + fast domain-suffix matcher for Adblock Plus (||domain^) and Hosts (0.0.0.0 domain) lists.
 * Kept Android-free so it can be thoroughly unit-tested on the JVM.
 */
object FilterListParser {

    private val DOMAIN_REGEX = Regex("^[a-z0-9][a-z0-9.-]*\\.[a-z]{2,}$")

    fun parseDomains(rawText: String, maxDomains: Int = 150_000): Set<String> {
        val domains = HashSet<String>(minOf(maxDomains, 8192))
        rawText.lineSequence().forEach { rawLine ->
            if (domains.size >= maxDomains) return@forEach
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("!") || line.startsWith("#") || line.startsWith("[")) {
                return@forEach
            }
            // Skip Adblock exception rules (@@) and cosmetic/element-hiding rules (##, #@#, #?#)
            if (line.startsWith("@@") || line.contains("##") || line.contains("#@#") || line.contains("#?#")) {
                return@forEach
            }

            val extracted = extractDomainFromLine(line) ?: return@forEach
            if (extracted != "localhost" &&
                extracted != "localhost.localdomain" &&
                extracted != "broadcasthost" &&
                DOMAIN_REGEX.matches(extracted)
            ) {
                domains.add(extracted)
            }
        }
        return domains
    }

    private fun extractDomainFromLine(line: String): String? {
        // Adblock Plus domain rule: ||example.com^ or ||example.com^$third-party
        if (line.startsWith("||")) {
            val rest = line.substring(2)
            val endIdx = rest.indexOfFirst { it == '^' || it == '/' || it == '$' || it == '*' }
            val candidate = (if (endIdx >= 0) rest.substring(0, endIdx) else rest)
                .trim()
                .lowercase(Locale.US)
                .trimEnd('.')
            // Ignore rules with paths (we match full domains cleanly)
            if (endIdx >= 0 && rest[endIdx] == '/') return null
            return candidate.takeIf { it.contains('.') }
        }

        // Hosts format: 0.0.0.0 ads.example.com or 127.0.0.1 ads.example.com
        val cleanNoComment = line.substringBefore('#').trim()
        val parts = cleanNoComment.split(Regex("\\s+"))
        if (parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1" || parts[0] == "::1")) {
            return parts[1].trim().lowercase(Locale.US).trimEnd('.')
        }

        // Plain domain list format (one domain per line)
        if (parts.size == 1 && !parts[0].contains('/') && parts[0].contains('.')) {
            return parts[0].lowercase(Locale.US).trimEnd('.')
        }

        return null
    }

    /**
     * Checks exact host and every parent domain suffix against the blocked set in O(labels).
     * Never blocks the page's own primary first-party host so navigation isn't broken unintentionally.
     */
    fun isBlockedHost(
        requestHost: String?,
        pageHost: String?,
        blockedDomains: Set<String>
    ): Boolean {
        val host = requestHost?.lowercase(Locale.US)?.trimEnd('.') ?: return false
        if (host.isEmpty() || blockedDomains.isEmpty()) return false

        // Allow navigating directly to a host only if it's not explicitly listed, or block sub-resources
        if (pageHost != null && host == pageHost.lowercase(Locale.US).trimEnd('.')) {
            return false
        }

        var cursor = host
        while (true) {
            if (blockedDomains.contains(cursor)) return true
            val dot = cursor.indexOf('.')
            if (dot < 0 || dot >= cursor.length - 1) return false
            cursor = cursor.substring(dot + 1)
        }
    }
}

class AdBlockFilterEngine private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val blockedDomainsRef = AtomicReference<Set<String>>(emptySet())
    private val cacheFile = File(File(appContext.filesDir, "filters"), "active_filter_list.txt")

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    init {
        loadFromDiskOrAssets()
    }

    fun ruleCount(): Int = blockedDomainsRef.get().size

    fun shouldBlock(requestUrl: String?, pageUrl: String?): Boolean {
        val reqHost = BrowserUtils.extractHost(requestUrl) ?: return false
        val pageHost = BrowserUtils.extractHost(pageUrl)
        return FilterListParser.isBlockedHost(reqHost, pageHost, blockedDomainsRef.get())
    }

    fun loadFromDiskOrAssets() {
        val baselineText = runCatching {
            appContext.assets.open("wifix_default_filters.txt").bufferedReader().use { it.readText() }
        }.getOrDefault("")

        val combined = HashSet<String>(FilterListParser.parseDomains(baselineText))

        if (cacheFile.exists()) {
            runCatching {
                val cachedText = cacheFile.readText()
                combined.addAll(FilterListParser.parseDomains(cachedText))
            }
        }
        blockedDomainsRef.set(combined)
    }

    suspend fun updateFromSource(source: MaintainedFilterSource): FilterUpdateResult = withContext(Dispatchers.IO) {
        if (!source.url.startsWith("https://")) {
            return@withContext FilterUpdateResult(
                success = false,
                ruleCount = ruleCount(),
                sourceName = source.name,
                message = "Only HTTPS filter list URLs are permitted."
            )
        }

        try {
            val req = Request.Builder()
                .url(source.url)
                .header("User-Agent", "WiFiX-Browser/0.5")
                .build()

            val bodyText = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext FilterUpdateResult(
                        success = false,
                        ruleCount = ruleCount(),
                        sourceName = source.name,
                        message = "Filter list server returned HTTP ${resp.code}."
                    )
                }
                resp.body?.string().orEmpty()
            }

            val parsed = FilterListParser.parseDomains(bodyText)
            if (parsed.size < 50) {
                return@withContext FilterUpdateResult(
                    success = false,
                    ruleCount = ruleCount(),
                    sourceName = source.name,
                    message = "Downloaded list contained too few valid domain rules (${parsed.size})."
                )
            }

            cacheFile.parentFile?.mkdirs()
            cacheFile.writeText(bodyText)
            loadFromDiskOrAssets()

            FilterUpdateResult(
                success = true,
                ruleCount = ruleCount(),
                sourceName = source.name,
                message = "Updated ${source.name}: ${ruleCount()} active ad/tracker domains."
            )
        } catch (e: Exception) {
            FilterUpdateResult(
                success = false,
                ruleCount = ruleCount(),
                sourceName = source.name,
                message = "Filter update failed: ${e.message ?: "network error"}"
            )
        }
    }

    companion object {
        @Volatile
        private var instance: AdBlockFilterEngine? = null

        fun getInstance(context: Context): AdBlockFilterEngine {
            return instance ?: synchronized(this) {
                instance ?: AdBlockFilterEngine(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }
}
