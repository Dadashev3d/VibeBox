package com.metrolist.shared.ui.tv

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.ui.LocalIsTv
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The song in the remote control's frame. The player finds its stream before OK is pressed. */
object TvFocusedSong {
    private val focused = MutableStateFlow<SongItem?>(null)
    val song: StateFlow<SongItem?> = focused.asStateFlow()

    internal fun changed(
        item: SongItem,
        isFocused: Boolean,
    ) {
        if (isFocused) focused.value = item else focused.compareAndSet(item, null)
    }
}

/** Belongs before the clickable modifier of a song. */
@Composable
fun Modifier.tvFocusedSong(item: YTItem): Modifier =
    if (LocalIsTv.current && item is SongItem) onFocusChanged { TvFocusedSong.changed(item, it.isFocused) } else this
