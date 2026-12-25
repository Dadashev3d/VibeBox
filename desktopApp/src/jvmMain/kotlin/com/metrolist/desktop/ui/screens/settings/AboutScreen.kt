/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.desktop.ui.screens.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.app_name
import com.metrolist.shared.generated.resources.muzyka_about_small_player
import com.metrolist.shared.generated.resources.muzyka_about_small_player_title
import com.metrolist.shared.generated.resources.vibebox_logo
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.screens.AboutFeature
import com.metrolist.shared.ui.screens.AboutScreen
import com.metrolist.shared.utils.OsUtil
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun DesktopAboutScreen(
    colorScheme: ColorScheme,
    onDevtoolsUnlocked: () -> Unit = {},
) {
    AboutScreen(
        logo = painterResource(Res.drawable.vibebox_logo),
        appName = stringResource(Res.string.app_name),
        colorScheme = colorScheme,
        contentPadding = PaddingValues(32.dp),
        deviceFeature =
            AboutFeature(
                MetrolistIcons.Filled.PictureInPicture,
                Res.string.muzyka_about_small_player_title,
                Res.string.muzyka_about_small_player,
            ).takeIf { OsUtil.isWindows },
        onDevtoolsUnlocked = onDevtoolsUnlocked,
    )
}
