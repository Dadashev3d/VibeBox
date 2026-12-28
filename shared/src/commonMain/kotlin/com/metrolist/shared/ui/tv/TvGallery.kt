package com.metrolist.shared.ui.tv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.ui.LocalIsTv

/**
 * Horizontal shelf for the remote control. Pagers and carousels snap to their own pages and can stay where they are
 * when focus moves back to a page before the first visible one, so on a TV every shelf is a plain row.
 */
@Composable
fun TvGallery(
    count: Int,
    itemWidth: Dp,
    itemSpacing: Dp,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    key: ((Int) -> Any)? = null,
    stayAtEnd: Boolean = true,
    content: @Composable (Int) -> Unit,
) {
    TvRow(itemSpacing, contentPadding, modifier, stayAtEnd) {
        items(count, key) { index -> Box(Modifier.width(itemWidth)) { content(index) } }
    }
}

/** Right on the last item stays there. Otherwise the focus jumps to whatever is further right on the page, such as the top corner. */
@Composable
fun Modifier.tvRowEnd(): Modifier =
    if (LocalIsTv.current) {
        focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Right) cancelFocusChange() } }.focusGroup()
    } else {
        this
    }

@Composable
fun TvRow(
    itemSpacing: Dp,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    stayAtEnd: Boolean = true,
    content: LazyListScope.() -> Unit,
) {
    TvShelfScroll(contentPadding.calculateStartPadding(LocalLayoutDirection.current)) {
        LazyRow(
            modifier = if (stayAtEnd) modifier.tvRowEnd() else modifier.focusGroup(),
            contentPadding = contentPadding,
            horizontalArrangement = Arrangement.spacedBy(itemSpacing),
            content = content,
        )
    }
}

/** Keeps the focused item of a horizontal shelf fully on screen, aligned to the shelf's start when it has to move. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvShelfScroll(
    startPadding: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val inset = with(LocalDensity.current) { startPadding.toPx() }
    val spec =
        remember(inset) {
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(
                    offset: Float,
                    size: Float,
                    containerSize: Float,
                ): Float = tvShelfScrollDistance(offset, size, containerSize, inset)
            }
        }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/** Distance to scroll so that an item at [offset] is fully visible between the shelf's [inset]s; zero when it already is. */
internal fun tvShelfScrollDistance(
    offset: Float,
    size: Float,
    containerSize: Float,
    inset: Float,
): Float {
    val startsInside = offset >= inset - 1f
    val endsInside = offset + size <= containerSize - inset + 1f
    return if (startsInside && endsInside) 0f else offset - inset
}
