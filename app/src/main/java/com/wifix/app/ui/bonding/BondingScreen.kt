package com.wifix.app.ui.bonding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wifix.app.core.network.NetworkMath
import com.wifix.app.ui.components.GlassCard
import com.wifix.app.ui.components.StatusPill
import com.wifix.app.ui.theme.WiFiXColors
import java.util.Locale

@Composable
fun BondingScreen(
    state: BondingUiState,
    onToggleDualPathLease: (Boolean) -> Unit,
    onRunBenchmark: () -> Unit,
    onLaunchBondedTestDownload: () -> Unit,
    onSaveRelayConfig: (host: String, port: Int, token: String) -> Unit,
    onProbeRelay: () -> Unit,
    onRequestStartVpn: () -> Unit,
    onStopVpn: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    var showRelayDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Dual-Path Interface Lease Card
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Hub,
                        contentDescription = null,
                        tint = WiFiXColors.AccentBlueSoft,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(text = "Smart Bonding Engine", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Simultaneous Wi-Fi + Cellular Lease",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                Switch(
                    checked = state.leaseHeldByScreen,
                    onCheckedChange = onToggleDualPathLease
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = state.handles.statusNote,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatusPill(
                    label = if (state.handles.wifiNetwork != null) "Wi-Fi Ready" else "Wi-Fi Idle",
                    dotColor = if (state.handles.wifiNetwork != null) WiFiXColors.StatusGood else WiFiXColors.TextMuted
                )
                StatusPill(
                    label = if (state.handles.cellularNetwork != null) "Mobile Ready" else "Mobile Standby",
                    dotColor = if (state.handles.cellularNetwork != null) WiFiXColors.AccentViolet else WiFiXColors.TextMuted
                )
            }
        }

        // 2. Per-Path Benchmark & Weighted Allocation Card
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Dual-Path Benchmark", style = MaterialTheme.typography.titleMedium)
                if (state.isBenchmarking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = WiFiXColors.AccentBlue
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PathBenchTile(
                    title = "Wi-Fi Path",
                    icon = Icons.Rounded.Wifi,
                    accent = WiFiXColors.AccentBlue,
                    available = state.wifiBenchmark.isAvailable,
                    mbps = state.wifiBenchmark.estimatedMbps,
                    rttMs = state.wifiBenchmark.rttMs,
                    error = state.wifiBenchmark.error,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                PathBenchTile(
                    title = "Mobile Path",
                    icon = Icons.Rounded.CellTower,
                    accent = WiFiXColors.AccentViolet,
                    available = state.cellularBenchmark.isAvailable,
                    mbps = state.cellularBenchmark.estimatedMbps,
                    rttMs = state.cellularBenchmark.rttMs,
                    error = state.cellularBenchmark.error,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Dynamic Allocation: ${state.allocationPlan.wifiWeightPercent}% Wi-Fi / ${state.allocationPlan.cellularWeightPercent}% Mobile",
                style = MaterialTheme.typography.labelMedium
            )
            Spacer(modifier = Modifier.height(6.dp))
            DualAllocationBar(
                wifiPercent = state.allocationPlan.wifiWeightPercent,
                cellularPercent = state.allocationPlan.cellularWeightPercent
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = state.allocationPlan.summary,
                style = MaterialTheme.typography.bodyMedium
            )

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onRunBenchmark,
                    enabled = !state.isBenchmarking,
                    colors = ButtonDefaults.buttonColors(containerColor = WiFiXColors.AccentBlue),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Radar, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Benchmark", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onLaunchBondedTestDownload,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("50 MB Test", maxLines = 1)
                }
            }
        }

        // 3. Optional Server-Assisted Relay VPN Bonding Card
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = WiFiXColors.AccentViolet,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(text = "Relay VPN Bonding (Optional)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (state.relayConfig.isConfigured) {
                                "${state.relayConfig.host}:${state.relayConfig.udpPort} (Keystore Encrypted)"
                            } else {
                                "Requires self-hosted Go wifix-bonding-relay"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = { showRelayDialog = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Configure Relay Server",
                        tint = WiFiXColors.AccentBlueSoft
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "HTTP Range downloads bond directly on-device. Use your self-hosted Go relay for full-device VPN bonding.",
                style = MaterialTheme.typography.bodyMedium
            )

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onProbeRelay,
                    enabled = state.relayConfig.isConfigured && !state.relayProbe.isProbing,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (state.relayProbe.isProbing) "Probing..." else "Test Relay", maxLines = 1)
                }
                Button(
                    onClick = if (state.tunnelStats.isRunning) onStopVpn else onRequestStartVpn,
                    enabled = state.relayConfig.isConfigured || state.tunnelStats.isRunning,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.tunnelStats.isRunning) WiFiXColors.StatusError else WiFiXColors.AccentViolet
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (state.tunnelStats.isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (state.tunnelStats.isRunning) "Stop Tunnel" else "Start Tunnel", maxLines = 1)
                }
            }

            state.relayProbe.message?.let { probeMsg ->
                Spacer(modifier = Modifier.height(8.dp))
                val wifiPing = state.relayProbe.wifiRttMs?.let { String.format(Locale.US, "Wi-Fi %.1f ms", it) } ?: "Wi-Fi N/A"
                val cellPing = state.relayProbe.cellularRttMs?.let { String.format(Locale.US, "Mobile %.1f ms", it) } ?: "Mobile N/A"
                Text(
                    text = "$probeMsg ($wifiPing | $cellPing)",
                    color = if (state.relayProbe.wifiReachable || state.relayProbe.cellularReachable) {
                        WiFiXColors.StatusGood
                    } else {
                        WiFiXColors.StatusWarn
                    },
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            StatusPill(
                label = state.tunnelStats.statusMessage,
                dotColor = if (state.tunnelStats.isRunning) WiFiXColors.StatusGood else WiFiXColors.TextMuted
            )

            if (state.tunnelStats.isRunning || state.tunnelStats.wifiBytesTotal > 0L || state.tunnelStats.cellularBytesTotal > 0L) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "WI-FI TUNNEL", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = NetworkMath.formatByteSize(state.tunnelStats.wifiBytesTotal),
                            color = WiFiXColors.AccentBlueSoft,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "TX ${state.tunnelStats.wifiPacketsTx} / RX ${state.tunnelStats.wifiPacketsRx}",
                            color = WiFiXColors.TextMuted,
                            fontSize = 11.sp
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "MOBILE TUNNEL", style = MaterialTheme.typography.labelMedium)
                        Text(
                            text = NetworkMath.formatByteSize(state.tunnelStats.cellularBytesTotal),
                            color = WiFiXColors.AccentViolet,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "TX ${state.tunnelStats.cellularPacketsTx} / RX ${state.tunnelStats.cellularPacketsRx}",
                            color = WiFiXColors.TextMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            state.tunnelStats.errorMessage?.let { err ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = err, color = WiFiXColors.StatusError, fontSize = 12.sp)
            }
        }

        state.statusNotice?.let { notice ->
            Text(
                text = notice,
                color = WiFiXColors.TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        Spacer(modifier = Modifier.navigationBarsPadding().height(92.dp))
    }

    if (showRelayDialog) {
        RelayConfigDialog(
            initialHost = state.relayConfig.host,
            initialPort = state.relayConfig.udpPort,
            initialToken = state.relayConfig.preSharedToken,
            onDismiss = { showRelayDialog = false },
            onSave = { host, port, token ->
                onSaveRelayConfig(host, port, token)
                showRelayDialog = false
            }
        )
    }
}

@Composable
private fun PathBenchTile(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    available: Boolean,
    mbps: Double,
    rttMs: Double?,
    error: String?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (available) accent else WiFiXColors.TextMuted,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = title,
                color = WiFiXColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        if (available) {
            Text(
                text = String.format(Locale.US, "%.1f Mbps", mbps),
                color = accent,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = rttMs?.let { String.format(Locale.US, "RTT %.1f ms", it) } ?: "RTT --",
                color = WiFiXColors.TextSecondary,
                fontSize = 11.sp
            )
        } else {
            Text(
                text = error ?: "Not measured",
                color = WiFiXColors.TextMuted,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DualAllocationBar(
    wifiPercent: Int,
    cellularPercent: Int
) {
    val safeWifi = wifiPercent.coerceIn(0, 100)
    val safeCell = cellularPercent.coerceIn(0, 100)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.08f))
    ) {
        if (safeWifi > 0) {
            Box(
                modifier = Modifier
                    .weight(safeWifi.toFloat())
                    .fillMaxHeight()
                    .background(WiFiXColors.AccentBlue)
            )
        }
        if (safeCell > 0) {
            Box(
                modifier = Modifier
                    .weight(safeCell.toFloat())
                    .fillMaxHeight()
                    .background(WiFiXColors.AccentViolet)
            )
        }
    }
}

@Composable
private fun RelayConfigDialog(
    initialHost: String,
    initialPort: Int,
    initialToken: String,
    onDismiss: () -> Unit,
    onSave: (String, Int, String) -> Unit
) {
    var host by remember { mutableStateOf(initialHost) }
    var portText by remember { mutableStateOf(initialPort.toString()) }
    var token by remember { mutableStateOf(initialToken) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WiFiXColors.SurfaceDeep,
        title = { Text("Relay Server Credentials") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Deploy server/wifix-bonding-relay on a Linux VPS, then enter its IP/hostname and WIFIX_RELAY_TOKEN below. Token is encrypted in Android Keystore.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Relay Host or IP") },
                    placeholder = { Text("relay.example.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it },
                    label = { Text("UDP Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text("Pre-Shared Token (min 12 chars)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val port = portText.toIntOrNull() ?: 51880
                    onSave(host, port, token)
                }
            ) { Text("Save Encrypted") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
