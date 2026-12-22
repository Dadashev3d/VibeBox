package com.metrolist.desktop.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.desktop.generated.resources.Res
import com.metrolist.desktop.generated.resources.update_apply
import com.metrolist.desktop.generated.resources.update_body
import com.metrolist.desktop.generated.resources.update_cancel
import com.metrolist.desktop.generated.resources.update_close
import com.metrolist.desktop.generated.resources.update_closing
import com.metrolist.desktop.generated.resources.update_error_title
import com.metrolist.desktop.generated.resources.update_get
import com.metrolist.desktop.generated.resources.update_hide
import com.metrolist.desktop.generated.resources.update_later
import com.metrolist.desktop.generated.resources.update_loading_body
import com.metrolist.desktop.generated.resources.update_loading_title
import com.metrolist.desktop.generated.resources.update_ready_body
import com.metrolist.desktop.generated.resources.update_ready_title
import com.metrolist.desktop.generated.resources.update_retry
import com.metrolist.desktop.generated.resources.update_title
import com.metrolist.desktop.generated.resources.update_unpacking
import com.metrolist.desktop.state.app.AppState
import com.metrolist.desktop.state.app.UiState
import com.metrolist.shared.BuildConfig
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.hours

/** Looks for a new version at the start and every hour, and tells about it. Must be inside the app theme. */
@Composable
internal fun UpdateNotice() {
    LaunchedEffect(Unit) {
        AppState.finishPreviousUpdate()
        while (true) {
            if (Settings.shared.checkForUpdates) AppState.checkForUpdates(notify = true)
            delay(1.hours)
        }
    }
    UpdateDialog()
}

/** One window for the whole way: the offer, the download, the restart, or what went wrong. */
@Composable
internal fun UpdateDialog() {
    val release = UiState.updateNotice ?: return
    val hide = { UiState.updateNotice = null }
    val error = UiState.updateDownloadError
    when {
        UiState.updateManagerStarted ->
            UpdateWindow(
                title = stringResource(Res.string.update_ready_title, release.version),
                text = stringResource(Res.string.update_closing),
                onDismiss = {},
            )

        UiState.isDownloadingUpdate -> {
            val progress = UiState.updateProgress
            UpdateWindow(
                title = stringResource(Res.string.update_loading_title, release.version),
                text = stringResource(Res.string.update_loading_body),
                onDismiss = hide,
                progress = {
                    if (progress == null) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(Res.string.update_unpacking))
                    } else {
                        LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                        Text("$progress%")
                    }
                },
                confirm = stringResource(Res.string.update_hide) to hide,
                dismiss =
                    stringResource(Res.string.update_cancel) to {
                        hide()
                        AppState.cancelUpdateDownload()
                    },
            )
        }

        error != null ->
            UpdateWindow(
                title = stringResource(Res.string.update_error_title),
                text = error,
                onDismiss = hide,
                confirm = stringResource(Res.string.update_retry) to AppState::installUpdate,
                dismiss = stringResource(Res.string.update_close) to hide,
            )

        UiState.updateReadyKey == release.updateKey ->
            UpdateWindow(
                title = stringResource(Res.string.update_ready_title, release.version),
                text = stringResource(Res.string.update_ready_body),
                onDismiss = hide,
                confirm = stringResource(Res.string.update_apply) to AppState::applyUpdate,
                dismiss = stringResource(Res.string.update_later) to hide,
            )

        else ->
            UpdateWindow(
                title = stringResource(Res.string.update_title, release.version),
                text =
                    stringResource(
                        Res.string.update_body,
                        BuildConfig.APP_VERSION,
                        (release.windowsFile?.size ?: 0L) / (1024 * 1024),
                    ),
                onDismiss = hide,
                confirm = stringResource(Res.string.update_get) to AppState::installUpdate,
                dismiss = stringResource(Res.string.update_later) to hide,
            )
    }
}

@Composable
private fun UpdateWindow(
    title: String,
    text: String,
    onDismiss: () -> Unit,
    progress: (@Composable () -> Unit)? = null,
    confirm: Pair<String, () -> Unit>? = null,
    dismiss: Pair<String, () -> Unit>? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text)
                progress?.invoke()
            }
        },
        confirmButton = { confirm?.let { (label, action) -> TextButton(onClick = action) { Text(label) } } },
        dismissButton = dismiss?.let { (label, action) -> { TextButton(onClick = action) { Text(label) } } },
    )
}
