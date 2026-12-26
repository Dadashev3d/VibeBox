package com.metrolist.android.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.android.LocalMiniPlayerBottomInset
import com.metrolist.android.ui.components.SendTvLogin
import com.metrolist.android.update.AppUpdateManager
import com.metrolist.android.utils.startActivitySafely
import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.go_back
import com.metrolist.shared.generated.resources.menu_history
import com.metrolist.shared.generated.resources.muzyka_account_guest
import com.metrolist.shared.generated.resources.muzyka_account_note
import com.metrolist.shared.generated.resources.muzyka_account_quality
import com.metrolist.shared.generated.resources.muzyka_account_settings
import com.metrolist.shared.generated.resources.muzyka_account_sign_out
import com.metrolist.shared.generated.resources.muzyka_account_signed_in
import com.metrolist.shared.generated.resources.muzyka_account_title
import com.metrolist.shared.generated.resources.muzyka_check_updates
import com.metrolist.shared.generated.resources.muzyka_installed_version
import com.metrolist.shared.generated.resources.muzyka_login_google
import com.metrolist.shared.generated.resources.muzyka_quality_auto
import com.metrolist.shared.generated.resources.muzyka_quality_auto_note
import com.metrolist.shared.generated.resources.muzyka_quality_high
import com.metrolist.shared.generated.resources.muzyka_quality_high_note
import com.metrolist.shared.generated.resources.muzyka_quality_low
import com.metrolist.shared.generated.resources.muzyka_quality_low_note
import com.metrolist.shared.generated.resources.settings_about_title
import com.metrolist.shared.generated.resources.tv_login_menu
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.LocalIsTv
import com.metrolist.shared.ui.components.PopupVisibility
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.tv.tvFocusHighlight
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val Qualities =
    listOf(
        Triple("LOW", Res.string.muzyka_quality_low, Res.string.muzyka_quality_low_note),
        Triple("AUTO", Res.string.muzyka_quality_auto, Res.string.muzyka_quality_auto_note),
        Triple("HIGH", Res.string.muzyka_quality_high, Res.string.muzyka_quality_high_note),
    )

/** Who is signed in and how the music sounds. */
@Composable
fun AccountScreen(
    authManager: AuthManager,
    onNavigateBack: () -> Unit,
    onNavigateToLogin: () -> Unit,
    onNavigateToHistory: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onNavigateToAbout: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = Settings.shared
    val signedIn = authManager.isLoggedIn
    val colors = MaterialTheme.colorScheme
    var sendingToTv by remember { mutableStateOf(false) }
    PopupVisibility(visible = sendingToTv) { SendTvLogin(address = null, onDismiss = { sendingToTv = false }) }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = LocalMiniPlayerBottomInset.current + 24.dp),
    ) {
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onNavigateBack, modifier = Modifier.size(44.dp).tvFocusHighlight(CircleShape)) {
                Icon(MetrolistIcons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.go_back), tint = colors.onSurface)
            }
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(Res.string.muzyka_account_title),
                modifier = Modifier.semantics { heading() },
                color = colors.onSurface,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        Text(
            stringResource(if (signedIn) Res.string.muzyka_account_signed_in else Res.string.muzyka_account_guest),
            modifier = Modifier.padding(top = 14.dp),
            color = colors.onSurfaceVariant,
            fontSize = 16.sp,
            lineHeight = 23.sp,
        )
        Text(
            stringResource(Res.string.muzyka_account_quality),
            modifier = Modifier.padding(top = 26.dp, bottom = 8.dp).semantics { heading() },
            color = colors.onSurface,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Column(Modifier.selectableGroup()) {
            Qualities.forEach { (value, title, note) ->
                // "Best" is the original app's fourth step; it counts as the highest choice here.
                val selected = settings.audioQuality == value || (value == "HIGH" && settings.audioQuality !in setOf("LOW", "AUTO"))
                QualityRow(title, note, selected) { settings.audioQuality = value }
            }
        }
        Button(
            onClick = {
                if (signedIn) {
                    scope.launch {
                        authManager.clearAllCredentials()
                        context.packageManager
                            .getLaunchIntentForPackage(context.packageName)
                            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK) }
                            ?.let(context::startActivitySafely)
                    }
                } else {
                    onNavigateToLogin()
                }
            },
            modifier = Modifier.padding(top = 24.dp).fillMaxWidth().height(50.dp).tvFocusHighlight(CircleShape),
            shape = RoundedCornerShape(25.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.secondaryContainer, contentColor = colors.onSurface),
        ) {
            Text(
                stringResource(if (signedIn) Res.string.muzyka_account_sign_out else Res.string.muzyka_login_google),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            stringResource(Res.string.muzyka_account_note),
            modifier = Modifier.padding(top = 12.dp, bottom = 20.dp),
            color = colors.onSurfaceVariant,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
        if (signedIn && !LocalIsTv.current) LinkRow(stringResource(Res.string.tv_login_menu), onClick = { sendingToTv = true })
        LinkRow(stringResource(Res.string.menu_history), onNavigateToHistory)
        LinkRow(stringResource(Res.string.muzyka_account_settings), onNavigateToSettings)
        LinkRow(
            stringResource(Res.string.muzyka_check_updates),
            onCheckForUpdates,
            note = stringResource(Res.string.muzyka_installed_version, AppUpdateManager.currentVersion),
        )
        LinkRow(stringResource(Res.string.settings_about_title), onNavigateToAbout)
    }
}

@Composable
private fun QualityRow(
    title: StringResource,
    note: StringResource,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 58.dp)
            .padding(horizontal = if (LocalIsTv.current) 14.dp else 0.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        val ring = if (selected) MaterialTheme.colorScheme.primary else Color(0xFF8CA3AA)
        Box(Modifier.size(24.dp).border(if (selected) 7.dp else 2.dp, ring, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(stringResource(note), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        }
    }
}

@Composable
private fun LinkRow(
    label: String,
    onClick: () -> Unit,
    note: String? = null,
) {
    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.outlineVariant).height(1.dp))
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 54.dp)
            .padding(horizontal = if (LocalIsTv.current) 14.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = if (note == null) 0.dp else 10.dp)) {
            Text(label, color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            note?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp) }
        }
        Icon(MetrolistIcons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
