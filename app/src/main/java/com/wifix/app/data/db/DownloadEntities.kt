package com.wifix.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object DownloadStatus {
    const val QUEUED = "QUEUED"
    const val SCHEDULED = "SCHEDULED"
    const val PROBING = "PROBING"
    const val DOWNLOADING = "DOWNLOADING"
    const val PAUSED = "PAUSED"
    const val VERIFYING = "VERIFYING"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"
}

object DownloadConnectionPolicy {
    const val AUTO = "AUTO"
    const val WIFI_ONLY = "WIFI_ONLY"
    const val MOBILE_DATA = "MOBILE_DATA"
    const val BONDED_WIFI_MOBILE = "BONDED_WIFI_MOBILE"
}

object SegmentStatus {
    const val PENDING = "PENDING"
    const val DOWNLOADING = "DOWNLOADING"
    const val PAUSED = "PAUSED"
    const val COMPLETED = "COMPLETED"
    const val FAILED = "FAILED"
}

@Entity(tableName = "download_tasks")
data class DownloadTaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val url: String,
    val fileName: String,
    val saveDirectory: String,
    val finalFilePath: String,
    val category: String,
    val status: String,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val mobileBytesUsed: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val threadCount: Int = 4,
    val supportsRanges: Boolean = false,
    val eTag: String? = null,
    val lastModified: String? = null,
    val expectedSha256: String? = null,
    val actualSha256: String? = null,
    val integrityVerified: Boolean? = null,
    val connectionPolicy: String = DownloadConnectionPolicy.AUTO,
    val mobileDataApproved: Boolean = false,
    val scheduledAtMs: Long? = null,
    val errorMessage: String? = null,
    val statusNote: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "download_segments",
    indices = [Index(value = ["taskId"])]
)
data class DownloadSegmentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val taskId: Long,
    val segmentIndex: Int,
    val startByte: Long,
    val endByte: Long,
    val downloadedBytes: Long = 0L,
    val status: String = SegmentStatus.PENDING
)
