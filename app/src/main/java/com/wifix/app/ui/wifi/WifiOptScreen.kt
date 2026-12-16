package com.wifix.app.ui.wifi

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wifix.app.core.dns.DnsBenchmarkResult
import com.wifix.app.core.dns.DnsProviderSpec
import com.wifix.app.core.network.NetworkMath
import com.wifix.app.core.network.NetworkSnapshot
import com.wifix.app.core.network.WifiBand
import com.wifix.app.core.wifi.ChannelCongestionScore
import com.wifix.app.core.wifi.WifiOptimizationMath
import com.wifix.app.data.db.WifiPerformanceEntity
import com.wifix.app.ui.components.GlassCard
import com.wifix.app.ui.components.StatusPill
import com.wifix.app.ui.theme.WiFiXColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun WifiOptScreen(
    state: WifiOptUiState,
    networkSnapshot: NetworkSnapshot,
    mobileBytesTracked: Long,
    onSelectTab: (WifiOptTab) -> Unit,
    onSelectBand: (WifiBand) -> Unit,
    onRefreshLink: () -> Unit,
    onScanWifi: () -> Unit,
    onRunDiagnostics: () -> Unit,
    onClearWifiHistory: () -> Unit,
    onRunDnsBenchmark: () -> Unit,
    onSelectDnsProvider: (DnsProviderSpec) -> Unit,
    onOpenRouterManager: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val context = LocalContext.current

    LaunchedEffect(networkSnapshot.wifi.isConnected, networkSnapshot.wifi.ssid) {
        onRefreshLink()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Sub-Tab Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            WifiOptTab.entries.forEach { tab ->
                val selected = state.selectedTab == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) WiFiXColors.AccentBlue.copy(alpha = 0.30f) else Color.Transparent)
                        .clickable { onSelectTab(tab) }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.label,
                        color = if (selected) Color.White else WiFiXColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        when (state.selectedTab) {
            WifiOptTab.WIFI_CHANNELS -> WifiChannelsTabContent(
                state = state,
                snapshot = networkSnapshot,
                onSelectBand = onSelectBand,
                onScanWifi = onScanWifi,
                onRunDiagnostics = onRunDiagnostics,
                onClearWifiHistory = onClearWifiHistory,
                onOpenRouterManager = onOpenRouterManager
            )

            WifiOptTab.SMART_DNS -> SmartDnsTabContent(
                state = state,
                onRunDnsBenchmark = onRunDnsBenchmark,
                onSelectDnsProvider = onSelectDnsProvider,
                onCopyHostname = { host ->
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("WiFiX Private DNS", host))
                },
                onOpenAndroidDnsSettings = {
                    val intent = Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(intent) }
                }
            )

            WifiOptTab.MOBILE_COMPARE -> MobileDataTabContent(
                state = state,
                snapshot = networkSnapshot,
                mobileBytesTracked = mobileBytesTracked
            )
        }

        Spacer(modifier = Modifier.navigationBarsPadding().height(92.dp))
    }
}

@Composable
private fun WifiChannelsTabContent(
    state: WifiOptUiState,
    snapshot: NetworkSnapshot,
    onSelectBand: (WifiBand) -> Unit,
    onScanWifi: () -> Unit,
    onRunDiagnostics: () -> Unit,
    onClearWifiHistory: () -> Unit,
    onOpenRouterManager: () -> Unit
) {
    val wifi = snapshot.wifi
    val currentChannel = wifi.frequencyMhz?.let { WifiOptimizationMath.frequencyToChannel(it) } ?: 0
    val signalQuality = WifiOptimizationMath.signalQualityLabel(wifi.rssiDbm)
    val signalPct = WifiOptimizationMath.signalPercent(wifi.rssiDbm)

    // 1. Live Wi-Fi Radio & Router Information Card
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Rounded.Wifi,
                    contentDescription = null,
                    tint = if (wifi.isConnected) WiFiXColors.AccentBlue else WiFiXColors.TextMuted,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = wifi.ssid ?: if (wifi.isConnected) "Connected Wi-Fi" else "Wi-Fi Disconnected",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Hardware: 2.4 GHz${if (state.supports5Ghz) " / 5 GHz" else ""}${if (state.supports6Ghz) " / 6 GHz" else ""}",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            StatusPill(
                label = if (wifi.isConnected) "$signalQuality ($signalPct%)" else "Offline",
                dotColor = when {
                    !wifi.isConnected -> WiFiXColors.StatusError
                    signalPct >= 65 -> WiFiXColors.StatusGood
                    signalPct >= 40 -> WiFiXColors.StatusWarn
                    else -> WiFiXColors.StatusError
                }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            InfoCell("BAND / CH", if (wifi.isConnected) "${wifi.band.label} (Ch $currentChannel)" else "--", Modifier.weight(1f))
            InfoCell("RSSI", wifi.rssiDbm?.let { "$it dBm" } ?: "--", Modifier.weight(1f))
            InfoCell("LINK SPEED", wifi.linkSpeedMbps?.let { "$it Mbps" } ?: "--", Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            InfoCell("GATEWAY", state.routerLink.gatewayIp ?: "--", Modifier.weight(1f))
            InfoCell("LOCAL IP", state.routerLink.localIpv4 ?: "--", Modifier.weight(1f))
            InfoCell("DNS", state.routerLink.dnsServers.firstOrNull() ?: "--", Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = onOpenRouterManager,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.Router, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Open Router Manager (${state.routerLink.gatewayIp ?: "LAN"})")
        }
    }

    // 2. Channel Congestion Analyzer Card (2.4 / 5 / 6 GHz)
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "Channel Congestion Analysis", style = MaterialTheme.typography.titleMedium)
            if (state.isScanning) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = WiFiXColors.AccentBlue)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(WifiBand.BAND_2_4_GHZ, WifiBand.BAND_5_GHZ, WifiBand.BAND_6_GHZ).forEach { band ->
                val selected = state.selectedBand == band
                BandChip(
                    label = band.label,
                    selected = selected,
                    onClick = { onSelectBand(band) }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        val report = state.activeBandReport
        ChannelCongestionBarChart(
            channels = report.channels,
            recommendedChannel = report.recommendedChannel,
            currentChannel = if (wifi.band == state.selectedBand) currentChannel else null
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = report.summary, style = MaterialTheme.typography.bodyMedium)
        state.scanNote?.let { note ->
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = note, color = WiFiXColors.TextMuted, fontSize = 11.sp)
        }
        Spacer(modifier = Modifier.height(10.dp))
        Button(
            onClick = onScanWifi,
            enabled = !state.isScanning,
            colors = ButtonDefaults.buttonColors(containerColor = WiFiXColors.AccentBlue),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(17.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Scan Nearby Channels")
        }

        val bandAps = state.accessPoints.filter { it.band == state.selectedBand }.take(8)
        if (bandAps.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(text = "Strongest Nearby ${state.selectedBand.label} APs", style = MaterialTheme.typography.labelMedium)
            Spacer(modifier = Modifier.height(4.dp))
            bandAps.forEach { ap ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${ap.ssid} (Ch ${ap.channel})",
                        color = WiFiXColors.TextPrimary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${ap.rssiDbm} dBm",
                        color = if (ap.rssiDbm >= -65) WiFiXColors.AccentBlueSoft else WiFiXColors.TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }

    // 3. Gateway vs Internet Connection Diagnostics Card
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.NetworkCheck, contentDescription = null, tint = WiFiXColors.AccentBlueSoft, modifier = Modifier.size(19.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Wi-Fi vs ISP Diagnostics", style = MaterialTheme.typography.titleMedium)
            }
            if (state.isRunningDiagnostics) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = WiFiXColors.AccentBlue)
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            InfoCell("ROUTER PING", state.diagnostics.gatewayPingMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "--", Modifier.weight(1f))
            InfoCell("INTERNET", state.diagnostics.internetPingMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "--", Modifier.weight(1f))
            InfoCell("JITTER", state.diagnostics.jitterMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "--", Modifier.weight(1f))
            InfoCell("STABILITY", "${state.diagnostics.stabilityScore}/100", Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = state.diagnostics.diagnosis, style = MaterialTheme.typography.bodyMedium)
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedButton(
            onClick = onRunDiagnostics,
            enabled = !state.isRunningDiagnostics,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Run Diagnostics & Save Snapshot")
        }
    }

    // 4. Wi-Fi Performance History Card
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "Wi-Fi History (${state.wifiHistory.size})", style = MaterialTheme.typography.titleMedium)
            if (state.wifiHistory.isNotEmpty()) {
                IconButton(onClick = onClearWifiHistory) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear History", tint = WiFiXColors.TextMuted)
                }
            }
        }
        if (state.wifiHistory.isEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = "Run diagnostics above to save Wi-Fi stability snapshots.", style = MaterialTheme.typography.bodyMedium)
        } else {
            state.wifiHistory.take(10).forEach { entry ->
                WifiHistoryRow(entry)
            }
        }
    }
}

@Composable
private fun SmartDnsTabContent(
    state: WifiOptUiState,
    onRunDnsBenchmark: () -> Unit,
    onSelectDnsProvider: (DnsProviderSpec) -> Unit,
    onCopyHostname: (String) -> Unit,
    onOpenAndroidDnsSettings: () -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Dns, contentDescription = null, tint = WiFiXColors.AccentBlueSoft, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Smart DNS Optimiser", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Active preference: ${state.dnsPrefs.selectedProviderName}",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Benchmarks uncached UDP DNS latency & reliability. Faster DNS speeds up lookups, not raw ISP Mbps.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(modifier = Modifier.height(10.dp))
        Button(
            onClick = onRunDnsBenchmark,
            enabled = !state.isBenchmarkingDns,
            colors = ButtonDefaults.buttonColors(containerColor = WiFiXColors.AccentBlue),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (state.isBenchmarkingDns) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                Spacer(modifier = Modifier.width(8.dp))
                Text(state.dnsProgressText.ifEmpty { "Benchmarking DNS..." })
            } else {
                Text("Benchmark DNS Providers")
            }
        }

        state.statusNotice?.let { notice ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = notice, color = WiFiXColors.AccentBlueSoft, fontSize = 12.sp)
        }

        if (state.dnsPrefs.totalFailuresObserved > 0) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Cumulative DNS probe failures logged: ${state.dnsPrefs.totalFailuresObserved}",
                color = WiFiXColors.TextMuted,
                fontSize = 11.sp
            )
        }
    }

    // Android Private DNS Application Helper
    if (state.dnsPrefs.selectedDotHostname.isNotEmpty()) {
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(text = "Apply System-Wide (Android Private DNS)", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Copy this Private DNS hostname and paste it in Android Network Settings:",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = state.dnsPrefs.selectedDotHostname,
                color = WiFiXColors.AccentBlueSoft,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onCopyHostname(state.dnsPrefs.selectedDotHostname) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Copy Host", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenAndroidDnsSettings,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("DNS Settings", maxLines = 1)
                }
            }
        }
    }

    // Ranked DNS Results
    if (state.dnsResults.isNotEmpty()) {
        state.dnsResults.forEachIndexed { idx, result ->
            DnsProviderResultCard(
                result = result,
                isRecommended = idx == 0 && result.avgMs != null && result.reliabilityPercent >= 75,
                isSelected = state.dnsPrefs.selectedProviderId == result.provider.id,
                onSelect = { onSelectDnsProvider(result.provider) }
            )
        }
    }
}

@Composable
private fun MobileDataTabContent(
    state: WifiOptUiState,
    snapshot: NetworkSnapshot,
    mobileBytesTracked: Long
) {
    val wifiRuns = state.speedHistory.filter { it.transportType.equals("Wi-Fi", ignoreCase = true) }
    val mobileRuns = state.speedHistory.filter { it.transportType.contains("Mobile", ignoreCase = true) }
    val wifiAvg = wifiRuns.takeIf { it.isNotEmpty() }?.map { it.downloadMbps }?.average()
    val mobileAvg = mobileRuns.takeIf { it.isNotEmpty() }?.map { it.downloadMbps }?.average()

    val advice = WifiOptimizationMath.buildSwitchAdvice(
        wifiConnected = snapshot.wifi.isConnected,
        wifiRssiDbm = snapshot.wifi.rssiDbm,
        wifiBand = snapshot.wifi.band,
        wifiAvgMbps = wifiAvg,
        mobileConnected = snapshot.cellular.isConnected,
        mobileGen = snapshot.cellular.generation,
        mobileAvgMbps = mobileAvg
    )

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CellTower, contentDescription = null, tint = WiFiXColors.AccentViolet, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = "Mobile Data Diagnostics", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            InfoCell("RADIO TYPE", if (snapshot.cellular.isConnected) snapshot.cellular.generation else "Standby", Modifier.weight(1f))
            InfoCell("SIGNAL", snapshot.cellular.signalStrengthDbm?.let { "$it dBm" } ?: "OS Managed", Modifier.weight(1f))
            InfoCell("METERED", if (snapshot.cellular.isMetered) "Yes" else "No", Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            InfoCell("OS CAP EST", "${snapshot.cellular.downstreamEstimateKbps / 1000} Mbps", Modifier.weight(1f))
            InfoCell("WIFIX CELL DATA", NetworkMath.formatByteSize(mobileBytesTracked), Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Reports live 4G/5G telemetry from Android APIs (carrier limits cannot be bypassed).",
            color = WiFiXColors.TextMuted,
            fontSize = 11.sp
        )
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Text(text = "Wi-Fi vs Mobile Data Comparison", style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            InfoCell(
                "WI-FI AVG (${wifiRuns.size})",
                wifiAvg?.let { String.format(Locale.US, "%.1f Mbps", it) } ?: "No tests",
                Modifier.weight(1f)
            )
            InfoCell(
                "MOBILE AVG (${mobileRuns.size})",
                mobileAvg?.let { String.format(Locale.US, "%.1f Mbps", it) } ?: "No tests",
                Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        StatusPill(
            label = advice.recommendation,
            dotColor = if (advice.preferMobile) WiFiXColors.AccentViolet else WiFiXColors.StatusGood
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(text = advice.detail, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ChannelCongestionBarChart(
    channels: List<ChannelCongestionScore>,
    recommendedChannel: Int?,
    currentChannel: Int?
) {
    if (channels.isEmpty()) return
    val visible = channels.take(16)

    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
        ) {
            val count = visible.size.coerceAtLeast(1)
            val gap = 6.dp.toPx()
            val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(6f)

            visible.forEachIndexed { idx, score ->
                val x = idx * (barWidth + gap)
                val barHeight = ((score.congestionPercent / 100f) * (size.height - 14f)).coerceAtLeast(6f)
                val y = size.height - barHeight
                val color = when {
                    score.channel == currentChannel -> WiFiXColors.AccentViolet
                    score.channel == recommendedChannel -> WiFiXColors.StatusGood
                    score.congestionPercent >= 70 -> WiFiXColors.StatusError
                    score.congestionPercent >= 40 -> WiFiXColors.StatusWarn
                    else -> WiFiXColors.AccentBlue
                }
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, y),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(6f, 6f)
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            visible.forEach { score ->
                Text(
                    text = "${score.channel}",
                    color = when {
                        score.channel == currentChannel -> WiFiXColors.AccentViolet
                        score.channel == recommendedChannel -> WiFiXColors.StatusGood
                        else -> WiFiXColors.TextMuted
                    },
                    fontSize = 9.sp,
                    fontWeight = if (score.channel == recommendedChannel || score.channel == currentChannel) {
                        FontWeight.Bold
                    } else {
                        FontWeight.Normal
                    },
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun DnsProviderResultCard(
    result: DnsBenchmarkResult,
    isRecommended: Boolean,
    isSelected: Boolean,
    onSelect: () -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${result.provider.name} (${result.provider.primaryIp})",
                    color = WiFiXColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = result.provider.privacyNote,
                    color = WiFiXColors.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (isRecommended) {
                StatusPill(label = "Recommended", dotColor = WiFiXColors.StatusGood)
            } else if (isSelected) {
                StatusPill(label = "Selected", dotColor = WiFiXColors.AccentBlue)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val latencyText = result.avgMs?.let {
                String.format(Locale.US, "Avg %.1f ms (min %.1f)", it, result.minMs ?: it)
            } ?: "Unreachable"
            Column(modifier = Modifier.weight(1f)) {
                Text(text = latencyText, color = WiFiXColors.AccentBlueSoft, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text(
                    text = "Reliability: ${result.reliabilityPercent}% (${result.successCount}/${result.totalQueries})",
                    color = if (result.reliabilityPercent >= 75) WiFiXColors.TextSecondary else WiFiXColors.StatusWarn,
                    fontSize = 11.sp
                )
                result.errorNote?.let { err ->
                    Text(text = err, color = WiFiXColors.StatusWarn, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            OutlinedButton(onClick = onSelect) {
                Text(if (isSelected) "Active" else "Select", maxLines = 1)
            }
        }
    }
}

@Composable
private fun WifiHistoryRow(entry: WifiPerformanceEntity) {
    val fmt = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.US) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${entry.ssid} (${entry.band}, Ch ${entry.channel})",
                color = WiFiXColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${fmt.format(Date(entry.timestampMs))} | ${entry.rssiDbm} dBm | ${entry.linkSpeedMbps} Mbps",
                color = WiFiXColors.TextMuted,
                fontSize = 11.sp,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "Score ${entry.stabilityScore}/100",
                color = WiFiXColors.AccentBlueSoft,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "GW ${entry.gatewayPingMs?.let { String.format(Locale.US, "%.0fms", it) } ?: "--"} / Net ${entry.internetPingMs?.let { String.format(Locale.US, "%.0fms", it) } ?: "--"}",
                color = WiFiXColors.TextSecondary,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun BandChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        text = label,
        color = if (selected) Color.White else WiFiXColors.TextSecondary,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) WiFiXColors.AccentBlue.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, if (selected) WiFiXColors.AccentBlue else Color.White.copy(alpha = 0.14f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

@Composable
private fun InfoCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(end = 4.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = WiFiXColors.TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
