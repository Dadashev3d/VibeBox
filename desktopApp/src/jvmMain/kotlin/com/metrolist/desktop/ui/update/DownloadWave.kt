package com.metrolist.desktop.ui.update

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Progress as a sound wave, the same one as in the installer window: finished bars light up, grow and dance.
 * [percent] is null when the end is not known, then a bright crest runs along the wave.
 */
@Composable
internal fun DownloadWave(
    percent: Int?,
    modifier: Modifier = Modifier,
) {
    val lit = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.32f)
    val beat by
        rememberInfiniteTransition().animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(BEAT_MILLIS, easing = LinearEasing)),
        )
    // The percent comes in whole steps. A spring keeps its speed between them, a tween would fall behind on a fast line.
    val filled by animateFloatAsState((percent ?: 0) / 100f, spring(stiffness = Spring.StiffnessLow))
    Canvas(
        modifier.semantics {
            progressBarRangeInfo = percent?.let { ProgressBarRangeInfo(it / 100f, 0f..1f) } ?: ProgressBarRangeInfo.Indeterminate
        },
    ) {
        val bar = 4.dp.toPx()
        val step = 8.dp.toPx()
        val count = ((size.width + step - bar) / step).toInt().coerceAtLeast(2)
        val start = (size.width - (count * step - (step - bar))) / 2
        val turn = beat * 2 * PI.toFloat()
        val head = filled * count
        val crest = beat * (count + 2 * CREST_MARGIN) - CREST_MARGIN
        repeat(count) { i ->
            val glow =
                if (percent == null) {
                    exp(-((i - crest) / CREST_WIDTH).pow(2))
                } else {
                    (head - i).coerceIn(0f, 1f)
                }
            // Bars grow over a few steps behind the head, so the front of the wave is a slope and not a wall.
            val growth = if (percent == null) glow else ((head - i) / RISE_BARS).coerceIn(0f, 1f)
            val dance = 0.82f + 0.16f * sin(2 * turn - i * 0.55f) + 0.08f * sin(3 * turn + i * 1.3f)
            val height = size.height * WAVE_SCALE * barShape(i, count) * (REST_HEIGHT + (dance - REST_HEIGHT) * growth)
            val tall = height.coerceIn(bar, size.height)
            drawRoundRect(
                color = lerp(rest, lit, glow),
                topLeft = Offset(start + i * step, (size.height - tall) / 2),
                size = Size(bar, tall),
                cornerRadius = CornerRadius(bar / 2),
            )
        }
    }
}

/** The outline of the wave, 0..1. The same formula draws the installer (packaging/windows/screens.py). */
private fun barShape(
    index: Int,
    count: Int,
): Float {
    val place = index / (count - 1f)
    val envelope = 0.35f + 0.65f * sin(PI.toFloat() * minOf(1f, place * 1.08f)).coerceAtLeast(0f).pow(0.7f)
    return envelope * (0.55f + 0.45f * abs(sin(index * 1.7f) * cos(index * 0.61f + 0.8f)))
}

private const val BEAT_MILLIS = 2600
// The formula rarely reaches 1, so it is stretched to the plate.
private const val WAVE_SCALE = 1.25f
private const val REST_HEIGHT = 0.5f
private const val RISE_BARS = 6f
private const val CREST_WIDTH = 5f
private const val CREST_MARGIN = 12f
