package com.metrolist.android.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.metrolist.android.App
import com.metrolist.android.BuildConfig
import com.metrolist.shared.settings.Settings
import java.util.concurrent.TimeUnit

/** Looks for a new version while the app is closed and posts the update notification. */
class UpdateCheckWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        if (!App.instance.infrastructureReady) return Result.success()
        if (Settings.shared.checkForUpdates && Settings.shared.updateNotifications) {
            AppUpdateManager.checkAtStartup(applicationContext, networkEnabled = true, minIntervalMillis = LAUNCH_CHECK_INTERVAL_MILLIS)
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "update-check"

        // The shortest period Android allows; far below GitHub's unauthenticated limit of 60 requests an hour.
        private const val INTERVAL_MINUTES = 15L

        fun schedule(context: Context) {
            if (!BuildConfig.UPDATER_ENABLED) return
            val request =
                PeriodicWorkRequestBuilder<UpdateCheckWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
