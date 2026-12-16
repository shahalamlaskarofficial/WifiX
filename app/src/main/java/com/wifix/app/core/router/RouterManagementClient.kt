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
import java.util.concurrent.TimeUnit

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
 * - Strictly validates RFC 1918 LAN targets before sending any credentials.
 * - Probes compatibility before allowing any QoS/SQM modifications.
 * - Supports authenticated OpenWrt ubus JSON-RPC (SQM + nft-qos + DHCP leases + Backup/Rollback).
 * - Flags ISP-locked / unsupported routers transparently as Read-Only instead of faking controls.
 */
class RouterManagementClient(
    private val dao: WifiRouterDao
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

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
        val baseUrl = buildBaseUrl(config)

        // 1. Probe OpenWrt /ubus JSON-RPC endpoint safely
        val ubusProbeReq = Request.Builder()
            .url("$baseUrl/ubus")
            .post("""{"jsonrpc":"2.0","id":1,"method":"list","params":["00000000000000000000000000000000"]}""".toRequestBody(jsonMedia))
            .build()

        val ubusCheck = runCatching {
            client.newCall(ubusProbeReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val banner = resp.header("Server")
                Triple(resp.code, body, banner)
            }
        }.getOrNull()

        if (ubusCheck != null && (ubusCheck.second.contains("jsonrpc") || (ubusCheck.first == 200 && ubusCheck.second.contains("result")))) {
            return@withContext RouterCompatibilityReport(
                host = host,
                platform = RouterPlatform.OPENWRT_UBUS,
                isReachable = true,
                supportsApiAuth = true,
                supportsSqm = false,
                supportsDeviceQos = false,
                supportsClientList = true,
                serverBanner = ubusCheck.third ?: "uhttpd / OpenWrt",
                summary = "OpenWrt ubus JSON-RPC detected. Authenticate with your router admin credentials to verify installed SQM/QoS modules."
            )
        }

        // 2. Probe MikroTik RouterOS v7 REST endpoint
        val mikrotikReq = Request.Builder()
            .url("$baseUrl/rest/system/resource")
            .get()
            .build()

        val mikrotikCheck = runCatching {
            client.newCall(mikrotikReq).execute().use { resp ->
                Pair(resp.code, resp.header("WWW-Authenticate").orEmpty())
            }
        }.getOrNull()

        if (mikrotikCheck != null && mikrotikCheck.first == 401 && mikrotikCheck.second.contains("Basic", ignoreCase = true)) {
            return@withContext RouterCompatibilityReport(
                host = host,
                platform = RouterPlatform.MIKROTIK_REST,
                isReachable = true,
                supportsApiAuth = true,
                supportsSqm = false,
                supportsDeviceQos = false,
                supportsClientList = false,
                serverBanner = "MikroTik RouterOS REST",
                summary = "MikroTik RouterOS REST interface detected (HTTP 401). Automated UCI/SQM writes apply to OpenWrt; manage RouterOS Simple Queues via HTTPS REST or WinBox."
            )
        }

        // 3. Probe generic router web interface
        val rootReq = Request.Builder().url(baseUrl).get().build()
        val rootCheck = runCatching {
            client.newCall(rootReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty().take(2048)
                Triple(resp.code, resp.header("Server"), body)
            }
        }.getOrNull()

        if (rootCheck != null) {
            val combined = "${rootCheck.second.orEmpty()} ${rootCheck.third}".lowercase()
            if (combined.contains("asus") || combined.contains("asuswrt")) {
                return@withContext RouterCompatibilityReport(
                    host = host,
                    platform = RouterPlatform.ASUSWRT_DETECTED,
                    isReachable = true,
                    supportsApiAuth = false,
                    serverBanner = rootCheck.second ?: "AsusWRT",
                    summary = "AsusWRT web interface detected (HTTP ${rootCheck.first}). Read-only in WiFiX—use the official ASUS Router app or web UI for Adaptive QoS."
                )
            }

            return@withContext RouterCompatibilityReport(
                host = host,
                platform = RouterPlatform.GENERIC_READONLY,
                isReachable = true,
                supportsApiAuth = false,
                serverBanner = rootCheck.second ?: "HTTP ${rootCheck.first}",
                summary = "Local router reachable ($baseUrl), but no OpenWrt ubus API was detected. QoS/SQM controls are disabled rather than simulated; configure QoS directly in your router's admin portal."
            )
        }

        RouterCompatibilityReport(
            host = host,
            platform = RouterPlatform.UNKNOWN,
            isReachable = false,
            summary = "Could not reach $baseUrl over Wi-Fi. Check gateway IP, HTTPS toggle, and ensure your phone is connected to the router's Wi-Fi."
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
        val ubusUrl = "${buildBaseUrl(config)}/ubus"

        val loginResp = postUbus(
            client,
            ubusUrl,
            RouterProtocolUtils.buildUbusLoginPayload(config.username, config.password)
        ) ?: return@withContext RouterSyncState(
            authenticated = false,
            compatibility = compat,
            statusNote = "Login request to $ubusUrl failed."
        )

        val token = RouterProtocolUtils.parseUbusSessionToken(loginResp)
        if (token == null) {
            return@withContext RouterSyncState(
                authenticated = false,
                compatibility = compat,
                statusNote = "Authentication rejected by OpenWrt. Verify username/password and rpcd ubus permissions."
            )
        }

        val configsResp = postUbus(client, ubusUrl, RouterProtocolUtils.buildUciConfigsPayload(token)).orEmpty()
        val uciPackages = RouterProtocolUtils.parseUciConfigsList(configsResp)
        val hasSqm = uciPackages.contains("sqm")
        val hasNftQos = uciPackages.contains("nft-qos") || uciPackages.contains("qos")

        var currentSqm: SqmConfigSnapshot? = null
        if (hasSqm) {
            val sqmRaw = postUbus(client, ubusUrl, RouterProtocolUtils.buildUciGetPayload(token, "sqm")).orEmpty()
            currentSqm = parseOpenWrtSqmGetResponse(sqmRaw)
        }

        val leasePayload = RouterProtocolUtils.buildUbusCallPayload(token, "luci-rpc", "getDHCPLeases", "{}", id = 10)
        val leaseResp = postUbus(client, ubusUrl, leasePayload).orEmpty()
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
        val raw = postUbus(client, ubusUrl, RouterProtocolUtils.buildUciGetPayload(sessionToken, "sqm"))
            ?: return@withContext RouterActionResult(false, "Unable to read current SQM configuration from router.")

        val parsed = parseOpenWrtSqmGetResponse(raw)
        val normalizedJson = if (parsed != null) {
            RouterProtocolUtils.serializeSqmSnapshot(parsed)
        } else {
            raw.take(4096)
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

        val setResp = postUbus(
            client,
            ubusUrl,
            RouterProtocolUtils.buildUciSetSqmPayload(sessionToken, targetSnapshot)
        ) ?: return@withContext RouterActionResult(false, "Failed to send SQM uci.set command.")

        if (RouterProtocolUtils.parseUbusResultCode(setResp) != 0) {
            return@withContext RouterActionResult(false, "Router rejected SQM update (verify rpcd write ACL for uci sqm).")
        }

        val commitResp = postUbus(
            client,
            ubusUrl,
            RouterProtocolUtils.buildUciCommitPayload(sessionToken, "sqm")
        )
        if (commitResp == null || RouterProtocolUtils.parseUbusResultCode(commitResp) != 0) {
            return@withContext RouterActionResult(false, "Failed to commit SQM changes on router.")
        }

        val reloadPayload = RouterProtocolUtils.buildUbusCallPayload(
            sessionToken = sessionToken,
            objectName = "luci",
            methodName = "setInitAction",
            argsJson = """{"name":"sqm","action":"restart"}""",
            id = 12
        )
        postUbus(client, ubusUrl, reloadPayload)

        RouterActionResult(
            success = true,
            message = "Applied ${profile.title} (${targetSnapshot.qdisc}, ${targetSnapshot.downloadKbps} / ${targetSnapshot.uploadKbps} Kbps). Backup #${backupRes.backupId} saved for rollback.",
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

        val setResp = postUbus(
            client,
            ubusUrl,
            RouterProtocolUtils.buildDeviceBandwidthLimitPayload(
                sessionToken = sessionToken,
                sectionName = sectionName,
                ipAddress = device.ipAddress,
                downloadKbps = dlLimit,
                uploadKbps = ulLimit
            )
        ) ?: return@withContext RouterActionResult(false, "Failed to communicate with router nft-qos.")

        if (RouterProtocolUtils.parseUbusResultCode(setResp) != 0) {
            return@withContext RouterActionResult(
                false,
                "Router rejected device rule. Confirm nft-qos package is installed and writable by ubus."
            )
        }

        postUbus(client, ubusUrl, RouterProtocolUtils.buildUciCommitPayload(sessionToken, "nft-qos"))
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

        val setResp = postUbus(client, ubusUrl, RouterProtocolUtils.buildUciSetSqmPayload(sessionToken, snapshot))
        if (setResp == null || RouterProtocolUtils.parseUbusResultCode(setResp) != 0) {
            return@withContext RouterActionResult(false, "Rollback rejected by router during uci.set.")
        }

        postUbus(client, ubusUrl, RouterProtocolUtils.buildUciCommitPayload(sessionToken, "sqm"))
        RouterActionResult(
            true,
            "Rolled back SQM to backup #${backup.id} (${snapshot.qdisc}, ${snapshot.downloadKbps}/${snapshot.uploadKbps} Kbps)."
        )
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

    private fun postUbus(client: OkHttpClient, url: String, jsonBody: String): String? {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .post(jsonBody.toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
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
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)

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
