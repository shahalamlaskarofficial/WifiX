package com.wifix.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WifiRouterDao {

    @Query("SELECT * FROM wifi_performance_history ORDER BY timestampMs DESC LIMIT 60")
    fun observeWifiHistory(): Flow<List<WifiPerformanceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWifiSnapshot(entity: WifiPerformanceEntity): Long

    @Query("DELETE FROM wifi_performance_history")
    suspend fun clearWifiHistory()

    @Query("SELECT * FROM router_config_backups ORDER BY createdAtMs DESC LIMIT 30")
    fun observeRouterBackups(): Flow<List<RouterBackupEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRouterBackup(entity: RouterBackupEntity): Long

    @Query("SELECT * FROM router_config_backups WHERE id = :id LIMIT 1")
    suspend fun getRouterBackupById(id: Long): RouterBackupEntity?

    @Query("DELETE FROM router_config_backups WHERE id = :id")
    suspend fun deleteRouterBackupById(id: Long)
}
