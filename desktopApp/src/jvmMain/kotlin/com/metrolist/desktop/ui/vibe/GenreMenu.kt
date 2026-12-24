package com.metrolist.desktop.ui.vibe

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuPopupPositionProvider
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.metrolist.desktop.state.content.BrowseState
import com.metrolist.desktop.state.content.SearchState
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.muzyka_genres
import com.metrolist.shared.generated.resources.muzyka_genres_more
import com.metrolist.shared.generated.resources.muzyka_genres_names
import com.metrolist.shared.model.BrowseItem
import com.metrolist.shared.model.HomeSection
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.ui.components.DropdownMenuPopup
import com.metrolist.shared.ui.components.ExpressiveFilterChip
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.state.GlobalYouTubeRepository
import com.metrolist.shared.youtube.logging.YtLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource
import java.text.Collator

/** A genre page of YouTube Music, or a search for playlists when YouTube Music has no page for the style. */
internal data class Genre(
    val title: String,
    val page: BrowseItem? = null,
    val query: String = title,
)

/** YouTube lists moods and genres on one page, and the moods already have their own chips. */
internal fun List<HomeSection>.genrePages(): List<BrowseItem> {
    val lists = filter { section -> section.items.any { it is BrowseItem } }
    val genres = lists.firstOrNull { it.title.trim().lowercase() in setOf("жанры", "genres") } ?: lists.lastOrNull()
    return genres?.items.orEmpty().filterIsInstance<BrowseItem>()
}

/** [names] are "title from YouTube|title to show", because YouTube translates only a part of them. [more] are "title|query". */
internal fun genreList(
    pages: List<BrowseItem>,
    names: List<String>,
    more: List<String>,
): List<Genre> {
    val shown = names.associate { it.substringBefore('|') to it.substringAfter('|') }
    val order = Collator.getInstance()
    return (
        pages.map { Genre(shown[it.title.trim().lowercase()] ?: it.title.trim(), it) } +
            more.map { Genre(it.substringBefore('|'), query = it.substringAfter('|')) }
    ).distinctBy { it.title.lowercase() }.sortedWith { a, b -> order.compare(a.title, b.title) }
}

private var loadedPages by mutableStateOf(emptyList<BrowseItem>())

private suspend fun loadGenrePages() {
    if (loadedPages.isNotEmpty()) return
    try {
        loadedPages =
            withContext(Dispatchers.IO) {
                GlobalYouTubeRepository.instance.getBrowsePageData("FEmusic_moods_and_genres").sections.genrePages()
            }
    } catch (e: CancellationException) {
        throw e
    } catch (error: Exception) {
        YtLogger.w("GenreMenu", "Genres were not loaded type=${error::class.simpleName}")
    }
}

private fun openGenre(genre: Genre) {
    val page = genre.page
    if (page != null) {
        BrowseState.fetchBrowseData(page.id, page.params, genre.title)
    } else {
        SearchState.search(genre.query)
        SearchState.updateSearchFilter(SearchFilter.COMMUNITY_PLAYLIST)
    }
}

/** One chip that opens the list of all genres. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GenreMenuChip() {
    var expanded by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    LaunchedEffect(expanded) { loadGenrePages() }
    val names = stringArrayResource(Res.array.muzyka_genres_names)
    val more = stringArrayResource(Res.array.muzyka_genres_more)
    val genres = remember(loadedPages, names, more) { genreList(loadedPages, names, more) }
    val turn by animateFloatAsState(if (expanded) 180f else 0f)

    Box(Modifier.onGloballyPositioned { anchor = it.boundsInWindow() }) {
        ExpressiveFilterChip(
            selected = expanded,
            onClick = { expanded = !expanded },
            label = {
                Text(stringResource(Res.string.muzyka_genres), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                Icon(
                    MetrolistIcons.Outlined.KeyboardArrowDown,
                    contentDescription = null,
                    modifier = Modifier.padding(start = 4.dp).size(18.dp).rotate(turn),
                )
            },
        )
        val density = LocalDensity.current
        val window = LocalWindowInfo.current.containerSize
        val width = with(density) { (window.width - anchor.left).toDp() } - 32.dp
        val height = with(density) { (window.height - anchor.bottom).toDp() } - 18.dp
        val gap = with(density) { 6.dp.roundToPx() }
        DropdownMenuPopup(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            popupPositionProvider = remember(gap) { BelowChip(gap) },
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MenuDefaults.containerColor,
                shadowElevation = MenuDefaults.ShadowElevation,
            ) {
                GenreColumns(
                    genres = genres,
                    columns = (width / COLUMN_WIDTH).toInt().coerceIn(1, 4),
                    onClick = {
                        expanded = false
                        openGenre(it)
                    },
                    modifier = Modifier.heightIn(max = height.coerceAtLeast(200.dp)),
                )
            }
        }
    }
}

/** The standard position moves a tall list up over the chip itself. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private class BelowChip(
    private val gap: Int,
) : DropdownMenuPopupPositionProvider {
    override val transformOrigin = TransformOrigin(0f, 0f)

    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ) = IntOffset(
        anchorBounds.left.coerceAtMost(windowSize.width - popupContentSize.width).coerceAtLeast(0),
        (anchorBounds.bottom + gap).coerceAtMost(windowSize.height - popupContentSize.height).coerceAtLeast(0),
    )
}

@Composable
private fun GenreColumns(
    genres: List<Genre>,
    columns: Int,
    onClick: (Genre) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rows = ((genres.size + columns - 1) / columns).coerceAtLeast(1)
    Row(modifier.verticalScroll(rememberScrollState()).padding(8.dp)) {
        genres.chunked(rows).forEach { column ->
            Column(Modifier.width(COLUMN_WIDTH)) {
                column.forEach { genre ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) { onClick(genre) }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            genre.title,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private val COLUMN_WIDTH = 176.dp
