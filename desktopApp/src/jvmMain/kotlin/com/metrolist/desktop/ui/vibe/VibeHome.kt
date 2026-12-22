package com.metrolist.desktop.ui.vibe

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.PointerMatcher
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.onClick
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.desktop.generated.resources.greeting_day
import com.metrolist.desktop.generated.resources.greeting_evening
import com.metrolist.desktop.generated.resources.greeting_morning
import com.metrolist.desktop.generated.resources.greeting_night
import com.metrolist.desktop.ui.components.AsyncImage
import com.metrolist.desktop.ui.components.rememberArtworkTint
import com.metrolist.desktop.ui.theme.VibeBoxColors
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.muzyka_home_continue
import com.metrolist.shared.generated.resources.muzyka_home_recent
import com.metrolist.shared.generated.resources.now_playing
import com.metrolist.shared.model.SongItem
import java.time.LocalTime
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import com.metrolist.desktop.generated.resources.Res as VibeBoxRes

private val appeared = mutableSetOf<Int>()

/** The first time a block comes up it rises and grows, each next one a little later. */
@Composable
internal fun Modifier.vibeAppear(order: Int): Modifier {
    // Only once per run: coming back to the page or scrolling must not replay it.
    val progress = remember { Animatable(if (order in appeared) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!appeared.add(order)) return@LaunchedEffect
        delay(order * 70L)
        progress.animateTo(1f, spring(0.8f, 200f))
    }
    return graphicsLayer {
        val shown = progress.value
        alpha = shown.coerceIn(0f, 1f)
        translationY = (1f - shown) * 24.dp.toPx()
        val scale = 0.96f + 0.04f * shown
        scaleX = scale
        scaleY = scale
    }
}

@Composable
internal fun VibeGreeting(modifier: Modifier = Modifier) {
    val text =
        when (LocalTime.now().hour) {
            in 5..11 -> VibeBoxRes.string.greeting_morning
            in 12..17 -> VibeBoxRes.string.greeting_day
            in 18..22 -> VibeBoxRes.string.greeting_evening
            else -> VibeBoxRes.string.greeting_night
        }
    Text(
        stringResource(text),
        modifier.semantics { heading() },
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.6).sp,
        fontWeight = FontWeight.ExtraBold,
    )
}

/** The large block that resumes the last song. Its color comes from the cover. */
@Composable
internal fun VibeContinueCard(
    song: SongItem,
    isPlaying: Boolean,
    isLoading: Boolean,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val accent = if (colors.surface.luminance() < 0.5f) colors.primary else colors.inversePrimary
    val tint by animateColorAsState(rememberArtworkTint(song.thumbnail.orEmpty()).asBackdrop(), tween(600))
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val lift = animateFloatAsState(if (hovered) 1f else 0f, VibeMotion.fast())
    val shape = RoundedCornerShape(24.dp)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val roomy = maxWidth >= 640.dp
        val cover = if (roomy) 176.dp else 128.dp
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .drawBehind {
                    drawRect(lerp(VibeBoxColors.Card, tint, 0.45f))
                    drawRect(
                        Brush.radialGradient(
                            listOf(tint, tint.copy(alpha = 0f)),
                            center = Offset(size.width * 0.1f, size.height * 0.2f),
                            radius = size.width * (0.62f + 0.06f * lift.value),
                        ),
                    )
                    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, VibeBoxColors.Background.copy(alpha = 0.35f))))
                }.clickable(interactions, ripple(), onClick = onOpen)
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                url = song.thumbnail.orEmpty(),
                modifier =
                    Modifier
                        .graphicsLayer {
                            val scale = 1f + 0.03f * lift.value
                            scaleX = scale
                            scaleY = scale
                            rotationZ = -1.2f * lift.value
                        }.shadow(18.dp, RoundedCornerShape(16.dp))
                        .size(cover),
                shape = RoundedCornerShape(16.dp),
            )
            Column(Modifier.weight(1f).padding(start = 24.dp, end = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isPlaying) {
                        VibeEqualizer(accent, Modifier.padding(end = 10.dp).size(20.dp, 16.dp))
                    }
                    Text(
                        stringResource(if (isPlaying) Res.string.now_playing else Res.string.muzyka_home_continue),
                        color = accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    song.title,
                    color = Color.White,
                    fontSize = if (roomy) 32.sp else 24.sp,
                    lineHeight = if (roomy) 38.sp else 30.sp,
                    letterSpacing = (-0.6).sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    song.artists.joinToString { it.name },
                    color = Color(0xFFDCE5E4),
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            VibePlayButton(isPlaying, isLoading, onToggle, Modifier.padding(end = 12.dp), size = if (roomy) 68.dp else 56.dp)
        }
    }
}

/** Songs played lately, as many columns as fit. */
@Composable
internal fun VibeRecentSongs(
    songs: List<SongItem>,
    onClick: (SongItem) -> Unit,
    onMenu: (SongItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            stringResource(Res.string.muzyka_home_recent),
            Modifier.semantics { heading() },
            color = colors.onSurface,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        BoxWithConstraints {
            val columns = (maxWidth / 250.dp).toInt().coerceIn(2, 4)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                songs.take(columns * 2).chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { song -> RecentSong(song, { onClick(song) }, { onMenu(song) }, Modifier.weight(1f)) }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentSong(
    song: SongItem,
    onClick: () -> Unit,
    onMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val fill by animateColorAsState(
        if (hovered) colors.surfaceContainerHigh else colors.surfaceContainer,
        VibeMotion.color(),
    )
    Row(
        modifier
            .height(64.dp)
            .vibeScale(interactions, hovered = 1.02f, pressed = 0.97f)
            .clip(RoundedCornerShape(14.dp))
            .background(fill)
            .onClick(matcher = PointerMatcher.mouse(PointerButton.Secondary), onClick = onMenu)
            .combinedClickable(interactions, ripple(), onLongClick = onMenu, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(song.thumbnail.orEmpty(), Modifier.size(64.dp), shape = RoundedCornerShape(14.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                song.title,
                color = colors.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                song.artists.joinToString { it.name },
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Four small bars that move only while music plays. */
@Composable
internal fun VibeEqualizer(
    color: Color,
    modifier: Modifier = Modifier,
) {
    val phase =
        rememberInfiniteTransition().animateFloat(
            0f,
            1f,
            infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        )
    Box(
        modifier.drawBehind {
            val bar = size.width / 7f
            repeat(4) { index ->
                val wave = sin((phase.value * (1 + index % 2) + index * 0.23f) * 2f * PI.toFloat())
                val height = size.height * (0.6f + 0.4f * wave)
                drawRoundRect(color, Offset(index * bar * 2f, size.height - height), Size(bar, height), CornerRadius(bar / 2f))
            }
        },
    )
}
