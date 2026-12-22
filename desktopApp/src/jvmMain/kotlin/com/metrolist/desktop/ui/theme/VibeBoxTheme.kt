package com.metrolist.desktop.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.metrolist.desktop.generated.resources.Res
import com.metrolist.desktop.generated.resources.onest
import org.jetbrains.compose.resources.Font

/** Fixed palette of the approved design: night teal surfaces and one amber accent. */
object VibeBoxColors {
    val Background = Color(0xFF0E1C22)
    val Card = Color(0xFF182B33)
    val CardHigh = Color(0xFF223941)
    val Text = Color(0xFFF2F6F5)
    val TextMuted = Color(0xFFBACACE)
    val TextDim = Color(0xFFA9BCC2)
    val Amber = Color(0xFFFFC24B)
    val OnAmber = Color(0xFF1B1402)
}

val VibeBoxColorScheme: ColorScheme =
    darkColorScheme(
        primary = VibeBoxColors.Amber,
        onPrimary = VibeBoxColors.OnAmber,
        primaryContainer = Color(0xFF4A3A14),
        onPrimaryContainer = Color(0xFFFFE3AC),
        inversePrimary = VibeBoxColors.Amber,
        secondary = Color(0xFFC3D3D7),
        onSecondary = VibeBoxColors.Background,
        secondaryContainer = VibeBoxColors.CardHigh,
        onSecondaryContainer = VibeBoxColors.Text,
        tertiary = Color(0xFF9FD0CF),
        onTertiary = Color(0xFF0B2A2B),
        tertiaryContainer = Color(0xFF24474A),
        onTertiaryContainer = Color(0xFFD5EEED),
        background = VibeBoxColors.Background,
        onBackground = VibeBoxColors.Text,
        surface = VibeBoxColors.Background,
        onSurface = VibeBoxColors.Text,
        surfaceVariant = VibeBoxColors.CardHigh,
        onSurfaceVariant = VibeBoxColors.TextMuted,
        surfaceTint = VibeBoxColors.Amber,
        inverseSurface = Color(0xFF2B454E),
        inverseOnSurface = VibeBoxColors.Text,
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
        surfaceContainer = VibeBoxColors.Card,
        surfaceContainerHigh = Color(0xFF1D323A),
        surfaceContainerHighest = VibeBoxColors.CardHigh,
        // Without these Material falls back to its own purple and pink.
        primaryFixed = VibeBoxColors.Amber,
        primaryFixedDim = Color(0xFFE0A83A),
        onPrimaryFixed = VibeBoxColors.OnAmber,
        onPrimaryFixedVariant = Color(0xFF3A2C08),
        secondaryFixed = VibeBoxColors.CardHigh,
        secondaryFixedDim = VibeBoxColors.CardHigh,
        onSecondaryFixed = VibeBoxColors.Text,
        onSecondaryFixedVariant = VibeBoxColors.TextMuted,
        tertiaryFixed = VibeBoxColors.CardHigh,
        tertiaryFixedDim = VibeBoxColors.CardHigh,
        onTertiaryFixed = VibeBoxColors.Text,
        onTertiaryFixedVariant = VibeBoxColors.Text,
    )

@Composable
fun onestFontFamily(): FontFamily {
    val fonts =
        listOf(400, 500, 600, 700, 800).map { weight ->
            Font(
                resource = Res.font.onest,
                weight = FontWeight(weight),
                variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
            )
        }
    return remember(fonts) { FontFamily(fonts) }
}
