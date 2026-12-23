package com.metrolist.shared.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.metrolist.shared.playback.LocalPlayerSession
import com.metrolist.shared.playback.PlaybackSeekSource
import com.metrolist.shared.playback.PlayerSession
import com.metrolist.shared.ui.haptics.HapticEvent
import com.metrolist.shared.ui.haptics.rememberMetrolistHaptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/**
 * Holding the next or previous button winds the song forward or back until the finger is lifted. A short press still changes
 * the song. Podcasts keep their own long press, see [episodeLongPress].
 */
@Composable
fun Modifier.holdToSeek(
    enabled: Boolean,
    forward: Boolean,
): Modifier {
    val session = LocalPlayerSession.current
    if (!enabled || session == null) return this
    val currentSession by rememberUpdatedState(session)
    val scope = rememberCoroutineScope()
    val haptics = rememberMetrolistHaptics()
    return pointerInput(forward) {
        awaitEachGesture {
            awaitFirstDown(pass = PointerEventPass.Initial)
            if (currentSession.podcastSeekActive?.value == true || !isHeld()) return@awaitEachGesture
            haptics.perform(HapticEvent.LONG_PRESS)
            seekUntilReleased(scope, currentSession, forward)
        }
    }
}

/** False when the finger was lifted or the gesture went to someone else before the long press time. */
internal suspend fun AwaitPointerEventScope.isHeld(): Boolean =
    withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        waitForUpOrCancellation(pass = PointerEventPass.Initial)
        true
    } == null

internal suspend fun AwaitPointerEventScope.seekUntilReleased(
    scope: CoroutineScope,
    session: PlayerSession,
    forward: Boolean,
) {
    val seeking = scope.launch { seekWhileHeld(session, forward) }
    try {
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            // The release must not click the button, and a slip of the finger must not drag the player.
            event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    } finally {
        seeking.cancel()
    }
}

private suspend fun seekWhileHeld(
    session: PlayerSession,
    forward: Boolean,
) {
    val songId = session.currentSong.value?.id
    var position = session.currentPositionMs()
    var step = 0
    while (session.currentSong.value?.id == songId) {
        val target = holdSeekTarget(position, session.duration.value, step++, forward) ?: return
        session.seekTo(target, PlaybackSeekSource("player_hold", mapOf("forward" to forward.toString())))
        position = target
        delay(HOLD_SEEK_INTERVAL)
    }
}

/** The next position while the button is held, faster the longer it is held. Null when there is nowhere to go. */
internal fun holdSeekTarget(
    positionMs: Long,
    durationMs: Long,
    step: Int,
    forward: Boolean,
): Long? {
    if (durationMs <= 0L) return null
    val jump =
        when {
            step < 6 -> 3_000L
            step < 14 -> 6_000L
            else -> 12_000L
        }
    // Stops short of the end, so that winding never starts the next song.
    val end = (durationMs - HOLD_SEEK_END_MARGIN_MS).coerceAtLeast(0L)
    val target = if (forward) (positionMs + jump).coerceAtMost(maxOf(end, positionMs)) else (positionMs - jump).coerceAtLeast(0L)
    return target.takeIf { it != positionMs }
}

private val HOLD_SEEK_INTERVAL = 250.milliseconds
private const val HOLD_SEEK_END_MARGIN_MS = 3_000L
