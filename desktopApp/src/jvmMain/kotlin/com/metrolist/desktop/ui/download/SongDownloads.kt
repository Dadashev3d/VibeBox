package com.metrolist.desktop.ui.download

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.metrolist.desktop.generated.resources.Res
import com.metrolist.desktop.generated.resources.remove_all_body
import com.metrolist.desktop.generated.resources.remove_all_title
import com.metrolist.desktop.generated.resources.remove_body
import com.metrolist.desktop.generated.resources.remove_failed
import com.metrolist.desktop.generated.resources.remove_label
import com.metrolist.desktop.generated.resources.remove_no
import com.metrolist.desktop.generated.resources.remove_title
import com.metrolist.desktop.generated.resources.remove_yes
import com.metrolist.desktop.generated.resources.removed
import com.metrolist.desktop.generated.resources.song_not_downloaded
import com.metrolist.desktop.state.app.AppState
import com.metrolist.desktop.state.content.LibraryState
import com.metrolist.desktop.storage.DownloadManager
import com.metrolist.desktop.storage.DownloadState
import com.metrolist.desktop.utils.AppLogger
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.components.LocalSongDownloadControl
import com.metrolist.shared.ui.components.SongDownloadControl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

internal class RemovalRequest(
    val songs: List<SongItem>,
    val isCollection: Boolean,
    val onRemoved: () -> Unit = {},
)

/** The arrow, the percent and the trash can of the song rows, on top of [DownloadManager]. */
@Stable
internal class DesktopSongDownloadControl(
    private val scope: CoroutineScope,
) : SongDownloadControl {
    override var trashLabel: String? by mutableStateOf("")
    var removal by mutableStateOf<RemovalRequest?>(null)

    @Composable
    override fun progress(songId: String): Float? {
        val value by remember(songId) { derivedStateOf { progressNow(songId) } }
        return value
    }

    @Composable
    override fun pendingCount(songs: List<SongItem>): Int {
        val value by remember(songs) { derivedStateOf { songs.count { progressNow(it.id) != null } } }
        return value
    }

    private fun progressNow(songId: String): Float? =
        when (LibraryState.downloadStates[songId]) {
            DownloadState.QUEUED, DownloadState.DOWNLOADING -> (LibraryState.downloadProgress[songId] ?: 0f).coerceIn(0f, 1f)
            else -> null
        }

    override fun download(song: SongItem) = DownloadManager.download(song)

    override fun downloadAll(songs: List<SongItem>) = songs.forEach(DownloadManager::download)

    override fun cancel(song: SongItem) = cancelAll(listOf(song))

    override fun cancelAll(songs: List<SongItem>) {
        val ids = songs.map { it.id }.filter { progressNow(it) != null }
        scope.launch { throwAway(ids) }
    }

    override fun remove(song: SongItem) {
        removal = RemovalRequest(listOf(song), isCollection = false)
    }

    override fun removeAll(
        songs: List<SongItem>,
        onRemoved: () -> Unit,
    ) {
        removal = RemovalRequest(songs, isCollection = true, onRemoved)
    }

    fun confirm(request: RemovalRequest) {
        removal = null
        scope.launch {
            val deleted = throwAway(request.songs.map { it.id })
            if (deleted) request.onRemoved()
            show(if (deleted) Res.string.removed else Res.string.remove_failed)
        }
    }

    private suspend fun throwAway(ids: List<String>): Boolean =
        try {
            DownloadManager.throwAway(ids)
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLogger.error("SongDownloads", "Could not delete downloads", error)
            false
        }

    @Composable
    override fun blockedOffline(songId: String): Boolean = false

    override fun showBlockedOffline() {
        scope.launch { show(Res.string.song_not_downloaded) }
    }

    private suspend fun show(message: StringResource) {
        val _ = AppState.snackbarHostState.showSnackbar(getString(message))
    }
}

/** The question before a downloaded song leaves the disk. Must be inside the app theme. */
@Composable
internal fun SongDownloadDialogs() {
    val control = LocalSongDownloadControl.current as? DesktopSongDownloadControl ?: return
    val label = stringResource(Res.string.remove_label)
    SideEffect { control.trashLabel = label }
    val request = control.removal ?: return
    AlertDialog(
        onDismissRequest = { control.removal = null },
        title = { Text(stringResource(if (request.isCollection) Res.string.remove_all_title else Res.string.remove_title)) },
        text = {
            Text(
                if (request.isCollection) {
                    stringResource(Res.string.remove_all_body)
                } else {
                    stringResource(Res.string.remove_body, request.songs.first().title)
                },
            )
        },
        confirmButton = {
            TextButton(onClick = { control.confirm(request) }) {
                Text(stringResource(Res.string.remove_yes), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = { control.removal = null }) { Text(stringResource(Res.string.remove_no)) }
        },
    )
}
