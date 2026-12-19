package com.metrolist.android.ui.download

import com.metrolist.shared.generated.resources.muzyka_toast_need_net
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.generated.resources.muzyka_toast_removed
import com.metrolist.shared.generated.resources.muzyka_toast_cancelled
import com.metrolist.shared.generated.resources.muzyka_remove_all_body
import com.metrolist.shared.generated.resources.muzyka_remove_all_title
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.metrolist.android.playback.DownloadQueueState
import com.metrolist.android.playback.SongDownloadManager
import com.metrolist.android.playback.downloadsAllowedNow
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.KIND_CACHE
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.muzyka_remove_body
import com.metrolist.shared.generated.resources.muzyka_remove_no
import com.metrolist.shared.generated.resources.muzyka_remove_title
import com.metrolist.shared.generated.resources.muzyka_remove_yes
import com.metrolist.shared.generated.resources.muzyka_row_blocked
import com.metrolist.shared.generated.resources.muzyka_row_wait_wifi
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.components.SongDownloadControl
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

// With "Wi-Fi only" off any network will do, so do not send the person looking for Wi-Fi.
private fun waitingReason() =
    if (Settings.shared.downloadOnlyOnWifi) Res.string.muzyka_row_wait_wifi else Res.string.muzyka_toast_need_net

private class AppSongDownloadControl(
    private val manager: SongDownloadManager,
    private val scope: CoroutineScope,
    private val snackbar: SnackbarHostState,
    private val progressById: State<Map<String, Float>>,
    private val playableOffline: State<Set<String>>,
    private val connected: State<Boolean>,
    private val requirePermission: State<(() -> Unit) -> Unit>,
    private val askRemove: (SongItem) -> Unit,
    private val askRemoveAll: (List<SongItem>, () -> Unit) -> Unit,
) : SongDownloadControl {
    @Composable
    override fun progress(songId: String): Float? {
        val value by remember(songId) { derivedStateOf { progressById.value[songId] } }
        return value
    }

    @Composable
    override fun blockedOffline(songId: String): Boolean {
        val value by remember(songId) { derivedStateOf { !connected.value && songId !in playableOffline.value } }
        return value
    }

    override fun showBlockedOffline() {
        scope.launch { snackbar.showSnackbar(getString(Res.string.muzyka_row_blocked)) }
    }

    @Composable
    override fun pendingCount(songs: List<SongItem>): Int {
        val value by remember(songs) { derivedStateOf { songs.count { it.id in progressById.value } } }
        return value
    }

    override fun downloadAll(songs: List<SongItem>) {
        requirePermission.value {
            scope.launch {
                manager.downloadAll(songs)
                if (!downloadsAllowedNow()) snackbar.showSnackbar(getString(waitingReason()))
            }
        }
    }

    override fun cancelAll(songs: List<SongItem>) {
        songs.filter { it.id in progressById.value }.forEach { manager.cancel(it) }
        scope.launch { snackbar.showSnackbar(getString(Res.string.muzyka_toast_cancelled)) }
    }

    override fun removeAll(
        songs: List<SongItem>,
        onRemoved: () -> Unit,
    ) = askRemoveAll(songs, onRemoved)

    override fun download(song: SongItem) {
        requirePermission.value {
            scope.launch {
                manager.download(song)
                if (!downloadsAllowedNow()) snackbar.showSnackbar(getString(waitingReason()))
            }
        }
    }

    override fun cancel(song: SongItem) {
        manager.cancel(song)
        scope.launch { snackbar.showSnackbar(getString(Res.string.muzyka_toast_cancelled)) }
    }

    override fun remove(song: SongItem) = askRemove(song)
}

@Composable
fun rememberSongDownloadControl(
    manager: SongDownloadManager,
    snackbar: SnackbarHostState,
    downloadedIds: Set<String>,
): SongDownloadControl {
    val scope = rememberCoroutineScope()
    val database: MusicDatabase = koinInject()
    val requests by manager.requests.collectAsState()
    val cachedIds by
        remember(database) { database.dao().cachedAudioIdsByKind(KIND_CACHE).map { it.toSet() } }
            .collectAsStateWithLifecycle(initialValue = emptySet())
    val network by PlaybackNetworkStateStore.state.collectAsStateWithLifecycle()
    val progress =
        rememberUpdatedState(
            remember(requests) {
                requests
                    .filter { it.isPending && it.state != DownloadQueueState.FAILED }
                    .associate { request ->
                        val total = request.totalBytes ?: 0L
                        request.song.id to if (total > 0) (request.downloadedBytes.toFloat() / total).coerceIn(0f, 1f) else 0f
                    }
            },
        )
    val playable = rememberUpdatedState(remember(downloadedIds, cachedIds) { downloadedIds + cachedIds })
    val connected = rememberUpdatedState(network.connected)
    val permission = rememberUpdatedState(rememberDownloadPermissionGate())
    var removing by remember { mutableStateOf<SongItem?>(null) }
    var removingAll by remember { mutableStateOf<Pair<List<SongItem>, () -> Unit>?>(null) }

    removingAll?.let { (songs, onRemoved) ->
        AlertDialog(
            onDismissRequest = { removingAll = null },
            title = { Text(stringResource(Res.string.muzyka_remove_all_title)) },
            text = { Text(stringResource(Res.string.muzyka_remove_all_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        removingAll = null
                        onRemoved()
                        scope.launch {
                            songs.forEach { manager.removeDownload(it) }
                            snackbar.showSnackbar(getString(Res.string.muzyka_toast_removed))
                        }
                    },
                ) { Text(stringResource(Res.string.muzyka_remove_yes), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { removingAll = null }) { Text(stringResource(Res.string.muzyka_remove_no)) }
            },
        )
    }

    removing?.let { song ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(Res.string.muzyka_remove_title)) },
            text = { Text(stringResource(Res.string.muzyka_remove_body, song.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        removing = null
                        scope.launch {
                            manager.removeDownload(song)
                            snackbar.showSnackbar(getString(Res.string.muzyka_toast_removed))
                        }
                    },
                ) { Text(stringResource(Res.string.muzyka_remove_yes), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) { Text(stringResource(Res.string.muzyka_remove_no)) }
            },
        )
    }

    return remember(manager, scope, snackbar) {
        AppSongDownloadControl(manager, scope, snackbar, progress, playable, connected, permission, { removing = it }) { songs, onRemoved ->
            removingAll = songs to onRemoved
        }
    }
}
