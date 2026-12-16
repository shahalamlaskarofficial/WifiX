package com.wifix.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SpeedTestRecord::class,
        DownloadTaskEntity::class,
        DownloadSegmentEntity::class,
        BrowserHistoryEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class WiFiXDatabase : RoomDatabase() {

    abstract fun speedTestDao(): SpeedTestDao
    abstract fun downloadDao(): DownloadDao
    abstract fun browserDao(): BrowserDao

    companion object {
        @Volatile
        private var instance: WiFiXDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `download_tasks` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`url` TEXT NOT NULL, " +
                        "`fileName` TEXT NOT NULL, " +
                        "`saveDirectory` TEXT NOT NULL, " +
                        "`finalFilePath` TEXT NOT NULL, " +
                        "`category` TEXT NOT NULL, " +
                        "`status` TEXT NOT NULL, " +
                        "`totalBytes` INTEGER NOT NULL, " +
                        "`downloadedBytes` INTEGER NOT NULL, " +
                        "`mobileBytesUsed` INTEGER NOT NULL, " +
                        "`speedBytesPerSec` INTEGER NOT NULL, " +
                        "`threadCount` INTEGER NOT NULL, " +
                        "`supportsRanges` INTEGER NOT NULL, " +
                        "`eTag` TEXT, " +
                        "`lastModified` TEXT, " +
                        "`expectedSha256` TEXT, " +
                        "`actualSha256` TEXT, " +
                        "`integrityVerified` INTEGER, " +
                        "`connectionPolicy` TEXT NOT NULL, " +
                        "`mobileDataApproved` INTEGER NOT NULL, " +
                        "`scheduledAtMs` INTEGER, " +
                        "`errorMessage` TEXT, " +
                        "`statusNote` TEXT, " +
                        "`createdAtMs` INTEGER NOT NULL, " +
                        "`updatedAtMs` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `download_segments` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`taskId` INTEGER NOT NULL, " +
                        "`segmentIndex` INTEGER NOT NULL, " +
                        "`startByte` INTEGER NOT NULL, " +
                        "`endByte` INTEGER NOT NULL, " +
                        "`downloadedBytes` INTEGER NOT NULL, " +
                        "`status` TEXT NOT NULL)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_download_segments_taskId` ON `download_segments` (`taskId`)"
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `browser_history` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`url` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`visitedAtMs` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_browser_history_visitedAtMs` ON `browser_history` (`visitedAtMs`)"
                )
            }
        }

        fun getInstance(context: Context): WiFiXDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    WiFiXDatabase::class.java,
                    "wifix.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .fallbackToDestructiveMigrationOnDowngrade()
                    .build()
                    .also { instance = it }
            }
        }
    }
}
