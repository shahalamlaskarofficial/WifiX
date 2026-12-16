package com.wifix.app

import com.wifix.app.core.browser.BrowserUtils
import com.wifix.app.core.browser.FilterListParser
import com.wifix.app.data.prefs.BrowserSearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserFilterAndUtilsTest {

    @Test
    fun filterListParser_parsesAdblockAndHostsWhileSkippingCommentsAndExceptions() {
        val sample = listOf(
            "! Comment line",
            "# Hosts comment",
            "[Adblock Plus 2.0]",
            "||doubleclick.net^",
            "||ads.example.org^$" + "third-party",
            "@@||allowed.example.org^",
            "example.com##.banner-ad",
            "0.0.0.0 tracker.metrics.io",
            "127.0.0.1 localhost",
            "127.0.0.1 pixel.adserver.net # inline comment",
            "plain.telemetry.co"
        ).joinToString("\n")

        val domains = FilterListParser.parseDomains(sample)
        assertTrue(domains.contains("doubleclick.net"))
        assertTrue(domains.contains("ads.example.org"))
        assertTrue(domains.contains("tracker.metrics.io"))
        assertTrue(domains.contains("pixel.adserver.net"))
        assertTrue(domains.contains("plain.telemetry.co"))

        assertFalse(domains.contains("allowed.example.org"))
        assertFalse(domains.contains("localhost"))
        assertFalse(domains.contains("example.com"))
    }

    @Test
    fun filterMatcher_blocksSubdomainsAndProtectsFirstPartyHost() {
        val blocked = setOf("doubleclick.net", "tracker.io")

        assertTrue(FilterListParser.isBlockedHost("stats.g.doubleclick.net", "news.site.com", blocked))
        assertTrue(FilterListParser.isBlockedHost("tracker.io", "news.site.com", blocked))
        assertFalse(FilterListParser.isBlockedHost("cdn.news.site.com", "news.site.com", blocked))
        // Primary page host itself is never blocked by third-party subresource filter
        assertFalse(FilterListParser.isBlockedHost("tracker.io", "tracker.io", blocked))
    }

    @Test
    fun navigationResolver_handlesDomainsSearchQueriesAndHttpsUpgrades() {
        assertEquals(
            "https://example.com/path",
            BrowserUtils.resolveNavigationInput("http://example.com/path", BrowserSearchEngine.DUCKDUCKGO, httpsOnlyMode = true)
        )
        assertEquals(
            "https://github.com/shahalamlaskarofficial",
            BrowserUtils.resolveNavigationInput("github.com/shahalamlaskarofficial", BrowserSearchEngine.DUCKDUCKGO, httpsOnlyMode = true)
        )
        assertEquals(
            "https://duckduckgo.com/?q=kotlin+coroutines",
            BrowserUtils.resolveNavigationInput("kotlin coroutines", BrowserSearchEngine.DUCKDUCKGO, httpsOnlyMode = true)
        )
        assertEquals(
            "https://search.brave.com/search?q=wifi+6",
            BrowserUtils.resolveNavigationInput("wifi 6", BrowserSearchEngine.BRAVE, httpsOnlyMode = true)
        )
    }

    @Test
    fun downloadDetectionAndLimitationClassifier_behaveHonestly() {
        assertTrue(BrowserUtils.isLikelyDownloadUrl("https://cdn.example.com/builds/WiFiX-v0.5.apk?ref=1"))
        assertTrue(BrowserUtils.isLikelyDownloadUrl("https://files.example.com/archive.zip"))
        assertFalse(BrowserUtils.isLikelyDownloadUrl("https://example.com/article/speed-test"))

        val blob = BrowserUtils.classifyInterceptedDownload(
            url = "blob:https://example.com/1234",
            suggestedFileName = "export.pdf",
            mimeType = "application/pdf",
            contentLength = -1L,
            sourcePageUrl = "https://example.com",
            isPrivateTab = false
        )
        assertFalse(blob.canUseMultiThreadHttp)
        assertTrue(blob.limitationNote.contains("blob:", ignoreCase = true))

        val signed = BrowserUtils.classifyInterceptedDownload(
            url = "https://cdn.example.com/file.zip?token=abc&expires=999",
            suggestedFileName = "file.zip",
            mimeType = "application/zip",
            contentLength = 50_000_000L,
            sourcePageUrl = "https://example.com",
            isPrivateTab = false
        )
        assertTrue(signed.canUseMultiThreadHttp)
        assertTrue(signed.limitationNote.contains("IP", ignoreCase = false))
    }
}
