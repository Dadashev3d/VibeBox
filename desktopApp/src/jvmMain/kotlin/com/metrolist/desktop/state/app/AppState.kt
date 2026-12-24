/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.desktop.state.app

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import com.metrolist.desktop.generated.resources.update_error_file
import com.metrolist.desktop.generated.resources.update_error_folder
import com.metrolist.desktop.generated.resources.update_error_network
import com.metrolist.desktop.generated.resources.update_error_space
import com.metrolist.desktop.generated.resources.update_error_swap
import com.metrolist.desktop.state.content.SearchState
import com.metrolist.desktop.update.DesktopUpdateManager
import com.metrolist.desktop.update.GitHubDesktopRelease
import com.metrolist.desktop.update.UpdateException
import com.metrolist.desktop.update.UpdateFailure
import com.metrolist.desktop.update.VibeBoxInstaller
import com.metrolist.desktop.utils.AppLogger
import com.metrolist.desktop.utils.WaylandScale
import com.metrolist.shared.api.artwork.AnimatedArtworkService
import com.metrolist.shared.api.artwork.DirectCanvasProvider
import com.metrolist.shared.discord.DiscordRpcManager
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.copied
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.update.UPDATE_CHANNEL_NIGHTLY
import com.metrolist.shared.update.UPDATE_CHANNEL_STABLE
import com.metrolist.shared.utils.OsUtil
import dev.nucleusframework.share.ShareException
import dev.nucleusframework.share.ShareSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import com.metrolist.desktop.generated.resources.Res as VibeBoxRes

object AppState {
    val directCanvasProvider by lazy { DirectCanvasProvider(GlobalYouTube.client) }
    val animatedArtworkService by lazy { AnimatedArtworkService(GlobalYouTube.client) }
    internal val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    val snackbarHostState = SnackbarHostState()

    private val installer by lazy { VibeBoxInstaller.default() }
    private var updateDownloadJob: Job? = null
    private var updateSwapJob: Job? = null
    private var announcedUpdateKey: String? = null
    private const val QUIET_UPDATE_DELAY_MS = 6_000L

    private suspend fun applyReleases(releases: List<GitHubDesktopRelease>) {
        UiState.updateReleases = releases.filterNot { it.isNightly }
        val update = DesktopUpdateManager.availableUpdate(releases)
        val previous = UiState.availableUpdate
        if (previous != null && previous.updateKey != update?.updateKey) UiState.updateDownloadError = null
        UiState.availableUpdate = update
    }

    fun setFollowNightlyUpdates(enabled: Boolean) {
        Settings.shared.updateChannel = if (enabled) UPDATE_CHANNEL_NIGHTLY else UPDATE_CHANNEL_STABLE
        if (!enabled && UiState.availableUpdate?.isNightly == true) {
            // The next check may fail or already be running; the old offer is no longer eligible.
            UiState.availableUpdate = null
            UiState.updateDownloadError = null
        }
        checkForUpdates()
    }

    fun checkForUpdates(notify: Boolean = false) {
        if (UiState.isCheckingForUpdates || UiState.isDownloadingUpdate || UiState.updateManagerStarted) return
        UiState.isCheckingForUpdates = true
        UiState.updateCheckFailed = false
        scope.launch {
            try {
                DesktopUpdateManager.check().fold(
                    onSuccess = {
                        applyReleases(it)
                        AppLogger.info("Updates", "Newest ${it.firstOrNull()?.version}, offered ${UiState.availableUpdate?.version}")
                        UiState.hasCheckedForUpdates = true
                        if (notify) prepareUpdateQuietly()
                    },
                    onFailure = {
                        UiState.updateCheckFailed = true
                        AppLogger.warning("Updates", "Update check failed", it)
                    },
                )
            } finally {
                UiState.isCheckingForUpdates = false
            }
        }
    }

    /** Downloads the update without a word, so that the window appears when only the restart is left. */
    private fun prepareUpdateQuietly() {
        val release = UiState.availableUpdate ?: return
        if (!Settings.shared.updateNotifications || UiState.isDownloadingUpdate) return
        if (UiState.updateReadyKey == release.updateKey) return notifyUpdateAvailable()
        downloadUpdate(release, quiet = true)
    }

    private fun notifyUpdateAvailable() {
        val release = UiState.availableUpdate ?: return
        if (UiState.isDownloadingUpdate) return
        // "Later" lasts until the next start.
        if (!Settings.shared.updateNotifications || announcedUpdateKey == release.updateKey) return
        announcedUpdateKey = release.updateKey
        UiState.updateNotice = release
    }

    @Volatile
    private var activeClipboard: Clipboard? = null

    internal fun bindClipboard(clipboard: Clipboard) {
        activeClipboard = clipboard
    }

    internal fun unbindClipboard(clipboard: Clipboard) {
        if (activeClipboard === clipboard) activeClipboard = null
    }

    @OptIn(ExperimentalComposeUiApi::class)
    fun copyToClipboard(
        text: String,
        onCopied: () -> Unit = {},
    ) {
        val composeClipboard = activeClipboard
        if (WaylandScale.isNativeWaylandActive() && composeClipboard != null) {
            scope.launch {
                val _ =
                    runCatching {
                        composeClipboard.setClipEntry(ClipEntry(StringSelection(text)))
                        onCopied()
                        snackbarHostState.showSnackbar(getString(Res.string.copied))
                    }
            }
            return
        }
        try {
            val sel = StringSelection(text)
            Toolkit.getDefaultToolkit().systemClipboard.setContents(sel, sel)
            onCopied()
            scope.launch { snackbarHostState.showSnackbar(getString(Res.string.copied)) }
        } catch (_: Exception) {
        }
    }

    fun shareLink(
        link: String,
        title: String,
        onCopied: () -> Unit = {},
    ) {
        copyToClipboard(link, onCopied)
        if (OsUtil.isLinux) {
            return
        }
        scope.launch {
            try {
                ShareSheet.share {
                    this.title = title
                    url(link)
                }
            } catch (e: ShareException) {
                AppLogger.warning("Main", "${e.error}: ${e.message}")
            }
        }
    }

    /** Removes leftovers of the last update and remembers to say so if it did not work out. */
    suspend fun finishPreviousUpdate() {
        if (installer.finishPrevious()) {
            AppLogger.warning("Updates", "The last update did not replace the files")
            UiState.updateDownloadError = getString(VibeBoxRes.string.update_error_swap)
        }
    }

    /** Opens the update window and starts the download unless it is already running or done. */
    fun installUpdate() {
        val release = UiState.availableUpdate ?: return
        if (UiState.updateManagerStarted) return
        UiState.updateNotice = release
        if (UiState.isDownloadingUpdate || UiState.updateReadyKey == release.updateKey) return
        downloadUpdate(release, quiet = false)
    }

    private fun downloadUpdate(
        release: GitHubDesktopRelease,
        quiet: Boolean,
    ) {
        UiState.isDownloadingUpdate = true
        UiState.updateDownloadError = null
        UiState.updateReadyKey = null
        UiState.updateProgress = 0
        updateDownloadJob =
            scope.launch {
                var tell = false
                try {
                    // The first seconds belong to the start of the program.
                    if (quiet) delay(QUIET_UPDATE_DELAY_MS)
                    installer.prepare(release) { UiState.updateProgress = it }
                    AppLogger.info("Updates", "Version ${release.version} is ready to be installed")
                    UiState.updateReadyKey = release.updateKey
                    tell = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.warning("Updates", "Version ${release.version} was not downloaded", e)
                    // Nobody asked for a quiet download, so its failure is not an error: the window just offers the version.
                    if (!quiet || UiState.updateNotice != null) UiState.updateDownloadError = updateErrorText(e)
                    tell = true
                } finally {
                    UiState.isDownloadingUpdate = false
                }
                if (tell) {
                    if (quiet && UiState.updateNotice == null) notifyUpdateAvailable() else UiState.updateNotice = release
                }
            }
    }

    /** Hands the ready files to the swap script and closes the program, the script opens the new version. */
    fun applyUpdate() {
        if (UiState.updateManagerStarted || updateSwapJob?.isActive == true) return
        updateSwapJob =
            scope.launch {
                try {
                    installer.launchSwap()
                    UiState.updateManagerStarted = true
                } catch (e: UpdateException) {
                    AppLogger.warning("Updates", "The update did not start", e)
                    UiState.updateReadyKey = null
                    UiState.updateDownloadError = updateErrorText(e)
                }
            }
    }

    private suspend fun updateErrorText(error: Exception): String =
        getString(
            when ((error as? UpdateException)?.reason) {
                UpdateFailure.NETWORK -> VibeBoxRes.string.update_error_network
                UpdateFailure.NO_SPACE -> VibeBoxRes.string.update_error_space
                UpdateFailure.FOLDER -> VibeBoxRes.string.update_error_folder
                UpdateFailure.BROKEN_FILE, null -> VibeBoxRes.string.update_error_file
            },
        )

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
        installer.cancel()
    }

    suspend fun release() {
        cancelUpdateDownload()
        SearchState.close()
        scope.coroutineContext[Job]?.cancelAndJoin()
        DiscordRpcManager
            .destroy()
        val _ = runCatching { GlobalYouTube.close() }
    }
}
