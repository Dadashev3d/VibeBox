@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.ui.components

import com.metrolist.shared.generated.resources.muzyka_download_all_progress
import com.metrolist.shared.generated.resources.muzyka_download_all
import com.metrolist.shared.generated.resources.muzyka_row_downloaded
import com.metrolist.shared.generated.resources.muzyka_play
import com.metrolist.shared.model.SongItem
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.tv.tvFocusHighlight
import org.jetbrains.compose.resources.stringResource

/** "Listen" and "Download all" under the cover. The second one shows the progress and removes a finished copy. */
@Composable
fun PlaylistHeaderActions(
    onPlayAll: () -> Unit,
    showPlayback: Boolean,
    songs: List<SongItem>,
    onDownloadAll: (() -> Unit)? = null,
    onRemovedAll: () -> Unit = {},
) {
    if (!showPlayback) return
    val control = LocalSongDownloadControl.current
    val downloadedIds = LocalDownloadedSongIds.current
    val storable = remember(songs) { songs.filter { !it.isLocal && !it.isUnavailable }.distinctBy { it.id } }
    val saved = remember(storable, downloadedIds) { storable.count { it.id in downloadedIds } }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HeaderPill(
            label = stringResource(Res.string.muzyka_play),
            icon = MetrolistIcons.Filled.PlayArrow,
            filled = true,
            onClick = onPlayAll,
            modifier = Modifier.weight(1f),
        )
        if (control != null && storable.isNotEmpty()) {
            val pending = control.pendingCount(storable)
            val complete = saved == storable.size
            HeaderPill(
                label =
                    when {
                        complete -> stringResource(Res.string.muzyka_row_downloaded)
                        pending > 0 -> stringResource(Res.string.muzyka_download_all_progress, saved, storable.size)
                        else -> stringResource(Res.string.muzyka_download_all)
                    },
                icon = if (complete) MuzykaIcons.Saved else MuzykaIcons.Save.takeIf { pending == 0 },
                filled = false,
                onClick = {
                    when {
                        complete -> control.removeAll(storable, onRemovedAll)
                        pending > 0 -> control.cancelAll(storable)
                        onDownloadAll != null -> onDownloadAll()
                        else -> control.downloadAll(storable)
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun HeaderPill(
    label: String,
    icon: ImageVector?,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        modifier = modifier.height(50.dp).tvFocusHighlight(CircleShape),
        shape = CircleShape,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = if (filled) colors.primary else colors.secondaryContainer,
                contentColor = if (filled) colors.onPrimary else colors.onSurface,
            ),
        contentPadding = PaddingValues(horizontal = 10.dp),
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun HeaderPlaybackButtons(
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    playLabel: String,
    shuffleLabel: String,
    buttonHeight: Dp,
    modifier: Modifier = Modifier,
    playFirst: Boolean = false,
    tonalShuffle: Boolean = false,
    enabled: Boolean = true,
) {
    val labels = if (playFirst) listOf(playLabel, shuffleLabel) else listOf(shuffleLabel, playLabel)
    val icons =
        if (playFirst) {
            listOf(
                MetrolistIcons.Default.PlayArrow,
                MetrolistIcons.Rounded.Shuffle,
            )
        } else {
            listOf(MetrolistIcons.Rounded.Shuffle, MetrolistIcons.Default.PlayArrow)
        }
    val callbacks = if (playFirst) listOf(onPlayAll, onShuffle) else listOf(onShuffle, onPlayAll)
    ButtonGroup(
        overflowIndicator = { ButtonGroupDefaults.OverflowIndicator(it) },
        modifier = modifier,
        expandedRatio = 1f,
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        labels.forEachIndexed { index, label ->
            customItem(
                buttonGroupContent = {
                    val interactionSource = remember { MutableInteractionSource() }
                    val shapes =
                        if (index == 0) {
                            ButtonGroupDefaults.connectedLeadingButtonShapes()
                        } else {
                            ButtonGroupDefaults.connectedTrailingButtonShapes()
                        }.withStaticCorners()
                    val buttonModifier =
                        Modifier
                            .weight(1f)
                            .animateWidth(interactionSource, 12.dp)
                            .height(buttonHeight)
                            .tvFocusHighlight(shapes.shape)
                    val buttonShapes = ButtonDefaults.shapes(shape = shapes.shape, pressedShape = shapes.pressedShape)
                    val content: @Composable RowScope.() -> Unit = {
                        Icon(icons[index], null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(label, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                    if (tonalShuffle && index == if (playFirst) 1 else 0) {
                        FilledTonalButton(
                            onClick = callbacks[index],
                            enabled = enabled,
                            interactionSource = interactionSource,
                            modifier = buttonModifier,
                            shapes = buttonShapes,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            content = content,
                        )
                    } else {
                        Button(
                            onClick = callbacks[index],
                            enabled = enabled,
                            interactionSource = interactionSource,
                            modifier = buttonModifier,
                            shapes = buttonShapes,
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            content = content,
                        )
                    }
                },
                menuContent = {
                    DropdownMenuItem(text = { Text(label) }, onClick = callbacks[index], enabled = enabled)
                },
            )
        }
    }
}
