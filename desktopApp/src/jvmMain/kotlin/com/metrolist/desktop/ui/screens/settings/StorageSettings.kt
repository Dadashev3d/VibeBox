package com.metrolist.desktop.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.desktop.storage.DownloadManager
import com.metrolist.desktop.utils.pickDesktopDirectory
import com.metrolist.shared.api.musicvideo.MusicVideoResolver
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cached_resolutions
import com.metrolist.shared.generated.resources.calculating
import com.metrolist.shared.generated.resources.change_folder
import com.metrolist.shared.generated.resources.clear
import com.metrolist.shared.generated.resources.clear_all_downloads
import com.metrolist.shared.generated.resources.clear_all_downloads_dialog
import com.metrolist.shared.generated.resources.clear_music_video_cache
import com.metrolist.shared.generated.resources.clear_music_video_cache_dialog
import com.metrolist.shared.generated.resources.download_folder_unavailable
import com.metrolist.shared.generated.resources.download_location
import com.metrolist.shared.generated.resources.downloaded_songs
import com.metrolist.shared.generated.resources.downloads
import com.metrolist.shared.generated.resources.error_title
import com.metrolist.shared.generated.resources.error_unknown
import com.metrolist.shared.generated.resources.library_offline_songs
import com.metrolist.shared.generated.resources.music_video_cache
import com.metrolist.shared.generated.resources.ok
import com.metrolist.shared.generated.resources.reset
import com.metrolist.shared.generated.resources.select_download_directory
import com.metrolist.shared.generated.resources.settings_download_folder_summary
import com.metrolist.shared.generated.resources.settings_reset_download_folder_summary
import com.metrolist.shared.generated.resources.unlimited
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.storage.storageUsageFraction
import com.metrolist.shared.ui.components.LocalVisualWorkActive
import com.metrolist.shared.ui.components.PopupContent
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.settings.StorageConfirmationDialog
import com.metrolist.shared.ui.settings.StorageSection
import com.metrolist.shared.ui.settings.StorageSettingRow
import com.metrolist.shared.ui.settings.StorageSummary
import com.metrolist.shared.ui.settings.StorageUsageRow
import com.metrolist.shared.ui.settings.settingsPageSubtitle
import com.metrolist.shared.ui.utils.rememberFileSizeFormatter
import com.metrolist.shared.ui.utils.verticalScrollWithDrag
import com.metrolist.shared.utils.containsNormalized
import com.metrolist.shared.utils.normalizeForSearch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import java.io.File

private data class StorageUsage(
    val downloads: Long,
    val capacity: Long,
    val directory: String,
    val videoEntries: Int,
)

private data class StorageConfirmation(
    val title: String,
    val message: String,
    val confirmLabel: String? = null,
    val action: suspend () -> Unit,
)

@Composable
fun StorageSettingsScreen(
    colorScheme: ColorScheme,
    onNavigateToDownloads: () -> Unit,
) {
    val formatFileSize = rememberFileSizeFormatter()
    val scope = rememberCoroutineScope()
    val visibility = LocalVisualWorkActive.current
    val resolver: MusicVideoResolver = koinInject()
    var usage by remember { mutableStateOf<StorageUsage?>(null) }
    var confirmation by remember { mutableStateOf<StorageConfirmation?>(null) }
    var failureMessage by remember { mutableStateOf<StringResource?>(null) }
    var busy by remember { mutableStateOf(false) }

    suspend fun refreshUsage(scanDownloads: Boolean = true) {
        val knownDownloads = usage?.downloads
        if (!scanDownloads && knownDownloads == null) return
        val snapshot =
            withContext(Dispatchers.IO) {
                val directory = DownloadManager.getDownloadDir()
                StorageUsage(
                    downloads =
                        if (scanDownloads) {
                            DownloadManager.downloadedFiles.value.sumOf {
                                File(it.audioFilePath).length() + (it.thumbnailFilePath?.let { path -> File(path).length() } ?: 0L)
                            }
                        } else {
                            checkNotNull(knownDownloads)
                        },
                    capacity = directory.totalSpace,
                    directory = directory.absolutePath,
                    videoEntries = resolver.getCacheEntryCount(),
                )
            }
        usage = if (scanDownloads) snapshot else snapshot.copy(downloads = checkNotNull(usage).downloads)
    }

    fun perform(
        errorMessage: StringResource = Res.string.error_unknown,
        action: suspend () -> Unit,
    ) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
                refreshUsage()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failureMessage = errorMessage
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        DownloadManager.downloadedFiles.collect {
            try {
                refreshUsage()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failureMessage = Res.string.error_unknown
            }
        }
    }

    LaunchedEffect(visibility) {
        visibility.collectLatest { shown ->
            if (!shown) return@collectLatest
            while (true) {
                delay(2_000)
                try {
                    refreshUsage(scanDownloads = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failureMessage = Res.string.error_unknown
                }
            }
        }
    }

    val calculating = stringResource(Res.string.calculating)
    val unlimited = stringResource(Res.string.unlimited)
    val downloadsTitle = stringResource(Res.string.downloads)

    fun sizeLabel(bytes: Long?) = bytes?.let(formatFileSize) ?: calculating

    val clearDownloads = stringResource(Res.string.clear_all_downloads)
    val clearDownloadsMessage = stringResource(Res.string.clear_all_downloads_dialog)

    MaterialTheme(colorScheme = colorScheme) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScrollWithDrag(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (busy) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            StorageSummary(
                usedBytes = usage?.downloads ?: 0L,
                loading = usage == null,
            )
            StorageSection {
                StorageUsageRow(
                    MetrolistIcons.Outlined.Download,
                    downloadsTitle,
                    sizeLabel(usage?.downloads),
                    storageUsageFraction(usage?.downloads ?: 0L, usage?.capacity ?: 0L),
                    isFirst = true,
                    onClick = {
                        if (!busy) {
                            confirmation =
                                StorageConfirmation(clearDownloads, clearDownloadsMessage) {
                                    DownloadManager.clearAllDownloadsAndAwait()
                                }
                        }
                    },
                    onClickLabel = clearDownloads,
                )
                val clearVideo = stringResource(Res.string.clear_music_video_cache)
                val clearVideoMessage = stringResource(Res.string.clear_music_video_cache_dialog)
                StorageSettingRow(
                    stringResource(Res.string.music_video_cache),
                    usage?.let { stringResource(Res.string.cached_resolutions, it.videoEntries) } ?: calculating,
                    isLast = true,
                    enabled = !busy,
                    onClick = {
                        confirmation =
                            StorageConfirmation(clearVideo, clearVideoMessage) {
                                withContext(Dispatchers.IO) { resolver.clearCache() }
                            }
                    },
                    trailingContent = {
                        Icon(
                            MetrolistIcons.Outlined.Delete,
                            contentDescription = clearVideo,
                        )
                    },
                )
            }
            DesktopStorageSection(downloadsTitle, listOf("download", "storage", "directory", "folder", "path")) {
                StorageSettingRow(
                    stringResource(Res.string.downloaded_songs),
                    settingsPageSubtitle(stringResource(Res.string.library_offline_songs), "${sizeLabel(usage?.downloads)}/$unlimited"),
                    isFirst = true,
                    onClick = onNavigateToDownloads,
                )
                StorageSettingRow(stringResource(Res.string.download_location), usage?.directory ?: calculating)
                val selectTitle = stringResource(Res.string.select_download_directory)
                StorageSettingRow(
                    stringResource(Res.string.change_folder),
                    isLast = Settings.shared.customDownloadPath.isBlank(),
                    enabled = !busy && usage != null,
                    onClick = {
                        scope.launch {
                            val directory =
                                try {
                                    pickDesktopDirectory(selectTitle, usage?.directory?.let(::File))
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    failureMessage = Res.string.error_unknown
                                    null
                                }
                            directory?.let {
                                perform(
                                    Res.string.download_folder_unavailable,
                                ) { withContext(Dispatchers.IO) { DownloadManager.changeDownloadDirectory(it) } }
                            }
                        }
                    },
                    subtitle = stringResource(Res.string.settings_download_folder_summary),
                )
                if (Settings.shared.customDownloadPath.isNotBlank()) {
                    StorageSettingRow(stringResource(Res.string.reset), isLast = true, enabled = !busy, onClick = {
                        perform(
                            Res.string.download_folder_unavailable,
                        ) { withContext(Dispatchers.IO) { DownloadManager.changeDownloadDirectory(null) } }
                    }, subtitle = stringResource(Res.string.settings_reset_download_folder_summary))
                }
            }
        }
        PopupContent(confirmation) { prompt ->
            StorageConfirmationDialog(
                prompt.title,
                prompt.message,
                onDismiss = { confirmation = null },
                onConfirm = {
                    confirmation = null
                    perform(action = prompt.action)
                },
                confirmLabel = prompt.confirmLabel ?: stringResource(Res.string.clear),
            )
        }
        PopupContent(failureMessage) { message ->
            StorageConfirmationDialog(
                stringResource(Res.string.error_title),
                stringResource(message),
                onDismiss = { failureMessage = null },
                onConfirm = { failureMessage = null },
                confirmLabel = stringResource(Res.string.ok),
            )
        }
    }
}

@Composable
private fun DesktopStorageSection(
    title: String,
    keywords: List<String>,
    content: @Composable ColumnScope.() -> Unit,
) {
    val query = LocalSettingsSearchQuery.current.trim().normalizeForSearch()
    if (
        query.isEmpty() ||
        title.containsNormalized(query) ||
        keywords.any { keyword ->
            val normalizedKeyword = keyword.normalizeForSearch()
            normalizedKeyword.contains(query) || query.contains(normalizedKeyword)
        }
    ) {
        StorageSection(title, content)
    }
}
