package com.metrolist.android.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.metrolist.android.R

/** Fixed palette of the approved design: night teal surfaces and one amber accent. */
object MuzykaColors {
    val Background = Color(0xFF0E1C22)
    val Card = Color(0xFF182B33)
    val CardHigh = Color(0xFF223941)
    val Text = Color(0xFFF2F6F5)
    val TextMuted = Color(0xFFBACACE)
    val TextDim = Color(0xFFA9BCC2)
    val Amber = Color(0xFFFFC24B)
    val OnAmber = Color(0xFF1B1402)
}

val MuzykaColorScheme: ColorScheme =
    darkColorScheme(
        primary = MuzykaColors.Amber,
        onPrimary = MuzykaColors.OnAmber,
        primaryContainer = Color(0xFF4A3A14),
        onPrimaryContainer = Color(0xFFFFE3AC),
        inversePrimary = Color(0xFF7A4F00),
        secondary = Color(0xFFC3D3D7),
        onSecondary = MuzykaColors.Background,
        secondaryContainer = MuzykaColors.CardHigh,
        onSecondaryContainer = MuzykaColors.Text,
        tertiary = Color(0xFF9FD0CF),
        onTertiary = Color(0xFF0B2A2B),
        tertiaryContainer = Color(0xFF24474A),
        onTertiaryContainer = Color(0xFFD5EEED),
        background = MuzykaColors.Background,
        onBackground = MuzykaColors.Text,
        surface = MuzykaColors.Background,
        onSurface = MuzykaColors.Text,
        surfaceVariant = MuzykaColors.CardHigh,
        onSurfaceVariant = MuzykaColors.TextMuted,
        surfaceTint = MuzykaColors.Amber,
        inverseSurface = MuzykaColors.Text,
        inverseOnSurface = MuzykaColors.Background,
        error = Color(0xFFFFB4A8),
        onError = Color(0xFF5F140C),
        errorContainer = Color(0xFF7E2A1F),
        onErrorContainer = Color(0xFFFFDAD4),
        outline = Color(0xFF6E868F),
        outlineVariant = Color(0xFF2F4750),
        scrim = Color.Black,
        surfaceBright = Color(0xFF2B454E),
        surfaceDim = Color(0xFF0A161B),
        surfaceContainerLowest = Color(0xFF0A161B),
        surfaceContainerLow = Color(0xFF13242B),
        surfaceContainer = MuzykaColors.Card,
        surfaceContainerHigh = Color(0xFF1D323A),
        surfaceContainerHighest = MuzykaColors.CardHigh,
        // Without these Material falls back to its own purple and pink.
        primaryFixed = MuzykaColors.Amber,
        primaryFixedDim = Color(0xFFE0A83A),
        onPrimaryFixed = MuzykaColors.OnAmber,
        onPrimaryFixedVariant = Color(0xFF3A2C08),
        secondaryFixed = MuzykaColors.CardHigh,
        secondaryFixedDim = MuzykaColors.CardHigh,
        onSecondaryFixed = MuzykaColors.Text,
        onSecondaryFixedVariant = MuzykaColors.TextMuted,
        tertiaryFixed = MuzykaColors.CardHigh,
        tertiaryFixedDim = MuzykaColors.CardHigh,
        onTertiaryFixed = MuzykaColors.Text,
        onTertiaryFixedVariant = MuzykaColors.Text,
    )

@OptIn(ExperimentalTextApi::class)
val OnestFontFamily: FontFamily =
    FontFamily(
        listOf(400, 500, 600, 700, 800).map { weight ->
            Font(
                resId = R.font.onest,
                weight = FontWeight(weight),
                variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
            )
        },
    )
