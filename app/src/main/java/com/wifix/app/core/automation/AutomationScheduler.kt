package com.wifix.app.core.automation

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.Calendar
import java.util.concurrent.TimeUnit

object AutomationScheduler {

    private const val HEALTH_WORK_NAME = "wifix_periodic_network_health"
    private const val PROFILE_SCHEDULE_WORK_NAME = "wifix_scheduled_profile_switch"

    fun syncHealthMonitor(context: Context, enabled: Boolean) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (!enabled) {
            wm.cancelUniqueWork(HEALTH_WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<NetworkHealthWorker>(15, TimeUnit.MINUTES)
            .build()
        wm.enqueueUniquePeriodicWork(
            HEALTH_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun syncSchedule(context: Context, config: AutomationConfig) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (!config.scheduleEnabled) {
            wm.cancelUniqueWork(PROFILE_SCHEDULE_WORK_NAME)
            return
        }
        val delayMs = computeDelayUntilNextOccurrenceMs(
            hour24 = config.scheduleHour24,
            minute = config.scheduleMinute,
            nowMs = System.currentTimeMillis()
        )
        val data = Data.Builder()
            .putString(ProfileScheduleWorker.KEY_PROFILE_ID, config.scheduledProfile.id)
            .build()
        val req = OneTimeWorkRequestBuilder<ProfileScheduleWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(data)
            .build()
        wm.enqueueUniqueWork(
            PROFILE_SCHEDULE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            req
        )
    }

    fun computeDelayUntilNextOccurrenceMs(hour24: Int, minute: Int, nowMs: Long): Long {
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val targetCal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, hour24.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (targetCal.timeInMillis <= nowCal.timeInMillis + 10_000L) {
            targetCal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return (targetCal.timeInMillis - nowCal.timeInMillis).coerceAtLeast(60_000L)
    }
}
