package com.wifix.app

import com.wifix.app.core.browser.BrowserUtils
import com.wifix.app.core.router.RouterProtocolUtils
import com.wifix.app.core.security.AppMetadata
import com.wifix.app.core.security.CacheSizeMath
import com.wifix.app.data.prefs.BrowserSearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CacheAndSecurityAuditTest {

    @Test
    fun cacheSizeMath_measuresAndDeletesNestedCacheDirectoriesAccurately() {
        val root = File.createTempFile("wifix_cache_test", "").apply {
            delete()
            mkdirs()
        }
        try {
            val sub = File(root, "WebView").apply { mkdirs() }
            File(root, "a.tmp").writeBytes(ByteArray(1024))
            File(sub, "b.cache").writeBytes(ByteArray(2048))

            assertEquals(3072L, CacheSizeMath.directorySizeBytes(root))
            val freed = CacheSizeMath.deleteDirectoryContents(root)
            assertEquals(3072L, freed)
            assertEquals(0L, CacheSizeMath.directorySizeBytes(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun autoTrimThreshold_triggersOnlyAboveCap() {
        val cap = 35L * 1_048_576L
        assertFalse(CacheSizeMath.shouldAutoTrimCache(20L * 1_048_576L, cap))
        assertTrue(CacheSizeMath.shouldAutoTrimCache(40L * 1_048_576L, cap))
    }

    @Test
    fun securityBoundary_upgradesPublicHttpWhileAllowingLocalLanRouters() {
        // Public HTTP must upgrade to HTTPS under HTTPS-Only mode
        assertEquals(
            "https://example.org/login",
            BrowserUtils.resolveNavigationInput("http://example.org/login", BrowserSearchEngine.DUCKDUCKGO, httpsOnlyMode = true)
        )
        // Local RFC 1918 router portal preserves HTTP so LAN admin portals load cleanly
        assertEquals(
            "http://192.168.31.1",
            BrowserUtils.resolveNavigationInput("http://192.168.31.1", BrowserSearchEngine.DUCKDUCKGO, httpsOnlyMode = true)
        )
        assertTrue(RouterProtocolUtils.isLocalLanHost("192.168.31.1"))
        assertFalse(RouterProtocolUtils.isLocalLanHost("1.1.1.1"))
    }

    @Test
    fun appMetadata_containsDeveloperDetailsAndTerms() {
        assertEquals("Shahalam Laskar", AppMetadata.DEVELOPER_NAME)
        assertTrue(AppMetadata.DEVELOPER_EMAIL.contains("@"))
        assertTrue(AppMetadata.DEVELOPER_GITHUB_URL.startsWith("https://github.com/"))
        assertTrue(AppMetadata.termsPoints.size >= 4)
        assertTrue(AppMetadata.TERMS_VERSION >= 1)
    }
}
