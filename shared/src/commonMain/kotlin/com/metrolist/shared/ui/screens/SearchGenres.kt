package com.metrolist.shared.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.muzyka_genre_calm
import com.metrolist.shared.generated.resources.muzyka_genre_electronic
import com.metrolist.shared.generated.resources.muzyka_genre_guitar
import com.metrolist.shared.generated.resources.muzyka_genre_jazz
import com.metrolist.shared.generated.resources.muzyka_genre_night
import com.metrolist.shared.generated.resources.muzyka_genre_piano
import com.metrolist.shared.generated.resources.muzyka_genre_road
import com.metrolist.shared.generated.resources.muzyka_genre_rock
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * A card on the search tab. [categories] are the names YouTube Music gives the same mood in Russian and English.
 * Without one the card searches for its own name.
 */
enum class SearchGenre(
    val title: StringResource,
    val photo: DrawableResource,
    val categories: Set<String>,
) {
    ROCK(Res.string.muzyka_genre_rock, Res.drawable.muzyka_genre_rock, setOf("рок", "rock")),
    ELECTRONIC(
        Res.string.muzyka_genre_electronic,
        Res.drawable.muzyka_genre_electronic,
        setOf("танцы и электроника", "танцевальная и электронная", "dance & electronic", "dance and electronic"),
    ),
    CALM(Res.string.muzyka_genre_calm, Res.drawable.muzyka_genre_calm, setOf("отдых", "chill")),
    ROAD(Res.string.muzyka_genre_road, Res.drawable.muzyka_genre_road, setOf("в дороге", "commute")),
    PIANO(Res.string.muzyka_genre_piano, Res.drawable.muzyka_genre_piano, emptySet()),
    GUITAR(Res.string.muzyka_genre_guitar, Res.drawable.muzyka_genre_guitar, emptySet()),
    JAZZ(Res.string.muzyka_genre_jazz, Res.drawable.muzyka_genre_jazz, setOf("джаз", "jazz")),
    NIGHT(Res.string.muzyka_genre_night, Res.drawable.muzyka_genre_night, setOf("сон", "sleep")),
}

/** Opens a genre from the search tab. Null hides the cards. */
val LocalSearchGenreClick = compositionLocalOf<((SearchGenre) -> Unit)?> { null }

@Composable
internal fun SearchGenreGrid(onClick: (SearchGenre) -> Unit) {
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SearchGenre.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { genre ->
                    Column(
                        Modifier
                            .weight(1f)
                            .height(118.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable(role = Role.Button) { onClick(genre) },
                    ) {
                        Image(
                            painterResource(genre.photo),
                            contentDescription = null,
                            modifier = Modifier.fillMaxWidth().height(76.dp),
                            contentScale = ContentScale.Crop,
                        )
                        Box(Modifier.weight(1f).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                            Text(
                                stringResource(genre.title),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
