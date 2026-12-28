package com.metrolist.android.ui.screens

import androidx.compose.ui.layout.ContentScale
import org.jetbrains.compose.resources.painterResource
import androidx.compose.foundation.Image
import com.metrolist.shared.ui.components.libraryCover
import com.metrolist.shared.generated.resources.muzyka_offline_songs
import org.jetbrains.compose.resources.pluralStringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.muzyka_home_offline_body
import com.metrolist.shared.generated.resources.muzyka_home_offline_open
import com.metrolist.shared.generated.resources.muzyka_home_offline_title
import com.metrolist.shared.generated.resources.muzyka_home_playlists
import com.metrolist.shared.generated.resources.muzyka_home_recent
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.BuiltinPlaylist
import com.metrolist.shared.model.UserPlaylist
import com.metrolist.shared.model.previewThumbnailUrl
import com.metrolist.shared.settings.displayNames
import com.metrolist.shared.ui.LocalIsTv
import com.metrolist.shared.ui.tv.tvFocusedSong
import com.metrolist.shared.ui.tv.tvRowEnd
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.icons.MetrolistIcons
import org.jetbrains.compose.resources.stringResource

private val SidePadding = 16.dp

@Composable
private fun HomeTitle(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(horizontal = SidePadding).semantics { heading() },
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
    )
}

/** The large card that resumes the last song. */
@Composable
internal fun HomeContinueCard(
    song: SongItem,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .padding(horizontal = SidePadding, vertical = 8.dp)
                .fillMaxWidth()
                .height(if (LocalIsTv.current) 150.dp else 214.dp)
                .clip(RoundedCornerShape(20.dp))
                .tvRowEnd()
                .clickable(onClick = onClick),
    ) {
        AsyncImage(url = song.previewThumbnailUrl, modifier = Modifier.fillMaxSize())
        Row(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Color(0xD10A161B))
                    .padding(start = 16.dp, top = 12.dp, end = 14.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    song.title,
                    color = Color.White,
                    fontSize = 22.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    song.artists.displayNames(),
                    color = Color(0xFFDCE5E4),
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier.size(54.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (isPlaying) MetrolistIcons.Filled.Pause else MetrolistIcons.Filled.PlayArrow,
                    stringResource(if (isPlaying) Res.string.pause else Res.string.play),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}

/** Two columns of songs the person played lately. */
@Composable
internal fun HomeRecentSongs(
    songs: List<SongItem>,
    onClick: (SongItem) -> Unit,
) {
    Column(Modifier.padding(top = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HomeTitle(stringResource(Res.string.muzyka_home_recent))
        Column(Modifier.padding(horizontal = SidePadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            songs.chunked(2).forEach { pair ->
                Row(Modifier.tvRowEnd(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { song ->
                        Row(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 58.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .tvFocusedSong(song)
                                    .clickable { onClick(song) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AsyncImage(url = song.previewThumbnailUrl, modifier = Modifier.size(58.dp))
                            Text(
                                song.title,
                                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                lineHeight = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (pair.size == 1) Box(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun HomeUserPlaylists(
    playlists: List<UserPlaylist>,
    onClick: (UserPlaylist) -> Unit,
) {
    Column(Modifier.padding(top = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HomeTitle(stringResource(Res.string.muzyka_home_playlists))
        LazyRow(
            modifier = Modifier.tvRowEnd(),
            contentPadding = PaddingValues(horizontal = SidePadding),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(playlists, key = { it.id }) { playlist ->
                Column(
                    Modifier.width(148.dp).clickable { onClick(playlist) },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val ownCover = libraryCover(playlist.id)
                    if (ownCover != null) {
                        Image(
                            painterResource(ownCover),
                            contentDescription = null,
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        AsyncImage(
                            url = playlist.thumbnailUrl,
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)),
                        )
                    }
                    Text(
                        BuiltinPlaylist.fromId(playlist.id)?.let { stringResource(it.title) } ?: playlist.name,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    playlist.songCount?.takeIf { it > 0 }?.let { count ->
                        Text(
                            pluralStringResource(Res.plurals.muzyka_offline_songs, count, count),
                            modifier = Modifier.padding(top = 0.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }
    }
}

/** Shown on screens that need the network: what still works and where it is. */
@Composable
internal fun NoInternetMessage(
    onOpenOffline: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(Res.string.muzyka_home_offline_title),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Text(
            stringResource(Res.string.muzyka_home_offline_body),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 16.sp,
        )
        Button(
            onClick = onOpenOffline,
            modifier = Modifier.padding(top = 8.dp).heightIn(min = 50.dp),
            contentPadding = PaddingValues(horizontal = 28.dp),
        ) {
            Text(stringResource(Res.string.muzyka_home_offline_open), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}
