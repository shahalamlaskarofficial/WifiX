package com.wifix.app.ui.doctor

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wifix.app.core.automation.AutomationConfig
import com.wifix.app.core.automation.OptimisationProfile
import com.wifix.app.core.doctor.DiagnosticSeverity
import com.wifix.app.core.doctor.DoctorRecommendedAction
import com.wifix.app.core.network.NetworkMath
import com.wifix.app.ui.components.GlassCard
import com.wifix.app.ui.components.StatusPill
import com.wifix.app.ui.theme.WiFiXColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DoctorScreen(
    state: DoctorUiState,
    onSelectTab: (DoctorTab) -> Unit,
    onRunDiagnosis: () -> Unit,
    onRequestActionApproval: (DoctorRecommendedAction) -> Unit,
    onConfirmAction: (DoctorRecommendedAction) -> Unit,
    onDismissActionApproval: () -> Unit,
    onActivateProfile: (OptimisationProfile) -> Unit,
    onUpdateAutomation: (AutomationConfig) -> Unit,
    onRefreshAppUsage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        if (state.report == null) {
            onRunDiagnosis()
        }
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
            DoctorTab.entries.forEach { tab ->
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

        state.statusMessage?.let { msg ->
            Text(
                text = msg,
                color = WiFiXColors.AccentBlueSoft,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        when (state.selectedTab) {
            DoctorTab.DIAGNOSTICS -> DiagnosticsTabContent(
                state = state,
                onRunDiagnosis = onRunDiagnosis,
                onRequestActionApproval = onRequestActionApproval
            )

            DoctorTab.AUTOMATION -> AutomationTabContent(
                config = state.automationConfig,
                onActivateProfile = onActivateProfile,
                onUpdateAutomation = onUpdateAutomation
            )

            DoctorTab.APP_USAGE -> AppUsageTabContent(
                state = state,
                onRefresh = onRefreshAppUsage,
                onOpenUsageSettings = {
                    val intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(intent) }
                }
            )
        }

        Spacer(modifier = Modifier.height(104.dp))
    }

    // Explicit User Approval Dialog before executing any optimisation action
    state.pendingApprovalAction?.let { action ->
        AlertDialog(
            onDismissRequest = onDismissActionApproval,
            containerColor = WiFiXColors.SurfaceDeep,
            title = { Text("Approve Optimisation Action") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = action.title,
                        color = WiFiXColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(text = action.description, style = MaterialTheme.typography.bodyMedium)
                    Text(text = action.supportReason, color = WiFiXColors.AccentBlueSoft, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { onConfirmAction(action) }) {
                    Text("Approve & Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissActionApproval) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun DiagnosticsTabContent(
    state: DoctorUiState,
    onRunDiagnosis: () -> Unit,
    onRequestActionApproval: (DoctorRecommendedAction) -> Unit
) {
    val report = state.report

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = WiFiXColors.AccentViolet, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(text = "AI Network Doctor", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = report?.primaryBottleneck?.label ?: "Telemetry-grounded diagnostics",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (report != null) {
                val scoreColor = when {
                    report.healthScore >= 80 -> WiFiXColors.StatusGood
                    report.healthScore >= 55 -> WiFiXColors.StatusWarn
                    else -> WiFiXColors.StatusError
                }
                StatusPill(label = "${report.healthScore}/100", dotColor = scoreColor)
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = report?.executiveSummary ?: "Tap Run Full Analysis to inspect Wi-Fi signal, router hop, bufferbloat, DNS, packet loss, and ISP speed delivery.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(modifier = Modifier.height(10.dp))
        Button(
            onClick = onRunDiagnosis,
            enabled = !state.isAnalyzing,
            colors = ButtonDefaults.buttonColors(containerColor = WiFiXColors.AccentBlue),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (state.isAnalyzing) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Analyzing Telemetry...")
            } else {
                Icon(Icons.Rounded.HealthAndSafety, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Run Full Network Analysis")
            }
        }
    }

    if (report != null) {
        // Router vs ISP Isolation Card
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Text(text = "Bottleneck Analysis", style = MaterialTheme.typography.titleMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = "Router vs ISP Hop", style = MaterialTheme.typography.labelMedium)
            Text(text = report.routerVsIspExplanation, style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = "Subscribed ISP Speed Verification", style = MaterialTheme.typography.labelMedium)
            Text(text = report.ispDeliveryAssessment, style = MaterialTheme.typography.bodyMedium)
        }

        // Detailed Findings
        if (report.findings.isNotEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(text = "Diagnostic Findings (${report.findings.size})", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    report.findings.forEach { finding ->
                        val color = when (finding.severity) {
                            DiagnosticSeverity.GOOD -> WiFiXColors.StatusGood
                            DiagnosticSeverity.WARNING -> WiFiXColors.StatusWarn
                            DiagnosticSeverity.CRITICAL -> WiFiXColors.StatusError
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(color.copy(alpha = 0.09f))
                                .border(1.dp, color.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                .padding(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = if (finding.severity == DiagnosticSeverity.GOOD) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = color,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${finding.category}: ${finding.title}",
                                    color = WiFiXColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(text = finding.explanation, color = WiFiXColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // User-Approved Optimisation Actions
        if (report.actions.isNotEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(text = "Supported Optimisation Actions", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "No change is applied automatically without your explicit approval.",
                    style = MaterialTheme.typography.labelMedium
                )
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    report.actions.forEach { action ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = action.title,
                                    color = WiFiXColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                StatusPill(
                                    label = if (action.isSupportedOnDevice) "Supported" else "Unavailable",
                                    dotColor = if (action.isSupportedOnDevice) WiFiXColors.StatusGood else WiFiXColors.TextMuted
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(text = action.description, color = WiFiXColors.TextSecondary, fontSize = 12.sp)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(text = action.supportReason, color = WiFiXColors.TextMuted, fontSize = 11.sp)
                            if (action.isSupportedOnDevice) {
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(onClick = { onRequestActionApproval(action) }) {
                                    Text("Review & Apply")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AutomationTabContent(
    config: AutomationConfig,
    onActivateProfile: (OptimisationProfile) -> Unit,
    onUpdateAutomation: (AutomationConfig) -> Unit
) {
    val fmt = remember { SimpleDateFormat("dd MMM, HH:mm", Locale.US) }

    // Smart Optimisation Profiles
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = WiFiXColors.AccentBlueSoft, modifier = Modifier.size(19.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(text = "Smart Optimisation Profiles", style = MaterialTheme.typography.titleMedium)
                Text(text = "Active: ${config.activeProfile.displayName}", style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OptimisationProfile.entries.forEach { profile ->
                val isActive = config.activeProfile == profile
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isActive) WiFiXColors.AccentBlue.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f))
                        .border(
                            1.dp,
                            if (isActive) WiFiXColors.AccentBlue else Color.White.copy(alpha = 0.12f),
                            RoundedCornerShape(14.dp)
                        )
                        .clickable { onActivateProfile(profile) }
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = profile.displayName,
                            color = WiFiXColors.TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(text = profile.summary, color = WiFiXColors.TextSecondary, fontSize = 11.sp)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    StatusPill(
                        label = if (isActive) "Active" else "${profile.recommendedThreads}x DL",
                        dotColor = if (isActive) WiFiXColors.StatusGood else WiFiXColors.TextMuted
                    )
                }
            }
        }
    }

    // Automatic Scheduling Card
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.Schedule, contentDescription = null, tint = WiFiXColors.AccentViolet, modifier = Modifier.size(19.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Scheduled Profile Switch", style = MaterialTheme.typography.titleMedium)
            }
            Switch(
                checked = config.scheduleEnabled,
                onCheckedChange = { onUpdateAutomation(config.copy(scheduleEnabled = it)) }
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Daily WorkManager rule: Switch to ${config.scheduledProfile.displayName} at ${String.format(Locale.US, "%02d:%02d", config.scheduleHour24, config.scheduleMinute)}.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = "Target Profile", style = MaterialTheme.typography.labelMedium)
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                OptimisationProfile.GAMING,
                OptimisationProfile.DOWNLOAD,
                OptimisationProfile.BALANCED,
                OptimisationProfile.STREAMING,
                OptimisationProfile.WORK_PRIORITY
            ).forEach { p ->
                SmallChip(
                    label = p.displayName.substringBefore(" "),
                    selected = config.scheduledProfile == p,
                    onClick = { onUpdateAutomation(config.copy(scheduledProfile = p)) }
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = "Schedule Hour (24h)", style = MaterialTheme.typography.labelMedium)
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(7, 9, 14, 18, 20, 22, 0, 2).forEach { hr ->
                SmallChip(
                    label = String.format(Locale.US, "%02d:00", hr),
                    selected = config.scheduleHour24 == hr,
                    onClick = { onUpdateAutomation(config.copy(scheduleHour24 = hr, scheduleMinute = 0)) }
                )
            }
        }
    }

    // Background Network Health Checks & Outage Alerts Card
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = WiFiXColors.StatusGood, modifier = Modifier.size(19.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(text = "Background Health & Outage Alerts", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "Periodic Health Check (15 min)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(
                checked = config.healthMonitorEnabled,
                onCheckedChange = { onUpdateAutomation(config.copy(healthMonitorEnabled = it)) }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "Notify on Network Outage", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(
                checked = config.outageAlertsEnabled,
                enabled = config.healthMonitorEnabled,
                onCheckedChange = { onUpdateAutomation(config.copy(outageAlertsEnabled = it)) }
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        val timeNote = if (config.lastHealthCheckMs > 0L) " (${fmt.format(Date(config.lastHealthCheckMs))})" else ""
        Text(
            text = "Last check: ${config.lastHealthCheckStatus}$timeNote",
            color = WiFiXColors.TextMuted,
            fontSize = 11.sp
        )
    }
}

@Composable
private fun AppUsageTabContent(
    state: DoctorUiState,
    onRefresh: () -> Unit,
    onOpenUsageSettings: () -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.BarChart, contentDescription = null, tint = WiFiXColors.AccentBlueSoft, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Per-App Network Usage (24h)", style = MaterialTheme.typography.titleMedium)
            }
            if (state.hasUsageAccess) {
                TextButton(onClick = onRefresh) { Text("Refresh") }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        if (!state.hasUsageAccess) {
            Text(
                text = "Android protects per-app Wi-Fi and Mobile Data counters behind the Usage Access permission (PACKAGE_USAGE_STATS). Grant Usage Access to see which apps consume the most bandwidth.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onOpenUsageSettings,
                colors = ButtonDefaults.buttonColors(containerColor = WiFiXColors.AccentBlue),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Open Android Usage Access Settings")
            }
        } else if (state.isLoadingAppUsage) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        } else if (state.topApps.isEmpty()) {
            Text(text = "No per-app network traffic reported by NetworkStatsManager over the last 24 hours.", style = MaterialTheme.typography.bodyMedium)
        } else {
            state.topApps.forEach { app ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = app.appLabel,
                            color = WiFiXColors.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Wi-Fi ${NetworkMath.formatByteSize(app.wifiBytes)} | Mobile ${NetworkMath.formatByteSize(app.mobileBytes)}",
                            color = WiFiXColors.TextMuted,
                            fontSize = 11.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = NetworkMath.formatByteSize(app.totalBytes),
                        color = WiFiXColors.AccentBlueSoft,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun SmallChip(label: String, selected: Boolean, onClick: () -> Unit) {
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
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}
