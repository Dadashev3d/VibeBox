package com.metrolist.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.metrolist.android.LocalMiniPlayerBottomInset
import com.metrolist.android.playback.DownloadQueueState
import com.metrolist.android.playback.LocalPlayerConnection
import com.metrolist.android.playback.SongDownloadManager
import com.metrolist.android.ui.component.tabContentTopPadding
import com.metrolist.android.ui.download.rememberDownloadPermissionGate
import com.metrolist.android.ui.menu.SongMenu
import com.metrolist.shared.ui.components.isLikedAsState
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.KIND_DOWNLOAD
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.muzyka_offline_auto_likes
import com.metrolist.shared.generated.resources.muzyka_offline_downloading
import com.metrolist.shared.generated.resources.muzyka_offline_empty
import com.metrolist.shared.generated.resources.muzyka_offline_failed
import com.metrolist.shared.generated.resources.muzyka_offline_play
import com.metrolist.shared.generated.resources.muzyka_offline_retry
import com.metrolist.shared.generated.resources.muzyka_offline_songs
import com.metrolist.shared.generated.resources.muzyka_offline_summary
import com.metrolist.shared.generated.resources.muzyka_offline_tab
import com.metrolist.shared.generated.resources.muzyka_offline_waiting_net
import com.metrolist.shared.generated.resources.muzyka_offline_waiting_wifi
import com.metrolist.shared.generated.resources.muzyka_offline_wifi_only
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.ui.components.PopupContent
import com.metrolist.shared.ui.components.SongListItem
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.tv.tvFocusHighlight
import com.metrolist.shared.ui.utils.rememberFileSizeFormatter
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** Everything that plays without internet, and the rules for what gets saved. */
@Composable
fun OfflineScreen(
    onNavigateToAlbum: (String) -> Unit,
    onNavigateToArtist: (String) -> Unit,
) {
    val database: MusicDatabase = koinInject()
    val manager: SongDownloadManager = koinInject()
    val player = LocalPlayerConnection.current
    val currentSong = player?.currentSong?.collectAsStateWithLifecycle()
    val isPlaying = player?.isPlaying?.collectAsStateWithLifecycle()
    val network by PlaybackNetworkStateStore.state.collectAsStateWithLifecycle()
    val requests by manager.requests.collectAsStateWithLifecycle()
    val requirePermission = rememberDownloadPermissionGate()
    val settings = Settings.shared
    val formatSize = rememberFileSizeFormatter()

    var songs by remember { mutableStateOf<List<SongItem>?>(null) }
    var totalBytes by remember { mutableLongStateOf(0L) }
    var menuSong by remember { mutableStateOf<SongItem?>(null) }

    LaunchedEffect(database) {
        database.dao().cachedAudioByKind(KIND_DOWNLOAD).collectLatest { entries ->
            val stored =
                withContext(Dispatchers.IO) {
                    database.dao().getSongsByIds(entries.map { it.songId }).associateBy { it.id }
                }
            totalBytes = entries.sumOf { it.fileSize }
            songs = BlockedContent.filterSongs(entries.map { it.toSongItem(stored[it.songId]) })
        }
    }

    val saved = songs.orEmpty()
    val savedIds = remember(saved) { saved.mapTo(hashSetOf()) { it.id } }
    val active = remember(requests, savedIds) { requests.filter { it.isPending && it.song.id !in savedIds && it.state != DownloadQueueState.FAILED } }
    val failed = remember(requests, savedIds) { requests.filter { it.state == DownloadQueueState.FAILED && it.song.id !in savedIds } }
    val title = stringResource(Res.string.muzyka_offline_tab)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = tabContentTopPadding(), bottom = LocalMiniPlayerBottomInset.current + 16.dp),
    ) {
        item(key = "head") {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (saved.isNotEmpty()) {
                    Text(
                        stringResource(
                            Res.string.muzyka_offline_summary,
                            pluralStringResource(Res.plurals.muzyka_offline_songs, saved.size, saved.size),
                            formatSize(totalBytes),
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 15.sp,
                    )
                }
                Column(
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    RuleSwitch(stringResource(Res.string.muzyka_offline_auto_likes), settings.autoDownloadOnLike) { on ->
                        if (on) {
                            requirePermission {
                                settings.autoDownloadOnLike = true
                                SongLikeState.refreshLikesFromRemoteAsync()
                            }
                        } else {
                            settings.autoDownloadOnLike = false
                        }
                    }
                    RuleSwitch(stringResource(Res.string.muzyka_offline_wifi_only), settings.downloadOnlyOnWifi) { on ->
                        settings.downloadOnlyOnWifi = on
                    }
                }
                if (saved.isNotEmpty()) {
                    Button(
                        onClick = { player?.playQueue(saved, 0, title, finite = true) },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .tvFocusHighlight(RoundedCornerShape(25.dp), color = MaterialTheme.colorScheme.onSurface),
                        shape = RoundedCornerShape(25.dp),
                        contentPadding = ButtonDefaults.ContentPadding,
                    ) {
                        Icon(MetrolistIcons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.muzyka_offline_play), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                } else if (songs != null && active.isEmpty()) {
                    Text(
                        stringResource(Res.string.muzyka_offline_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 16.sp,
                    )
                }
                Spacer(Modifier.height(0.dp))
            }
        }

        if (active.isNotEmpty()) {
            item(key = "active_title") {
                val waiting =
                    when {
                        !network.connected -> stringResource(Res.string.muzyka_offline_waiting_net)
                        settings.downloadOnlyOnWifi && network.isCellular -> stringResource(Res.string.muzyka_offline_waiting_wifi)
                        else -> null
                    }
                ListHeading(stringResource(Res.string.muzyka_offline_downloading), waiting)
            }
            items(active, key = { "active_" + it.song.id }) { request ->
                SongListItem(
                    song = request.song,
                    onClick = { player?.startRadio(request.song) },
                    onShowMenu = { menuSong = request.song },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    showThumbnail = true,
                )
            }
        }

        if (failed.isNotEmpty()) {
            item(key = "failed") {
                Row(
                    Modifier
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(
                            Res.string.muzyka_offline_failed,
                            pluralStringResource(Res.plurals.muzyka_offline_songs, failed.size, failed.size),
                        ),
                        modifier = Modifier.weight(1f),
                        fontSize = 15.sp,
                    )
                    Button(
                        onClick = { manager.retryFailed() },
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                    ) { Text(stringResource(Res.string.muzyka_offline_retry)) }
                }
            }
        }

        if (saved.isNotEmpty() && active.isNotEmpty()) {
            item(key = "saved_title") { Spacer(Modifier.height(12.dp)) }
        }
        itemsIndexed(saved, key = { _, song -> song.id }) { index, song ->
            SongListItem(
                song = song,
                onClick = { player?.playQueue(saved, index, title, finite = true) },
                onShowMenu = { menuSong = song },
                modifier = Modifier.padding(horizontal = 12.dp),
                isCurrent = currentSong?.value?.id == song.id,
                isPlaying = isPlaying?.value == true,
                isDownloaded = true,
                showThumbnail = true,
            )
        }
    }

    PopupContent(menuSong) { song ->
        SongMenu(
            song = song,
            isLiked = SongLikeState.isLikedAsState(song.id),
            onDismiss = { menuSong = null },
            onStartRadio = { player?.startRadio(song) },
            onPlayNext = { player?.addToQueue(song, playNext = true) },
            onAddToQueue = { player?.addToQueue(song) },
            onLike = { SongLikeState.toggleLike(song) },
            onGoToArtist = onNavigateToArtist,
            onGoToAlbum = song.album?.id?.let { albumId -> { onNavigateToAlbum(albumId) } },
        )
    }
}

@Composable
private fun RuleSwitch(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors =
                SwitchDefaults.colors(
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                ),
        )
    }
}

@Composable
private fun ListHeading(
    title: String,
    note: String?,
) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (note != null) Text(note, fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
    }
}
