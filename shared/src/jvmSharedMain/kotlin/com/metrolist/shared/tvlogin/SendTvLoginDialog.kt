@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.tvlogin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.connect
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.retry
import com.metrolist.shared.generated.resources.tv_login_address
import com.metrolist.shared.generated.resources.tv_login_address_wrong
import com.metrolist.shared.generated.resources.tv_login_busy
import com.metrolist.shared.generated.resources.tv_login_choose
import com.metrolist.shared.generated.resources.tv_login_connecting
import com.metrolist.shared.generated.resources.tv_login_digits
import com.metrolist.shared.generated.resources.tv_login_menu
import com.metrolist.shared.generated.resources.tv_login_no
import com.metrolist.shared.generated.resources.tv_login_no_answer
import com.metrolist.shared.generated.resources.tv_login_same_digits
import com.metrolist.shared.generated.resources.tv_login_searching
import com.metrolist.shared.generated.resources.tv_login_sender_not_accepted
import com.metrolist.shared.generated.resources.tv_login_sending
import com.metrolist.shared.generated.resources.tv_login_sent
import com.metrolist.shared.generated.resources.tv_login_shares
import com.metrolist.shared.generated.resources.tv_login_sign_in_first
import com.metrolist.shared.generated.resources.tv_login_stopped
import com.metrolist.shared.generated.resources.tv_login_type_digits
import com.metrolist.shared.generated.resources.tv_login_unreachable
import com.metrolist.shared.generated.resources.tv_login_wrong_digits
import com.metrolist.shared.generated.resources.tv_login_yes
import com.metrolist.shared.ui.components.AlertDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val DIGIT_ATTEMPTS = 3

private sealed interface SendStep {
    data object Choose : SendStep

    data class Connect(
        val address: TvLoginAddress,
    ) : SendStep

    data class Confirm(
        val link: TvLoginLink,
    ) : SendStep

    data class Send(
        val link: TvLoginLink,
    ) : SendStep

    data class Finished(
        val message: StringResource,
        val canRetry: Boolean = true,
    ) : SendStep
}

/**
 * Shares the sign-in of this phone or computer with a TV. An [address] comes from the QR code of the TV: the person then
 * has the TV in view and compares the digits. Without it the TV is looked for, and the digits are typed in.
 */
@Composable
fun SendTvLoginDialog(
    address: TvLoginAddress?,
    onDismiss: () -> Unit,
) {
    val credentials = remember { currentTvLoginCredentials() }
    val firstStep =
        when {
            credentials == null -> SendStep.Finished(Res.string.tv_login_sign_in_first, canRetry = false)
            address != null -> SendStep.Connect(address)
            else -> SendStep.Choose
        }
    var step by remember(address) { mutableStateOf(firstStep) }
    var link by remember { mutableStateOf<TvLoginLink?>(null) }
    var attemptsLeft by remember { mutableStateOf(DIGIT_ATTEMPTS) }
    val typedDigits = rememberTextFieldState()
    val typedAddress = rememberTextFieldState()
    val scope = rememberCoroutineScope()

    DisposableEffect(link) {
        val current = link
        onDispose {
            // The dialog may already be gone, and the TV should still learn that nobody will confirm.
            if (current != null) CoroutineScope(Dispatchers.Default).launch { current.decline() }
        }
    }
    LaunchedEffect(step) {
        when (val current = step) {
            is SendStep.Connect -> {
                step =
                    when (val connection = connectToTv(current.address)) {
                        is TvLoginConnection.Ready -> {
                            attemptsLeft = DIGIT_ATTEMPTS
                            typedDigits.clearText()
                            link = connection.link
                            SendStep.Confirm(connection.link)
                        }

                        TvLoginConnection.Busy -> {
                            SendStep.Finished(Res.string.tv_login_busy)
                        }

                        TvLoginConnection.Unreachable -> {
                            SendStep.Finished(Res.string.tv_login_unreachable)
                        }
                    }
            }

            is SendStep.Send -> {
                step =
                    when (current.link.send(checkNotNull(credentials))) {
                        TvLoginResult.SIGNED_IN -> SendStep.Finished(Res.string.tv_login_sent, canRetry = false)
                        TvLoginResult.NOT_ACCEPTED -> SendStep.Finished(Res.string.tv_login_sender_not_accepted)
                        TvLoginResult.NO_ANSWER -> SendStep.Finished(Res.string.tv_login_no_answer)
                    }
            }

            else -> {}
        }
    }

    val current = step
    val parsedAddress = parseTvLoginAddress(typedAddress.text.toString())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.tv_login_menu)) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (current) {
                    SendStep.Choose -> {
                        ChooseTv(onChoose = { step = SendStep.Connect(it.address) })
                        OutlinedTextField(
                            state = typedAddress,
                            label = { Text(stringResource(Res.string.tv_login_address)) },
                            placeholder = { Text("192.168.1.101") },
                            lineLimits = TextFieldLineLimits.SingleLine,
                            isError = typedAddress.text.length >= 7 && parsedAddress == null,
                            supportingText = {
                                if (typedAddress.text.length >= 7 && parsedAddress == null) {
                                    Text(stringResource(Res.string.tv_login_address_wrong))
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    is SendStep.Connect -> {
                        Progress(stringResource(Res.string.tv_login_connecting))
                    }

                    is SendStep.Confirm -> {
                        if (address != null) {
                            Text(stringResource(Res.string.tv_login_same_digits, current.link.tvName))
                            Text(
                                tvLoginCodeForReading(current.link.code),
                                modifier = Modifier.fillMaxWidth(),
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 48.sp,
                                lineHeight = 56.sp,
                                fontWeight = FontWeight.ExtraBold,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            Text(stringResource(Res.string.tv_login_type_digits, current.link.tvName))
                            OutlinedTextField(
                                state = typedDigits,
                                label = { Text(stringResource(Res.string.tv_login_digits)) },
                                lineLimits = TextFieldLineLimits.SingleLine,
                                inputTransformation = InputTransformation.maxLength(7),
                                isError = attemptsLeft < DIGIT_ATTEMPTS,
                                supportingText = {
                                    if (attemptsLeft < DIGIT_ATTEMPTS) {
                                        Text(stringResource(Res.string.tv_login_wrong_digits, attemptsLeft))
                                    }
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Text(
                            stringResource(Res.string.tv_login_shares, credentials?.accountName.orEmpty()),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }

                    is SendStep.Send -> {
                        Progress(stringResource(Res.string.tv_login_sending))
                    }

                    is SendStep.Finished -> {
                        Text(stringResource(current.message))
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                Text(
                    stringResource(
                        when {
                            current is SendStep.Confirm && address != null -> Res.string.tv_login_no
                            current is SendStep.Finished -> Res.string.close
                            else -> Res.string.cancel
                        },
                    ),
                )
            }
        },
        confirmButton = {
            when (current) {
                SendStep.Choose -> {
                    Button(
                        onClick = { parsedAddress?.let { step = SendStep.Connect(it) } },
                        enabled = parsedAddress != null,
                        shapes = ButtonDefaults.shapes(),
                    ) { Text(stringResource(Res.string.connect)) }
                }

                is SendStep.Confirm -> {
                    val digits = typedDigits.text.filter(Char::isDigit).toString()
                    Button(
                        onClick = {
                            if (address != null || digits == current.link.code) {
                                step = SendStep.Send(current.link)
                            } else if (--attemptsLeft == 0) {
                                scope.launch { current.link.decline() }
                                step = SendStep.Finished(Res.string.tv_login_stopped)
                            }
                        },
                        enabled = address != null || digits.length == 6,
                        shapes = ButtonDefaults.shapes(),
                    ) { Text(stringResource(Res.string.tv_login_yes)) }
                }

                is SendStep.Finished -> {
                    if (current.canRetry) {
                        Button(onClick = { step = firstStep }, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.retry)) }
                    }
                }

                else -> {}
            }
        },
    )
}

@Composable
private fun ChooseTv(onChoose: (FoundTv) -> Unit) {
    var tvs by remember { mutableStateOf(emptyList<FoundTv>()) }
    LaunchedEffect(Unit) { runCatching { findTvsWaitingForLogin().collect { tvs = it } } }
    if (tvs.isEmpty()) {
        Progress(stringResource(Res.string.tv_login_searching))
    } else {
        Text(stringResource(Res.string.tv_login_choose))
        tvs.forEach { tv ->
            FilledTonalButton(onClick = { onChoose(tv) }, modifier = Modifier.fillMaxWidth(), shapes = ButtonDefaults.shapes()) {
                Text("${tv.name}, ${tv.address.host}")
            }
        }
    }
}

@Composable
private fun Progress(text: String) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text, Modifier.fillMaxWidth())
        Box { LoadingIndicator() }
    }
}
