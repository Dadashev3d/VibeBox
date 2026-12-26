package com.metrolist.android.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.metrolist.android.deviceconnect.AndroidDeviceConnect
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.tv_login_lan_denied
import com.metrolist.shared.generated.resources.tv_login_menu
import com.metrolist.shared.tvlogin.SendTvLoginDialog
import com.metrolist.shared.tvlogin.TvLoginAddress
import com.metrolist.shared.ui.components.AlertDialog
import org.jetbrains.compose.resources.stringResource

/** Shares the sign-in of this phone with a TV; newer Android versions first ask about access to the home network. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SendTvLogin(
    address: TvLoginAddress?,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(AndroidDeviceConnect.canUseLocalNetwork(context)) }
    var denied by remember { mutableStateOf(false) }
    val request =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            allowed = granted
            denied = !granted
        }
    LaunchedEffect(Unit) {
        if (!allowed) AndroidDeviceConnect.requiredLocalNetworkPermission()?.let(request::launch)
    }
    if (allowed) {
        SendTvLoginDialog(address = address, onDismiss = onDismiss)
    } else if (denied) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(Res.string.tv_login_menu)) },
            text = { Text(stringResource(Res.string.tv_login_lan_denied)) },
            confirmButton = {
                TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.close)) }
            },
        )
    }
}
