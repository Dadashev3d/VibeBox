package com.metrolist.shared.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.muzyka_row_cancel
import com.metrolist.shared.generated.resources.muzyka_row_download
import com.metrolist.shared.generated.resources.muzyka_row_downloaded
import com.metrolist.shared.model.SongItem
import org.jetbrains.compose.resources.stringResource

/** What the song rows need to show and change the offline copy of a song. Provided by each app. */
@Immutable
interface SongDownloadControl {
    /** When set, a downloaded song shows a trash can with this label instead of the check mark. */
    val trashLabel: String? get() = null

    /** Download progress from 0 to 1 while the song is queued or downloading, otherwise null. */
    @Composable
    fun progress(songId: String): Float?

    /** How many of [songs] are queued or downloading now. */
    @Composable
    fun pendingCount(songs: List<SongItem>): Int

    fun download(song: SongItem)

    fun downloadAll(songs: List<SongItem>)

    fun cancelAll(songs: List<SongItem>)

    /** Asks before removing the stored copies of all [songs]. */
    fun removeAll(
        songs: List<SongItem>,
        onRemoved: () -> Unit = {},
    )

    fun cancel(song: SongItem)

    /** Asks before removing the stored copy. */
    fun remove(song: SongItem)

    /** True when there is no internet and the song has no copy on the phone. */
    @Composable
    fun blockedOffline(songId: String): Boolean

    fun showBlockedOffline()
}

val LocalSongDownloadControl = compositionLocalOf<SongDownloadControl?> { null }

private fun strokeIcon(
    name: String,
    vararg paths: String,
): ImageVector =
    ImageVector
        .Builder(name, 24.dp, 24.dp, 24f, 24f)
        .apply {
            paths.forEach {
                addPath(
                    pathData = addPathNodes(it),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 2.1f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

object MuzykaIcons {
    val Save by lazy { strokeIcon("MuzykaSave", "M12 4v11M7.5 11l4.5 4.500 4.500-4.500M5 20h14") }
    val Saved by lazy { strokeIcon("MuzykaSaved", "M2.500 12a9.500 9.500 0 1 0 19 0a9.500 9.500 0 1 0 -19 0", "M8 12.300l2.800 2.800L16 9.600") }
    val Trash by lazy {
        strokeIcon("MuzykaTrash", "M4 7h16", "M9 7V4.500h6V7", "M6 7l1 13h10l1-13", "M10 11v5.500", "M14 11v5.500")
    }
}

/** Arrow, percent or check mark at the end of a song row. */
@Composable
fun SongDownloadButton(
    song: SongItem,
    isDownloaded: Boolean,
    modifier: Modifier = Modifier,
) {
    val control = LocalSongDownloadControl.current ?: return
    if (song.isLocal || song.isUnavailable) return
    val downloaded = isDownloaded || song.id in LocalDownloadedSongIds.current
    val progress = if (downloaded) null else control.progress(song.id)
    val cancelLabel = stringResource(Res.string.muzyka_row_cancel)
    Box(
        modifier =
            modifier
                .size(width = 42.dp, height = 46.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = cancelLabel.takeIf { progress != null }) {
                    when {
                        downloaded -> control.remove(song)
                        progress != null -> control.cancel(song)
                        else -> control.download(song)
                    }
                },
        contentAlignment = Alignment.Center,
    ) {
        when {
            downloaded -> {
                val trashLabel = control.trashLabel
                Icon(
                    imageVector = if (trashLabel == null) MuzykaIcons.Saved else MuzykaIcons.Trash,
                    contentDescription = trashLabel ?: stringResource(Res.string.muzyka_row_downloaded),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }

            progress != null -> {
                Text(
                    text = "${(progress * 100).toInt()}%",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }

            else -> {
                Icon(MuzykaIcons.Save, stringResource(Res.string.muzyka_row_download), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The amber line around a cover while the song is being saved. */
@Composable
fun Modifier.downloadOutline(songId: String): Modifier {
    val progress = LocalSongDownloadControl.current?.progress(songId) ?: return this
    return outlineProgress(
        progress = { progress },
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.outlineVariant,
        cornerRadius = 9.dp,
        gap = 1.dp,
    )
}

/**
 * Draws [progress] along the outline of the content, starting at the top middle and running clockwise.
 * The line lies [gap] outside the content, so the caller leaves that much space around it.
 */
fun Modifier.outlineProgress(
    progress: () -> Float?,
    color: Color,
    trackColor: Color,
    cornerRadius: Dp,
    strokeWidth: Dp = 3.dp,
    gap: Dp = 3.dp,
): Modifier {
    val path = Path()
    val segment = Path()
    val measure = PathMeasure()
    var measuredSize = Size.Unspecified
    return drawWithContent {
        drawContent()
        val value = progress() ?: return@drawWithContent
        val stroke = strokeWidth.toPx()
        val out = gap.toPx() + stroke / 2
        val radius = cornerRadius.toPx() + out
        if (measuredSize != size) {
            measuredSize = size
            val left = -out
            val top = -out
            val right = size.width + out
            val bottom = size.height + out
            val middle = size.width / 2
            path.reset()
            path.moveTo(middle, top)
            path.lineTo(right - radius, top)
            path.arcTo(Rect(Offset(right - 2 * radius, top), Size(2 * radius, 2 * radius)), -90f, 90f, false)
            path.lineTo(right, bottom - radius)
            path.arcTo(Rect(Offset(right - 2 * radius, bottom - 2 * radius), Size(2 * radius, 2 * radius)), 0f, 90f, false)
            path.lineTo(left + radius, bottom)
            path.arcTo(Rect(Offset(left, bottom - 2 * radius), Size(2 * radius, 2 * radius)), 90f, 90f, false)
            path.lineTo(left, top + radius)
            path.arcTo(Rect(Offset(left, top), Size(2 * radius, 2 * radius)), 180f, 90f, false)
            path.close()
            measure.setPath(path, false)
        }
        drawPath(path, trackColor, style = Stroke(stroke))
        val part = value.coerceIn(0f, 1f)
        if (part > 0f) {
            segment.reset()
            measure.getSegment(0f, measure.length * part, segment, true)
            drawPath(segment, color, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}
