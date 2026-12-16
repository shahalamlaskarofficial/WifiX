package com.wifix.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "wifi_performance_history",
    indices = [Index(value = ["timestampMs"])]
)
data class WifiPerformanceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis(),
    val ssid: String,
    val band: String,
    val channel: Int,
    val rssiDbm: Int,
    val linkSpeedMbps: Int,
    val gatewayPingMs: Double?,
    val internetPingMs: Double?,
    val jitterMs: Double?,
    val packetLossPercent: Float,
    val stabilityScore: Int,
    val congestionNote: String
)

@Entity(
    tableName = "router_config_backups",
    indices = [Index(value = ["createdAtMs"])]
)
data class RouterBackupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis(),
    val routerHost: String,
    val routerType: String,
    val label: String,
    val uciPackage: String,
    val payloadJson: String
)
