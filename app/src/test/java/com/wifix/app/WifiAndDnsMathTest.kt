package com.wifix.app

import com.wifix.app.core.dns.DnsWireCodec
import com.wifix.app.core.network.WifiBand
import com.wifix.app.core.wifi.ScannedAccessPoint
import com.wifix.app.core.wifi.WifiOptimizationMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class WifiAndDnsMathTest {

    @Test
    fun frequencyToChannel_maps24_5_and_6GhzAccurately() {
        assertEquals(1, WifiOptimizationMath.frequencyToChannel(2412))
        assertEquals(6, WifiOptimizationMath.frequencyToChannel(2437))
        assertEquals(11, WifiOptimizationMath.frequencyToChannel(2462))
        assertEquals(14, WifiOptimizationMath.frequencyToChannel(2484))
        assertEquals(36, WifiOptimizationMath.frequencyToChannel(5180))
        assertEquals(149, WifiOptimizationMath.frequencyToChannel(5745))
        assertEquals(1, WifiOptimizationMath.frequencyToChannel(5955))
        assertEquals(37, WifiOptimizationMath.frequencyToChannel(6135))
    }

    @Test
    fun congestionAnalyzer_recommendsCleanestNonOverlapping24GhzChannel() {
        val crowded = listOf(
            ScannedAccessPoint("AP1", "00:11", 2412, 1, WifiBand.BAND_2_4_GHZ, -48, "WPA2"),
            ScannedAccessPoint("AP2", "00:12", 2417, 2, WifiBand.BAND_2_4_GHZ, -52, "WPA2"),
            ScannedAccessPoint("AP3", "00:13", 2437, 6, WifiBand.BAND_2_4_GHZ, -55, "WPA2"),
            ScannedAccessPoint("AP4", "00:14", 2437, 6, WifiBand.BAND_2_4_GHZ, -60, "WPA2")
        )
        val report = WifiOptimizationMath.analyzeBandCongestion(WifiBand.BAND_2_4_GHZ, crowded)
        assertEquals(4, report.totalAps)
        // Channels 1 and 6 are crowded; channel 11 has 0 overlapping APs
        assertEquals(11, report.recommendedChannel)
        val ch1 = report.channels.first { it.channel == 1 }
        val ch11 = report.channels.first { it.channel == 11 }
        assertTrue(ch1.congestionPercent > ch11.congestionPercent)
    }

    @Test
    fun dnsWireCodec_buildsValidQueryAndParsesARecordResponse() {
        val txId = 0x4A2B
        val query = DnsWireCodec.buildAQuery("example.com", txId)
        assertTrue(query.size > 12)
        assertEquals(0x4A.toByte(), query[0])
        assertEquals(0x2B.toByte(), query[1])

        // Synthesize a standard RFC 1035 DNS response copying the question and adding 1 A-record (93.184.216.34)
        val resp = ByteArrayOutputStream()
        resp.write(query)
        val headerPatched = resp.toByteArray()
        headerPatched[2] = 0x81.toByte() // QR=1, RD=1
        headerPatched[3] = 0x80.toByte() // RA=1, RCODE=0 (NOERROR)
        headerPatched[7] = 0x01.toByte() // ANCOUNT=1

        val fullResp = ByteArrayOutputStream()
        fullResp.write(headerPatched)
        // Answer: pointer to offset 12 (0xC0 0x0C), Type A (1), Class IN (1), TTL 300, RDLENGTH 4, IP 93.184.216.34
        fullResp.write(
            byteArrayOf(
                0xC0.toByte(), 0x0C,
                0x00, 0x01,
                0x00, 0x01,
                0x00, 0x00, 0x01, 0x2C,
                0x00, 0x04,
                93, 184.toByte(), 216.toByte(), 34
            )
        )
        val bytes = fullResp.toByteArray()
        val parsed = DnsWireCodec.parseResponse(bytes, bytes.size, txId)
        assertNotNull(parsed)
        assertTrue(parsed!!.isNoError)
        assertEquals(1, parsed.answerCount)
        assertEquals(listOf("93.184.216.34"), parsed.resolvedIpv4)

        // Mismatched transaction ID must be rejected
        assertNull(DnsWireCodec.parseResponse(bytes, bytes.size, 0x1111))
    }
}
