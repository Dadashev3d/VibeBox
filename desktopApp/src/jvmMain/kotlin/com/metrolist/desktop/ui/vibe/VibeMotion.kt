package com.metrolist.desktop.ui.vibe

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.pow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** The springs of the approved design: size and place overshoot a little, color never does. */
internal object VibeMotion {
    fun <T> fast() = spring<T>(dampingRatio = 0.6f, stiffness = 800f)

    fun <T> normal() = spring<T>(dampingRatio = 0.8f, stiffness = 380f)

    fun <T> color() = spring<T>(dampingRatio = 1f, stiffness = 1600f)
}

/** Grows a little under the pointer and sinks when pressed. The state is read while drawing, so nothing recomposes. */
@Composable
internal fun Modifier.vibeScale(
    interactions: InteractionSource,
    hovered: Float = 1.06f,
    pressed: Float = 0.92f,
): Modifier {
    val isHovered by interactions.collectIsHoveredAsState()
    val isPressed by interactions.collectIsPressedAsState()
    val scale =
        animateFloatAsState(
            when {
                isPressed -> pressed
                isHovered -> hovered
                else -> 1f
            },
            VibeMotion.fast(),
        )
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** A cover color made dark enough for white text on it. */
internal fun Color.asBackdrop(): Color {
    val light = luminance()
    if (light <= MAX_BACKDROP_LUMINANCE) return this
    return lerp(Color.Black, this, (MAX_BACKDROP_LUMINANCE / light).pow(1f / 2.2f))
}

private const val MAX_BACKDROP_LUMINANCE = 0.09f

/** Focus that came from the keyboard: after a mouse click the item must not stay lit. */
@Composable
internal fun InteractionSource.collectIsKeyboardFocused(): Boolean {
    val focused by collectIsFocusedAsState()
    return focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard
}

/** A round icon button without its own background until the pointer comes. */
@Composable
internal fun VibeIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconSize: Dp = 22.dp,
    enabled: Boolean = true,
    active: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    val isFocused = interactions.collectIsKeyboardFocused()
    val tint by animateColorAsState(
        when {
            !enabled -> colors.onSurface.copy(alpha = 0.32f)
            active -> colors.primary
            isHovered -> colors.onSurface
            else -> colors.onSurfaceVariant
        },
        VibeMotion.color(),
    )
    val background by animateColorAsState(
        when {
            !enabled -> Color.Transparent
            isFocused -> colors.onSurface.copy(alpha = 0.18f)
            isHovered -> colors.onSurface.copy(alpha = 0.10f)
            else -> Color.Transparent
        },
        VibeMotion.color(),
    )
    Box(
        modifier
            .size(size)
            .vibeScale(interactions)
            .clip(CircleShape)
            .background(background)
            .clickable(interactions, ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, Modifier.size(iconSize), tint)
        if (active) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .graphicsLayer { translationY = -4.dp.toPx() }
                    .size(4.dp)
                    .background(colors.primary, CircleShape),
            )
        }
    }
}

private const val SINK = 0.03f
private val MaxSink = 8.dp

/** Default feedback of every clickable row and card: the usual ripple, and the item sinks under the pointer. */
internal class VibeIndication(
    private val ripple: IndicationNodeFactory,
) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource, ripple)

    override fun equals(other: Any?): Boolean = other is VibeIndication && other.ripple == ripple

    override fun hashCode(): Int = ripple.hashCode()

    private class Node(
        private val interactions: InteractionSource,
        ripple: IndicationNodeFactory,
    ) : DelegatingNode(),
        LayoutModifierNode {
        private val scale = Animatable(1f)

        init {
            delegate(ripple.create(interactions))
        }

        override fun onAttach() {
            coroutineScope.launch {
                val presses = mutableSetOf<PressInteraction.Press>()
                interactions.interactions.collectLatest { interaction ->
                    when (interaction) {
                        is PressInteraction.Press -> presses += interaction
                        is PressInteraction.Release -> presses -= interaction.press
                        is PressInteraction.Cancel -> presses -= interaction.press
                        else -> Unit
                    }
                    val target = if (presses.isEmpty()) 1f else 1f - SINK
                    if (scale.targetValue != target || scale.value != target) scale.animateTo(target, VibeMotion.fast())
                }
            }
        }

        override fun MeasureScope.measure(
            measurable: Measurable,
            constraints: Constraints,
        ): MeasureResult {
            val placeable = measurable.measure(constraints)
            return layout(placeable.width, placeable.height) {
                // A wide row sinks by the same few pixels as a small card.
                val limit = (MaxSink.toPx() / (placeable.width * SINK)).coerceAtMost(1f)
                placeable.placeWithLayer(0, 0) {
                    val shown = 1f - (1f - scale.value) * limit
                    scaleX = shown
                    scaleY = shown
                }
            }
        }
    }
}
