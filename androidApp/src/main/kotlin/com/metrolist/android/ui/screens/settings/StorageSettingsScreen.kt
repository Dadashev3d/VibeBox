/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.android.ui.screens.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.annotation.DelicateCoilApi
import coil3.annotation.ExperimentalCoilApi
import com.metrolist.android.R
import com.metrolist.android.playback.AudioCacheManager
import com.metrolist.android.playback.SongDownloadManager
import com.metrolist.android.utils.launchSafely
import com.metrolist.shared.api.musicvideo.MusicVideoResolver
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.calculating
import com.metrolist.shared.generated.resources.change_folder
import com.metrolist.shared.generated.resources.clear_all_downloads
import com.metrolist.shared.generated.resources.clear_all_downloads_dialog
import com.metrolist.shared.generated.resources.clear_music_video_cache
import com.metrolist.shared.generated.resources.clear_music_video_cache_desc
import com.metrolist.shared.generated.resources.clear_music_video_cache_dialog
import com.metrolist.shared.generated.resources.download_folder_access_failed
import com.metrolist.shared.generated.resources.download_location
import com.metrolist.shared.generated.resources.download_migration_failed
import com.metrolist.shared.generated.resources.downloaded_songs
import com.metrolist.shared.generated.resources.downloads
import com.metrolist.shared.generated.resources.error_title
import com.metrolist.shared.generated.resources.error_unknown
import com.metrolist.shared.generated.resources.library_offline_songs
import com.metrolist.shared.generated.resources.music_video_quality
import com.metrolist.shared.generated.resources.music_video_quality_auto
import com.metrolist.shared.generated.resources.music_video_quality_desc
import com.metrolist.shared.generated.resources.music_video_quality_resolution
import com.metrolist.shared.generated.resources.ok
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.settings_download_folder_summary
import com.metrolist.shared.generated.resources.song_cache_location_custom
import com.metrolist.shared.generated.resources.song_cache_location_custom_desc
import com.metrolist.shared.generated.resources.song_cache_location_internal
import com.metrolist.shared.generated.resources.song_cache_location_internal_desc
import com.metrolist.shared.generated.resources.song_cache_location_shared_media
import com.metrolist.shared.generated.resources.storage
import com.metrolist.shared.generated.resources.unlimited
import com.metrolist.shared.settings.MusicVideoQuality
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.components.AlertDialog
import com.metrolist.shared.ui.components.PopupVisibility
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.settings.StorageConfirmationDialog
import com.metrolist.shared.ui.settings.StorageSummary
import com.metrolist.shared.ui.settings.StorageUsageRow
import com.metrolist.shared.ui.settings.settingsPageSubtitle
import com.metrolist.shared.ui.utils.rememberFileSizeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import timber.log.Timber
import androidx.compose.ui.res.stringResource as androidStringResource

@OptIn(
    ExperimentalCoilApi::class,
    DelicateCoilApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun StorageSettingsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToDownloads: () -> Unit,
) {
    val formatFileSize = rememberFileSizeFormatter()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val audioCacheManager: AudioCacheManager = koinInject()
    val songDownloadManager: SongDownloadManager = koinInject()
    val musicVideoResolver: MusicVideoResolver = koinInject()

    var clearDownloadsDialog by remember { mutableStateOf(false) }
    var clearMusicVideoCacheDialog by remember { mutableStateOf(false) }
    var migrationFailed by remember { mutableStateOf(false) }
    var folderAccessFailed by remember { mutableStateOf(false) }
    var migrationInProgress by remember { mutableStateOf(false) }
    var storageOperationFailed by remember { mutableStateOf(false) }
    var activeStorageOperations by remember { mutableIntStateOf(0) }

    fun launchStorageOperation(action: suspend () -> Unit) {
        activeStorageOperations++
        coroutineScope.launch {
            try {
                action()
            } finally {
                activeStorageOperations--
            }
        }
    }

    var audioCacheLocation by remember { mutableStateOf(Settings.shared.audioCacheLocation) }
    var downloadLocation by remember { mutableStateOf(Settings.shared.downloadLocation) }
    var musicVideoQuality by remember { mutableStateOf(Settings.shared.musicVideoQuality) }

    var deviceCapacity by remember { mutableLongStateOf(0L) }
    var isCalculatingSizes by remember { mutableStateOf(true) }
    var downloadSize by remember { mutableLongStateOf(0L) }
    var musicVideoCacheEntries by remember { mutableIntStateOf(0) }

    val selectDownloadLocation: (String) -> Unit = { location ->
        Settings.shared.downloadLocation = location
        downloadLocation = location
        migrationFailed = false
        migrationInProgress = true
        coroutineScope.launch {
            runCatching { audioCacheManager.migrateDownloadsToConfiguredLocation() }
                .onFailure {
                    if (it is CancellationException) throw it
                    migrationFailed = true
                    Timber.w(it, "Failed to migrate downloads")
                }
            migrationInProgress = false
            downloadSize = audioCacheManager.getDownloadSizeBytes()
        }
    }
    val legacyStoragePermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) selectDownloadLocation(AudioCacheManager.LOCATION_SHARED_MEDIA)
        }
    val customFolderPickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                try {
                    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    context.contentResolver.takePersistableUriPermission(uri, flags)
                } catch (e: Exception) {
                    Timber.w(e, "Failed to take persistable URI permission")
                    folderAccessFailed = true
                    return@rememberLauncherForActivityResult
                }
                Settings.shared.customDownloadPath = uri.toString()
                selectDownloadLocation(AudioCacheManager.LOCATION_CUSTOM)
            }
        }

    val downloadSizeText =
        if (isCalculatingSizes) {
            stringResource(Res.string.calculating)
        } else {
            formatFileSize(downloadSize)
        }

    val downloadProgress =
        if (deviceCapacity > 0) {
            (downloadSize.toFloat() / deviceCapacity).coerceIn(0f, 1f)
        } else {
            0f
        }

    val refreshStorageSizes: suspend () -> Unit = {
        isCalculatingSizes = true
        try {
            deviceCapacity =
                withContext(Dispatchers.IO) {
                    if (Settings.shared.downloadLocation ==
                        AudioCacheManager.LOCATION_CUSTOM
                    ) {
                        0L
                    } else {
                        audioCacheManager.downloadDirectory().totalSpace
                    }
                }
            downloadSize = withContext(Dispatchers.IO) { audioCacheManager.getDownloadSizeBytes() }
            musicVideoCacheEntries = withContext(Dispatchers.IO) { musicVideoResolver.getCacheEntryCount() }
        } finally {
            isCalculatingSizes = false
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    coroutineScope.launch { refreshStorageSizes() }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    PopupVisibility(visible = clearDownloadsDialog) {
        StorageConfirmationDialog(
            title = stringResource(Res.string.clear_all_downloads),
            message = stringResource(Res.string.clear_all_downloads_dialog),
            onDismiss = { clearDownloadsDialog = false },
            onConfirm = {
                clearDownloadsDialog = false
                launchStorageOperation {
                    storageOperationFailed =
                        !withContext(Dispatchers.IO) {
                            songDownloadManager.clearDownloads()
                        }
                    refreshStorageSizes()
                }
            },
        )
    }

    PopupVisibility(visible = clearMusicVideoCacheDialog) {
        AlertDialog(
            onDismissRequest = { clearMusicVideoCacheDialog = false },
            title = { Text(stringResource(Res.string.clear_music_video_cache)) },
            text = { Text(stringResource(Res.string.clear_music_video_cache_dialog)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        launchStorageOperation {
                            withContext(Dispatchers.IO) {
                                musicVideoResolver.clearCache()
                            }
                            refreshStorageSizes()
                        }
                        clearMusicVideoCacheDialog = false
                    },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text(
                        stringResource(Res.string.clear_music_video_cache),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { clearMusicVideoCacheDialog = false }, shapes = ButtonDefaults.shapes()) {
                    Text(androidStringResource(android.R.string.cancel))
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        )
    }

    PopupVisibility(visible = migrationFailed || folderAccessFailed) {
        StorageConfirmationDialog(
            title = stringResource(Res.string.error_title),
            message =
                stringResource(
                    if (folderAccessFailed) Res.string.download_folder_access_failed else Res.string.download_migration_failed,
                ),
            onDismiss = {
                migrationFailed = false
                folderAccessFailed = false
            },
            onConfirm = {
                if (folderAccessFailed) {
                    folderAccessFailed = false
                    customFolderPickerLauncher.launchSafely(context, null)
                } else if (!migrationInProgress) {
                    selectDownloadLocation(Settings.shared.downloadLocation)
                }
            },
            confirmLabel = stringResource(Res.string.retry),
        )
    }

    PopupVisibility(visible = storageOperationFailed) {
        StorageConfirmationDialog(
            title = stringResource(Res.string.error_title),
            message = stringResource(Res.string.error_unknown),
            onDismiss = { storageOperationFailed = false },
            onConfirm = { storageOperationFailed = false },
            confirmLabel = stringResource(Res.string.ok),
        )
    }


    SettingsSubScreen(
        title = stringResource(Res.string.storage),
        onNavigateBack = onNavigateBack,
    ) {
        if (activeStorageOperations > 0 || migrationInProgress) {
            LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        }
        Column(
            modifier = Modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                StorageSummary(
                    usedBytes = downloadSize,
                    loading = isCalculatingSizes,
                )
            }

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                CacheInfoCard(
                    icon = MetrolistIcons.Outlined.Download,
                    label = stringResource(Res.string.downloads),
                    sizeText = downloadSizeText,
                    progress = downloadProgress,
                    isFirst = true,
                    isLast = true,
                    onClick = { clearDownloadsDialog = true },
                    onClickLabel = stringResource(Res.string.clear_all_downloads),
                )
            }

            SettingsSubScreenGroup(
                title = stringResource(Res.string.downloads),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SettingsSubScreenItemRow(
                        item =
                            SettingsSubScreenItem(
                                title = stringResource(Res.string.downloaded_songs),
                                description =
                                    settingsPageSubtitle(
                                        stringResource(Res.string.library_offline_songs),
                                        "$downloadSizeText/${stringResource(Res.string.unlimited)}",
                                    ),
                                onClick = onNavigateToDownloads,
                            ),
                        isFirst = true,
                        isLast = false,
                    )
                    val isCustomLocation = downloadLocation == AudioCacheManager.LOCATION_CUSTOM
                    SettingsSubScreenItemRow(
                        item =
                            listChooserSettingsItem(
                                title = stringResource(Res.string.download_location),
                                description =
                                    when (downloadLocation) {
                                        AudioCacheManager.LOCATION_SHARED_MEDIA -> {
                                            audioCacheManager.downloadDirectoryLabel(
                                                stringResource(Res.string.song_cache_location_internal),
                                            )
                                        }

                                        AudioCacheManager.LOCATION_CUSTOM -> {
                                            val customPath = Settings.shared.customDownloadPath
                                            if (customPath.isNotBlank()) {
                                                AudioCacheManager.formatDocumentTreeUriLabel(
                                                    customPath,
                                                    stringResource(Res.string.song_cache_location_internal),
                                                )
                                            } else {
                                                stringResource(Res.string.song_cache_location_custom_desc)
                                            }
                                        }

                                        else -> {
                                            stringResource(Res.string.song_cache_location_internal_desc)
                                        }
                                    },
                                options =
                                    listOf(
                                        AudioCacheManager.LOCATION_INTERNAL,
                                        AudioCacheManager.LOCATION_SHARED_MEDIA,
                                        AudioCacheManager.LOCATION_CUSTOM,
                                    ),
                                selectedOption = downloadLocation,
                                optionToString = {
                                    when (it) {
                                        AudioCacheManager.LOCATION_SHARED_MEDIA -> {
                                            stringResource(
                                                Res.string.song_cache_location_shared_media,
                                            )
                                        }

                                        AudioCacheManager.LOCATION_CUSTOM -> {
                                            stringResource(Res.string.song_cache_location_custom)
                                        }

                                        else -> {
                                            stringResource(Res.string.song_cache_location_internal)
                                        }
                                    }
                                },
                                onOptionSelected = { location ->
                                    when (location) {
                                        AudioCacheManager.LOCATION_CUSTOM -> {
                                            customFolderPickerLauncher.launchSafely(context, null)
                                        }

                                        AudioCacheManager.LOCATION_SHARED_MEDIA -> {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                                                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                                                PackageManager.PERMISSION_GRANTED
                                            ) {
                                                selectDownloadLocation(location)
                                            } else {
                                                legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                            }
                                        }

                                        else -> {
                                            selectDownloadLocation(location)
                                        }
                                    }
                                },
                            ),
                        isFirst = false,
                        isLast = !isCustomLocation,
                    )
                    if (isCustomLocation) {
                        SettingsSubScreenItemRow(
                            item =
                                SettingsSubScreenItem(
                                    title = stringResource(Res.string.change_folder),
                                    description = stringResource(Res.string.settings_download_folder_summary),
                                    onClick = { customFolderPickerLauncher.launchSafely(context, null) },
                                ),
                            isFirst = false,
                            isLast = true,
                        )
                    }
                }
            }

            SettingsSubScreenGroup(
                title = stringResource(Res.string.music_video_quality),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SettingsSubScreenItemRow(
                        item =
                            listChooserSettingsItem(
                                title = stringResource(Res.string.music_video_quality),
                                description = stringResource(Res.string.music_video_quality_desc),
                                options = MusicVideoQuality.entries,
                                selectedOption = musicVideoQuality,
                                optionToString = {
                                    when (it) {
                                        MusicVideoQuality.AUTO -> stringResource(Res.string.music_video_quality_auto)
                                        else -> stringResource(Res.string.music_video_quality_resolution, it.name.drop(1))
                                    }
                                },
                                onOptionSelected = { option ->
                                    Settings.shared.musicVideoQuality = option
                                    musicVideoQuality = option
                                },
                            ),
                        isFirst = true,
                        isLast = false,
                    )
                    SettingsSubScreenItemRow(
                        item =
                            SettingsSubScreenItem(
                                title = stringResource(Res.string.clear_music_video_cache),
                                description = stringResource(Res.string.clear_music_video_cache_desc),
                                onClick = { clearMusicVideoCacheDialog = true },
                            ),
                        isFirst = false,
                        isLast = true,
                    )
                }
            }

        }
    }
}

@Composable
private fun CacheInfoCard(
    icon: ImageVector,
    label: String,
    sizeText: String,
    progress: Float,
    isFirst: Boolean = false,
    isLast: Boolean = false,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
) {
    StorageUsageRow(icon, label, sizeText, progress, isFirst, isLast, onClick, onClickLabel)
}
