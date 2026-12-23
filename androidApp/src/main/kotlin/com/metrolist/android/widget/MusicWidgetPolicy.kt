/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.widget

import kotlin.math.ceil

// A single launcher row is roughly 40-55dp tall once the launcher trims margins.
private const val MIN_ROW_HEIGHT_DP = 40

private const val PLAYER_MIN_WIDTH_DP = 250
private const val COVER_MIN_SIZE_DP = 110
private const val COVER_TEXT_MIN_WIDTH_DP = 130

internal enum class MusicWidgetLayout(
    val showsProgress: Boolean,
) {
    /** Buttons only, for a cell too small for anything else. */
    CONTROLS(showsProgress = false),

    /** One launcher row: round cover, title, play and next. */
    STRIP(showsProgress = false),

    /** A low big widget: everything on one line and the wave under it. */
    CARD(showsProgress = true),

    /** The big widget: cover, title, heart, wave, times and buttons. */
    PLAYER(showsProgress = true),

    /** A square filled with the cover. */
    COVER(showsProgress = false),
}

internal data class MusicWidgetSizePolicy(
    val layout: MusicWidgetLayout,
    val showArtwork: Boolean = true,
    val showSkipButtons: Boolean = true,
    val showArtist: Boolean = true,
    val showTitle: Boolean = true,
) {
    // Whether this widget actually draws the wave, so playback only samples progress when one is shown.
    val rendersProgress: Boolean get() = layout.showsProgress
}

internal fun musicWidgetSizePolicy(
    width: Int,
    height: Int,
    fontScale: Float,
): MusicWidgetSizePolicy {
    val scale = fontScale.coerceAtLeast(1f)
    // Text has no font padding: about 1.17x each text size and a 3dp gap between the lines.
    val playerHeight = ceil(136 + maxOf(52f, 3 + 37.5f * scale)).toInt()
    val cardHeight = ceil(64 + maxOf(44f, 3 + 34f * scale)).toInt()
    val rowHeight = maxOf(MIN_ROW_HEIGHT_DP, ceil(16 + 18 * scale).toInt())
    val rowMinWidth = ceil(90 + 30 * scale).toInt()
    return when {
        width >= PLAYER_MIN_WIDTH_DP && height >= playerHeight -> {
            MusicWidgetSizePolicy(MusicWidgetLayout.PLAYER)
        }

        width >= PLAYER_MIN_WIDTH_DP && height >= cardHeight -> {
            MusicWidgetSizePolicy(MusicWidgetLayout.CARD)
        }

        width in COVER_MIN_SIZE_DP until PLAYER_MIN_WIDTH_DP && height >= COVER_MIN_SIZE_DP -> {
            MusicWidgetSizePolicy(MusicWidgetLayout.COVER, showTitle = width >= COVER_TEXT_MIN_WIDTH_DP)
        }

        width >= rowMinWidth && height >= rowHeight -> {
            MusicWidgetSizePolicy(
                layout = MusicWidgetLayout.STRIP,
                showArtwork = width >= 160f + 22f * (scale - 1f),
                showSkipButtons = width >= 210,
                showArtist = height >= ceil(19 + 32 * scale).toInt(),
            )
        }

        else -> {
            MusicWidgetSizePolicy(MusicWidgetLayout.CONTROLS)
        }
    }
}

internal data class WidgetControls(
    val canPlayPause: Boolean = true,
    val canPrevious: Boolean = false,
    val canNext: Boolean = false,
    val canLike: Boolean = false,
    val playbackRequested: Boolean = false,
)
