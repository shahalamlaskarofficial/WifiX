package com.wifix.app.core.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.wifix.app.core.bonding.BondingPathId
import com.wifix.app.core.bonding.DualNetworkAcquisitionManager
import com.wifix.app.core.bonding.SmartBondingEngine
import com.wifix.app.data.db.DownloadConnectionPolicy
import com.wifix.app.data.db.DownloadDao
import com.wifix.app.data.db.DownloadSegmentEntity
import com.wifix.app.data.db.DownloadStatus
import com.wifix.app.data.db.DownloadTaskEntity
import com.wifix.app.data.db.SegmentStatus
import com.wifix.app.data.prefs.DownloadPrefsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class RemoteFileProbe(
    val contentLength: Long,
    val supportsRanges: Boolean,
    val eTag: String?,
    val lastModified: String?,
    val contentType: String?,
    val suggestedFileName: String?
)

/**
 * Multi-threaded & Multi-Network HTTP/HTTPS Download Engine:
 * - Standard policies: AUTO, WIFI_ONLY, MOBILE_DATA
 * - BONDED_WIFI_MOBILE: Acquires both TRANSPORT_WIFI and TRANSPORT_CELLULAR handles via
 *   DualNetworkAcquisitionManager, binds separate OkHttpClients to each interface's socketFactory,
 *   dynamically allocates HTTP Range segments across both connections via a shared work-stealing
 *   queue, automatically recovers failed segments on the surviving network, and tracks cellular bytes.
 */
class DownloadEngine(
    context: Context,
    private val dao: DownloadDao,
    private val prefsStore: DownloadPrefsStore
) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val dualAcquisition = DualNetworkAcquisitionManager.getInstance(appContext)
    private val smartBondingEngine = SmartBondingEngine()

    private val taskCalls = ConcurrentHashMap<Long, CopyOnWriteArrayList<Call>>()

    fun cancelNetworkCalls(taskId: Long) {
        taskCalls.remove(taskId)?.forEach { runCatching { it.cancel() } }
    }

    suspend fun probeRemoteFile(url: String, network: Network? = null): RemoteFileProbe = withContext(Dispatchers.IO) {
        val client = buildClient(network)

        var contentLength = -1L
        var supportsRanges = false
        var eTag: String? = null
        var lastModified: String? = null
        var contentType: String? = null
        var suggestedName: String? = null

        val headReq = Request.Builder()
            .url(url)
            .head()
            .header("Accept-Encoding", "identity")
            .build()

        runCatching {
            client.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    supportsRanges = resp.header("Accept-Ranges")
                        ?.equals("bytes", ignoreCase = true) == true
                    eTag = resp.header("ETag")
                    lastModified = resp.header("Last-Modified")
                    contentType = resp.header("Content-Type")
                    suggestedName = DownloadMath.extractFileNameFromContentDisposition(
                        resp.header("Content-Disposition")
                    )
                }
            }
        }

        if (!supportsRanges || contentLength <= 0L) {
            val rangeReq = Request.Builder()
                .url(url)
                .get()
                .header("Range", "bytes=0-0")
                .header("Accept-Encoding", "identity")
                .build()

            runCatching {
                client.newCall(rangeReq).execute().use { resp ->
                    if (resp.code == 206) {
                        supportsRanges = true
                        val contentRange = resp.header("Content-Range")
                        val totalFromRange = contentRange
                            ?.substringAfterLast('/', "")
                            ?.trim()
                            ?.toLongOrNull()
                        if (totalFromRange != null && totalFromRange > 0L) {
                            contentLength = totalFromRange
                        }
                    } else if (resp.isSuccessful) {
                        val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        if (len > 0L) contentLength = len
                        supportsRanges = false
                    }
                    if (eTag.isNullOrBlank()) eTag = resp.header("ETag")
                    if (lastModified.isNullOrBlank()) lastModified = resp.header("Last-Modified")
                    if (contentType.isNullOrBlank()) contentType = resp.header("Content-Type")
                    if (suggestedName.isNullOrBlank()) {
                        suggestedName = DownloadMath.extractFileNameFromContentDisposition(
                            resp.header("Content-Disposition")
                        )
                    }
                }
            }
        }

        RemoteFileProbe(
            contentLength = contentLength,
            supportsRanges = supportsRanges && contentLength > 0L,
            eTag = eTag,
            lastModified = lastModified,
            contentType = contentType,
            suggestedFileName = suggestedName
        )
    }

    suspend fun executeDownload(
        taskId: Long,
        onSpeedSample: (taskId: Long, speedBytesPerSec: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val initialTask = dao.getTaskById(taskId) ?: return@withContext
        val callList = CopyOnWriteArrayList<Call>()
        taskCalls[taskId] = callList

        val wantsBonded = initialTask.connectionPolicy == DownloadConnectionPolicy.BONDED_WIFI_MOBILE
        var heldDualLease = false

        try {
            var wifiNetwork: Network? = null
            var cellularNetwork: Network? = null
            var primaryNetwork: Network?
            var primaryIsMetered: Boolean
            var bondingSummaryNote: String? = null
            var wifiWorkerCount = initialTask.threadCount
            var cellularWorkerCount = 0

            if (wantsBonded) {
                dao.updateTaskStatus(
                    taskId = taskId,
                    status = DownloadStatus.PROBING,
                    error = null,
                    note = "Acquiring simultaneous Wi-Fi + Mobile Data handles..."
                )
                heldDualLease = dualAcquisition.acquireLease()
                var waited = 0L
                while (waited < 3_000L && !dualAcquisition.handles.value.bothReady) {
                    delay(200L)
                    waited += 200L
                }
                val handles = dualAcquisition.handles.value
                wifiNetwork = handles.wifiNetwork
                cellularNetwork = handles.cellularNetwork

                if (wifiNetwork != null && cellularNetwork != null) {
                    dao.updateTaskStatus(
                        taskId = taskId,
                        status = DownloadStatus.PROBING,
                        error = null,
                        note = "Benchmarking Wi-Fi vs Mobile Data for dynamic segment allocation..."
                    )
                    val (_, _, plan) = smartBondingEngine.benchmarkDualPaths(
                        handles = handles,
                        maxWorkers = initialTask.threadCount.coerceIn(4, 8)
                    )
                    wifiWorkerCount = plan.wifiWorkerCount.coerceAtLeast(1)
                    cellularWorkerCount = plan.cellularWorkerCount.coerceAtLeast(1)
                    primaryNetwork = if (plan.primaryPath == BondingPathId.WIFI) wifiNetwork else cellularNetwork
                    primaryIsMetered = plan.primaryPath == BondingPathId.CELLULAR
                    bondingSummaryNote = plan.summary
                } else if (wifiNetwork != null) {
                    primaryNetwork = wifiNetwork
                    primaryIsMetered = false
                    bondingSummaryNote = "Mobile Data inactive; running on Wi-Fi only."
                } else if (cellularNetwork != null) {
                    primaryNetwork = cellularNetwork
                    primaryIsMetered = true
                    wifiWorkerCount = 0
                    cellularWorkerCount = initialTask.threadCount
                    bondingSummaryNote = "Wi-Fi inactive; running on Mobile Data only."
                } else {
                    dao.updateTaskStatus(
                        taskId = taskId,
                        status = DownloadStatus.PAUSED,
                        error = null,
                        note = "No active Wi-Fi or Mobile Data connection."
                    )
                    return@withContext
                }
            } else {
                val resolved = resolveNetworkForPolicy(initialTask.connectionPolicy)
                if (resolved == null) {
                    val msg = when (initialTask.connectionPolicy) {
                        DownloadConnectionPolicy.WIFI_ONLY -> "Waiting for Wi-Fi connection (Wi-Fi Only mode)."
                        DownloadConnectionPolicy.MOBILE_DATA -> "Mobile data network unavailable."
                        else -> "No active internet connection."
                    }
                    dao.updateTaskStatus(
                        taskId = taskId,
                        status = DownloadStatus.PAUSED,
                        error = null,
                        note = msg
                    )
                    return@withContext
                }
                primaryNetwork = resolved.first
                primaryIsMetered = resolved.second
            }

            dao.updateTaskStatus(
                taskId = taskId,
                status = DownloadStatus.PROBING,
                error = null,
                note = "Checking HTTP Range & ETag headers..."
            )

            val probe = probeRemoteFile(initialTask.url, primaryNetwork)
            val existingSegments = dao.getSegmentsForTask(taskId)
            val finalFile = File(initialTask.finalFilePath)
            finalFile.parentFile?.mkdirs()
            val partFile = File("${initialTask.finalFilePath}.part")

            val trueDualBondingActive = wantsBonded &&
                wifiNetwork != null &&
                cellularNetwork != null &&
                probe.supportsRanges

            var statusNote: String? = when {
                wantsBonded && !probe.supportsRanges ->
                    "Server does not support HTTP Range requests; native Wi-Fi + Mobile download bonding is unavailable (use Relay VPN for single-stream bonding)."
                trueDualBondingActive ->
                    bondingSummaryNote ?: "Bonded Wi-Fi + Mobile Data dynamic segmentation active."
                !probe.supportsRanges ->
                    "Server does not support HTTP Range requests; using single-stream download."
                else -> bondingSummaryNote
            }

            val canResume = existingSegments.isNotEmpty() &&
                partFile.exists() &&
                DownloadMath.canSafelyResume(
                    storedETag = initialTask.eTag,
                    storedLastModified = initialTask.lastModified,
                    serverETag = probe.eTag,
                    serverLastModified = probe.lastModified,
                    supportsRanges = probe.supportsRanges
                ) &&
                (probe.contentLength <= 0L || probe.contentLength == initialTask.totalBytes)

            val resolvedName = if (initialTask.downloadedBytes == 0L && !probe.suggestedFileName.isNullOrBlank()) {
                DownloadMath.sanitizeFileName(probe.suggestedFileName, initialTask.url)
            } else {
                initialTask.fileName
            }
            val resolvedCategory = DownloadMath.categorizeFile(resolvedName, probe.contentType)

            var activeTask = initialTask.copy(
                fileName = resolvedName,
                category = resolvedCategory,
                totalBytes = if (probe.contentLength > 0L) probe.contentLength else initialTask.totalBytes,
                supportsRanges = probe.supportsRanges,
                eTag = probe.eTag ?: initialTask.eTag,
                lastModified = probe.lastModified ?: initialTask.lastModified,
                status = DownloadStatus.DOWNLOADING,
                errorMessage = null,
                statusNote = statusNote,
                updatedAtMs = System.currentTimeMillis()
            )

            val segments: List<DownloadSegmentEntity>
            if (canResume) {
                segments = existingSegments
                val alreadyDone = segments.sumOf { it.downloadedBytes }
                activeTask = activeTask.copy(
                    downloadedBytes = alreadyDone,
                    statusNote = statusNote ?: "Resumed using verified ETag/Last-Modified."
                )
                dao.updateTask(activeTask)
            } else {
                if (existingSegments.isNotEmpty() && partFile.exists()) {
                    partFile.delete()
                    statusNote = "Remote file changed or server lacks resume support; restarted cleanly."
                }
                // For dual-path bonding, create finer segments (up to 16) so faster path dynamically pulls more chunks
                val plannedChunkCount = if (trueDualBondingActive) {
                    (initialTask.threadCount * 2).coerceIn(8, 16)
                } else {
                    initialTask.threadCount
                }
                val specs = DownloadMath.planSegments(
                    totalBytes = activeTask.totalBytes,
                    requestedThreads = plannedChunkCount,
                    supportsRanges = activeTask.supportsRanges
                )
                val freshSegments = specs.map { spec ->
                    DownloadSegmentEntity(
                        taskId = taskId,
                        segmentIndex = spec.index,
                        startByte = spec.startByte,
                        endByte = spec.endByte,
                        downloadedBytes = 0L,
                        status = SegmentStatus.PENDING
                    )
                }
                dao.replaceSegments(taskId, freshSegments)
                segments = dao.getSegmentsForTask(taskId)

                if (activeTask.totalBytes > 0L && activeTask.supportsRanges) {
                    RandomAccessFile(partFile, "rw").use { raf ->
                        raf.setLength(activeTask.totalBytes)
                    }
                }
                activeTask = activeTask.copy(
                    downloadedBytes = 0L,
                    statusNote = statusNote
                )
                dao.updateTask(activeTask)
            }

            val totalDownloadedCounter = AtomicLong(segments.sumOf { it.downloadedBytes })
            val sessionMobileDelta = AtomicLong(0L)
            val initialMobileBytes = activeTask.mobileBytesUsed
            val running = AtomicBoolean(true)

            coroutineScope {
                val monitorJob = launch(Dispatchers.IO) {
                    var prevBytes = totalDownloadedCounter.get()
                    var prevMobile = 0L
                    var prevNs = System.nanoTime()
                    while (running.get() && isActive) {
                        delay(500L)
                        val nowNs = System.nanoTime()
                        val curBytes = totalDownloadedCounter.get()
                        val deltaBytes = (curBytes - prevBytes).coerceAtLeast(0L)
                        val elapsedSec = ((nowNs - prevNs) / 1_000_000_000.0).coerceAtLeast(0.1)
                        val speedBps = (deltaBytes / elapsedSec).toLong()

                        val curMobileDelta = sessionMobileDelta.get()
                        val mobileInc = (curMobileDelta - prevMobile).coerceAtLeast(0L)
                        if (mobileInc > 0L) {
                            prefsStore.addMobileBytes(mobileInc)
                            prevMobile = curMobileDelta
                        }

                        dao.updateTaskProgress(
                            taskId = taskId,
                            downloadedBytes = curBytes,
                            mobileBytesUsed = initialMobileBytes + curMobileDelta,
                            speedBps = speedBps
                        )
                        onSpeedSample(taskId, speedBps)

                        prevBytes = curBytes
                        prevNs = nowNs
                    }
                }

                try {
                    if (trueDualBondingActive && segments.size > 1 && wifiNetwork != null && cellularNetwork != null) {
                        // True Dual-Path Dynamic Work-Stealing Bonded Engine
                        val wifiClient = buildClient(wifiNetwork)
                        val cellClient = buildClient(cellularNetwork)
                        val pendingQueue = ConcurrentLinkedQueue<DownloadSegmentEntity>(
                            segments.filter { it.status != SegmentStatus.COMPLETED }
                        )
                        val segmentRetries = ConcurrentHashMap<Long, Int>()
                        val wifiHealthy = AtomicBoolean(true)
                        val cellHealthy = AtomicBoolean(true)
                        val fatalError = AtomicReference<Exception?>(null)

                        val workers = mutableListOf<kotlinx.coroutines.Deferred<Unit>>()

                        repeat(wifiWorkerCount) {
                            workers.add(
                                async(Dispatchers.IO) {
                                    runBondedWorkerLoop(
                                        client = wifiClient,
                                        isMeteredPath = false,
                                        ownHealthy = wifiHealthy,
                                        otherHealthy = cellHealthy,
                                        task = activeTask,
                                        partFile = partFile,
                                        pendingQueue = pendingQueue,
                                        segmentRetries = segmentRetries,
                                        callList = callList,
                                        totalCounter = totalDownloadedCounter,
                                        mobileCounter = sessionMobileDelta,
                                        fatalError = fatalError
                                    )
                                }
                            )
                        }

                        repeat(cellularWorkerCount) {
                            workers.add(
                                async(Dispatchers.IO) {
                                    runBondedWorkerLoop(
                                        client = cellClient,
                                        isMeteredPath = true,
                                        ownHealthy = cellHealthy,
                                        otherHealthy = wifiHealthy,
                                        task = activeTask,
                                        partFile = partFile,
                                        pendingQueue = pendingQueue,
                                        segmentRetries = segmentRetries,
                                        callList = callList,
                                        totalCounter = totalDownloadedCounter,
                                        mobileCounter = sessionMobileDelta,
                                        fatalError = fatalError
                                    )
                                }
                            )
                        }

                        workers.awaitAll()
                        fatalError.get()?.let { throw it }

                        val unfinished = dao.getSegmentsForTask(taskId)
                            .count { it.status != SegmentStatus.COMPLETED }
                        if (unfinished > 0) {
                            throw IOException("$unfinished bonded segment(s) could not be completed on either network.")
                        }
                    } else if (activeTask.supportsRanges && segments.size > 1) {
                        val client = buildClient(primaryNetwork)
                        val segmentJobs = segments
                            .filter { it.status != SegmentStatus.COMPLETED }
                            .map { segment ->
                                async(Dispatchers.IO) {
                                    downloadRangeSegment(
                                        client = client,
                                        task = activeTask,
                                        segment = segment,
                                        partFile = partFile,
                                        callList = callList,
                                        isMetered = primaryIsMetered,
                                        totalCounter = totalDownloadedCounter,
                                        mobileCounter = sessionMobileDelta,
                                        maxRetries = 4
                                    )
                                }
                            }
                        segmentJobs.awaitAll()
                    } else {
                        val client = buildClient(primaryNetwork)
                        val singleSeg = segments.first()
                        downloadSingleStream(
                            client = client,
                            task = activeTask,
                            segment = singleSeg,
                            partFile = partFile,
                            callList = callList,
                            isMetered = primaryIsMetered,
                            totalCounter = totalDownloadedCounter,
                            mobileCounter = sessionMobileDelta
                        )
                    }
                } finally {
                    running.set(false)
                    monitorJob.cancel()
                    onSpeedSample(taskId, 0L)
                }
            }

            dao.updateTaskStatus(
                taskId = taskId,
                status = DownloadStatus.VERIFYING,
                error = null,
                note = "Verifying file integrity (SHA-256)..."
            )

            if (finalFile.exists()) {
                finalFile.delete()
            }
            val renamed = partFile.renameTo(finalFile)
            if (!renamed) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            val finalSize = finalFile.length()
            val actualSha256 = DownloadMath.computeSha256(finalFile)
            val verified = DownloadMath.verifySha256(actualSha256, activeTask.expectedSha256)
            val finalMobile = initialMobileBytes + sessionMobileDelta.get()
            val integrityNote = when (verified) {
                true -> "SHA-256 verified successfully."
                false -> "SHA-256 mismatch! File differs from expected checksum."
                null -> when {
                    trueDualBondingActive -> "Completed via Wi-Fi + Mobile bonding (${segments.size} segments)."
                    !activeTask.supportsRanges -> "Completed (single-stream server; SHA-256 recorded)."
                    else -> "Completed with ${segments.size} parallel segments."
                }
            }

            val completedTask = activeTask.copy(
                status = if (verified == false) DownloadStatus.FAILED else DownloadStatus.COMPLETED,
                totalBytes = finalSize,
                downloadedBytes = finalSize,
                mobileBytesUsed = finalMobile,
                speedBytesPerSec = 0L,
                actualSha256 = actualSha256,
                integrityVerified = verified,
                errorMessage = if (verified == false) "SHA-256 checksum mismatch" else null,
                statusNote = integrityNote,
                updatedAtMs = System.currentTimeMillis()
            )
            dao.updateTask(completedTask)
        } catch (ce: CancellationException) {
            cancelNetworkCalls(taskId)
            val latest = dao.getTaskById(taskId)
            if (latest != null && latest.status != DownloadStatus.COMPLETED && latest.status != DownloadStatus.FAILED) {
                dao.updateTaskStatus(
                    taskId = taskId,
                    status = DownloadStatus.PAUSED,
                    error = null,
                    note = "Paused. Byte offsets saved for resume."
                )
            }
            throw ce
        } catch (e: Exception) {
            dao.updateTaskStatus(
                taskId = taskId,
                status = DownloadStatus.FAILED,
                error = e.message ?: "Download failed",
                note = "Tap Retry to resume from saved segments."
            )
        } finally {
            cancelNetworkCalls(taskId)
            if (heldDualLease) {
                dualAcquisition.releaseLease()
            }
            onSpeedSample(taskId, 0L)
        }
    }

    /**
     * Pulls segments dynamically from the shared queue. If a segment fails on this network,
     * its latest byte progress is re-queued so workers on the other available network recover it.
     */
    private suspend fun runBondedWorkerLoop(
        client: OkHttpClient,
        isMeteredPath: Boolean,
        ownHealthy: AtomicBoolean,
        otherHealthy: AtomicBoolean,
        task: DownloadTaskEntity,
        partFile: File,
        pendingQueue: ConcurrentLinkedQueue<DownloadSegmentEntity>,
        segmentRetries: ConcurrentHashMap<Long, Int>,
        callList: CopyOnWriteArrayList<Call>,
        totalCounter: AtomicLong,
        mobileCounter: AtomicLong,
        fatalError: AtomicReference<Exception?>
    ) {
        while (fatalError.get() == null) {
            val seg = pendingQueue.poll() ?: break
            val latestSeg = dao.getSegmentsForTask(task.id).firstOrNull { it.id == seg.id } ?: seg
            if (latestSeg.status == SegmentStatus.COMPLETED) continue

            try {
                downloadRangeSegment(
                    client = client,
                    task = task,
                    segment = latestSeg,
                    partFile = partFile,
                    callList = callList,
                    isMetered = isMeteredPath,
                    totalCounter = totalCounter,
                    mobileCounter = mobileCounter,
                    maxRetries = 2
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val tries = segmentRetries.merge(seg.id, 1, Int::plus) ?: 1
                val updatedSeg = dao.getSegmentsForTask(task.id).firstOrNull { it.id == seg.id } ?: latestSeg
                if (tries <= 5 && otherHealthy.get()) {
                    // Mark this path degraded so the surviving interface picks up the re-queued segment
                    pendingQueue.offer(updatedSeg)
                    ownHealthy.set(false)
                    delay(900L)
                    break
                } else if (tries <= 3) {
                    pendingQueue.offer(updatedSeg)
                    delay(1_200L)
                } else {
                    fatalError.compareAndSet(null, e)
                    break
                }
            }
        }
    }

    private suspend fun downloadRangeSegment(
        client: OkHttpClient,
        task: DownloadTaskEntity,
        segment: DownloadSegmentEntity,
        partFile: File,
        callList: CopyOnWriteArrayList<Call>,
        isMetered: Boolean,
        totalCounter: AtomicLong,
        mobileCounter: AtomicLong,
        maxRetries: Int
    ) {
        var segDownloaded = segment.downloadedBytes
        val segLength = (segment.endByte - segment.startByte) + 1L
        if (segDownloaded >= segLength) {
            dao.updateSegmentProgress(segment.id, segLength, SegmentStatus.COMPLETED)
            return
        }

        var attempt = 0
        var lastException: Exception? = null

        while (attempt < maxRetries) {
            attempt++
            val currentOffset = segment.startByte + segDownloaded
            if (currentOffset > segment.endByte) {
                dao.updateSegmentProgress(segment.id, segLength, SegmentStatus.COMPLETED)
                return
            }

            dao.updateSegmentProgress(segment.id, segDownloaded, SegmentStatus.DOWNLOADING)

            val reqBuilder = Request.Builder()
                .url(task.url)
                .get()
                .header("Range", "bytes=$currentOffset-${segment.endByte}")
                .header("Accept-Encoding", "identity")

            val validator = task.eTag ?: task.lastModified
            if (!validator.isNullOrBlank()) {
                reqBuilder.header("If-Range", validator)
            }

            val call = client.newCall(reqBuilder.build())
            callList.add(call)

            try {
                call.execute().use { response ->
                    if (response.code != 206) {
                        throw IOException("Expected HTTP 206 Partial Content for segment ${segment.segmentIndex}, got ${response.code}")
                    }
                    val input = response.body?.byteStream()
                        ?: throw IOException("Empty response body for segment ${segment.segmentIndex}")

                    RandomAccessFile(partFile, "rw").use { raf ->
                        raf.seek(currentOffset)
                        val buffer = ByteArray(32 * 1024)
                        var lastPersistMs = System.currentTimeMillis()
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            raf.write(buffer, 0, read)
                            segDownloaded += read
                            totalCounter.addAndGet(read.toLong())
                            if (isMetered) mobileCounter.addAndGet(read.toLong())

                            val now = System.currentTimeMillis()
                            if (now - lastPersistMs >= 1_000L) {
                                dao.updateSegmentProgress(segment.id, segDownloaded, SegmentStatus.DOWNLOADING)
                                lastPersistMs = now
                            }
                        }
                    }
                }
                dao.updateSegmentProgress(segment.id, segDownloaded, SegmentStatus.COMPLETED)
                return
            } catch (ce: CancellationException) {
                dao.updateSegmentProgress(segment.id, segDownloaded, SegmentStatus.PAUSED)
                throw ce
            } catch (e: Exception) {
                lastException = e
                dao.updateSegmentProgress(segment.id, segDownloaded, SegmentStatus.PAUSED)
                if (attempt < maxRetries) {
                    delay(attempt * 1_000L)
                }
            } finally {
                callList.remove(call)
            }
        }

        dao.updateSegmentProgress(segment.id, segDownloaded, SegmentStatus.FAILED)
        throw lastException ?: IOException("Segment ${segment.segmentIndex} failed after $maxRetries retries")
    }

    private suspend fun downloadSingleStream(
        client: OkHttpClient,
        task: DownloadTaskEntity,
        segment: DownloadSegmentEntity,
        partFile: File,
        callList: CopyOnWriteArrayList<Call>,
        isMetered: Boolean,
        totalCounter: AtomicLong,
        mobileCounter: AtomicLong
    ) {
        val maxRetries = 3
        var attempt = 0
        var lastException: Exception? = null

        while (attempt < maxRetries) {
            attempt++
            var downloaded = if (task.supportsRanges && partFile.exists()) partFile.length() else 0L
            dao.updateSegmentProgress(segment.id, downloaded, SegmentStatus.DOWNLOADING)

            val reqBuilder = Request.Builder()
                .url(task.url)
                .get()
                .header("Accept-Encoding", "identity")

            if (downloaded > 0L && task.supportsRanges) {
                reqBuilder.header("Range", "bytes=$downloaded-")
            }

            val call = client.newCall(reqBuilder.build())
            callList.add(call)
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Server returned HTTP ${response.code}")
                    }
                    val append = response.code == 206 && downloaded > 0L
                    if (!append) {
                        downloaded = 0L
                        totalCounter.set(0L)
                    }
                    val input = response.body?.byteStream() ?: throw IOException("Empty response body")
                    FileOutputStream(partFile, append).use { out ->
                        val buffer = ByteArray(32 * 1024)
                        var lastPersistMs = System.currentTimeMillis()
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            totalCounter.set(downloaded)
                            if (isMetered) mobileCounter.addAndGet(read.toLong())

                            val now = System.currentTimeMillis()
                            if (now - lastPersistMs >= 1_000L) {
                                dao.updateSegmentProgress(segment.id, downloaded, SegmentStatus.DOWNLOADING)
                                lastPersistMs = now
                            }
                        }
                        out.flush()
                    }
                }
                dao.updateSegmentProgress(segment.id, downloaded, SegmentStatus.COMPLETED)
                return
            } catch (ce: CancellationException) {
                dao.updateSegmentProgress(segment.id, downloaded, SegmentStatus.PAUSED)
                throw ce
            } catch (e: Exception) {
                lastException = e
                dao.updateSegmentProgress(segment.id, downloaded, SegmentStatus.PAUSED)
                if (attempt < maxRetries) {
                    delay(attempt * 1_200L)
                }
            } finally {
                callList.remove(call)
            }
        }

        dao.updateSegmentProgress(segment.id, totalCounter.get(), SegmentStatus.FAILED)
        throw lastException ?: IOException("Single-stream download failed")
    }

    fun resolveNetworkForPolicy(policy: String): Pair<Network, Boolean>? {
        val active = connectivityManager.activeNetwork
        val activeCaps = active?.let { connectivityManager.getNetworkCapabilities(it) }

        if (policy == DownloadConnectionPolicy.AUTO || policy == DownloadConnectionPolicy.BONDED_WIFI_MOBILE) {
            if (active != null && activeCaps != null &&
                activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            ) {
                val metered = !activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                return active to metered
            }
            return null
        }

        val targetTransport = when (policy) {
            DownloadConnectionPolicy.WIFI_ONLY -> NetworkCapabilities.TRANSPORT_WIFI
            DownloadConnectionPolicy.MOBILE_DATA -> NetworkCapabilities.TRANSPORT_CELLULAR
            else -> null
        }

        if (active != null && activeCaps != null && targetTransport != null &&
            activeCaps.hasTransport(targetTransport) &&
            activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        ) {
            val metered = !activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            return active to metered
        }

        @Suppress("DEPRECATION")
        val matching = connectivityManager.allNetworks.firstOrNull { net ->
            val caps = connectivityManager.getNetworkCapabilities(net)
            caps != null && targetTransport != null &&
                caps.hasTransport(targetTransport) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } ?: return null

        val caps = connectivityManager.getNetworkCapabilities(matching)
        val metered = caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return matching to metered
    }

    private fun buildClient(network: Network?): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)

        if (network != null) {
            builder.socketFactory(network.socketFactory)
            builder.dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    return network.getAllByName(hostname).toList()
                }
            })
        }
        return builder.build()
    }
}
