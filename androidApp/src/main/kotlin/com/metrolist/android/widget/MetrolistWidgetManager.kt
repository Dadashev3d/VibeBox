/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.toBitmap
import com.metrolist.android.R
import com.metrolist.android.playback.MusicService
import com.metrolist.android.ui.theme.extractThemeColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import kotlin.math.roundToInt
import android.graphics.Color as AndroidColor

// The same three controls fit across a short row or down a narrow column.
private const val THREE_CONTROLS_MIN_DP = 110
private const val COMPACT_PILL_HEIGHT_DP = 68
private const val ARTWORK_SIZE_PX = 480
private const val COVER_RADIUS_DP = 24f
private const val COVER_WIDE_MIN_WIDTH_DP = 155
private const val COVER_TALL_MIN_HEIGHT_DP = 155

class MetrolistWidgetManager(
    private val context: Context,
    private val playlistWidgetManager: PlaylistWidgetManager,
    private val imageLoader: ImageLoader,
) {
    private val updateMutex = Mutex()
    private var cachedArtworkUri: String? = null
    private var cachedAlbumArt: Bitmap? = null
    private var cachedCookie12Art: Bitmap? = null
    private var cachedRoundedArt: Bitmap? = null
    private var cachedCircleArt: Bitmap? = null
    private var cachedPillArt: Bitmap? = null
    private var cachedArtworkSeed: Color? = null
    private val cookie12DefaultIcon by lazy { getCookieBitmap(appIconBitmap()) }
    private val roundedDefaultIcon by lazy { getRoundedCornerBitmap(appIconBitmap()) }
    private val circleDefaultIcon by lazy { getCircleBitmap(appIconBitmap()) }

    private val progressDemand = MutableStateFlow(false)
    internal val hasProgressWidgets = progressDemand.asStateFlow()
    private var publishedPlayback: Pair<String?, Long>? = null
    private val progressBuckets = mutableMapOf<Int, Long>()
    private val musicWidgetViews = mutableMapOf<Int, MusicWidgetRemoteViews>()

    @Volatile
    private var lastControls = WidgetControls()

    @Volatile
    private var lastWidgetState =
        WidgetState(
            title = context.getString(R.string.not_playing),
            artist = context.getString(R.string.tap_to_play),
            artworkUri = null,
            isPlaying = false,
            isLiked = false,
            duration = 0,
            currentPosition = 0,
        )

    internal fun refreshProgressDemand() {
        val manager = getAppWidgetManager() ?: return
        val music = musicWidgetIds(context, manager)
        val playlists = manager.getAppWidgetIds(ComponentName(context, PlaylistWidgetReceiver::class.java))
        progressDemand.value = music.any { id ->
            val options = manager.getAppWidgetOptions(id)
            appWidgetSizes(options).any { (width, height) ->
                musicWidgetSizePolicy(width, height, context.resources.configuration.fontScale).rendersProgress
            }
        } ||
            playlists.any { id ->
                manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) >= PLAYLIST_WIDGET_COMPACT_MAX_WIDTH_DP
            }
    }

    internal suspend fun updateProgress(
        songId: String,
        playbackInstanceId: Long,
        duration: Long,
        position: Long,
    ) = updateMutex.withLock {
        if (publishedPlayback != (songId to playbackInstanceId)) return@withLock
        val manager = getAppWidgetManager() ?: return@withLock
        val ids = musicWidgetIds(context, manager)
        progressBuckets.keys.retainAll(ids.toSet())
        musicWidgetViews.keys.retainAll(ids.toSet())
        lastWidgetState = lastWidgetState.copy(duration = duration, currentPosition = position)
        val bucket = position.coerceAtLeast(0L) / 1000L
        ids.forEach { id ->
            val previous = progressBuckets[id] ?: return@forEach
            if (previous == bucket) return@forEach
            val snapshot = musicWidgetViews[id] ?: return@forEach
            if (snapshot.sizes != appWidgetSizes(manager.getAppWidgetOptions(id))) return@forEach
            // Android merges only top-level actions, so wrapped layouts need their complete tree.
            if (safeUpdateAppWidget(manager, id, snapshot.create(duration, position))) {
                progressBuckets[id] = bucket
            }
        }
        playlistWidgetManager.updateProgress(duration, position)
        refreshProgressDemand()
    }

    internal suspend fun updateWidgets(
        title: String,
        artist: String,
        artworkUri: String?,
        isPlaying: Boolean,
        isLiked: Boolean,
        duration: Long = 0,
        currentPosition: Long = 0,
        controls: WidgetControls = WidgetControls(),
        songId: String? = null,
        playbackInstanceId: Long = 0,
    ) = updateMutex.withLock {
        publishedPlayback = null
        lastWidgetState = WidgetState(title, artist, artworkUri, isPlaying, isLiked, duration, currentPosition)
        lastControls = controls
        renderPlaybackWidgets()
        try {
            playlistWidgetManager.updateWidgets(title, artist, artworkUri, isPlaying, isLiked, duration, currentPosition, controls)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.w(error, "Failed to update playlist widgets")
        }
        publishedPlayback = songId to playbackInstanceId
        refreshProgressDemand()
    }

    private suspend fun renderPlaybackWidgets() =
        withContext(Dispatchers.IO) {
            val (title, artist, artworkUri, _, isLiked, duration, currentPosition) = lastWidgetState
            val controls = lastControls
            val appWidgetManager = getAppWidgetManager() ?: return@withContext
            val musicWidgetIds = musicWidgetIds(context, appWidgetManager)
            val expressiveWidgetIds = appWidgetManager.getAppWidgetIds(ComponentName(context, ExpressiveWidgetReceiver::class.java))
            val turntableWidgetIds = appWidgetManager.getAppWidgetIds(ComponentName(context, TurntableWidgetReceiver::class.java))
            musicWidgetViews.keys.retainAll(musicWidgetIds.toSet())
            if (musicWidgetIds.isNotEmpty() || expressiveWidgetIds.isNotEmpty() || turntableWidgetIds.isNotEmpty()) {
                val albumArt = getCachedAlbumArt(artworkUri)
                val schemes = resolveSchemesForArtwork(albumArt)
                progressBuckets.clear()
                musicWidgetIds.forEach { widgetId ->
                    val options = appWidgetManager.getAppWidgetOptions(widgetId)
                    val snapshot =
                        createRemoteViewsForSize(
                            options = options,
                            title = title,
                            artist = artist,
                            albumArt = albumArt,
                            isLiked = isLiked,
                            duration = duration,
                            currentPosition = currentPosition,
                            controls = controls,
                            schemes = schemes.forWidget(context, widgetId),
                        )
                    if (safeUpdateAppWidget(appWidgetManager, widgetId, snapshot.create())) {
                        musicWidgetViews[widgetId] = snapshot
                        if (duration > 0 &&
                            appWidgetSizes(options).any { (width, height) ->
                                musicWidgetSizePolicy(width, height, context.resources.configuration.fontScale).rendersProgress
                            }
                        ) {
                            progressBuckets[widgetId] = currentPosition.coerceAtLeast(0L) / 1000L
                        }
                    }
                }

                if (expressiveWidgetIds.isNotEmpty()) {
                    val pillArt = getCachedPillArtwork(albumArt)
                    expressiveWidgetIds.forEach { widgetId ->
                        safeUpdateAppWidget(
                            appWidgetManager,
                            widgetId,
                            createExpressiveRemoteViewsForSize(
                                appWidgetManager.getAppWidgetOptions(widgetId),
                                pillArt,
                                controls,
                                schemes.forWidget(context, widgetId),
                            ),
                        )
                    }
                }

                if (turntableWidgetIds.isNotEmpty()) {
                    val cookieArt = getCachedCookie12Art(albumArt)
                    turntableWidgetIds.forEach { widgetId ->
                        safeUpdateAppWidget(
                            appWidgetManager,
                            widgetId,
                            createTurntableRemoteViewsForSize(
                                appWidgetManager.getAppWidgetOptions(widgetId),
                                cookieArt,
                                controls,
                                isLiked,
                                schemes.forWidget(context, widgetId),
                            ),
                        )
                    }
                }
            }
        }

    internal suspend fun refreshWidgetsTheme() {
        updateMutex.withLock {
            if (MusicService.isRunning) {
                renderPlaybackWidgets()
                playlistWidgetManager.refreshWidgetsFromLastState()
            } else {
                lastWidgetState = idleWidgetState()
                lastControls = WidgetControls()
                publishedPlayback = null
                renderPlaybackWidgets()
                playlistWidgetManager.updateIdleWidgets()
            }
            refreshProgressDemand()
        }
        RecognizerWidgets.update(context)
        QuickWidgets.update(context)
    }

    suspend fun updateIdleMusicWidgets(appWidgetIds: IntArray) =
        updateMutex.withLock {
            if (appWidgetIds.isEmpty() || MusicService.isRunning) return@withLock
            publishedPlayback = null
            withContext(Dispatchers.IO) {
                updateMusicWidgets(appWidgetIds, idleWidgetState())
            }
        }

    suspend fun updateIdleExpressiveWidgets(appWidgetIds: IntArray) =
        updateMutex.withLock {
            if (appWidgetIds.isEmpty() || MusicService.isRunning) return@withLock
            withContext(Dispatchers.IO) {
                val appWidgetManager = getAppWidgetManager() ?: return@withContext
                val state = idleWidgetState()
                val albumArt = getCachedAlbumArt(state.artworkUri)
                val schemes = resolveSchemesForArtwork(albumArt)
                val pillArt = getCachedPillArtwork(albumArt)
                appWidgetIds.forEach { widgetId ->
                    safeUpdateAppWidget(
                        appWidgetManager,
                        widgetId,
                        createExpressiveRemoteViewsForSize(
                            appWidgetManager.getAppWidgetOptions(widgetId),
                            pillArt,
                            WidgetControls(),
                            schemes.forWidget(context, widgetId),
                        ),
                    )
                }
            }
        }

    private suspend fun updateMusicWidgets(
        appWidgetIds: IntArray,
        state: WidgetState,
    ) {
        val appWidgetManager = getAppWidgetManager() ?: return
        val albumArt = getCachedAlbumArt(state.artworkUri)
        val schemes = resolveSchemesForArtwork(albumArt)
        appWidgetIds.forEach { widgetId ->
            val snapshot =
                createRemoteViewsForSize(
                    options = appWidgetManager.getAppWidgetOptions(widgetId),
                    title = state.title,
                    artist = state.artist,
                    albumArt = albumArt,
                    isLiked = state.isLiked,
                    duration = state.duration,
                    currentPosition = state.currentPosition,
                    controls = WidgetControls(),
                    schemes = schemes.forWidget(context, widgetId),
                )
            if (safeUpdateAppWidget(appWidgetManager, widgetId, snapshot.create())) {
                musicWidgetViews[widgetId] = snapshot
            }
        }
    }

    suspend fun updateIdleTurntableWidgets(appWidgetIds: IntArray) =
        updateMutex.withLock {
            if (appWidgetIds.isEmpty() || MusicService.isRunning) return@withLock
            withContext(Dispatchers.IO) {
                updateTurntableWidgets(appWidgetIds, idleWidgetState())
            }
        }

    private suspend fun updateTurntableWidgets(
        appWidgetIds: IntArray,
        state: WidgetState,
    ) {
        val appWidgetManager = getAppWidgetManager() ?: return
        val albumArt = getCachedAlbumArt(state.artworkUri)
        val schemes = resolveSchemesForArtwork(albumArt)
        val artwork = getCachedCookie12Art(albumArt)
        appWidgetIds.forEach { widgetId ->
            safeUpdateAppWidget(
                appWidgetManager,
                widgetId,
                createTurntableRemoteViewsForSize(
                    appWidgetManager.getAppWidgetOptions(widgetId),
                    artwork,
                    WidgetControls(),
                    state.isLiked,
                    schemes.forWidget(context, widgetId),
                ),
            )
        }
    }

    private fun getAppWidgetManager(): AppWidgetManager? {
        val manager = AppWidgetManager.getInstance(context)
        if (manager == null) {
            progressDemand.value = false
            playlistWidgetManager.stopObservation()
        }
        return manager
    }

    private fun safeUpdateAppWidget(
        appWidgetManager: AppWidgetManager,
        widgetId: Int,
        views: RemoteViews,
    ): Boolean =
        try {
            appWidgetManager.updateAppWidget(widgetId, views)
            true
        } catch (error: Exception) {
            Timber.w(error, "Failed to update widget %d", widgetId)
            false
        }

    private fun idleWidgetState() =
        WidgetState(
            title = context.getString(R.string.not_playing),
            artist = context.getString(R.string.tap_to_play),
            artworkUri = null,
            isPlaying = false,
            isLiked = false,
            duration = 0,
            currentPosition = 0,
        )

    private fun resolveSchemesForArtwork(albumArt: Bitmap?): WidgetColorSchemes {
        val config = WidgetThemeConfig.fromSettings()
        val seed =
            if (config.materialYouEnabled && config.dynamicTheme) {
                cachedArtworkSeed ?: albumArt?.extractThemeColor()?.also { cachedArtworkSeed = it }
            } else {
                null
            }
        return resolveWidgetColorSchemes(context, seed, config)
    }

    private fun createRemoteViewsForSize(
        options: Bundle,
        title: String,
        artist: String,
        albumArt: Bitmap?,
        isLiked: Boolean,
        duration: Long,
        currentPosition: Long,
        controls: WidgetControls,
        schemes: WidgetColorSchemes,
    ): MusicWidgetRemoteViews {
        fun create(
            width: Int,
            height: Int,
        ): RemoteViews {
            val policy = musicWidgetSizePolicy(width, height, context.resources.configuration.fontScale)
            val views =
                when (policy.layout) {
                    MusicWidgetLayout.CONTROLS -> return createTransportControls(width, height, controls, schemes)
                    MusicWidgetLayout.COVER -> createCoverRemoteViews(albumArt, width, height, policy, schemes)
                    MusicWidgetLayout.STRIP -> createStripRemoteViews(albumArt, policy)
                    MusicWidgetLayout.CARD -> createCardRemoteViews(albumArt, duration, currentPosition)
                    MusicWidgetLayout.PLAYER -> createPlayerRemoteViews(albumArt, duration, currentPosition)
                }
            views.setTextViewText(R.id.widget_song_title, title)
            views.setTextViewText(R.id.widget_artist_name, artist)
            bindMusicControls(views, policy.layout, controls, isLiked)
            bindMusicColors(views, policy.layout, schemes)
            applyResponsiveInsetPadding(views, policy.layout, height)
            return views
        }
        return remoteViewsForSizes(options, ::create)
    }

    private fun createTransportControls(
        width: Int,
        height: Int,
        controls: WidgetControls,
        schemes: WidgetColorSchemes,
    ): RemoteViews {
        val column = width in 1 until THREE_CONTROLS_MIN_DP
        val layout = if (column) R.layout.widget_compact_column else R.layout.widget_compact_controls
        val views = RemoteViews(context.packageName, layout)
        if (column) {
            val stacked = height >= THREE_CONTROLS_MIN_DP
            val visibility = if (stacked) View.VISIBLE else View.GONE
            views.setViewVisibility(R.id.widget_prev_container, visibility)
            views.setViewVisibility(R.id.widget_next_container, visibility)
            val density = context.resources.displayMetrics.density
            val buttonSize = minOf(width, height.takeIf { it > 0 } ?: width, COMPACT_PILL_HEIGHT_DP)
            val columnHeight = if (stacked) 3 * buttonSize else buttonSize
            val horizontal = ((width - buttonSize) * density / 2).roundToInt()
            val vertical = ((height - columnHeight).coerceAtLeast(0) * density / 2).roundToInt()
            views.setViewPadding(android.R.id.background, horizontal, vertical, horizontal, vertical)
        } else {
            applyResponsiveInsetPadding(views, MusicWidgetLayout.CONTROLS, height)
        }
        bindMusicControls(views, MusicWidgetLayout.CONTROLS, controls, isLiked = false)
        bindMusicColors(views, MusicWidgetLayout.CONTROLS, schemes)
        return views
    }

    private fun applyResponsiveInsetPadding(
        views: RemoteViews,
        layout: MusicWidgetLayout,
        height: Int,
    ) {
        val fontScale = context.resources.configuration.fontScale
        // Extra-tall launcher cells would leave holes between the rows, so the widget stays compact and centered.
        val maxHeight =
            when (layout) {
                MusicWidgetLayout.CONTROLS, MusicWidgetLayout.STRIP -> maxOf(COMPACT_PILL_HEIGHT_DP.toFloat(), 20f + 34f * fontScale)
                MusicWidgetLayout.CARD -> 140f + 34f * (fontScale - 1f).coerceAtLeast(0f)
                MusicWidgetLayout.PLAYER -> 236f
                MusicWidgetLayout.COVER -> return
            }
        val vertical = ((height - maxHeight).coerceAtLeast(0f) / 2f * context.resources.displayMetrics.density).roundToInt()
        views.setViewPadding(android.R.id.background, 0, vertical, 0, vertical)
    }

    private fun remoteViewsForSizes(
        options: Bundle,
        create: (Int, Int) -> RemoteViews,
    ): MusicWidgetRemoteViews {
        val sizes = appWidgetSizes(options)
        return MusicWidgetRemoteViews(
            context,
            sizes,
            sizes.map { (width, height) -> create(width, height) },
            hasExactAppWidgetSizes(options),
        )
    }

    private fun bindMusicControls(
        views: RemoteViews,
        layout: MusicWidgetLayout,
        controls: WidgetControls,
        isLiked: Boolean,
    ) {
        fun bind(
            id: Int,
            label: Int,
            enabled: Boolean,
            action: String,
            requestCode: Int,
        ) {
            views.setContentDescription(id, context.getString(label))
            views.setBoolean(id, "setEnabled", enabled)
            views.setOnClickPendingIntent(id, getMusicWidgetIntent(action, requestCode))
        }

        val playbackRequested = controls.playbackRequested
        val label = if (playbackRequested) R.string.pause else R.string.play
        bind(R.id.widget_prev_container, R.string.previous, controls.canPrevious, MusicWidgetReceiver.ACTION_PREVIOUS, 1)
        bind(R.id.widget_play_pause_container, label, controls.canPlayPause, MusicWidgetReceiver.ACTION_PLAY_PAUSE, 2)
        bind(R.id.widget_next_container, R.string.next, controls.canNext, MusicWidgetReceiver.ACTION_NEXT, 3)

        views.setImageViewResource(
            R.id.widget_play_pause,
            if (playbackRequested) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
        )

        if (layout == MusicWidgetLayout.PLAYER) {
            bind(
                R.id.widget_like_container,
                if (isLiked) R.string.unlike else R.string.action_like,
                controls.canLike,
                MusicWidgetReceiver.ACTION_LIKE,
                4,
            )
            views.setImageViewResource(
                R.id.widget_like_button,
                if (isLiked) R.drawable.ic_widget_heart_nav else R.drawable.ic_widget_heart_outline_nav,
            )
        }
        views.setInt(R.id.widget_prev, "setImageAlpha", if (controls.canPrevious) 255 else 97)
        views.setInt(R.id.widget_next, "setImageAlpha", if (controls.canNext) 255 else 97)
        views.setInt(R.id.widget_play_pause, "setImageAlpha", if (controls.canPlayPause) 255 else 97)
        if (layout == MusicWidgetLayout.PLAYER) {
            // Without a song there is nothing to like, and the hint text needs the room.
            views.setViewVisibility(R.id.widget_like_container, if (controls.canLike) View.VISIBLE else View.GONE)
        }
        views.setOnClickPendingIntent(android.R.id.background, getOpenAppIntent())
    }

    private fun bindMusicColors(
        views: RemoteViews,
        layout: MusicWidgetLayout,
        schemes: WidgetColorSchemes,
    ) {
        views.setWidgetSurface(context, R.id.widget_surface_background, schemes)
        views.setWidgetTint(context, R.id.widget_play_background, schemes, ::widgetButtonRole)
        views.setWidgetTint(context, R.id.widget_play_pause, schemes, ::widgetOnButtonRole)
        // The cover keeps its own white text over a shade.
        if (layout == MusicWidgetLayout.COVER) {
            views.setInt(R.id.widget_cover_art, "setImageAlpha", (schemes.surfaceAlpha * 255).roundToInt())
            // The launcher keeps the old view, so no color has to be said out loud too.
            val wash = schemes.overlay?.copy(alpha = COVER_WASH) ?: Color.Transparent
            views.setInt(R.id.widget_cover_art, "setColorFilter", wash.toArgb())
            return
        }

        views.setWidgetTint(context, R.id.widget_next, schemes) { it.onSurface }
        if (layout != MusicWidgetLayout.STRIP) views.setWidgetTint(context, R.id.widget_prev, schemes) { it.onSurface }
        if (layout == MusicWidgetLayout.CONTROLS) return

        views.setWidgetTextColor(context, R.id.widget_song_title, schemes) { it.onSurface }
        views.setWidgetTextColor(context, R.id.widget_artist_name, schemes) { it.onSurfaceVariant }
        if (layout == MusicWidgetLayout.STRIP) return

        views.setWidgetProgressTint(context, musicWidgetProgressIds, schemes)
        if (layout == MusicWidgetLayout.PLAYER) {
            views.setWidgetTint(context, R.id.widget_prev_background, schemes) { it.secondaryContainer }
            views.setWidgetTint(context, R.id.widget_next_background, schemes) { it.secondaryContainer }
            views.setWidgetPlateAlpha(schemes, R.id.widget_prev_background, R.id.widget_next_background)
            views.setWidgetTint(context, R.id.widget_like_button, schemes) { it.primary }
            views.setWidgetTextColor(context, R.id.widget_time_current, schemes) { it.onSurfaceVariant }
            views.setWidgetTextColor(context, R.id.widget_time_duration, schemes) { it.onSurfaceVariant }
        }
    }

    private fun createPlayerRemoteViews(
        albumArt: Bitmap?,
        duration: Long,
        currentPosition: Long,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_player_big)
        views.setImageViewBitmap(R.id.widget_album_art, getCachedRoundedArt(albumArt) ?: roundedDefaultIcon)
        views.setWidgetProgress(musicWidgetProgressIds, duration, currentPosition)
        views.setWidgetTimes(duration, currentPosition)
        return views
    }

    private fun createCardRemoteViews(
        albumArt: Bitmap?,
        duration: Long,
        currentPosition: Long,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_player_card)
        views.setImageViewBitmap(R.id.widget_album_art, getCachedRoundedArt(albumArt) ?: roundedDefaultIcon)
        views.setWidgetProgress(musicWidgetProgressIds, duration, currentPosition)
        return views
    }

    private fun createStripRemoteViews(
        albumArt: Bitmap?,
        policy: MusicWidgetSizePolicy,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_player_strip)
        views.setImageViewBitmap(R.id.widget_album_art, getCachedCircleArt(albumArt) ?: circleDefaultIcon)
        views.setViewVisibility(R.id.widget_album_art, if (policy.showArtwork) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.widget_next_container, if (policy.showSkipButtons) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.widget_artist_name, if (policy.showArtist) View.VISIBLE else View.GONE)
        return views
    }

    private fun createCoverRemoteViews(
        albumArt: Bitmap?,
        width: Int,
        height: Int,
        policy: MusicWidgetSizePolicy,
        schemes: WidgetColorSchemes,
    ): RemoteViews {
        // A narrow tall cell has no room for the title beside the button, so the title goes above it.
        val isTall = width in 1 until COVER_WIDE_MIN_WIDTH_DP && height >= COVER_TALL_MIN_HEIGHT_DP
        val views =
            RemoteViews(context.packageName, if (isTall) R.layout.widget_player_cover_tall else R.layout.widget_player_cover)
        val cover =
            albumArt ?: createThemedPlaceholderBitmap(
                width = 280,
                height = 280,
                cornerRadius = 0f,
                backgroundColor = schemes.current(context).secondaryContainer.toArgb(),
                iconColor = schemes.current(context).primary.toArgb(),
            )
        // The container clips its corners only since Android 12.
        val fitted =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S || width <= 0 || height <= 0) {
                cover
            } else {
                val scale = ARTWORK_SIZE_PX.toFloat() / maxOf(width, height)
                getCoverBitmap(cover, (width * scale).roundToInt(), (height * scale).roundToInt(), COVER_RADIUS_DP * scale)
            }
        views.setImageViewBitmap(R.id.widget_cover_art, fitted)
        views.setViewVisibility(R.id.widget_song_title, if (policy.showTitle) View.VISIBLE else View.INVISIBLE)
        views.setViewVisibility(R.id.widget_artist_name, if (policy.showTitle) View.VISIBLE else View.INVISIBLE)
        return views
    }

    private fun RemoteViews.setWidgetTimes(
        duration: Long,
        currentPosition: Long,
    ) {
        setTextViewText(R.id.widget_time_current, if (duration > 0) formatWidgetDuration(context, currentPosition) else "")
        setTextViewText(R.id.widget_time_duration, if (duration > 0) formatWidgetDuration(context, duration) else "")
    }

    private fun createExpressiveRemoteViewsForSize(
        options: Bundle,
        pillArt: Bitmap?,
        controls: WidgetControls,
        schemes: WidgetColorSchemes,
    ): RemoteViews =
        remoteViewsForSizes(options) { width, height ->
            if (width in 1 until THREE_CONTROLS_MIN_DP || height in 1 until THREE_CONTROLS_MIN_DP) {
                return@remoteViewsForSizes createTransportControls(width, height, controls, schemes)
            }
            createExpressiveRemoteViews(pillArt, controls, schemes).apply {
                val (horizontal, vertical) = turntableWidgetPadding(width, height)
                val density = context.resources.displayMetrics.density
                val horizontalPx = (horizontal * density).roundToInt()
                val verticalPx = (vertical * density).roundToInt()
                setViewPadding(android.R.id.background, horizontalPx, verticalPx, horizontalPx, verticalPx)
                expressiveIconPadding(width, height)?.let { (playPadding, skipPadding) ->
                    val playPx = (playPadding * density).roundToInt()
                    val skipPx = (skipPadding * density).roundToInt()
                    setViewPadding(R.id.widget_play_pause, playPx, playPx, playPx, playPx)
                    setViewPadding(R.id.widget_prev, skipPx, skipPx, skipPx, skipPx)
                    setViewPadding(R.id.widget_next, skipPx, skipPx, skipPx, skipPx)
                }
            }
        }.create()

    private fun createExpressiveRemoteViews(
        pillArt: Bitmap?,
        controls: WidgetControls,
        schemes: WidgetColorSchemes,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_expressive)
        val playbackRequested = controls.playbackRequested
        val label = if (playbackRequested) R.string.pause else R.string.play

        views.setImageViewResource(
            R.id.widget_play_pause,
            if (playbackRequested) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
        )
        if (pillArt == null) {
            views.setImageViewBitmap(R.id.widget_expressive_artwork, pillMaskBitmap())
            views.setWidgetTint(context, R.id.widget_expressive_artwork, schemes) { it.primaryContainer }
            views.setWidgetPlateAlpha(schemes, R.id.widget_expressive_artwork)
            views.setWidgetTint(context, R.id.widget_play_pause, schemes) { it.onPrimaryContainer }
        } else {
            views.setImageViewBitmap(R.id.widget_expressive_artwork, pillArt)
            views.setWidgetTint(context, R.id.widget_expressive_artwork, schemes) { schemes.overlay?.copy(alpha = COVER_WASH) ?: Color.Transparent }
            views.setInt(R.id.widget_expressive_artwork, "setImageAlpha", 255)
            views.setInt(R.id.widget_play_pause, "setColorFilter", AndroidColor.WHITE)
        }
        views.setImageViewBitmap(R.id.widget_prev_background, cookie12MaskBitmap())
        views.setImageViewBitmap(R.id.widget_next_background, cookie12MaskBitmap())

        views.setWidgetTint(context, R.id.widget_prev_background, schemes) { it.tertiaryContainer }
        views.setWidgetTint(context, R.id.widget_next_background, schemes) { it.tertiaryContainer }
        views.setWidgetPlateAlpha(schemes, R.id.widget_prev_background, R.id.widget_next_background)
        views.setWidgetTint(context, R.id.widget_prev, schemes) { it.onTertiaryContainer }
        views.setWidgetTint(context, R.id.widget_next, schemes) { it.onTertiaryContainer }

        views.setContentDescription(R.id.widget_play_pause_container, context.getString(label))
        views.setBoolean(R.id.widget_play_pause_container, "setEnabled", controls.canPlayPause)
        views.setOnClickPendingIntent(
            R.id.widget_play_pause_container,
            getMusicWidgetIntent(MusicWidgetReceiver.ACTION_PLAY_PAUSE, 20),
        )
        views.setContentDescription(R.id.widget_prev_container, context.getString(R.string.previous))
        views.setBoolean(R.id.widget_prev_container, "setEnabled", controls.canPrevious)
        views.setOnClickPendingIntent(
            R.id.widget_prev_container,
            getMusicWidgetIntent(MusicWidgetReceiver.ACTION_PREVIOUS, 21),
        )
        views.setContentDescription(R.id.widget_next_container, context.getString(R.string.next))
        views.setBoolean(R.id.widget_next_container, "setEnabled", controls.canNext)
        views.setOnClickPendingIntent(
            R.id.widget_next_container,
            getMusicWidgetIntent(MusicWidgetReceiver.ACTION_NEXT, 22),
        )
        views.setInt(R.id.widget_prev, "setImageAlpha", if (controls.canPrevious) 255 else 97)
        views.setInt(R.id.widget_next, "setImageAlpha", if (controls.canNext) 255 else 97)
        views.setInt(R.id.widget_play_pause, "setImageAlpha", if (controls.canPlayPause) 255 else 97)
        views.setOnClickPendingIntent(android.R.id.background, getOpenAppIntent())
        return views
    }

    private fun createTurntableRemoteViewsForSize(
        options: Bundle,
        cookieAlbumArt: Bitmap?,
        controls: WidgetControls,
        isLiked: Boolean,
        schemes: WidgetColorSchemes,
    ): RemoteViews {
        val artwork = cookieAlbumArt ?: cookie12DefaultIcon
        return remoteViewsForSizes(options) { width, height ->
            createTurntableRemoteViews(artwork, controls, isLiked, schemes).apply {
                val (horizontal, vertical) = turntableWidgetPadding(width, height)
                val density = context.resources.displayMetrics.density
                val horizontalPx = (horizontal * density).roundToInt()
                val verticalPx = (vertical * density).roundToInt()
                setViewPadding(android.R.id.background, horizontalPx, verticalPx, horizontalPx, verticalPx)
            }
        }.create()
    }

    private fun createTurntableRemoteViews(
        cookieAlbumArt: Bitmap?,
        controls: WidgetControls,
        isLiked: Boolean,
        schemes: WidgetColorSchemes,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_turntable)
        views.setImageViewBitmap(R.id.widget_turntable_album_art, cookieAlbumArt ?: cookie12DefaultIcon)
        views.setImageViewBitmap(R.id.widget_turntable_play_bg, cookie12MaskBitmap())
        if (isLiked) {
            views.setImageViewBitmap(R.id.widget_turntable_like_bg, cookie9MaskBitmap())
        } else {
            views.setImageViewResource(R.id.widget_turntable_like_bg, R.drawable.widget_circle_bg)
        }
        views.setImageViewResource(
            R.id.widget_turntable_play_pause,
            if (controls.playbackRequested) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
        )
        views.setImageViewResource(
            R.id.widget_turntable_like_icon,
            if (isLiked) R.drawable.ic_widget_heart_nav else R.drawable.ic_widget_heart_outline_nav,
        )

        views.setWidgetTint(context, R.id.widget_turntable_transport_bg, schemes) { it.secondaryContainer }
        views.setWidgetPlateAlpha(schemes, R.id.widget_turntable_transport_bg, R.id.widget_turntable_like_bg)
        views.setWidgetTint(context, R.id.widget_turntable_prev_icon, schemes) { it.onSecondaryContainer }
        views.setWidgetTint(context, R.id.widget_turntable_next_icon, schemes) { it.onSecondaryContainer }
        views.setWidgetTint(context, R.id.widget_turntable_play_bg, schemes) { it.primary }
        views.setWidgetTint(context, R.id.widget_turntable_play_pause, schemes) { it.onPrimary }
        views.setWidgetTint(context, R.id.widget_turntable_like_bg, schemes) {
            if (isLiked) it.tertiary else it.tertiaryContainer
        }
        views.setWidgetTint(context, R.id.widget_turntable_like_icon, schemes) {
            if (isLiked) it.onTertiary else it.onTertiaryContainer
        }

        views.setContentDescription(
            R.id.widget_turntable_play_container,
            context.getString(if (controls.playbackRequested) R.string.pause else R.string.play),
        )
        views.setContentDescription(
            R.id.widget_turntable_like_button,
            context.getString(if (isLiked) R.string.unlike else R.string.action_like),
        )
        views.setBoolean(R.id.widget_turntable_play_container, "setEnabled", controls.canPlayPause)
        views.setBoolean(R.id.widget_turntable_prev_button, "setEnabled", controls.canPrevious)
        views.setBoolean(R.id.widget_turntable_next_button, "setEnabled", controls.canNext)
        views.setBoolean(R.id.widget_turntable_like_button, "setEnabled", controls.canLike)
        views.setInt(R.id.widget_turntable_play_pause, "setImageAlpha", if (controls.canPlayPause) 255 else 97)
        views.setInt(R.id.widget_turntable_prev_icon, "setImageAlpha", if (controls.canPrevious) 255 else 97)
        views.setInt(R.id.widget_turntable_next_icon, "setImageAlpha", if (controls.canNext) 255 else 97)
        views.setInt(R.id.widget_turntable_like_icon, "setImageAlpha", if (controls.canLike) 255 else 97)
        views.setOnClickPendingIntent(R.id.widget_turntable_album_art, getOpenAppIntent())
        views.setOnClickPendingIntent(
            R.id.widget_turntable_play_container,
            getMusicWidgetIntent(TurntableWidgetReceiver.ACTION_TURNTABLE_PLAY_PAUSE, 6),
        )
        views.setOnClickPendingIntent(
            R.id.widget_turntable_prev_button,
            getMusicWidgetIntent(TurntableWidgetReceiver.ACTION_TURNTABLE_PREVIOUS, 7),
        )
        views.setOnClickPendingIntent(
            R.id.widget_turntable_next_button,
            getMusicWidgetIntent(TurntableWidgetReceiver.ACTION_TURNTABLE_NEXT, 8),
        )
        views.setOnClickPendingIntent(
            R.id.widget_turntable_like_button,
            getMusicWidgetIntent(MusicWidgetReceiver.ACTION_LIKE, 9),
        )
        return views
    }

    private suspend fun getCachedAlbumArt(artworkUri: String?): Bitmap? {
        if (artworkUri != null && artworkUri == cachedArtworkUri && cachedAlbumArt != null) return cachedAlbumArt
        val albumArt = artworkUri?.let { loadAlbumArt(it, ARTWORK_SIZE_PX) }
        cachedArtworkUri = artworkUri
        cachedAlbumArt = albumArt
        cachedCookie12Art = null
        cachedRoundedArt = null
        cachedCircleArt = null
        cachedPillArt = null
        cachedArtworkSeed = null
        return albumArt
    }

    private fun getCachedCookie12Art(albumArt: Bitmap?): Bitmap? =
        cachedCookie12Art ?: albumArt?.let(::getCookieBitmap)?.also { cachedCookie12Art = it }

    private fun getCachedRoundedArt(albumArt: Bitmap?): Bitmap? =
        cachedRoundedArt ?: albumArt?.let(::getRoundedCornerBitmap)?.also { cachedRoundedArt = it }

    private fun getCachedCircleArt(albumArt: Bitmap?): Bitmap? =
        cachedCircleArt ?: albumArt?.let(::getCircleBitmap)?.also { cachedCircleArt = it }

    private fun getCachedPillArtwork(albumArt: Bitmap?): Bitmap? =
        cachedPillArt ?: albumArt?.let { getPillArtworkBitmap(it, addPlayScrim = true) }?.also { cachedPillArt = it }

    private suspend fun loadAlbumArt(
        artworkUri: String,
        size: Int,
    ): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request =
                    ImageRequest
                        .Builder(context)
                        .data(artworkUri)
                        .size(size, size)
                        .allowHardware(false)
                        .crossfade(false)
                        .build()
                imageLoader.execute(request).image?.toBitmap()?.withoutLetterbox()
            }.getOrNull()
        }

    private fun appIconBitmap(): Bitmap {
        val drawable = context.packageManager.getApplicationIcon(context.packageName)
        val bitmap = createBitmap(240, 240)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, 240, 240)
        drawable.draw(canvas)
        return bitmap
    }

    private fun createThemedPlaceholderBitmap(
        width: Int,
        height: Int,
        cornerRadius: Float,
        backgroundColor: Int,
        iconColor: Int,
    ): Bitmap {
        val output = createBitmap(width, height)
        val canvas = Canvas(output)
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = backgroundColor
            }
        canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), cornerRadius, cornerRadius, paint)
        AppCompatResources.getDrawable(context, R.drawable.ic_launcher_foreground)?.mutate()?.let { glyph ->
            glyph.setTint(iconColor)
            val iconSize = (minOf(width, height) * 0.9f).roundToInt()
            val left = (width - iconSize) / 2
            val top = (height - iconSize) / 2
            glyph.setBounds(left, top, left + iconSize, top + iconSize)
            glyph.draw(canvas)
        }
        return output
    }

    private fun getOpenAppIntent(): PendingIntent = openAppPendingIntent(context, 0)

    private fun getMusicWidgetIntent(
        action: String,
        requestCode: Int,
    ): PendingIntent = widgetActionPendingIntent(context, action, requestCode)
}

private const val COVER_WASH = 0.4f
