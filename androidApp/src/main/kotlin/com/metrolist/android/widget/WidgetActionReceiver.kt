package com.metrolist.android.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.metrolist.android.App
import com.metrolist.android.R
import com.metrolist.android.playback.MusicService
import com.metrolist.android.playback.PlayerConnection
import com.metrolist.android.utils.launchAsync
import com.metrolist.android.viewmodels.loadOrderedCachedSongs
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.model.BuiltinPlaylist
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.widget.widgetTargetSongs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.context.GlobalContext
import timber.log.Timber
import java.util.UUID

internal const val EXTRA_WIDGET_COMMAND_TOKEN = "com.metrolist.android.widget.COMMAND_TOKEN"
internal val WIDGET_COMMAND_TOKEN: String = UUID.randomUUID().toString()

// Shorter than the time Android gives a broadcast.
private const val MIX_QUEUE_TIMEOUT_MS = 6_500L

class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val serviceAction =
            when (intent.action) {
                MusicWidgetReceiver.ACTION_PLAY_PAUSE,
                MusicWidgetReceiver.ACTION_LIKE,
                MusicWidgetReceiver.ACTION_NEXT,
                MusicWidgetReceiver.ACTION_PREVIOUS,
                MusicWidgetReceiver.ACTION_UPDATE_WIDGET,
                PlaylistWidgetReceiver.ACTION_PLAY_TARGET,
                QuickWidgetReceiver.ACTION_MIX,
                -> intent.action

                TurntableWidgetReceiver.ACTION_TURNTABLE_PLAY_PAUSE -> MusicWidgetReceiver.ACTION_PLAY_PAUSE

                TurntableWidgetReceiver.ACTION_TURNTABLE_NEXT -> MusicWidgetReceiver.ACTION_NEXT

                TurntableWidgetReceiver.ACTION_TURNTABLE_PREVIOUS -> MusicWidgetReceiver.ACTION_PREVIOUS

                TurntableWidgetReceiver.ACTION_UPDATE_TURNTABLE_WIDGET -> MusicWidgetReceiver.ACTION_UPDATE_WIDGET

                else -> null
            } ?: return

        launchAsync {
            try {
                val app = context.applicationContext as App
                app.startup.await()
                if (!app.onboardingManager.isComplete) return@launchAsync
                if (serviceAction == MusicWidgetReceiver.ACTION_UPDATE_WIDGET) {
                    if (MusicService.isRunning) {
                        context.startService(Intent(context, MusicService::class.java).setAction(serviceAction))
                    } else {
                        val widgets = AppWidgetManager.getInstance(context)
                        if (widgets == null) {
                            GlobalContext.get().get<MetrolistWidgetManager>().refreshProgressDemand()
                            GlobalContext.get().get<PlaylistWidgetManager>().stopObservation()
                            return@launchAsync
                        }
                        val manager = GlobalContext.get().get<MetrolistWidgetManager>()
                        manager.updateIdleMusicWidgets(musicWidgetIds(context, widgets))
                        manager.updateIdleExpressiveWidgets(
                            widgets.getAppWidgetIds(ComponentName(context, ExpressiveWidgetReceiver::class.java)),
                        )
                        manager.updateIdleTurntableWidgets(
                            widgets.getAppWidgetIds(ComponentName(context, TurntableWidgetReceiver::class.java)),
                        )
                        if (MusicService.isRunning) {
                            context.startService(Intent(context, MusicService::class.java).setAction(serviceAction))
                        }
                    }
                    return@launchAsync
                }
                val connection = GlobalContext.get().get<PlayerConnection>()
                when (serviceAction) {
                    MusicWidgetReceiver.ACTION_PLAY_PAUSE -> {
                        connection.togglePlayPauseFromWidget()
                    }

                    MusicWidgetReceiver.ACTION_NEXT -> {
                        connection.skipToNext()
                    }

                    MusicWidgetReceiver.ACTION_PREVIOUS -> {
                        connection.skipToPrevious()
                    }

                    MusicWidgetReceiver.ACTION_LIKE -> {
                        connection.awaitConnected()
                        connection.currentSong.value?.let(SongLikeState::toggleLike)
                    }

                    QuickWidgetReceiver.ACTION_MIX -> {
                        connection.awaitConnected()
                        val song = connection.currentSong.value ?: mixSeedSong()
                        if (song == null) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, R.string.widget_quick_mix_empty, Toast.LENGTH_LONG).show()
                            }
                        } else {
                            val wasPlaying = connection.isPlaying.value
                            val oldNext = connection.nextEntryKey()
                            connection.startRadio(song)
                            // The mix keeps the playing song, so move on once the new queue arrives: the button must be heard.
                            if (wasPlaying && connection.awaitNewNextEntry(oldNext)) connection.skipToNextTrack()
                        }
                    }

                    PlaylistWidgetReceiver.ACTION_PLAY_TARGET -> {
                        val id = intent.getStringExtra(PlaylistWidgetReceiver.EXTRA_TARGET_ID) ?: return@launchAsync
                        val title = intent.getStringExtra(PlaylistWidgetReceiver.EXTRA_TARGET_TITLE)
                        val type =
                            intent.getStringExtra(PlaylistWidgetReceiver.EXTRA_TARGET_TYPE)
                        if (type == PlaylistWidgetReceiver.TARGET_TYPE_ONLINE && BuiltinPlaylist.fromId(id) == null) {
                            connection.playPlaylist(id, title.orEmpty())
                        } else {
                            val songs =
                                withContext(Dispatchers.IO) {
                                    val database = GlobalContext.get().get<MusicDatabase>()
                                    database.widgetTargetSongs(type, id) { loadOrderedCachedSongs(database) }
                                }
                            if (songs.isNotEmpty()) connection.playQueue(songs, queueTitle = title, finite = true)
                        }
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Timber.w(error, "Widget action could not start playback")
            }
        }
    }

    private fun PlayerConnection.nextEntryKey(): Long? =
        queueState.value.let { it.entries.getOrNull(it.currentIndex + 1)?.key }

    private suspend fun PlayerConnection.awaitNewNextEntry(oldKey: Long?): Boolean =
        withTimeoutOrNull(MIX_QUEUE_TIMEOUT_MS) {
            queueState.first { state -> state.entries.getOrNull(state.currentIndex + 1)?.key.let { it != null && it != oldKey } }
        } != null

    /** A song to build the mix around when nothing is loaded: a liked one, then an often played one, then a saved one. */
    private suspend fun mixSeedSong(): SongItem? =
        withContext(Dispatchers.IO) {
            val database = GlobalContext.get().get<MusicDatabase>()
            listOf(BuiltinPlaylist.LIKED, BuiltinPlaylist.TOP, BuiltinPlaylist.DOWNLOADED).firstNotNullOfOrNull { source ->
                database
                    .widgetTargetSongs(null, source.id) { emptyList() }
                    .filterNot { it.isUnavailable }
                    .randomOrNull()
            }
        }
}
