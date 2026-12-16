package com.wifix.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM download_tasks ORDER BY createdAtMs DESC")
    fun observeAllTasks(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_segments WHERE taskId = :taskId ORDER BY segmentIndex ASC")
    fun observeSegments(taskId: Long): Flow<List<DownloadSegmentEntity>>

    @Query("SELECT COUNT(*) FROM download_tasks WHERE status IN ('DOWNLOADING', 'PROBING', 'VERIFYING')")
    fun observeActiveCount(): Flow<Int>

    @Query("SELECT * FROM download_tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTaskById(taskId: Long): DownloadTaskEntity?

    @Query("SELECT * FROM download_tasks WHERE status = 'QUEUED' ORDER BY createdAtMs ASC")
    suspend fun getQueuedTasks(): List<DownloadTaskEntity>

    @Query("SELECT * FROM download_tasks WHERE status IN ('DOWNLOADING', 'PROBING', 'VERIFYING')")
    suspend fun getInterruptedTasks(): List<DownloadTaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTask(task: DownloadTaskEntity): Long

    @Update
    suspend fun updateTask(task: DownloadTaskEntity)

    @Query("UPDATE download_tasks SET status = :status, speedBytesPerSec = 0, updatedAtMs = :nowMs, errorMessage = :error, statusNote = :note WHERE id = :taskId")
    suspend fun updateTaskStatus(
        taskId: Long,
        status: String,
        nowMs: Long = System.currentTimeMillis(),
        error: String? = null,
        note: String? = null
    )

    @Query("UPDATE download_tasks SET downloadedBytes = :downloadedBytes, mobileBytesUsed = :mobileBytesUsed, speedBytesPerSec = :speedBps, updatedAtMs = :nowMs WHERE id = :taskId")
    suspend fun updateTaskProgress(
        taskId: Long,
        downloadedBytes: Long,
        mobileBytesUsed: Long,
        speedBps: Long,
        nowMs: Long = System.currentTimeMillis()
    )

    @Query("SELECT * FROM download_segments WHERE taskId = :taskId ORDER BY segmentIndex ASC")
    suspend fun getSegmentsForTask(taskId: Long): List<DownloadSegmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSegments(segments: List<DownloadSegmentEntity>)

    @Query("UPDATE download_segments SET downloadedBytes = :downloadedBytes, status = :status WHERE id = :segmentId")
    suspend fun updateSegmentProgress(segmentId: Long, downloadedBytes: Long, status: String)

    @Query("DELETE FROM download_segments WHERE taskId = :taskId")
    suspend fun deleteSegmentsForTask(taskId: Long)

    @Query("DELETE FROM download_tasks WHERE id = :taskId")
    suspend fun deleteTaskById(taskId: Long)

    @Transaction
    suspend fun deleteTaskWithSegments(taskId: Long) {
        deleteSegmentsForTask(taskId)
        deleteTaskById(taskId)
    }

    @Transaction
    suspend fun replaceSegments(taskId: Long, segments: List<DownloadSegmentEntity>) {
        deleteSegmentsForTask(taskId)
        insertSegments(segments)
    }
}
