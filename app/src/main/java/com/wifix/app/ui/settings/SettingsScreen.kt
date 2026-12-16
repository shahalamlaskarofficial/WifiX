package com.wifix.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wifix.app.BuildConfig
import com.wifix.app.core.network.NetworkMath
import com.wifix.app.ui.components.GlassCard
import com.wifix.app.ui.components.StatusPill
import com.wifix.app.ui.dashboard.DashboardUiState
import com.wifix.app.ui.theme.WiFiXColors

@Composable
fun SettingsScreen(
    dashboardState: DashboardUiState,
    settingsState: SettingsUiState,
    activeProfile: String,
    onRequestPermissions: () -> Unit,
    onRefreshCaches: () -> Unit,
    onClearBrowserCache: () -> Unit,
    onClearAllCaches: () -> Unit,
    onWipeAllSensitiveData: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    var showWipeDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        onRefreshCaches()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Storage & Cache Management Card
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = WiFiXColors.AccentBlueSoft, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Cache & Memory Manager", style = MaterialTheme.typography.titleMedium)
                }
                TextButton(onClick = onRefreshCaches) { Text("Refresh") }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "WiFiX automatically trims WebView cache above 35 MB on startup and pauses inactive browser tabs to keep RAM and battery usage low.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(10.dp))
            CacheRow("WebView Browser Cache", NetworkMath.formatByteSize(settingsState.cache.webViewCacheBytes))
            CacheRow("App & Network Temp Cache", NetworkMath.formatByteSize(settingsState.cache.appCacheBytes))
            CacheRow("AdBlock Filter Lists", NetworkMath.formatByteSize(settingsState.cache.filterCacheBytes))
            CacheRow("Paused Download .part Files", NetworkMath.formatByteSize(settingsState.cache.incompleteDownloadPartBytes))

            Spacer(modifier = Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onClearBrowserCache,
                    enabled = !settingsState.isBusy,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Clear Browser", maxLines = 1)
                }
                Button(
                    onClick = onClearAllCaches,
                    enabled = !settingsState.isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = WiFiXColors.AccentBlue),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Clear All Cache", maxLines = 1)
                }
            }

            settingsState.statusNotice?.let { notice ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = notice, color = WiFiXColors.AccentBlueSoft, fontSize = 12.sp)
            }
        }

        // 2. Permission Diagnostics Card
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(text = "Permission Diagnostics", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(10.dp))
            PermissionRow("Fine Location (Wi-Fi SSID / Channel Scan)", dashboardState.permissions.locationGranted)
            PermissionRow("Phone State (4G / 5G Detection)", dashboardState.permissions.phoneStateGranted)
            PermissionRow("Notifications (Services & Outage Alerts)", dashboardState.permissions.notificationsGranted)
            if (!dashboardState.permissions.allCoreGranted) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(onClick = onRequestPermissions, modifier = Modifier.fillMaxWidth()) {
                    Text("Request Missing Permissions")
                }
            }
        }

        // 3. Security & Privacy Audit Card
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = WiFiXColors.StatusGood, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Security & Privacy Controls", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(8.dp))
            SecurityCheckRow("Credential Encryption", "Android Keystore AES-256-GCM")
            SecurityCheckRow("Public Web TLS Policy", "Strict HTTPS (No Cert Bypass)")
            SecurityCheckRow("Local Router Boundary", "RFC 1918 LAN Only")
            SecurityCheckRow("Cloud Telemetry / Tracking", "None (100% On-Device)")
            SecurityCheckRow("Backup Flag (Manifest)", "android:allowBackup = false")

            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = { showWipeDialog = true },
                enabled = !settingsState.isBusy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = WiFiXColors.StatusError, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Wipe Saved Credentials & Browser Data", color = WiFiXColors.StatusError)
            }
        }

        // 4. Release Version & Build Info Card
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Security, contentDescription = null, tint = WiFiXColors.AccentViolet, modifier = Modifier.size(19.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "WiFiX Release Info", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Version ${BuildConfig.VERSION_NAME} (Code ${BuildConfig.VERSION_CODE}) | Active Profile: $activeProfile",
                color = WiFiXColors.AccentBlueSoft,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Production Suite (Phases 1-8 Complete): Dual-Path Telemetry, Speed Test Lab & ISP Verification, Parallel Range Downloader, Wi-Fi + Mobile Bonding & Go Relay, Hardware-Accelerated Private Browser, Wi-Fi/DNS/Router Manager, AI Network Doctor, and Automation Profiles.",
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Spacer(modifier = Modifier.height(104.dp))
    }

    if (showWipeDialog) {
        AlertDialog(
            onDismissRequest = { showWipeDialog = false },
            containerColor = WiFiXColors.SurfaceDeep,
            title = { Text("Wipe Credentials & Browser Data?") },
            text = {
                Text(
                    "This clears saved Keystore-encrypted router/relay credentials, browser cookies, browsing history, and app caches. Completed downloads and speed history are kept."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showWipeDialog = false
                        onWipeAllSensitiveData()
                    }
                ) { Text("Wipe Now", color = WiFiXColors.StatusError) }
            },
            dismissButton = {
                TextButton(onClick = { showWipeDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CacheRow(label: String, sizeText: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, color = WiFiXColors.TextSecondary, fontSize = 12.sp)
        Text(text = sizeText, color = WiFiXColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SecurityCheckRow(label: String, status: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, color = WiFiXColors.TextSecondary, fontSize = 12.sp)
        Text(text = status, color = WiFiXColors.StatusGood, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Spacer(modifier = Modifier.width(8.dp))
        StatusPill(
            label = if (granted) "Granted" else "Missing",
            dotColor = if (granted) WiFiXColors.StatusGood else WiFiXColors.StatusWarn
        )
    }
}
