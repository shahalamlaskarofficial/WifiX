package com.wifix.app.core.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class RemoteFileProbe(
    val contentLength: Long,
    val supportsRanges: Boolean,
    val eTag: String?,
    val lastModified: String?,
    val contentType: String?,
    val suggestedFileName: String?
)

/**
 * Real multi-threaded HTTP/HTTPS download engine with:
 * - Range capability probing + explicit fallback for non-range servers
 * - ETag / Last-Modified resume validation
 * - Per-segment RandomAccessFile offset writes + Room persistence
 * - Automatic retry with backoff
 * - SHA-256 file integrity verification
 * - Explicit Android Network binding (Wi-Fi Only / Mobile Data / Auto)
 */
class DownloadEngine(
    context: Context,
    private val dao: DownloadDao,
    private val prefsStore: DownloadPrefsStore
) {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val taskCalls = ConcurrentHashMap<Long, CopyOnWriteArrayList<Call>>()

    fun cancelNetworkCalls(taskId: Long) {
        taskCalls.remove(taskId)?.forEach { runCatching { it.cancel() } }
    }

    suspend fun probeRemoteFile(url: String, network: Network? = null): RemoteFileProbe = withContext(Dispatchers.IO) {
        val client = buildClient(network)

        // 1. Try HEAD request first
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

        // 2. Verify Range support definitively with a 1-byte Range GET if needed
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

        try {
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

            val (network, isMetered) = resolved

            dao.updateTaskStatus(
                taskId = taskId,
                status = DownloadStatus.PROBING,
                error = null,
                note = "Checking HTTP Range & ETag headers..."
            )

            val probe = probeRemoteFile(initialTask.url, network)
            val existingSegments = dao.getSegmentsForTask(taskId)
            val finalFile = File(initialTask.finalFilePath)
            finalFile.parentFile?.mkdirs()
            val partFile = File("${initialTask.finalFilePath}.part")

            var statusNote: String? = if (!probe.supportsRanges) {
                "Server does not support HTTP Range requests; using single-stream download."
            } else {
                null
            }

            // Decide whether we can resume existing segments or must initialize fresh ones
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
                val specs = DownloadMath.planSegments(
                    totalBytes = activeTask.totalBytes,
                    requestedThreads = activeTask.threadCount,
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

            val client = buildClient(network)
            val totalDownloadedCounter = AtomicLong(segments.sumOf { it.downloadedBytes })
            val sessionMobileDelta = AtomicLong(0L)
            val initialMobileBytes = activeTask.mobileBytesUsed
            val running = AtomicBoolean(true)

            coroutineScope {
                // Periodic progress persistence + live speed reporter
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
                    if (activeTask.supportsRanges && segments.size > 1) {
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
                                        isMetered = isMetered,
                                        totalCounter = totalDownloadedCounter,
                                        mobileCounter = sessionMobileDelta
                                    )
                                }
                            }
                        segmentJobs.awaitAll()
                    } else {
                        val singleSeg = segments.first()
                        downloadSingleStream(
                            client = client,
                            task = activeTask,
                            segment = singleSeg,
                            partFile = partFile,
                            callList = callList,
                            isMetered = isMetered,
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

            // Finalize & SHA-256 integrity verification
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
            val integrityNote = when (verified) {
                true -> "SHA-256 verified successfully."
                false -> "SHA-256 mismatch! File differs from expected checksum."
                null -> if (!activeTask.supportsRanges) {
                    "Completed (single-stream server; SHA-256 recorded)."
                } else {
                    "Completed with ${segments.size} parallel segments."
                }
            }

            val completedTask = activeTask.copy(
                status = if (verified == false) DownloadStatus.FAILED else DownloadStatus.COMPLETED,
                totalBytes = finalSize,
                downloadedBytes = finalSize,
                mobileBytesUsed = initialMobileBytes + sessionMobileDelta.get(),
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
            onSpeedSample(taskId, 0L)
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
        mobileCounter: AtomicLong
    ) {
        val maxRetries = 4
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
                    delay(attempt * 1_200L)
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

        if (policy == DownloadConnectionPolicy.AUTO) {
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
