package com.wifix.app.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wifix.app.core.download.DownloadCategory
import com.wifix.app.core.download.DownloadMath
import com.wifix.app.core.network.NetworkMath
import com.wifix.app.data.db.DownloadConnectionPolicy
import com.wifix.app.data.db.DownloadStatus
import com.wifix.app.data.db.DownloadTaskEntity
import com.wifix.app.data.prefs.DownloadSettings
import com.wifix.app.ui.components.GlassCard
import com.wifix.app.ui.components.LiveSparklineGraph
import com.wifix.app.ui.components.StatusPill
import com.wifix.app.ui.theme.WiFiXColors
import java.util.Locale

@Composable
fun DownloadsScreen(
    state: DownloadsUiState,
    downloadFolderPath: String,
    onSelectCategory: (String) -> Unit,
    onRequestDownload: (
        url: String,
        fileName: String?,
        threads: Int,
        policy: String,
        expectedSha256: String?,
        delayMinutes: Long
    ) -> Unit,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onUpdateSettings: (DownloadSettings) -> Unit,
    onApproveMobileConsent: () -> Unit,
    onSwitchPendingToWifiOnly: () -> Unit,
    onDismissMobileConsent: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()
    var showAddDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Engine Overview & Live Speed Graph
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Parallel Download Engine", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${state.activeCount} active | ${state.queuedCount} queued | ${state.settings.defaultThreads} threads",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { showSettingsDialog = true }) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Download Settings",
                        tint = WiFiXColors.TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            val aggMbps = NetworkMath.bytesPerSecToMbps(state.activeSpeedBytesPerSec)
            val aggMBps = NetworkMath.bytesPerSecToMBps(state.activeSpeedBytesPerSec)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = String.format(Locale.US, "%.2f Mbps", aggMbps),
                        color = WiFiXColors.TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = String.format(Locale.US, "%.2f MB/s aggregate", aggMBps),
                        color = WiFiXColors.TextMuted,
                        fontSize = 12.sp
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    StatusPill(
                        label = if (state.settings.wifiOnlyGlobal) "Wi-Fi Only" else "Auto / Metered Guard",
                        dotColor = if (state.settings.wifiOnlyGlobal) WiFiXColors.StatusGood else WiFiXColors.AccentBlue
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Mobile used: ${NetworkMath.formatByteSize(state.settings.totalMobileBytesTracked)}",
                        color = WiFiXColors.TextMuted,
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            LiveSparklineGraph(
                downloadHistoryMbps = state.speedHistoryMbps,
                uploadHistoryMbps = emptyList()
            )
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { showAddDialog = true },
                    enabled = !state.isProbingNewDownload,
                    colors = ButtonDefaults.buttonColors(containerColor = WiFiXColors.AccentBlue),
                    modifier = Modifier.weight(1f)
                ) {
                    if (state.isProbingNewDownload) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Probing URL...")
                    } else {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("New Download")
                    }
                }
                OutlinedButton(
                    onClick = {
                        onRequestDownload(
                            "https://speed.cloudflare.com/__down?bytes=50000000",
                            "cloudflare_50MB_test.bin",
                            state.settings.defaultThreads,
                            DownloadConnectionPolicy.AUTO,
                            null,
                            0L
                        )
                    },
                    enabled = !state.isProbingNewDownload
                ) {
                    Text("50 MB Test")
                }
            }

            state.formMessage?.let { msg ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(text = msg, color = WiFiXColors.StatusError, fontSize = 12.sp)
            }
        }

        // Storage Path Info
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    tint = WiFiXColors.AccentBlueSoft,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = "Download Location", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = downloadFolderPath,
                        color = WiFiXColors.TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Category Filter Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DownloadCategory.filterTabs.forEach { category ->
                val selected = state.selectedCategory == category
                CategoryChip(
                    label = category,
                    selected = selected,
                    onClick = { onSelectCategory(category) }
                )
            }
        }

        // Download List
        if (state.filteredTasks.isEmpty()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(text = "No Downloads", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Tap New Download for multi-threaded transfers, or run the 50 MB Test.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        } else {
            state.filteredTasks.forEach { task ->
                DownloadTaskCard(
                    task = task,
                    onPause = { onPause(task.id) },
                    onResume = { onResume(task.id) },
                    onDelete = { onDelete(task.id) }
                )
            }
        }

        Spacer(modifier = Modifier.navigationBarsPadding().height(92.dp))
    }

    if (showAddDialog) {
        AddDownloadDialog(
            defaultThreads = state.settings.defaultThreads,
            globalWifiOnly = state.settings.wifiOnlyGlobal,
            onDismiss = { showAddDialog = false },
            onStart = { url, name, threads, policy, sha256, delayMin ->
                showAddDialog = false
                onRequestDownload(url, name, threads, policy, sha256, delayMin)
            }
        )
    }

    if (showSettingsDialog) {
        DownloadSettingsDialog(
            current = state.settings,
            onDismiss = { showSettingsDialog = false },
            onSave = { updated ->
                onUpdateSettings(updated)
                showSettingsDialog = false
            }
        )
    }

    state.pendingMobileConsent?.let { pending ->
        AlertDialog(
            onDismissRequest = onDismissMobileConsent,
            containerColor = WiFiXColors.SurfaceDeep,
            title = { Text("Mobile Data Warning") },
            text = {
                val sizeLabel = if (pending.estimatedBytes > 0L) {
                    NetworkMath.formatByteSize(pending.estimatedBytes)
                } else {
                    "Unknown size"
                }
                Text(
                    text = "Metered connection ($sizeLabel). Continue on mobile data or queue for Wi-Fi Only?"
                )
            },
            confirmButton = {
                TextButton(onClick = onApproveMobileConsent) {
                    Text("Use Mobile Data")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = onSwitchPendingToWifiOnly) {
                        Text("Wi-Fi Only")
                    }
                    TextButton(onClick = onDismissMobileConsent) {
                        Text("Cancel")
                    }
                }
            }
        )
    }
}

@Composable
private fun DownloadTaskCard(
    task: DownloadTaskEntity,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit
) {
    val progress = if (task.totalBytes > 0L) {
        (task.downloadedBytes.toFloat() / task.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else if (task.status == DownloadStatus.COMPLETED) {
        1f
    } else {
        0f
    }

    val statusColor = when (task.status) {
        DownloadStatus.DOWNLOADING, DownloadStatus.PROBING, DownloadStatus.VERIFYING -> WiFiXColors.AccentBlue
        DownloadStatus.COMPLETED -> WiFiXColors.StatusGood
        DownloadStatus.FAILED -> WiFiXColors.StatusError
        DownloadStatus.PAUSED, DownloadStatus.QUEUED, DownloadStatus.SCHEDULED -> WiFiXColors.StatusWarn
        else -> WiFiXColors.TextMuted
    }

    val etaSeconds = DownloadMath.estimateEtaSeconds(
        totalBytes = task.totalBytes,
        downloadedBytes = task.downloadedBytes,
        speedBytesPerSec = task.speedBytesPerSec
    )

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.fileName,
                    color = WiFiXColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                val modeTag = when {
                    task.connectionPolicy == DownloadConnectionPolicy.BONDED_WIFI_MOBILE && task.supportsRanges -> "Bonded Dual-Path"
                    task.supportsRanges -> "${task.threadCount}x Range"
                    else -> "Single Stream"
                }
                val mobileTag = if (task.mobileBytesUsed > 0L) " | Cell ${NetworkMath.formatByteSize(task.mobileBytesUsed)}" else ""
                Text(
                    text = "${task.category} | $modeTag$mobileTag",
                    color = WiFiXColors.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(label = task.status, dotColor = statusColor)
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (task.status == DownloadStatus.PROBING || task.status == DownloadStatus.VERIFYING) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50)),
                color = WiFiXColors.AccentViolet,
                trackColor = Color.White.copy(alpha = 0.1f)
            )
        } else {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50)),
                color = statusColor,
                trackColor = Color.White.copy(alpha = 0.1f)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val sizeText = if (task.totalBytes > 0L) {
                "${NetworkMath.formatByteSize(task.downloadedBytes)} / ${NetworkMath.formatByteSize(task.totalBytes)} (${(progress * 100).toInt()}%)"
            } else {
                NetworkMath.formatByteSize(task.downloadedBytes)
            }
            Text(
                text = sizeText,
                color = WiFiXColors.TextSecondary,
                fontSize = 12.sp,
                maxLines = 1
            )
            if (task.status == DownloadStatus.DOWNLOADING) {
                val mbps = NetworkMath.bytesPerSecToMbps(task.speedBytesPerSec)
                val mBps = NetworkMath.bytesPerSecToMBps(task.speedBytesPerSec)
                Text(
                    text = String.format(
                        Locale.US,
                        "%.1f Mbps (%.2f MB/s) | ETA %s",
                        mbps,
                        mBps,
                        DownloadMath.formatEta(etaSeconds)
                    ),
                    color = WiFiXColors.AccentBlueSoft,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }

        task.actualSha256?.let { sha ->
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Verified,
                    contentDescription = null,
                    tint = if (task.integrityVerified == false) WiFiXColors.StatusError else WiFiXColors.StatusGood,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "SHA-256: ${sha.take(18)}...",
                    color = WiFiXColors.TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }

        task.statusNote?.let { note ->
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = note, color = WiFiXColors.TextSecondary, fontSize = 11.sp)
        }

        task.errorMessage?.let { err ->
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = "Error: $err", color = WiFiXColors.StatusError, fontSize = 11.sp)
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (task.status) {
                DownloadStatus.DOWNLOADING, DownloadStatus.PROBING, DownloadStatus.QUEUED, DownloadStatus.SCHEDULED -> {
                    TextButton(onClick = onPause) {
                        Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Pause")
                    }
                }
                DownloadStatus.PAUSED -> {
                    TextButton(onClick = onResume) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Resume")
                    }
                }
                DownloadStatus.FAILED -> {
                    TextButton(onClick = onResume) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Retry")
                    }
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete Download",
                    tint = WiFiXColors.TextMuted
                )
            }
        }
    }
}

@Composable
private fun CategoryChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        text = label,
        color = if (selected) Color.White else WiFiXColors.TextSecondary,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) WiFiXColors.AccentBlue.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.06f))
            .border(
                width = 1.dp,
                color = if (selected) WiFiXColors.AccentBlue else Color.White.copy(alpha = 0.14f),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    )
}

@Composable
private fun AddDownloadDialog(
    defaultThreads: Int,
    globalWifiOnly: Boolean,
    onDismiss: () -> Unit,
    onStart: (String, String?, Int, String, String?, Long) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var fileName by remember { mutableStateOf("") }
    var expectedSha by remember { mutableStateOf("") }
    var threads by remember { mutableIntStateOf(defaultThreads) }
    var policy by remember {
        mutableStateOf(if (globalWifiOnly) DownloadConnectionPolicy.WIFI_ONLY else DownloadConnectionPolicy.AUTO)
    }
    var delayMinutes by remember { mutableLongStateOf(0L) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WiFiXColors.SurfaceDeep,
        title = { Text("New Parallel Download") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("HTTPS File URL") },
                    placeholder = { Text("https://example.com/archive.zip") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("Custom Filename (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = expectedSha,
                    onValueChange = { expectedSha = it },
                    label = { Text("Expected SHA-256 (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(text = "Parallel Threads", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2, 4, 6, 8).forEach { count ->
                        CategoryChip(
                            label = "${count}x",
                            selected = threads == count,
                            onClick = { threads = count }
                        )
                    }
                }

                Text(text = "Connection Policy", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        DownloadConnectionPolicy.AUTO to "Auto",
                        DownloadConnectionPolicy.BONDED_WIFI_MOBILE to "Wi-Fi + Mobile",
                        DownloadConnectionPolicy.WIFI_ONLY to "Wi-Fi Only",
                        DownloadConnectionPolicy.MOBILE_DATA to "Mobile"
                    ).forEach { (key, label) ->
                        CategoryChip(
                            label = label,
                            selected = policy == key,
                            onClick = { policy = key }
                        )
                    }
                }

                Text(text = "Schedule Start", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0L to "Now", 15L to "15m", 30L to "30m", 60L to "1h").forEach { (mins, label) ->
                        CategoryChip(
                            label = label,
                            selected = delayMinutes == mins,
                            onClick = { delayMinutes = mins }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onStart(
                        url,
                        fileName.takeIf { it.isNotBlank() },
                        threads,
                        policy,
                        expectedSha.takeIf { it.isNotBlank() },
                        delayMinutes
                    )
                }
            ) { Text(if (delayMinutes > 0L) "Schedule" else "Download") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun DownloadSettingsDialog(
    current: DownloadSettings,
    onDismiss: () -> Unit,
    onSave: (DownloadSettings) -> Unit
) {
    var defaultThreads by remember { mutableIntStateOf(current.defaultThreads) }
    var maxConcurrent by remember { mutableIntStateOf(current.maxConcurrentDownloads) }
    var wifiOnly by remember { mutableStateOf(current.wifiOnlyGlobal) }
    var thresholdText by remember { mutableStateOf(current.mobileDataWarnThresholdMb.toString()) }
    var subfolder by remember { mutableStateOf(current.saveSubfolder) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WiFiXColors.SurfaceDeep,
        title = { Text("Download Manager Settings") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "Global Wi-Fi Only Mode", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = wifiOnly, onCheckedChange = { wifiOnly = it })
                }

                Text(text = "Default Parallel Segments", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(2, 4, 6, 8).forEach { count ->
                        CategoryChip(
                            label = "${count}x",
                            selected = defaultThreads == count,
                            onClick = { defaultThreads = count }
                        )
                    }
                }

                Text(text = "Max Simultaneous Downloads", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2, 3, 4).forEach { count ->
                        CategoryChip(
                            label = "$count",
                            selected = maxConcurrent == count,
                            onClick = { maxConcurrent = count }
                        )
                    }
                }

                OutlinedTextField(
                    value = thresholdText,
                    onValueChange = { thresholdText = it },
                    label = { Text("Mobile Data Warning Threshold (MB)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = subfolder,
                    onValueChange = { subfolder = it },
                    label = { Text("Save Subfolder Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val threshold = thresholdText.toIntOrNull() ?: current.mobileDataWarnThresholdMb
                    onSave(
                        current.copy(
                            defaultThreads = defaultThreads,
                            maxConcurrentDownloads = maxConcurrent,
                            wifiOnlyGlobal = wifiOnly,
                            mobileDataWarnThresholdMb = threshold,
                            saveSubfolder = subfolder
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
