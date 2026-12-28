package com.metrolist.android.playback

import androidx.compose.runtime.snapshotFlow
import com.metrolist.android.deviceconnect.AndroidDeviceConnect
import com.metrolist.android.listentogether.AndroidListenTogetherManager
import com.metrolist.shared.api.musicvideo.MusicVideoResolver
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.playback.PLAYBACK_FORWARD_PRE_CACHE_COUNT
import com.metrolist.shared.playback.PLAYBACK_PRE_CACHE_DELAY_MS
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.SongMetadataState
import com.metrolist.shared.ui.tv.TvFocusedSong
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.time.Duration.Companion.milliseconds

/**
 * Finds the streams of the songs that are likely to be played next: the neighbours in the queue and, on a TV, the song in
 * the frame. Most of the wait for a song is this search. The resolver keeps the found addresses in memory, no sound is
 * downloaded and nothing is stored on the device.
 */
internal class UpcomingStreams(
    private val player: AndroidPlaybackPlayer,
    private val queue: AndroidQueueCoordinator,
    private val musicVideoResolver: MusicVideoResolver,
    private val find: suspend (SongItem) -> Unit,
) {
    fun observe(scope: CoroutineScope) {
        scope.launch {
            combine(
                combine(player.currentPosition, player.isPlaying) { position, playing -> playing && position >= PLAYBACK_PRE_CACHE_DELAY_MS }
                    .distinctUntilChanged(),
                player.currentMediaItemIndex,
                player.songQueue,
                queue.repeatMode,
                PlaybackNetworkStateStore.state.map { it.connected },
            ) { ready, index, songs, repeatMode, connected ->
                if (!ready || !connected) {
                    emptyList()
                } else {
                    val next =
                        upcomingPreCacheSongs(songs, index, repeatMode, queue.playlistPage?.hasMore == true, PLAYBACK_FORWARD_PRE_CACHE_COUNT)
                    (next + listOfNotNull(songs.getOrNull(index - 1))).distinctBy { it.id }
                }
            }.combine(snapshotFlow { Settings.shared.audioQuality }) { songs, quality -> songs to quality }
                .distinctUntilChanged { old, new -> old.second == new.second && old.first.map { it.id } == new.first.map { it.id } }
                .collectLatest { (songs, _) -> songs.forEach { search(it) } }
        }
        scope.launch {
            TvFocusedSong.song.collectLatest { song ->
                if (song == null) return@collectLatest
                // Songs the frame only passes on its way are not searched.
                delay(FOCUS_DELAY_MS.milliseconds)
                search(song)
            }
        }
    }

    private suspend fun search(song: SongItem) {
        if (song.isLocal || song.id.startsWith("local_") || song.isUnavailable || Settings.shared.videoViewerVisible) return
        if (!PlaybackNetworkStateStore.current.connected || BlockedContent.isBlocked(song)) return
        if (AndroidDeviceConnect.manager.remote.isActive || AndroidListenTogetherManager.isGuestPlaybackLocked) return
        try {
            // The same choice of track as at the start of a song, otherwise another address would be found.
            val selection =
                resolveAndroidAudioTrackSelection(
                    sourceSong = SongMetadataState.apply(song),
                    positionMs = 0L,
                    wantVideo = false,
                    allowCounterpartLookup =
                        canSwapToAudioCounterpart(
                            videoPlaybackEnabled = Settings.shared.musicVideoPlaybackEnabled,
                            networkConnected = true,
                            guestPlaybackLocked = false,
                        ),
                    isCounterpartAllowed = { !BlockedContent.isBlocked(it) },
                    resolveMusicTrack = musicVideoResolver::resolveMusicTrack,
                )
            find(selection.song)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.tag("UpcomingStreams").d(error, "No stream found in advance")
        }
    }

    private companion object {
        const val FOCUS_DELAY_MS = 600L
    }
}
