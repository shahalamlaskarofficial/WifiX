package com.wifix.app

import com.wifix.app.core.network.NetworkMath
import com.wifix.app.core.network.WifiBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkMathTest {

    @Test
    fun bytesPerSecConversions_distinguishMbpsFromMBps() {
        val mbps = NetworkMath.bytesPerSecToMbps(1_000_000L)
        val mBps = NetworkMath.bytesPerSecToMBps(1_000_000L)
        assertEquals(8.0, mbps, 0.0001)
        assertEquals(0.95367, mBps, 0.001)
    }

    @Test
    fun wifiBandClassification_covers24_5_and_6GHz() {
        assertEquals(WifiBand.BAND_2_4_GHZ, NetworkMath.classifyWifiBand(2437))
        assertEquals(WifiBand.BAND_5_GHZ, NetworkMath.classifyWifiBand(5180))
        assertEquals(WifiBand.BAND_6_GHZ, NetworkMath.classifyWifiBand(6115))
        assertEquals(WifiBand.UNKNOWN, NetworkMath.classifyWifiBand(null))
    }

    @Test
    fun jitterCalculation_computesMeanAdjacentDelta() {
        val samples = listOf(20.0, 25.0, 15.0, 25.0)
        assertEquals(8.3333, NetworkMath.calculateJitterMs(samples), 0.001)
    }

    @Test
    fun stabilityScore_reflectsRealDegradation() {
        val healthy = NetworkMath.calculateStabilityScore(true, 0f, 2.0, 18.0, -55)
        val degraded = NetworkMath.calculateStabilityScore(true, 20f, 25.0, 140.0, -82)
        val offline = NetworkMath.calculateStabilityScore(false, 0f, 0.0, 0.0, null)
        assertEquals(100, healthy)
        assertTrue(degraded < 40)
        assertEquals(0, offline)
    }
}
