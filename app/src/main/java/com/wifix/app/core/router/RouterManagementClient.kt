package com.wifix.app.core.router

import android.net.Network
import com.wifix.app.core.security.RouterConnectionConfig
import com.wifix.app.data.db.RouterBackupEntity
import com.wifix.app.data.db.WifiRouterDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException

data class RouterSyncState(
    val authenticated: Boolean = false,
    val sessionToken: String? = null,
    val compatibility: RouterCompatibilityReport = RouterCompatibilityReport(),
    val clients: List<RouterClientDevice> = emptyList(),
    val currentSqm: SqmConfigSnapshot? = null,
    val statusNote: String = ""
)

/**
 * Authorized local router integration client.
 * - Strictly validates RFC 1918 LAN targets before sending any request or credentials.
 * - Automatically probes preferred scheme first, then falls back cleanly between HTTP (80) and HTTPS (443).
 * - Reports exact transport errors (self-signed router cert, closed port, etc.) instead of generic failures.
 * - Detects OpenWrt ubus, Xiaomi MiWiFi (192.168.31.1), JioFiber/AirFiber, MikroTik REST, AsusWRT, and generic gateways.
 */
class RouterManagementClient(
    private val dao: WifiRouterDao
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private data class HttpProbeOutcome(
        val code: Int? = null,
        val serverHeader: String? = null,
        val authHeader: String? = null,
        val body: String = "",
        val sslSelfSigned: Boolean = false,
        val errorMessage: String? = null
    )

    suspend fun detectCompatibility(
        config: RouterConnectionConfig,
        wifiNetwork: Network?
    ): RouterCompatibilityReport = withContext(Dispatchers.IO) {
        val host = config.host.trim()
        if (!RouterProtocolUtils.isLocalLanHost(host)) {
            return@withContext RouterCompatibilityReport(
                host = host,
                platform = RouterPlatform.UNKNOWN,
                isReachable = false,
                summary = "Blocked for safety: Router host must be a local RFC 1918 LAN address (192.168.x.x, 10.x.x.x, 172.16-31.x.x, or .lan)."
            )
        }

        val client = buildLanClient(wifiNetwork)
        val candidateBases = buildCandidateBaseUrls(config)
        var lastError: String? = null
        var sawSelfSignedHttps = false

        for (baseUrl in candidateBases) {
            // 1. Probe OpenWrt /ubus JSON-RPC
            val ubusRes = executePost(
                client = client,
                url = "$baseUrl/ubus",
                body = """{"jsonrpc":"2.0","id":1,"method":"list","params":["00000000000000000000000000000000"]}"""
            )
            if (ubusRes.sslSelfSigned) sawSelfSignedHttps = true
            if (ubusRes.errorMessage != null) lastError = ubusRes.errorMessage

            if (ubusRes.code != null && (ubusRes.body.contains("jsonrpc") || (ubusRes.code == 200 && ubusRes.body.contains("result")))) {
                return@withContext RouterCompatibilityReport(
                    host = host,
                    portalUrl = baseUrl,
                    platform = RouterPlatform.OPENWRT_UBUS,
                    isReachable = true,
                    supportsApiAuth = true,
                    supportsSqm = false,
                    supportsDeviceQos = false,
                    supportsClientList = true,
                    serverBanner = ubusRes.serverHeader ?: "uhttpd / OpenWrt",
                    summary = "OpenWrt ubus JSON-RPC detected at $baseUrl. Log in with your router admin credentials (usually 'root') to check SQM/QoS packages."
                )
            }

            // 2. Probe Xiaomi / MiWiFi public init_info API (common on 192.168.31.1)
            val miRes = executeGet(client, "$baseUrl/cgi-bin/luci/api/xqsystem/init_info")
            if (miRes.sslSelfSigned) sawSelfSignedHttps = true
            if (miRes.code == 200 && (miRes.body.contains("\"hardware\"") || miRes.body.contains("\"romversion\""))) {
                val hw = RouterProtocolUtils.extractStringField(miRes.body, "hardware").orEmpty()
                val rom = RouterProtocolUtils.extractStringField(miRes.body, "romversion").orEmpty()
                val routerName = RouterProtocolUtils.extractStringField(miRes.body, "routername").orEmpty()
                val modelText = listOf(routerName, hw, rom).filter { it.isNotBlank() }.joinToString(" | ")
                return@withContext RouterCompatibilityReport(
                    host = host,
                    portalUrl = baseUrl,
                    platform = RouterPlatform.XIAOMI_MIWIFI,
                    isReachable = true,
                    supportsApiAuth = false,
                    serverBanner = miRes.serverHeader ?: "MiWiFi LuCI",
                    modelInfo = modelText.ifBlank { "Xiaomi / MiWiFi" },
                    summary = "Xiaomi / MiWiFi router detected at $baseUrl${if (modelText.isNotBlank()) " ($modelText)" else ""}. Stock MiWiFi firmware does not expose OpenWrt ubus SQM; tap Open Router Portal below to manage QoS directly."
                )
            }

            // 3. Probe MikroTik RouterOS v7 REST API
            val mkRes = executeGet(client, "$baseUrl/rest/system/resource")
            if (mkRes.code == 401 && mkRes.authHeader?.contains("Basic", ignoreCase = true) == true) {
                return@withContext RouterCompatibilityReport(
                    host = host,
                    portalUrl = baseUrl,
                    platform = RouterPlatform.MIKROTIK_REST,
                    isReachable = true,
                    supportsApiAuth = true,
                    serverBanner = "MikroTik RouterOS REST",
                    summary = "MikroTik RouterOS REST detected at $baseUrl (HTTP 401). OpenWrt SQM controls do not apply; manage Simple Queues via RouterOS web UI or WinBox."
                )
            }

            // 4. Probe Root Admin Web Page (catches JioFiber / Jio AirFiber / AsusWRT / TP-Link / ZTE / ISP gateways)
            val rootRes = executeGet(client, baseUrl)
            if (rootRes.sslSelfSigned) sawSelfSignedHttps = true
            if (rootRes.errorMessage != null) lastError = rootRes.errorMessage

            if (rootRes.code != null) {
                val combined = "${rootRes.serverHeader.orEmpty()} ${rootRes.body}".lowercase()
                return@withContext when {
                    combined.contains("jio") || combined.contains("centrale") || combined.contains("jiofiber") || combined.contains("airfiber") -> {
                        RouterCompatibilityReport(
                            host = host,
                            portalUrl = baseUrl,
                            platform = RouterPlatform.JIO_GATEWAY,
                            isReachable = true,
                            supportsApiAuth = false,
                            serverBanner = rootRes.serverHeader ?: "Jio Gateway HTTP ${rootRes.code}",
                            summary = "JioFiber / AirFiber gateway detected at $baseUrl. ISP-locked Jio routers do not expose an open SQM/QoS API—open the router portal or MyJio app for authorized management."
                        )
                    }
                    combined.contains("miwifi") || combined.contains("xiaoqiang") || combined.contains("xiaomi") -> {
                        RouterCompatibilityReport(
                            host = host,
                            portalUrl = baseUrl,
                            platform = RouterPlatform.XIAOMI_MIWIFI,
                            isReachable = true,
                            supportsApiAuth = false,
                            serverBanner = rootRes.serverHeader ?: "MiWiFi HTTP ${rootRes.code}",
                            summary = "Xiaomi / MiWiFi web portal detected at $baseUrl. Automated ubus SQM requires OpenWrt firmware; tap Open Router Portal to adjust router QoS directly."
                        )
                    }
                    combined.contains("asus") || combined.contains("asuswrt") -> {
                        RouterCompatibilityReport(
                            host = host,
                            portalUrl = baseUrl,
                            platform = RouterPlatform.ASUSWRT_DETECTED,
                            isReachable = true,
                            supportsApiAuth = false,
                            serverBanner = rootRes.serverHeader ?: "AsusWRT",
                            summary = "AsusWRT router detected at $baseUrl (HTTP ${rootRes.code}). Read-only in WiFiX—manage Adaptive QoS in the router web portal or official ASUS app."
                        )
                    }
                    else -> {
                        RouterCompatibilityReport(
                            host = host,
                            portalUrl = baseUrl,
                            platform = RouterPlatform.GENERIC_READONLY,
                            isReachable = true,
                            supportsApiAuth = false,
                            serverBanner = rootRes.serverHeader ?: "HTTP ${rootRes.code}",
                            summary = "Router web portal reached at $baseUrl (HTTP ${rootRes.code}), but no OpenWrt ubus API is present. QoS controls remain disabled rather than simulated; tap Open Router Portal below."
                        )
                    }
                }
            }
        }

        // 5. Fallback raw TCP port check to diagnose self-signed HTTPS or non-HTTP gateway cleanly
        val port80Open = isTcpPortOpen(host, 80, wifiNetwork)
        val port443Open = isTcpPortOpen(host, 443, wifiNetwork)

        if (sawSelfSignedHttps || port443Open) {
            return@withContext RouterCompatibilityReport(
                host = host,
                portalUrl = if (port80Open) "http://$host" else "https://$host",
                platform = RouterPlatform.GENERIC_READONLY,
                isReachable = true,
                supportsApiAuth = false,
                serverBanner = if (sawSelfSignedHttps) "HTTPS (Self-Signed LAN Cert)" else "TCP 443 Open",
                summary = "Router $host is reachable on HTTPS port 443, but uses a self-signed certificate that Android's strict TLS check rejects. Disable 'Use HTTPS' (try HTTP port 80) or open the router portal in your browser."
            )
        }

        if (port80Open) {
            return@withContext RouterCompatibilityReport(
                host = host,
                portalUrl = "http://$host",
                platform = RouterPlatform.GENERIC_READONLY,
                isReachable = true,
                supportsApiAuth = false,
                serverBanner = "TCP 80 Open",
                summary = "Router $host responded on TCP port 80, but HTTP inspection returned: ${lastError ?: "non-standard response"}. Note: if your gateway IP is not in Android's cleartext LAN list, open it via HTTPS or your browser."
            )
        }

        RouterCompatibilityReport(
            host = host,
            platform = RouterPlatform.UNKNOWN,
            isReachable = false,
            summary = "Could not reach $host on HTTP (80) or HTTPS (443) over Wi-Fi (${lastError ?: "timeout"}). Confirm your phone is connected to Wi-Fi and verify the gateway IP."
        )
    }

    suspend fun authenticateAndSyncOpenWrt(
        config: RouterConnectionConfig,
        wifiNetwork: Network?
    ): RouterSyncState = withContext(Dispatchers.IO) {
        val compat = detectCompatibility(config, wifiNetwork)
        if (compat.platform != RouterPlatform.OPENWRT_UBUS) {
            return@withContext RouterSyncState(
                authenticated = false,
                compatibility = compat,
                statusNote = compat.summary
            )
        }

        val client = buildLanClient(wifiNetwork)
        val baseUrl = compat.portalUrl ?: buildBaseUrl(config)
        val ubusUrl = "$baseUrl/ubus"

        val loginOutcome = executePost(
            client,
            ubusUrl,
            RouterProtocolUtils.buildUbusLoginPayload(config.username, config.password)
        )
        if (loginOutcome.code == null) {
            return@withContext RouterSyncState(
                authenticated = false,
                compatibility = compat,
                statusNote = "Login request to $ubusUrl failed: ${loginOutcome.errorMessage ?: "connection error"}"
            )
        }

        val token = RouterProtocolUtils.parseUbusSessionToken(loginOutcome.body)
        if (token == null) {
            return@withContext RouterSyncState(
                authenticated = false,
                compatibility = compat,
                statusNote = "Authentication rejected by OpenWrt. Use your router admin username (usually 'root', not your Wi-Fi SSID) and admin password."
            )
        }

        val configsResp = executePost(client, ubusUrl, RouterProtocolUtils.buildUciConfigsPayload(token)).body
        val uciPackages = RouterProtocolUtils.parseUciConfigsList(configsResp)
        val hasSqm = uciPackages.contains("sqm")
        val hasNftQos = uciPackages.contains("nft-qos") || uciPackages.contains("qos")

        var currentSqm: SqmConfigSnapshot? = null
        if (hasSqm) {
            val sqmRaw = executePost(client, ubusUrl, RouterProtocolUtils.buildUciGetPayload(token, "sqm")).body
            currentSqm = parseOpenWrtSqmGetResponse(sqmRaw)
        }

        val leasePayload = RouterProtocolUtils.buildUbusCallPayload(token, "luci-rpc", "getDHCPLeases", "{}", id = 10)
        val leaseResp = executePost(client, ubusUrl, leasePayload).body
        val clients = RouterProtocolUtils.parseDhcpLeases(leaseResp)

        val updatedCompat = compat.copy(
            supportsSqm = hasSqm,
            supportsDeviceQos = hasNftQos,
            supportsClientList = true,
            summary = buildString {
                append("Authenticated to OpenWrt ($ubusUrl). ")
                append(if (hasSqm) "SQM (cake/fq_codel) available. " else "SQM package not installed (install luci-app-sqm). ")
                append(if (hasNftQos) "Per-device QoS available." else "Per-device rate limiting requires nft-qos.")
            }
        )

        RouterSyncState(
            authenticated = true,
            sessionToken = token,
            compatibility = updatedCompat,
            clients = clients,
            currentSqm = currentSqm,
            statusNote = updatedCompat.summary
        )
    }

    suspend fun backupCurrentSqmConfig(
        config: RouterConnectionConfig,
        sessionToken: String,
        label: String,
        wifiNetwork: Network?
    ): RouterActionResult = withContext(Dispatchers.IO) {
        val client = buildLanClient(wifiNetwork)
        val ubusUrl = "${buildBaseUrl(config)}/ubus"
        val res = executePost(client, ubusUrl, RouterProtocolUtils.buildUciGetPayload(sessionToken, "sqm"))
        if (res.code == null || res.body.isBlank()) {
            return@withContext RouterActionResult(false, "Unable to read current SQM configuration from router.")
        }

        val parsed = parseOpenWrtSqmGetResponse(res.body)
        val normalizedJson = if (parsed != null) {
            RouterProtocolUtils.serializeSqmSnapshot(parsed)
        } else {
            res.body.take(4096)
        }

        val id = dao.insertRouterBackup(
            RouterBackupEntity(
                routerHost = config.host,
                routerType = RouterPlatform.OPENWRT_UBUS.name,
                label = label,
                uciPackage = "sqm",
                payloadJson = normalizedJson
            )
        )
        RouterActionResult(true, "Saved SQM configuration backup (#$id).", backupId = id)
    }

    suspend fun applyOpenWrtQosProfile(
        config: RouterConnectionConfig,
        sessionToken: String,
        profile: RouterQosProfile,
        ispDownloadMbps: Double,
        ispUploadMbps: Double,
        existingSqm: SqmConfigSnapshot?,
        wifiNetwork: Network?
    ): RouterActionResult = withContext(Dispatchers.IO) {
        val backupRes = backupCurrentSqmConfig(
            config = config,
            sessionToken = sessionToken,
            label = "Pre-${profile.title} auto-backup",
            wifiNetwork = wifiNetwork
        )
        if (!backupRes.success) {
            return@withContext RouterActionResult(
                false,
                "Aborted profile change because pre-change backup failed: ${backupRes.message}"
            )
        }

        val targetSnapshot = RouterProtocolUtils.buildSqmSnapshotForProfile(
            profile = profile,
            sectionName = existingSqm?.sectionName ?: "eth1",
            interfaceName = existingSqm?.interfaceName ?: "wan",
            ispDownloadMbps = ispDownloadMbps,
            ispUploadMbps = ispUploadMbps
        )

        val client = buildLanClient(wifiNetwork)
        val ubusUrl = "${buildBaseUrl(config)}/ubus"

        val setResp = executePost(
            client,
            ubusUrl,
            RouterProtocolUtils.buildUciSetSqmPayload(sessionToken, targetSnapshot)
        )
        if (setResp.code == null || RouterProtocolUtils.parseUbusResultCode(setResp.body) != 0) {
            return@withContext RouterActionResult(false, "Router rejected SQM update (verify rpcd write ACL for uci sqm).")
        }

        val commitResp = executePost(
            client,
            ubusUrl,
            RouterProtocolUtils.buildUciCommitPayload(sessionToken, "sqm")
        )
        if (commitResp.code == null || RouterProtocolUtils.parseUbusResultCode(commitResp.body) != 0) {
            return@withContext RouterActionResult(false, "Failed to commit SQM changes on router.")
        }

        val reloadPayload = RouterProtocolUtils.buildUbusCallPayload(
            sessionToken = sessionToken,
            objectName = "luci",
            methodName = "setInitAction",
            argsJson = """{"name":"sqm","action":"restart"}""",
            id = 12
        )
        executePost(client, ubusUrl, reloadPayload)

        RouterActionResult(
            success = true,
            message = "Applied ${profile.title} (${targetSnapshot.qdisc}, ${targetSnapshot.downloadKbps} / ${targetSnapshot.uploadKbps} Kbps). Backup #${backupRes.backupId} saved.",
            backupId = backupRes.backupId
        )
    }

    suspend fun applyDeviceBandwidthPolicy(
        config: RouterConnectionConfig,
        sessionToken: String,
        device: RouterClientDevice,
        wifiNetwork: Network?
    ): RouterActionResult = withContext(Dispatchers.IO) {
        val client = buildLanClient(wifiNetwork)
        val ubusUrl = "${buildBaseUrl(config)}/ubus"
        val sectionName = "wifix_${device.ipAddress.replace('.', '_')}"
        val dlLimit = if (device.downloadLimitKbps > 0) device.downloadLimitKbps else 10_000 * device.priority.multiplierPercent / 100
        val ulLimit = if (device.uploadLimitKbps > 0) device.uploadLimitKbps else 5_000 * device.priority.multiplierPercent / 100

        val setResp = executePost(
            client,
            ubusUrl,
            RouterProtocolUtils.buildDeviceBandwidthLimitPayload(
                sessionToken = sessionToken,
                sectionName = sectionName,
                ipAddress = device.ipAddress,
                downloadKbps = dlLimit,
                uploadKbps = ulLimit
            )
        )
        if (setResp.code == null || RouterProtocolUtils.parseUbusResultCode(setResp.body) != 0) {
            return@withContext RouterActionResult(
                false,
                "Router rejected device rule. Confirm nft-qos package is installed and writable by ubus."
            )
        }

        executePost(client, ubusUrl, RouterProtocolUtils.buildUciCommitPayload(sessionToken, "nft-qos"))
        RouterActionResult(
            true,
            "Applied ${device.priority.label} ($dlLimit / $ulLimit Kbps) to ${device.hostname} (${device.ipAddress})."
        )
    }

    suspend fun rollbackFromBackup(
        config: RouterConnectionConfig,
        sessionToken: String,
        backupId: Long,
        wifiNetwork: Network?
    ): RouterActionResult = withContext(Dispatchers.IO) {
        val backup = dao.getRouterBackupById(backupId)
            ?: return@withContext RouterActionResult(false, "Backup #$backupId not found.")

        val snapshot = RouterProtocolUtils.parseSqmSnapshot(backup.payloadJson)
            ?: return@withContext RouterActionResult(false, "Backup #$backupId could not be parsed into SQM parameters.")

        val client = buildLanClient(wifiNetwork)
        val ubusUrl = "${buildBaseUrl(config)}/ubus"

        val setResp = executePost(client, ubusUrl, RouterProtocolUtils.buildUciSetSqmPayload(sessionToken, snapshot))
        if (setResp.code == null || RouterProtocolUtils.parseUbusResultCode(setResp.body) != 0) {
            return@withContext RouterActionResult(false, "Rollback rejected by router during uci.set.")
        }

        executePost(client, ubusUrl, RouterProtocolUtils.buildUciCommitPayload(sessionToken, "sqm"))
        RouterActionResult(
            true,
            "Rolled back SQM to backup #${backup.id} (${snapshot.qdisc}, ${snapshot.downloadKbps}/${snapshot.uploadKbps} Kbps)."
        )
    }

    private fun buildCandidateBaseUrls(config: RouterConnectionConfig): List<String> {
        val host = config.host.trim()
        val primary = buildBaseUrl(config)
        val fallback = if (config.useHttps) "http://$host" else "https://$host"
        return listOf(primary, fallback).distinct()
    }

    private fun executeGet(client: OkHttpClient, url: String): HttpProbeOutcome {
        return try {
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                HttpProbeOutcome(
                    code = resp.code,
                    serverHeader = resp.header("Server"),
                    authHeader = resp.header("WWW-Authenticate"),
                    body = resp.body?.string().orEmpty().take(4096)
                )
            }
        } catch (ssl: SSLHandshakeException) {
            HttpProbeOutcome(sslSelfSigned = true, errorMessage = "Self-signed HTTPS cert rejected")
        } catch (e: Exception) {
            HttpProbeOutcome(errorMessage = e.message ?: e.javaClass.simpleName)
        }
    }

    private fun executePost(client: OkHttpClient, url: String, body: String): HttpProbeOutcome {
        return try {
            val req = Request.Builder().url(url).post(body.toRequestBody(jsonMedia)).build()
            client.newCall(req).execute().use { resp ->
                HttpProbeOutcome(
                    code = resp.code,
                    serverHeader = resp.header("Server"),
                    body = resp.body?.string().orEmpty().take(8192)
                )
            }
        } catch (ssl: SSLHandshakeException) {
            HttpProbeOutcome(sslSelfSigned = true, errorMessage = "Self-signed HTTPS cert rejected")
        } catch (e: Exception) {
            HttpProbeOutcome(errorMessage = e.message ?: e.javaClass.simpleName)
        }
    }

    private fun isTcpPortOpen(host: String, port: Int, wifiNetwork: Network?): Boolean {
        return runCatching {
            val sock = wifiNetwork?.socketFactory?.createSocket() ?: Socket()
            sock.use {
                it.connect(InetSocketAddress(host, port), 1_500)
                true
            }
        }.getOrDefault(false)
    }

    private fun parseOpenWrtSqmGetResponse(rawJson: String): SqmConfigSnapshot? {
        val dl = RouterProtocolUtils.extractIntField(rawJson, "download") ?: return null
        val ul = RouterProtocolUtils.extractIntField(rawJson, "upload") ?: return null
        val section = RouterProtocolUtils.extractStringField(rawJson, ".name") ?: "eth1"
        val iface = RouterProtocolUtils.extractStringField(rawJson, "interface") ?: "wan"
        val qdisc = RouterProtocolUtils.extractStringField(rawJson, "qdisc") ?: "cake"
        val script = RouterProtocolUtils.extractStringField(rawJson, "script") ?: "piece_of_cake.qos"
        val linkLayer = RouterProtocolUtils.extractStringField(rawJson, "linklayer") ?: "ethernet"
        val enabled = RouterProtocolUtils.extractStringField(rawJson, "enabled") != "0"

        return SqmConfigSnapshot(
            sectionName = section,
            enabled = enabled,
            interfaceName = iface,
            downloadKbps = dl,
            uploadKbps = ul,
            qdisc = qdisc,
            script = script,
            linkLayer = linkLayer
        )
    }

    private fun buildBaseUrl(config: RouterConnectionConfig): String {
        val scheme = if (config.useHttps) "https" else "http"
        val defaultPort = if (config.useHttps) 443 else 80
        val hostPart = config.host.trim()
        return if (config.port == defaultPort) {
            "$scheme://$hostPart"
        } else {
            "$scheme://$hostPart:${config.port}"
        }
    }

    private fun buildLanClient(wifiNetwork: Network?): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)

        if (wifiNetwork != null) {
            builder.socketFactory(wifiNetwork.socketFactory)
            builder.dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    return wifiNetwork.getAllByName(hostname).toList()
                }
            })
        }
        return builder.build()
    }
}
