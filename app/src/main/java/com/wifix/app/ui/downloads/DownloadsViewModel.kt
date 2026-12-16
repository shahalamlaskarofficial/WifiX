package com.wifix.app.ui.downloads

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wifix.app.core.download.DownloadCategory
import com.wifix.app.core.download.DownloadManagerController
import com.wifix.app.core.download.DownloadMath
import com.wifix.app.data.db.DownloadConnectionPolicy
import com.wifix.app.data.db.DownloadStatus
import com.wifix.app.data.db.DownloadTaskEntity
import com.wifix.app.data.prefs.DownloadSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingMobileConsent(
    val url: String,
    val fileName: String?,
    val estimatedBytes: Long,
    val threadCount: Int,
    val connectionPolicy: String,
    val expectedSha256: String?,
    val delayMinutes: Long
)

data class DownloadsUiState(
    val tasks: List<DownloadTaskEntity> = emptyList(),
    val selectedCategory: String = DownloadCategory.ALL,
    val settings: DownloadSettings = DownloadSettings(),
    val speedHistoryMbps: List<Double> = List(28) { 0.0 },
    val isProbingNewDownload: Boolean = false,
    val pendingMobileConsent: PendingMobileConsent? = null,
    val formMessage: String? = null
) {
    val filteredTasks: List<DownloadTaskEntity>
        get() = if (selectedCategory == DownloadCategory.ALL) {
            tasks
        } else {
            tasks.filter { it.category.equals(selectedCategory, ignoreCase = true) }
        }

    val activeSpeedBytesPerSec: Long
        get() = tasks
            .filter { it.status == DownloadStatus.DOWNLOADING }
            .sumOf { it.speedBytesPerSec }

    val activeCount: Int
        get() = tasks.count {
            it.status == DownloadStatus.DOWNLOADING ||
                it.status == DownloadStatus.PROBING ||
                it.status == DownloadStatus.VERIFYING
        }

    val queuedCount: Int
        get() = tasks.count {
            it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.SCHEDULED
        }
}

class DownloadsViewModel(application: Application) : AndroidViewModel(application) {

    private val controller = DownloadManagerController.getInstance(application)

    private val _uiState = MutableStateFlow(DownloadsUiState())
    val uiState: StateFlow<DownloadsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                controller.tasksFlow,
                controller.settingsFlow,
                controller.aggregateSpeedHistoryMbps
            ) { tasks, settings, speedHistory ->
                Triple(tasks, settings, speedHistory)
            }.collect { (tasks, settings, speedHistory) ->
                _uiState.update { state ->
                    state.copy(
                        tasks = tasks,
                        settings = settings,
                        speedHistoryMbps = speedHistory
                    )
                }
            }
        }
    }

    fun selectCategory(category: String) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(formMessage = null) }
    }

    fun requestNewDownload(
        rawUrl: String,
        customFileName: String?,
        threadCount: Int,
        connectionPolicy: String,
        expectedSha256: String?,
        delayMinutes: Long
    ) {
        val url = rawUrl.trim()
        if (!url.startsWith("https://")) {
            _uiState.update {
                it.copy(formMessage = "Only secure https:// download URLs are permitted.")
            }
            return
        }

        val currentSettings = _uiState.value.settings
        val effectivePolicy = if (currentSettings.wifiOnlyGlobal) {
            DownloadConnectionPolicy.WIFI_ONLY
        } else {
            connectionPolicy
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isProbingNewDownload = true, formMessage = null) }

            val usesCellular = effectivePolicy == DownloadConnectionPolicy.BONDED_WIFI_MOBILE ||
                effectivePolicy == DownloadConnectionPolicy.MOBILE_DATA ||
                controller.isConnectionMeteredForPolicy(effectivePolicy)
            val probe = runCatching { controller.probeUrl(url, effectivePolicy) }.getOrNull()
            val estimatedSize = probe?.contentLength ?: -1L
            val suggestedName = customFileName?.trim()?.takeIf { it.isNotEmpty() }
                ?: probe?.suggestedFileName

            val needsConsent = delayMinutes == 0L &&
                effectivePolicy != DownloadConnectionPolicy.WIFI_ONLY &&
                DownloadMath.requiresMobileDataConsent(
                    isMeteredConnection = usesCellular,
                    totalBytes = estimatedSize,
                    thresholdMb = currentSettings.mobileDataWarnThresholdMb,
                    alreadyApproved = false
                )

            if (needsConsent) {
                _uiState.update {
                    it.copy(
                        isProbingNewDownload = false,
                        pendingMobileConsent = PendingMobileConsent(
                            url = url,
                            fileName = suggestedName,
                            estimatedBytes = estimatedSize,
                            threadCount = threadCount,
                            connectionPolicy = effectivePolicy,
                            expectedSha256 = expectedSha256,
                            delayMinutes = delayMinutes
                        )
                    )
                }
                return@launch
            }

            controller.enqueueDownload(
                url = url,
                customFileName = suggestedName,
                threadCount = threadCount,
                connectionPolicy = effectivePolicy,
                expectedSha256 = expectedSha256,
                mobileDataApproved = !usesCellular,
                delayMinutes = delayMinutes
            )
            _uiState.update { it.copy(isProbingNewDownload = false) }
        }
    }

    fun confirmMobileDataConsent() {
        val pending = _uiState.value.pendingMobileConsent ?: return
        _uiState.update { it.copy(pendingMobileConsent = null) }
        viewModelScope.launch {
            controller.enqueueDownload(
                url = pending.url,
                customFileName = pending.fileName,
                threadCount = pending.threadCount,
                connectionPolicy = pending.connectionPolicy,
                expectedSha256 = pending.expectedSha256,
                mobileDataApproved = true,
                delayMinutes = pending.delayMinutes
            )
        }
    }

    fun switchPendingToWifiOnly() {
        val pending = _uiState.value.pendingMobileConsent ?: return
        _uiState.update { it.copy(pendingMobileConsent = null) }
        viewModelScope.launch {
            controller.enqueueDownload(
                url = pending.url,
                customFileName = pending.fileName,
                threadCount = pending.threadCount,
                connectionPolicy = DownloadConnectionPolicy.WIFI_ONLY,
                expectedSha256 = pending.expectedSha256,
                mobileDataApproved = false,
                delayMinutes = pending.delayMinutes
            )
        }
    }

    fun dismissMobileConsent() {
        _uiState.update { it.copy(pendingMobileConsent = null) }
    }

    fun pauseDownload(taskId: Long) = controller.pauseDownload(taskId)

    fun resumeDownload(taskId: Long) = controller.resumeOrStart(taskId, approveMobileData = true)

    fun deleteDownload(taskId: Long) = controller.deleteDownload(taskId, deleteFiles = true)

    fun updateSettings(settings: DownloadSettings) = controller.updateSettings(settings)

    fun currentDownloadFolderPath(): String {
        return controller.resolveDownloadDirectory(_uiState.value.settings.saveSubfolder).absolutePath
    }
}
