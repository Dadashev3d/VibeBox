package com.metrolist.desktop.ui.vibe

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.desktop.state.app.AppState
import com.metrolist.desktop.state.playback.PlayerState
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_like
import com.metrolist.shared.generated.resources.link_copied_to_clipboard
import com.metrolist.shared.generated.resources.next
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.previous
import com.metrolist.shared.generated.resources.repeat
import com.metrolist.shared.generated.resources.share
import com.metrolist.shared.generated.resources.shuffle
import com.metrolist.shared.model.RepeatMode
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.utils.ShareUrls
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

/** Amber play button: a circle while paused, a rounded square while the music plays. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun VibePlayButton(
    isPlaying: Boolean,
    isLoading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val corner by animateDpAsState(if (isPlaying) size * 0.32f else size / 2, VibeMotion.normal())
    Box(
        modifier
            .size(size)
            .vibeScale(interactions, hovered = 1.07f, pressed = 0.9f)
            .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
            .background(colors.primary)
            .clickable(interactions, ripple(color = colors.onPrimary), role = Role.Button, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand),
        contentAlignment = Alignment.Center,
    ) {
        if (isLoading) {
            LoadingIndicator(Modifier.size(size * 0.62f), color = colors.onPrimary)
        } else {
            AnimatedContent(
                isPlaying,
                transitionSpec = {
                    (scaleIn(VibeMotion.fast(), 0.5f) + fadeIn(VibeMotion.color())) togetherWith
                        (scaleOut(VibeMotion.fast(), 0.5f) + fadeOut(VibeMotion.color()))
                },
            ) { playing ->
                Icon(
                    if (playing) MetrolistIcons.Rounded.Pause else MetrolistIcons.Rounded.PlayArrow,
                    stringResource(if (playing) Res.string.pause else Res.string.play),
                    Modifier.size(size * 0.58f),
                    colors.onPrimary,
                )
            }
        }
    }
}

/** Shuffle, previous, play, next and repeat in one row. */
@Composable
internal fun VibeTransport(
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VibeIconButton(
            MetrolistIcons.Rounded.Shuffle,
            stringResource(Res.string.shuffle),
            { PlayerState.toggleShuffle() },
            size = 36.dp,
            iconSize = 20.dp,
            enabled = enabled,
            active = PlayerState.shuffleEnabled,
        )
        VibeIconButton(
            MetrolistIcons.Rounded.SkipPrevious,
            stringResource(Res.string.previous),
            { PlayerState.skipPrevious() },
            iconSize = 28.dp,
            enabled = enabled && PlayerState.canSkipPrevious,
        )
        VibePlayButton(PlayerState.isPlaying, PlayerState.isPlaybackLoading, { PlayerState.togglePlay() })
        VibeIconButton(
            MetrolistIcons.Rounded.SkipNext,
            stringResource(Res.string.next),
            { PlayerState.skipNext() },
            iconSize = 28.dp,
            enabled = enabled,
        )
        VibeIconButton(
            if (PlayerState.repeatMode == RepeatMode.ONE) MetrolistIcons.Rounded.RepeatOne else MetrolistIcons.Rounded.Repeat,
            stringResource(Res.string.repeat),
            { PlayerState.cycleRepeatMode() },
            size = 36.dp,
            iconSize = 20.dp,
            enabled = enabled,
            active = PlayerState.repeatMode != RepeatMode.OFF,
        )
    }
}

/** Opens the share window, copies the link and shows a check mark for a moment. */
@Composable
internal fun VibeShareButton() {
    var copies by remember { mutableIntStateOf(0) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copies) {
        if (copies == 0) return@LaunchedEffect
        copied = true
        delay(800)
        copied = false
    }
    VibeIconButton(
        if (copied) MetrolistIcons.Default.Check else MetrolistIcons.Outlined.Share,
        stringResource(if (copied) Res.string.link_copied_to_clipboard else Res.string.share),
        { PlayerState.currentTrack?.let { AppState.shareLink(ShareUrls.song(it.id), it.title) { copies++ } } },
        size = 36.dp,
        iconSize = 19.dp,
        enabled = PlayerState.currentTrack != null,
    )
}

/** The heart jumps when a song becomes liked, but not when another song comes. */
@Composable
internal fun VibeLikeButton(
    songId: String?,
    isLiked: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val pop = remember { Animatable(1f) }
    var last by remember { mutableStateOf(songId to isLiked) }
    LaunchedEffect(songId, isLiked) {
        val jumped = last.first == songId && !last.second && isLiked
        last = songId to isLiked
        if (jumped) {
            pop.snapTo(0.6f)
            pop.animateTo(1f, VibeMotion.fast())
        } else {
            pop.snapTo(1f)
        }
    }
    val tint by animateColorAsState(if (isLiked) colors.primary else colors.onSurfaceVariant, VibeMotion.color())
    Box(
        Modifier
            .size(36.dp)
            .vibeScale(interactions, hovered = 1.12f, pressed = 0.85f)
            .clip(RoundedCornerShape(18.dp))
            .clickable(interactions, ripple(), enabled = songId != null, role = Role.Button, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (isLiked) MetrolistIcons.Rounded.Favorite else MetrolistIcons.Rounded.FavoriteBorder,
            stringResource(Res.string.action_like),
            Modifier.size(21.dp).graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            },
            tint,
        )
    }
}
