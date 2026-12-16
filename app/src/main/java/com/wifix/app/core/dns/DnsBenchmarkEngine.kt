package com.wifix.app.core.dns

import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.security.SecureRandom

data class DnsProviderSpec(
    val id: String,
    val name: String,
    val primaryIp: String,
    val secondaryIp: String,
    val dotHostname: String,
    val privacyNote: String
)

data class DnsBenchmarkResult(
    val provider: DnsProviderSpec,
    val avgMs: Double?,
    val minMs: Double?,
    val maxMs: Double?,
    val successCount: Int,
    val totalQueries: Int,
    val reliabilityPercent: Int,
    val errorNote: String? = null
)

object BuiltInDnsProviders {
    val defaults = listOf(
        DnsProviderSpec(
            id = "cloudflare",
            name = "Cloudflare",
            primaryIp = "1.1.1.1",
            secondaryIp = "1.0.0.1",
            dotHostname = "1dot1dot1dot1.cloudflare-dns.com",
            privacyNote = "Fast anycast, privacy-focused"
        ),
        DnsProviderSpec(
            id = "google",
            name = "Google Public DNS",
            primaryIp = "8.8.8.8",
            secondaryIp = "8.8.4.4",
            dotHostname = "dns.google",
            privacyNote = "High global reliability"
        ),
        DnsProviderSpec(
            id = "quad9",
            name = "Quad9 Security",
            primaryIp = "9.9.9.9",
            secondaryIp = "149.112.112.112",
            dotHostname = "dns.quad9.net",
            privacyNote = "Blocks known malicious domains"
        ),
        DnsProviderSpec(
            id = "adguard",
            name = "AdGuard DNS",
            primaryIp = "94.140.14.14",
            secondaryIp = "94.140.15.15",
            dotHostname = "dns.adguard-dns.com",
            privacyNote = "DNS-level ad & tracker filtering"
        ),
        DnsProviderSpec(
            id = "opendns",
            name = "Cisco OpenDNS",
            primaryIp = "208.67.222.222",
            secondaryIp = "208.67.220.220",
            dotHostname = "dns.opendns.com",
            privacyNote = "Phishing protection"
        ),
        DnsProviderSpec(
            id = "mullvad",
            name = "Mullvad DNS",
            primaryIp = "194.242.2.2",
            secondaryIp = "194.242.2.3",
            dotHostname = "dns.mullvad.net",
            privacyNote = "No-logging privacy resolver"
        )
    )
}

/**
 * Benchmarks real DNS providers by sending uncached RFC 1035 UDP port 53 queries directly
 * through the active Android Network handle.
 */
class DnsBenchmarkEngine {

    private val random = SecureRandom()
    private val probeDomains = listOf(
        "cloudflare.com",
        "github.com",
        "wikipedia.org",
        "google.com"
    )

    suspend fun benchmarkAll(
        activeNetwork: Network?,
        systemDnsIp: String? = null,
        onProgress: (completed: Int, total: Int, currentName: String) -> Unit
    ): List<DnsBenchmarkResult> = withContext(Dispatchers.IO) {
        val providers = buildList {
            if (!systemDnsIp.isNullOrBlank() && systemDnsIp.contains('.')) {
                add(
                    DnsProviderSpec(
                        id = "system",
                        name = "Current System DNS",
                        primaryIp = systemDnsIp,
                        secondaryIp = "",
                        dotHostname = "",
                        privacyNote = "Active DHCP / ISP resolver"
                    )
                )
            }
            addAll(BuiltInDnsProviders.defaults)
        }

        val results = mutableListOf<DnsBenchmarkResult>()
        providers.forEachIndexed { idx, provider ->
            onProgress(idx, providers.size, provider.name)
            results.add(benchmarkSingleProvider(provider, activeNetwork))
        }
        onProgress(providers.size, providers.size, "Done")

        // Rank by reliability first (>= 75% preferred), then lowest average latency
        results.sortedWith(
            compareByDescending<DnsBenchmarkResult> { it.reliabilityPercent >= 75 }
                .thenByDescending { it.reliabilityPercent }
                .thenBy { it.avgMs ?: Double.MAX_VALUE }
        )
    }

    private fun benchmarkSingleProvider(
        provider: DnsProviderSpec,
        network: Network?
    ): DnsBenchmarkResult {
        val rtts = mutableListOf<Double>()
        var lastErr: String? = null

        val targetAddr = runCatching {
            InetAddress.getByName(provider.primaryIp)
        }.getOrNull() ?: return DnsBenchmarkResult(
            provider = provider,
            avgMs = null,
            minMs = null,
            maxMs = null,
            successCount = 0,
            totalQueries = probeDomains.size,
            reliabilityPercent = 0,
            errorNote = "Invalid DNS IP"
        )

        for (domain in probeDomains) {
            val txId = random.nextInt(0xFFFF)
            val query = DnsWireCodec.buildAQuery(domain, txId)
            try {
                DatagramSocket().use { socket ->
                    network?.bindSocket(socket)
                    socket.soTimeout = 1_600
                    val sendPkt = DatagramPacket(query, query.size, targetAddr, 53)
                    val recvBuf = ByteArray(512)
                    val recvPkt = DatagramPacket(recvBuf, recvBuf.size)

                    val startNs = System.nanoTime()
                    socket.send(sendPkt)
                    socket.receive(recvPkt)
                    val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0

                    val parsed = DnsWireCodec.parseResponse(recvPkt.data, recvPkt.length, txId)
                    if (parsed != null && parsed.isNoError) {
                        rtts.add(elapsedMs)
                    } else {
                        lastErr = "DNS RCODE ${parsed?.responseCode ?: -1}"
                    }
                }
            } catch (e: Exception) {
                lastErr = e.message ?: "UDP timeout (port 53 blocked or unreachable)"
            }
        }

        val reliability = ((rtts.size * 100) / probeDomains.size).coerceIn(0, 100)
        return DnsBenchmarkResult(
            provider = provider,
            avgMs = rtts.takeIf { it.isNotEmpty() }?.average(),
            minMs = rtts.minOrNull(),
            maxMs = rtts.maxOrNull(),
            successCount = rtts.size,
            totalQueries = probeDomains.size,
            reliabilityPercent = reliability,
            errorNote = if (rtts.size < probeDomains.size) lastErr else null
        )
    }
}
