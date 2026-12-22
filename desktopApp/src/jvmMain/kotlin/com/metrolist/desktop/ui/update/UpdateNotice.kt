package com.metrolist.desktop.ui.update

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.metrolist.desktop.generated.resources.vibebox_logo
import com.metrolist.desktop.state.app.AppState
import com.metrolist.desktop.state.app.UiState
import com.metrolist.shared.BuildConfig
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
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
                progress = { WavePanel(null) },
            )

        UiState.isDownloadingUpdate -> {
            val progress = UiState.updateProgress
            UpdateWindow(
                title = stringResource(Res.string.update_loading_title, release.version),
                text = stringResource(if (progress == null) Res.string.update_unpacking else Res.string.update_loading_body),
                onDismiss = hide,
                progress = { WavePanel(progress) },
                quiet = true,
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

/** The wave on its own plate, like the lower part of the installer window. */
@Composable
private fun WavePanel(percent: Int?) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DownloadWave(percent, Modifier.weight(1f).height(56.dp))
            if (percent != null) {
                Text(
                    text = "$percent%",
                    modifier = Modifier.width(76.dp),
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    style =
                        MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                )
            }
        }
    }
}

/** [quiet]: the main button is not the point of this window, so it is not bright. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpdateWindow(
    title: String,
    text: String,
    onDismiss: () -> Unit,
    progress: (@Composable () -> Unit)? = null,
    quiet: Boolean = false,
    confirm: Pair<String, () -> Unit>? = null,
    dismiss: Pair<String, () -> Unit>? = null,
) {
    BasicAlertDialog(onDismissRequest = onDismiss, modifier = Modifier.width(520.dp)) {
        Surface(shape = RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(Res.drawable.vibebox_logo),
                        contentDescription = null,
                        modifier = Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                progress?.invoke()
                if (confirm != null || dismiss != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        dismiss?.let { (label, action) -> TextButton(onClick = action) { Text(label) } }
                        confirm?.let { (label, action) ->
                            if (quiet) {
                                FilledTonalButton(onClick = action) { Text(label) }
                            } else {
                                Button(onClick = action) { Text(label) }
                            }
                        }
                    }
                }
            }
        }
    }
}
