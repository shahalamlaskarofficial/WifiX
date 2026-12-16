package com.wifix.app.core.automation

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.wifix.app.data.prefs.AutomationPrefsStore
import com.wifix.app.data.prefs.DownloadPrefsStore
import kotlinx.coroutines.flow.first

/**
 * Executes a user-configured scheduled optimisation profile switch cleanly in the background.
 */
class ProfileScheduleWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val profileId = inputData.getString(KEY_PROFILE_ID)
        val profile = OptimisationProfile.fromId(profileId)

        val autoStore = AutomationPrefsStore(applicationContext)
        autoStore.setActiveProfile(profile)

        val dlStore = DownloadPrefsStore(applicationContext)
        val currentDl = dlStore.settingsFlow.first()
        dlStore.updateSettings(
            currentDl.copy(
                defaultThreads = profile.recommendedThreads,
                maxConcurrentDownloads = profile.maxConcurrentDownloads
            )
        )

        val cfg = autoStore.configFlow.first()
        if (cfg.scheduleEnabled) {
            AutomationScheduler.syncSchedule(applicationContext, cfg)
        }
        return Result.success()
    }

    companion object {
        const val KEY_PROFILE_ID = "profile_id"
    }
}
