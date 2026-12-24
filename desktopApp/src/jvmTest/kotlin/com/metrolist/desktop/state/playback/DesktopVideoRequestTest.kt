package com.metrolist.desktop.state.playback

import com.metrolist.shared.playback.PlaybackFailureCategory
import com.metrolist.shared.playback.PlaybackRecoveryAction
import com.metrolist.shared.playback.PlaybackRecoveryBudget
import com.metrolist.shared.playback.PlaybackRecoveryPolicy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopVideoRequestTest {
    private fun wanted(
        viewer: Boolean = false,
        fullscreen: Boolean = false,
        clip: Boolean = true,
        together: Boolean = false,
        enabled: Boolean = true,
    ) = shouldRequestDesktopVideo(
        showVideoViewer = viewer,
        showVideoFullscreen = fullscreen,
        isVideoSong = clip,
        synchronizedPlayback = together,
        videoPlaybackEnabled = enabled,
    )

    @Test
    fun aClipIsLoadedWithoutPictureUntilItIsShown() {
        assertFalse(wanted())
        assertTrue(wanted(viewer = true))
        assertTrue(wanted(fullscreen = true, clip = false))
        assertFalse(wanted(viewer = true, clip = false, together = true))
        assertFalse(wanted(viewer = true, enabled = false))
    }

    @Test
    fun aRefusedUrlThatAlreadyPlayedChangesTheClientAtOnce() {
        fun action(delivered: Boolean) =
            PlaybackRecoveryPolicy
                .decide(PlaybackFailureCategory.CDN_FORBIDDEN, PlaybackRecoveryBudget.starting(0), 0, mediaDelivered = delivered)
                .action
        assertEquals(PlaybackRecoveryAction.RELOAD_PLAYER_CONFIG, action(false))
        // A new URL is asked for with the refused client left out.
        assertEquals(PlaybackRecoveryAction.REFRESH_URL, action(true))
    }
}
