package com.metrolist.shared.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.lyrics
import com.metrolist.shared.generated.resources.muzyka_player_queue
import com.metrolist.shared.generated.resources.muzyka_row_download
import com.metrolist.shared.generated.resources.muzyka_row_downloaded
import com.metrolist.shared.generated.resources.next
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.previous
import com.metrolist.shared.generated.resources.repeat
import com.metrolist.shared.generated.resources.shuffle
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.components.LocalDownloadedSongIds
import com.metrolist.shared.ui.components.LocalSongDownloadControl
import com.metrolist.shared.ui.components.MuzykaIcons
import com.metrolist.shared.ui.components.episodeLongPress
import com.metrolist.shared.ui.icons.MetrolistIcons
import org.jetbrains.compose.resources.stringResource

private val PlayerInk = Color(0xFFF2F6F5)
private val PlayerInkDark = Color(0xFF0E1C22)
private val PlayerPanel = Color.Black.copy(alpha = 0.28f)

@Composable
private fun PlayerIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    size: Dp,
    iconSize: Dp,
    active: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = label,
            modifier = Modifier.size(iconSize),
            tint = if (active) MaterialTheme.colorScheme.primary else PlayerInk.copy(alpha = if (enabled) 1f else 0.4f),
        )
    }
}

/** Shuffle, back, play, forward, repeat. */
@Composable
internal fun MuzykaPlayerControls(
    isPlaying: Boolean,
    isLoading: Boolean,
    isShuffleOn: Boolean,
    repeatMode: Int,
    onToggleShuffle: () -> Unit,
    onPrevious: () -> Unit,
    onLongPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onLongNext: () -> Unit,
    onToggleRepeat: () -> Unit,
    playPauseFocusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val playLabel = stringResource(if (isPlaying) Res.string.pause else Res.string.play)
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 74.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerIcon(MetrolistIcons.Rounded.Shuffle, stringResource(Res.string.shuffle), onToggleShuffle, 48.dp, 24.dp, active = isShuffleOn)
        PlayerIcon(
            MetrolistIcons.Rounded.SkipPrevious,
            stringResource(Res.string.previous),
            onPrevious,
            56.dp,
            38.dp,
            // Holding winds the song back, in a podcast it goes to the previous episode.
            modifier = Modifier.episodeLongPress(enabled = true, forward = false, action = onLongPrevious),
        )
        Box(
            Modifier
                .size(74.dp)
                .clip(CircleShape)
                .background(PlayerInk)
                .focusRequester(playPauseFocusRequester)
                .clickable(onClickLabel = playLabel, role = Role.Button, onClick = onTogglePlay),
            contentAlignment = Alignment.Center,
        ) {
            if (isLoading) {
                CircularProgressIndicator(Modifier.size(30.dp), color = PlayerInkDark, strokeWidth = 3.dp)
            } else {
                Icon(
                    if (isPlaying) MetrolistIcons.Rounded.Pause else MetrolistIcons.Rounded.PlayArrow,
                    playLabel,
                    modifier = Modifier.size(38.dp),
                    tint = PlayerInkDark,
                )
            }
        }
        PlayerIcon(
            MetrolistIcons.Rounded.SkipNext,
            stringResource(Res.string.next),
            onNext,
            56.dp,
            38.dp,
            modifier = Modifier.episodeLongPress(enabled = true, forward = true, action = onLongNext),
        )
        PlayerIcon(
            if (repeatMode == 1) MetrolistIcons.Rounded.RepeatOne else MetrolistIcons.Rounded.Repeat,
            stringResource(Res.string.repeat),
            onToggleRepeat,
            48.dp,
            24.dp,
            active = repeatMode != 0,
        )
    }
}

@Composable
private fun RowScope.PanelButton(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    tint: Color = PlayerInk,
) {
    Row(
        Modifier
            .weight(1f)
            .height(50.dp)
            .clip(RoundedCornerShape(25.dp))
            .background(PlayerPanel)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
        Spacer(Modifier.width(8.dp))
        Text(text, color = PlayerInk, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Download, queue and lyrics at the bottom of the player. */
@Composable
internal fun MuzykaPlayerBottomBar(
    song: SongItem?,
    isLyricsVisible: Boolean,
    onToggleLyrics: () -> Unit,
    onOpenQueue: () -> Unit,
    bottomPadding: Dp,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, top = 12.dp, end = 24.dp, bottom = bottomPadding + 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val control = LocalSongDownloadControl.current
        if (song != null && control != null && !song.isLocal) {
            val downloaded = song.id in LocalDownloadedSongIds.current
            val progress = if (downloaded) null else control.progress(song.id)
            PanelButton(
                icon = if (downloaded) MuzykaIcons.Saved else MuzykaIcons.Save,
                text =
                    when {
                        downloaded -> stringResource(Res.string.muzyka_row_downloaded)
                        progress != null -> "${(progress * 100).toInt()}%"
                        else -> stringResource(Res.string.muzyka_row_download)
                    },
                tint = if (downloaded || progress != null) MaterialTheme.colorScheme.primary else PlayerInk,
                onClick = {
                    when {
                        downloaded -> control.remove(song)
                        progress != null -> control.cancel(song)
                        else -> control.download(song)
                    }
                },
            )
        }
        PanelButton(
            icon = MetrolistIcons.AutoMirrored.Rounded.QueueMusic,
            text = stringResource(Res.string.muzyka_player_queue),
            onClick = onOpenQueue,
        )
        Box(
            Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(25.dp))
                .background(if (isLyricsVisible) PlayerInk else PlayerPanel)
                .clickable(role = Role.Button, onClick = onToggleLyrics),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                MetrolistIcons.Default.Lyrics,
                stringResource(Res.string.lyrics),
                Modifier.size(22.dp),
                tint = if (isLyricsVisible) PlayerInkDark else PlayerInk,
            )
        }
    }
}
