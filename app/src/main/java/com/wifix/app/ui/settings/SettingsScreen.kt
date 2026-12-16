package com.wifix.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wifix.app.BuildConfig
import com.wifix.app.core.network.NetworkMath
import com.wifix.app.core.security.AppMetadata
import com.wifix.app.ui.components.GlassCard
import com.wifix.app.ui.components.StatusPill
import com.wifix.app.ui.dashboard.DashboardUiState
import com.wifix.app.ui.terms.TermsSummaryDialog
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
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    var showWipeDialog by remember { mutableStateOf(false) }
    var showTermsDialog by remember { mutableStateOf(false) }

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
        // 1. Developer Info Card (Name, Email, GitHub ONLY)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Person, contentDescription = null, tint = WiFiXColors.AccentBlueSoft, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Developer Info", style = MaterialTheme.typography.titleMedium)
                }
                StatusPill(label = "v${BuildConfig.VERSION_NAME}", dotColor = WiFiXColors.AccentViolet)
            }
            Spacer(modifier = Modifier.height(10.dp))
            InfoRow("Name", AppMetadata.DEVELOPER_NAME)
            InfoRow("Email", AppMetadata.DEVELOPER_EMAIL)
            InfoRow("GitHub", AppMetadata.DEVELOPER_GITHUB_LABEL)

            Spacer(modifier = Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${AppMetadata.DEVELOPER_EMAIL}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Email, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Email", maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(AppMetadata.DEVELOPER_GITHUB_URL))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("GitHub", maxLines = 1)
                }
            }
        }

        // 2. Cache & Memory Manager
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = WiFiXColors.AccentBlueSoft, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Cache Manager", style = MaterialTheme.typography.titleMedium)
                }
                TextButton(onClick = onRefreshCaches) { Text("Refresh") }
            }
            Text(
                text = "Auto-trims browser cache above 35 MB on launch.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(8.dp))
            InfoRow("Browser Cache", NetworkMath.formatByteSize(settingsState.cache.webViewCacheBytes))
            InfoRow("App Temp Cache", NetworkMath.formatByteSize(settingsState.cache.appCacheBytes))
            InfoRow("Filter Lists", NetworkMath.formatByteSize(settingsState.cache.filterCacheBytes))
            InfoRow("Paused .part Files", NetworkMath.formatByteSize(settingsState.cache.incompleteDownloadPartBytes))

            Spacer(modifier = Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onClearBrowserCache,
                    enabled = !settingsState.isBusy,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Browser Cache", maxLines = 1)
                }
                Button(
                    onClick = onClearAllCaches,
                    enabled = !settingsState.isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = WiFiXColors.AccentBlue),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Clear All", maxLines = 1)
                }
            }

            settingsState.statusNotice?.let { notice ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = notice, color = WiFiXColors.AccentBlueSoft, fontSize = 12.sp)
            }
        }

        // 3. Permissions
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(text = "Permissions", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            PermissionRow("Location (Wi-Fi Scan)", dashboardState.permissions.locationGranted)
            PermissionRow("Phone State (4G / 5G)", dashboardState.permissions.phoneStateGranted)
            PermissionRow("Notifications", dashboardState.permissions.notificationsGranted)
            if (!dashboardState.permissions.allCoreGranted) {
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = onRequestPermissions, modifier = Modifier.fillMaxWidth()) {
                    Text("Grant Missing Permissions")
                }
            }
        }

        // 4. Privacy, Legal & Wipe
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = WiFiXColors.StatusGood, modifier = Modifier.size(19.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Security & Legal", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(8.dp))
            SecurityCheckRow("Encryption", "Keystore AES-256-GCM")
            SecurityCheckRow("Public TLS", "Strict HTTPS")
            SecurityCheckRow("Active Profile", activeProfile)

            Spacer(modifier = Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { showTermsDialog = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Gavel, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Terms", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { showWipeDialog = true },
                    enabled = !settingsState.isBusy,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = WiFiXColors.StatusError, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Wipe Data", color = WiFiXColors.StatusError, maxLines = 1)
                }
            }
        }

        Spacer(modifier = Modifier.navigationBarsPadding().height(92.dp))
    }

    if (showTermsDialog) {
        TermsSummaryDialog(onDismiss = { showTermsDialog = false })
    }

    if (showWipeDialog) {
        AlertDialog(
            onDismissRequest = { showWipeDialog = false },
            containerColor = WiFiXColors.SurfaceDeep,
            title = { Text("Wipe Saved Data?") },
            text = {
                Text("Clears encrypted router/relay credentials, cookies, browsing history, and app caches.")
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
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = WiFiXColors.TextSecondary, fontSize = 12.sp)
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = value,
            color = WiFiXColors.TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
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
