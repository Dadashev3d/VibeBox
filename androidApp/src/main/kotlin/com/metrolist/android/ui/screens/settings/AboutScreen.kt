/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.ui.screens.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.metrolist.android.BuildConfig
import com.metrolist.android.LocalMiniPlayerBottomInset
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.app_name
import com.metrolist.shared.generated.resources.muzyka_about_widget
import com.metrolist.shared.generated.resources.muzyka_about_widget_title
import com.metrolist.shared.generated.resources.vibebox_logo
import com.metrolist.shared.ui.LocalIsTv
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.screens.AboutFeature
import com.metrolist.shared.ui.screens.AboutScreen
import com.metrolist.shared.ui.settings.LocalSettingsPageHasTopBar
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun AndroidAboutScreen(
    onNavigateBack: () -> Unit,
    onDevtoolsUnlocked: () -> Unit = {},
) {
    val miniPlayerInset = LocalMiniPlayerBottomInset.current

    AboutScreen(
        logo = painterResource(Res.drawable.vibebox_logo),
        appName = stringResource(Res.string.app_name),
        version = BuildConfig.VERSION_NAME,
        isDebug = BuildConfig.DEBUG,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 24.dp),
        bottomInset = miniPlayerInset,
        deviceFeature =
            AboutFeature(
                MetrolistIcons.Filled.PictureInPicture,
                Res.string.muzyka_about_widget_title,
                Res.string.muzyka_about_widget,
            ).takeUnless { LocalIsTv.current },
        onNavigateBack = onNavigateBack.takeUnless { LocalSettingsPageHasTopBar.current },
        onDevtoolsUnlocked = onDevtoolsUnlocked,
    )
}
