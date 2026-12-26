@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.tvlogin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.tv_login_compare_body
import com.metrolist.shared.generated.resources.tv_login_compare_title
import com.metrolist.shared.generated.resources.tv_login_declined
import com.metrolist.shared.generated.resources.tv_login_done
import com.metrolist.shared.generated.resources.tv_login_expired_body
import com.metrolist.shared.generated.resources.tv_login_expired_title
import com.metrolist.shared.generated.resources.tv_login_interrupted
import com.metrolist.shared.generated.resources.tv_login_manual
import com.metrolist.shared.generated.resources.tv_login_menu
import com.metrolist.shared.generated.resources.tv_login_need
import com.metrolist.shared.generated.resources.tv_login_new_code
import com.metrolist.shared.generated.resources.tv_login_no_camera
import com.metrolist.shared.generated.resources.tv_login_no_network_body
import com.metrolist.shared.generated.resources.tv_login_no_network_title
import com.metrolist.shared.generated.resources.tv_login_not_accepted
import com.metrolist.shared.generated.resources.tv_login_page_body
import com.metrolist.shared.generated.resources.tv_login_page_button
import com.metrolist.shared.generated.resources.tv_login_page_hint
import com.metrolist.shared.generated.resources.tv_login_page_title
import com.metrolist.shared.generated.resources.tv_login_signing_in
import com.metrolist.shared.generated.resources.tv_login_signing_in_as
import com.metrolist.shared.generated.resources.tv_login_step_compare
import com.metrolist.shared.generated.resources.tv_login_step_open
import com.metrolist.shared.generated.resources.tv_login_step_scan
import com.metrolist.shared.generated.resources.tv_login_title
import com.metrolist.shared.ui.tv.RequestTvFocus
import com.metrolist.shared.ui.tv.tvFocusHighlight
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.milliseconds

/** Signs a TV in from a phone or a computer. [onManualSignIn] leads to the Google page for those who have neither. */
@Composable
fun TvLoginScreen(
    onManualSignIn: () -> Unit,
    onSignedIn: () -> Unit,
    modifier: Modifier = Modifier,
    signIn: suspend (TvLoginCredentials) -> Boolean = ::signInWithTvLogin,
) {
    val pageText =
        TvLoginPageText(
            title = stringResource(Res.string.tv_login_page_title),
            body = stringResource(Res.string.tv_login_page_body),
            button = stringResource(Res.string.tv_login_page_button),
            hint = stringResource(Res.string.tv_login_page_hint),
        )
    var attempt by remember { mutableIntStateOf(0) }
    val currentSignIn by rememberUpdatedState(signIn)
    val currentOnSignedIn by rememberUpdatedState(onSignedIn)
    val receiver = remember(attempt, pageText.title) { TvLoginReceiver(pageText, signIn = { currentSignIn(it) }) }
    val state by receiver.state.collectAsState()
    LaunchedEffect(receiver) { receiver.run() }
    LaunchedEffect(state is TvLoginState.Done) {
        if (state is TvLoginState.Done) {
            delay(1_200.milliseconds)
            currentOnSignedIn()
        }
    }
    TvLoginContent(state, onNewCode = { attempt++ }, onManualSignIn = onManualSignIn, modifier = modifier)
}

@Composable
internal fun TvLoginContent(
    state: TvLoginState,
    onNewCode: () -> Unit,
    onManualSignIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            is TvLoginState.Waiting -> {
                Waiting(state, onNewCode, onManualSignIn)
            }

            is TvLoginState.Comparing -> {
                Message(
                    title = stringResource(Res.string.tv_login_compare_title),
                    body = stringResource(Res.string.tv_login_compare_body, state.deviceName),
                ) {
                    Text(
                        tvLoginCodeForReading(state.code),
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 84.sp,
                        lineHeight = 92.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }
            }

            is TvLoginState.SigningIn -> {
                Message(
                    title =
                        if (state.accountName.isBlank()) {
                            stringResource(Res.string.tv_login_signing_in)
                        } else {
                            stringResource(Res.string.tv_login_signing_in_as, state.accountName)
                        },
                ) { LoadingIndicator() }
            }

            is TvLoginState.Done -> {
                Message(title = stringResource(Res.string.tv_login_done), body = state.accountName)
            }

            TvLoginState.Expired -> {
                Message(
                    title = stringResource(Res.string.tv_login_expired_title),
                    body = stringResource(Res.string.tv_login_expired_body),
                ) { Actions(onNewCode, onManualSignIn) }
            }

            TvLoginState.NoNetwork -> {
                Message(
                    title = stringResource(Res.string.tv_login_no_network_title),
                    body = stringResource(Res.string.tv_login_no_network_body),
                )
            }

            TvLoginState.Starting -> {
                LoadingIndicator()
            }
        }
    }
}

@Composable
private fun Waiting(
    state: TvLoginState.Waiting,
    onNewCode: () -> Unit,
    onManualSignIn: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.CenterVertically) {
        QrImage(tvLoginPageUrl(state.address), Modifier.size(250.dp))
        Column(Modifier.widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                stringResource(Res.string.tv_login_title),
                modifier = Modifier.semantics { heading() },
                color = colors.onSurface,
                fontSize = 28.sp,
                lineHeight = 34.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            state.lastAttempt?.let { failure ->
                Text(
                    stringResource(
                        when (failure) {
                            TvLoginFailure.DECLINED -> Res.string.tv_login_declined
                            TvLoginFailure.INTERRUPTED -> Res.string.tv_login_interrupted
                            TvLoginFailure.NOT_ACCEPTED -> Res.string.tv_login_not_accepted
                        },
                    ),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.errorContainer)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    color = colors.onErrorContainer,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                )
            }
            listOf(
                stringResource(Res.string.tv_login_step_scan),
                stringResource(Res.string.tv_login_step_open, stringResource(Res.string.tv_login_page_button)),
                stringResource(Res.string.tv_login_step_compare),
            ).forEachIndexed { index, step ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "${index + 1}",
                        modifier = Modifier.width(14.dp),
                        color = colors.primary,
                        fontSize = 18.sp,
                        lineHeight = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(step, color = colors.onSurface, fontSize = 18.sp, lineHeight = 24.sp)
                }
            }
            // After a failed attempt its reason takes this place, so that everything still fits above the player.
            listOfNotNull(
                stringResource(Res.string.tv_login_need).takeIf { state.lastAttempt == null },
                stringResource(Res.string.tv_login_no_camera, stringResource(Res.string.tv_login_menu), state.address.toString()),
            ).forEach { Text(it, color = colors.onSurfaceVariant, fontSize = 14.sp, lineHeight = 19.sp) }
            Actions(onNewCode, onManualSignIn)
        }
    }
}

@Composable
private fun Actions(
    onNewCode: () -> Unit,
    onManualSignIn: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    RequestTvFocus(focusRequester)
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
            onClick = onNewCode,
            modifier = Modifier.focusRequester(focusRequester).tvFocusHighlight(CircleShape),
            shapes = ButtonDefaults.shapes(),
        ) { Text(stringResource(Res.string.tv_login_new_code)) }
        OutlinedButton(
            onClick = onManualSignIn,
            modifier = Modifier.tvFocusHighlight(CircleShape),
            shapes = ButtonDefaults.shapes(),
        ) { Text(stringResource(Res.string.tv_login_manual)) }
    }
}

@Composable
private fun Message(
    title: String,
    body: String = "",
    content: @Composable () -> Unit = {},
) {
    Column(
        Modifier.widthIn(max = 640.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Text(
            title,
            modifier = Modifier.semantics { heading() },
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 30.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
        )
        if (body.isNotBlank()) {
            Text(
                body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 18.sp,
                lineHeight = 25.sp,
                textAlign = TextAlign.Center,
            )
        }
        content()
    }
}

/** Always dark on white: many cameras do not read a light code on a dark background. */
@Composable
internal fun QrImage(
    text: String,
    modifier: Modifier = Modifier,
) {
    val code = remember(text) { QrCode.encode(text) }
    Canvas(modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).semantics { contentDescription = text }) {
        val quietZone = 4
        val module = (size.minDimension / (code.size + quietZone * 2)).toInt().coerceAtLeast(1).toFloat()
        val start = ((size.minDimension - module * code.size) / 2).toInt().toFloat()
        for (y in 0 until code.size) {
            for (x in 0 until code.size) {
                if (code.isDark(x, y)) drawRect(Color.Black, Offset(start + x * module, start + y * module), Size(module, module))
            }
        }
    }
}
