package com.metrolist.android.playback

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.metrolist.android.App
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

/** True while the current network may be used for downloads. */
internal fun downloadsAllowedNow(): Boolean {
    val network = PlaybackNetworkStateStore.current
    return network.connected && !(Settings.shared.downloadOnlyOnWifi && network.isCellular)
}

/** Continues the held download queue as soon as a suitable network appears, even when the app is closed. */
class WifiDownloadJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (!(application as App).infrastructureReady) return false
        work =
            scope.launch {
                (application as App).startup.await()
                val manager = GlobalContext.get().get<SongDownloadManager>()
                while (isActive && manager.processNext()) {
                }
                manager.flushQueue()
                jobFinished(params, manager.hasRunnableDownloads())
            }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        GlobalContext.get().get<SongDownloadManager>().holdRunningDownloads()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val JOB_ID = 4201

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            val network = if (Settings.shared.downloadOnlyOnWifi) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY
            val _ =
                scheduler.schedule(
                    JobInfo
                        .Builder(JOB_ID, ComponentName(context, WifiDownloadJob::class.java))
                        .setRequiredNetworkType(network)
                        .build(),
                )
        }
    }
}
