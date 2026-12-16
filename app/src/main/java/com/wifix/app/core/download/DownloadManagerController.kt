package com.wifix.app.core.download

import android.content.Context
import android.os.Environment
import com.wifix.app.core.network.NetworkMath
import com.wifix.app.data.db.DownloadConnectionPolicy
import com.wifix.app.data.db.DownloadStatus
import com.wifix.app.data.db.DownloadTaskEntity
import com.wifix.app.data.db.WiFiXDatabase
import com.wifix.app.data.prefs.DownloadPrefsStore
import com.wifix.app.data.prefs.DownloadSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class DownloadManagerController private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val db = WiFiXDatabase.getInstance(appContext)
    private val dao = db.downloadDao()
    val prefsStore = DownloadPrefsStore(appContext)
    private val engine = DownloadEngine(appContext, dao, prefsStore)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueMutex = Mutex()
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val taskSpeedsBps = ConcurrentHashMap<Long, Long>()

    private val _aggregateSpeedHistoryMbps = MutableStateFlow(List(28) { 0.0 })
    val aggregateSpeedHistoryMbps: StateFlow<List<Double>> = _aggregateSpeedHistoryMbps.asStateFlow()

    val tasksFlow: Flow<List<DownloadTaskEntity>> = dao.observeAllTasks()
    val settingsFlow: Flow<DownloadSettings> = prefsStore.settingsFlow

    init {
        scope.launch {
            recoverInterruptedTasks()
        }
    }

    suspend fun probeUrl(url: String, policy: String): RemoteFileProbe {
        val resolved = engine.resolveNetworkForPolicy(policy)
        return engine.probeRemoteFile(url, resolved?.first)
    }

    fun isConnectionMeteredForPolicy(policy: String): Boolean {
        return engine.resolveNetworkForPolicy(policy)?.second ?: false
    }

    suspend fun enqueueDownload(
        url: String,
        customFileName: String?,
        threadCount: Int,
        connectionPolicy: String,
        expectedSha256: String?,
        mobileDataApproved: Boolean,
        delayMinutes: Long = 0L
    ): Long {
        val settings = prefsStore.settingsFlow.first()
        val effectivePolicy = if (settings.wifiOnlyGlobal) {
            DownloadConnectionPolicy.WIFI_ONLY
        } else {
            connectionPolicy
        }

        val dir = resolveDownloadDirectory(settings.saveSubfolder)
        val fileName = makeUniqueFileName(dir, DownloadMath.sanitizeFileName(customFileName, url))
        val finalPath = File(dir, fileName).absolutePath
        val category = DownloadMath.categorizeFile(fileName)
        val isScheduled = delayMinutes > 0L

        val task = DownloadTaskEntity(
            url = url.trim(),
            fileName = fileName,
            saveDirectory = dir.absolutePath,
            finalFilePath = finalPath,
            category = category,
            status = if (isScheduled) DownloadStatus.SCHEDULED else DownloadStatus.QUEUED,
            threadCount = threadCount.coerceIn(1, 8),
            expectedSha256 = expectedSha256?.trim()?.takeIf { it.isNotEmpty() },
            connectionPolicy = effectivePolicy,
            mobileDataApproved = mobileDataApproved,
            scheduledAtMs = if (isScheduled) System.currentTimeMillis() + (delayMinutes * 60_000L) else null,
            statusNote = if (isScheduled) "Scheduled to start in $delayMinutes min" else "Queued"
        )

        val taskId = dao.insertTask(task)
        if (isScheduled) {
            DownloadScheduler.scheduleDownload(appContext, taskId, delayMinutes, effectivePolicy)
        } else {
            dispatchQueue()
        }
        return taskId
    }

    fun pauseDownload(taskId: Long) {
        scope.launch {
            DownloadScheduler.cancelSchedule(appContext, taskId)
            engine.cancelNetworkCalls(taskId)
            activeJobs.remove(taskId)?.cancel()
            taskSpeedsBps.remove(taskId)
            dao.updateTaskStatus(
                taskId = taskId,
                status = DownloadStatus.PAUSED,
                error = null,
                note = "Paused by user."
            )
            dispatchQueue()
        }
    }

    fun resumeOrStart(taskId: Long, approveMobileData: Boolean = false) {
        scope.launch {
            val task = dao.getTaskById(taskId) ?: return@launch
            DownloadScheduler.cancelSchedule(appContext, taskId)
            if (approveMobileData && !task.mobileDataApproved) {
                dao.updateTask(
                    task.copy(
                        mobileDataApproved = true,
                        status = DownloadStatus.QUEUED,
                        errorMessage = null,
                        statusNote = "Queued for resume"
                    )
                )
            } else {
                dao.updateTaskStatus(
                    taskId = taskId,
                    status = DownloadStatus.QUEUED,
                    error = null,
                    note = "Queued"
                )
            }
            dispatchQueue()
        }
    }

    fun deleteDownload(taskId: Long, deleteFiles: Boolean = true) {
        scope.launch {
            DownloadScheduler.cancelSchedule(appContext, taskId)
            engine.cancelNetworkCalls(taskId)
            activeJobs.remove(taskId)?.cancel()
            taskSpeedsBps.remove(taskId)
            val task = dao.getTaskById(taskId)
            dao.deleteTaskWithSegments(taskId)
            if (deleteFiles && task != null) {
                runCatching { File(task.finalFilePath).delete() }
                runCatching { File("${task.finalFilePath}.part").delete() }
            }
            dispatchQueue()
        }
    }

    fun updateSettings(settings: DownloadSettings) {
        scope.launch {
            prefsStore.updateSettings(settings)
            dispatchQueue()
        }
    }

    private suspend fun recoverInterruptedTasks() {
        val interrupted = dao.getInterruptedTasks()
        interrupted.forEach { task ->
            dao.updateTaskStatus(
                taskId = task.id,
                status = DownloadStatus.PAUSED,
                error = null,
                note = "Recovered after app restart. Tap Resume to continue."
            )
        }
    }

    private suspend fun dispatchQueue() {
        queueMutex.withLock {
            val settings = prefsStore.settingsFlow.first()
            val maxConcurrent = settings.maxConcurrentDownloads.coerceIn(1, 4)
            val availableSlots = (maxConcurrent - activeJobs.size).coerceAtLeast(0)
            if (availableSlots == 0) return

            val queued = dao.getQueuedTasks().take(availableSlots)
            if (queued.isEmpty()) return

            runCatching { DownloadForegroundService.start(appContext) }

            queued.forEach { task ->
                if (!activeJobs.containsKey(task.id)) {
                    val job = scope.launch {
                        try {
                            engine.executeDownload(task.id) { id, speedBps ->
                                if (speedBps > 0L) {
                                    taskSpeedsBps[id] = speedBps
                                } else {
                                    taskSpeedsBps.remove(id)
                                }
                                val totalBps = taskSpeedsBps.values.sum()
                                val mbps = NetworkMath.bytesPerSecToMbps(totalBps)
                                _aggregateSpeedHistoryMbps.update { history ->
                                    (history + mbps).takeLast(28)
                                }
                            }
                        } finally {
                            activeJobs.remove(task.id)
                            taskSpeedsBps.remove(task.id)
                            dispatchQueue()
                        }
                    }
                    activeJobs[task.id] = job
                }
            }
        }
    }

    fun resolveDownloadDirectory(subfolder: String): File {
        val base = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(appContext.filesDir, "downloads")
        val target = File(base, subfolder.ifBlank { "WiFiX" })
        if (!target.exists()) target.mkdirs()
        return target
    }

    private fun makeUniqueFileName(dir: File, desired: String): String {
        val baseFile = File(dir, desired)
        if (!baseFile.exists() && !File(dir, "$desired.part").exists()) return desired
        val dot = desired.lastIndexOf('.')
        val stem = if (dot > 0) desired.substring(0, dot) else desired
        val ext = if (dot > 0) desired.substring(dot) else ""
        var index = 1
        while (index < 1000) {
            val candidate = "${stem}_($index)$ext"
            if (!File(dir, candidate).exists() && !File(dir, "$candidate.part").exists()) {
                return candidate
            }
            index++
        }
        return "${stem}_${System.currentTimeMillis()}$ext"
    }

    companion object {
        @Volatile
        private var instance: DownloadManagerController? = null

        fun getInstance(context: Context): DownloadManagerController {
            return instance ?: synchronized(this) {
                instance ?: DownloadManagerController(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }
}
