package com.wifix.app

import com.wifix.app.core.download.DownloadCategory
import com.wifix.app.core.download.DownloadMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DownloadMathTest {

    @Test
    fun planSegments_createsContiguousNonOverlappingRanges() {
        val total = 10_000_003L
        val segments = DownloadMath.planSegments(totalBytes = total, requestedThreads = 4, supportsRanges = true)
        assertEquals(4, segments.size)
        assertEquals(0L, segments.first().startByte)
        assertEquals(total - 1L, segments.last().endByte)
        for (i in 1 until segments.size) {
            assertEquals(segments[i - 1].endByte + 1L, segments[i].startByte)
        }
        val coveredBytes = segments.sumOf { (it.endByte - it.startByte) + 1L }
        assertEquals(total, coveredBytes)
    }

    @Test
    fun planSegments_fallsBackToSingleStreamWhenUnsupportedOrSmall() {
        val noRange = DownloadMath.planSegments(totalBytes = 50_000_000L, requestedThreads = 8, supportsRanges = false)
        assertEquals(1, noRange.size)

        val tiny = DownloadMath.planSegments(totalBytes = 100_000L, requestedThreads = 6, supportsRanges = true)
        assertEquals(1, tiny.size)
        assertEquals(0L, tiny.first().startByte)
        assertEquals(99_999L, tiny.first().endByte)
    }

    @Test
    fun categorizeFile_mapsCommonExtensions() {
        assertEquals(DownloadCategory.VIDEO, DownloadMath.categorizeFile("movie.mkv"))
        assertEquals(DownloadCategory.AUDIO, DownloadMath.categorizeFile("track.flac"))
        assertEquals(DownloadCategory.DOCUMENTS, DownloadMath.categorizeFile("report.pdf"))
        assertEquals(DownloadCategory.ARCHIVES, DownloadMath.categorizeFile("backup.zip"))
        assertEquals(DownloadCategory.APPS, DownloadMath.categorizeFile("WiFiX.apk"))
        assertEquals(DownloadCategory.OTHER, DownloadMath.categorizeFile("data.xyz"))
    }

    @Test
    fun resumeValidator_detectsChangedETagOrLastModified() {
        assertTrue(DownloadMath.canSafelyResume("\"v1\"", null, "\"v1\"", null, supportsRanges = true))
        assertFalse(DownloadMath.canSafelyResume("\"v1\"", null, "\"v2\"", null, supportsRanges = true))
        assertFalse(DownloadMath.canSafelyResume("\"v1\"", null, "\"v1\"", null, supportsRanges = false))
    }

    @Test
    fun mobileDataConsent_triggersAboveThresholdOnly() {
        assertFalse(DownloadMath.requiresMobileDataConsent(false, 200_000_000L, 25, false))
        assertFalse(DownloadMath.requiresMobileDataConsent(true, 10_000_000L, 25, false))
        assertTrue(DownloadMath.requiresMobileDataConsent(true, 30_000_000L, 25, false))
        assertFalse(DownloadMath.requiresMobileDataConsent(true, 30_000_000L, 25, true))
    }

    @Test
    fun etaFormatting_andSha256Verification_workAccurately() {
        assertEquals("1m 40s", DownloadMath.formatEta(DownloadMath.estimateEtaSeconds(1000L, 0L, 10L)))
        assertNull(DownloadMath.estimateEtaSeconds(1000L, 0L, 0L))

        val temp = File.createTempFile("wifix_sha_test", ".txt")
        try {
            temp.writeText("WiFiX")
            val sha = DownloadMath.computeSha256(temp)
            assertEquals(64, sha.length)
            assertEquals(true, DownloadMath.verifySha256(sha, sha.uppercase()))
            assertEquals(false, DownloadMath.verifySha256(sha, "0".repeat(64)))
            assertNull(DownloadMath.verifySha256(sha, ""))
        } finally {
            temp.delete()
        }
    }
}
