package com.wifix.app.core.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.wifix.app.data.db.DownloadConnectionPolicy
import java.util.concurrent.TimeUnit

object DownloadScheduler {

    fun scheduleDownload(
        context: Context,
        taskId: Long,
        delayMinutes: Long,
        connectionPolicy: String
    ) {
        val networkType = if (connectionPolicy == DownloadConnectionPolicy.WIFI_ONLY) {
            NetworkType.UNMETERED
        } else {
            NetworkType.CONNECTED
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()

        val data = Data.Builder()
            .putLong(DownloadScheduleWorker.KEY_TASK_ID, taskId)
            .build()

        val request = OneTimeWorkRequestBuilder<DownloadScheduleWorker>()
            .setConstraints(constraints)
            .setInitialDelay(delayMinutes.coerceAtLeast(0L), TimeUnit.MINUTES)
            .setInputData(data)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            uniqueWorkName(taskId),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancelSchedule(context: Context, taskId: Long) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueWorkName(taskId))
    }

    private fun uniqueWorkName(taskId: Long): String = "wifix_download_schedule_$taskId"
}
