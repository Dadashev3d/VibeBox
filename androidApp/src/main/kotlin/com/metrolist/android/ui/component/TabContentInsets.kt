package com.metrolist.android.ui.component

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.exclude
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val TabTopBarHeight = 64.dp

/** True while a strip above the screens already stands under the status bar. */
val LocalTopInsetUsed = compositionLocalOf { false }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun tabContentTopPadding(): Dp =
    if (LocalTopInsetUsed.current) {
        TabTopBarHeight
    } else {
        TopAppBarDefaults.windowInsets
            .exclude(WindowInsets.captionBar)
            .asPaddingValues()
            .calculateTopPadding() + TabTopBarHeight
    }
