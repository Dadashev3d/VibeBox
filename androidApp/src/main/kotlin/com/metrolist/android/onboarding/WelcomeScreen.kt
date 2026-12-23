package com.metrolist.android.onboarding

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.android.R
import com.metrolist.android.extensions.findActivity
import com.metrolist.android.locale.AppLocale
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.muzyka_login_body
import com.metrolist.shared.generated.resources.muzyka_login_google
import com.metrolist.shared.generated.resources.muzyka_login_skip
import com.metrolist.shared.generated.resources.muzyka_login_title
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.tv.tvFocusHighlight
import org.jetbrains.compose.resources.stringResource

/** Language names stay in their own language so anyone can find theirs. */
private val languages = listOf("ru" to "Русский", "en" to "English")

/** The only first-run screen. Crash reports stay off. */
@Composable
internal fun WelcomeScreen(onComplete: (OnboardingDestination) -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Image(
            painter = painterResource(R.drawable.muzyka_vinyl),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        Column(
            modifier =
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .padding(start = 24.dp, top = 28.dp, end = 24.dp, bottom = 20.dp)
                    .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LanguageSwitch()
            Text(
                stringResource(Res.string.muzyka_login_title),
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 34.sp,
                lineHeight = 39.sp,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                stringResource(Res.string.muzyka_login_body),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 16.sp,
                lineHeight = 23.sp,
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = { onComplete(OnboardingDestination.LOGIN) },
                modifier = Modifier.fillMaxWidth().height(54.dp).tvFocusHighlight(CircleShape),
            ) {
                Text(stringResource(Res.string.muzyka_login_google), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(
                onClick = { onComplete(OnboardingDestination.HOME) },
                modifier = Modifier.fillMaxWidth().height(50.dp).tvFocusHighlight(CircleShape),
            ) {
                Text(
                    stringResource(Res.string.muzyka_login_skip),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun LanguageSwitch() {
    val context = LocalContext.current
    val current = if (LocalConfiguration.current.locales[0].language == "ru") "ru" else "en"
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        languages.forEachIndexed { index, (tag, name) ->
            SegmentedButton(
                modifier = Modifier.tvFocusHighlight(SegmentedButtonDefaults.itemShape(index, languages.size)),
                selected = tag == current,
                onClick = {
                    if (tag != current) {
                        Settings.shared.appLanguage = tag
                        AppLocale.applySelection(context, tag)
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) context.findActivity()?.recreate()
                    }
                },
                shape = SegmentedButtonDefaults.itemShape(index, languages.size),
            ) {
                Text(name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
