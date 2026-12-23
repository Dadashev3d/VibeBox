/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.widget

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.os.Build
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import kotlin.math.roundToInt

/** What was chosen for one widget on the home screen. */
internal data class WidgetStyle(
    /** 0 is solid, 100 leaves only the text and the buttons. */
    val transparency: Int = 0,
    /** Null follows the colors of the app. */
    val color: Color? = null,
) {
    val surfaceAlpha: Float get() = 1f - transparency.coerceIn(0, 100) / 100f
}

/** Every widget keeps its own look under its own number, so two widgets of one kind can differ. */
internal object WidgetStyles {
    private fun preferences(context: Context) = context.getSharedPreferences("widget_styles", Context.MODE_PRIVATE)

    fun of(
        context: Context,
        widgetId: Int,
    ): WidgetStyle {
        val saved = preferences(context).getString(widgetId.toString(), null)?.split(',') ?: return WidgetStyle()
        return WidgetStyle(saved.getOrNull(0)?.toIntOrNull() ?: 0, saved.getOrNull(1)?.toIntOrNull()?.let(::Color))
    }

    fun save(
        context: Context,
        widgetId: Int,
        style: WidgetStyle,
    ) = preferences(context).edit {
        if (style == WidgetStyle()) {
            remove(widgetId.toString())
        } else {
            putString(widgetId.toString(), listOfNotNull(style.transparency, style.color?.toArgb()).joinToString(","))
        }
    }

    /** Forgets widgets that were removed from the home screen. */
    fun keepOnly(
        context: Context,
        widgetIds: Collection<Int>,
    ) {
        val known = widgetIds.mapTo(mutableSetOf(), Int::toString)
        preferences(context).edit { preferences(context).all.keys.filterNot(known::contains).forEach(::remove) }
    }
}

internal fun WidgetColorSchemes.forWidget(
    context: Context,
    widgetId: Int,
): WidgetColorSchemes = styled(WidgetStyles.of(context, widgetId)) { wallpaperIsLight(context) }

internal fun WidgetColorSchemes.styled(
    style: WidgetStyle,
    lightWallpaper: () -> Boolean,
): WidgetColorSchemes {
    if (style == WidgetStyle()) return this
    val alpha = style.surfaceAlpha
    // Through a mostly clear widget the text lies on the wallpaper, so the wallpaper decides if it is dark or light.
    val seeThrough = alpha < SEE_THROUGH
    val color = style.color
    if (color == null) {
        if (!seeThrough) return copy(surfaceAlpha = alpha)
        val scheme = if (lightWallpaper()) lightInk else darkInk
        return WidgetColorSchemes(light = scheme, dark = scheme, surfaceAlpha = alpha)
    }
    val darkText = if (seeThrough) lightWallpaper() else color.luminance() > LIGHT_COLOR
    val scheme = (if (darkText) lightInk else darkInk).tinted(color, if (darkText) DarkText else Color.White)
    return WidgetColorSchemes(light = scheme, dark = scheme, surfaceAlpha = alpha, overlay = color)
}

private fun ColorScheme.tinted(
    color: Color,
    text: Color,
): ColorScheme {
    val plate = lerp(color, text, 0.16f)
    val accentVisible = contrast(primary, color) >= MIN_ACCENT_CONTRAST
    val buttonVisible = contrast(widgetButtonRole(this), color) >= MIN_ACCENT_CONTRAST
    return copy(
        primary = if (accentVisible) primary else text,
        onPrimary = if (accentVisible) onPrimary else color,
        primaryFixed = if (buttonVisible) primaryFixed else text,
        surface = color,
        surfaceContainerLow = color,
        surfaceContainerHighest = plate,
        onSurface = text,
        onSurfaceVariant = lerp(color, text, 0.74f),
        outlineVariant = lerp(color, text, 0.3f),
        primaryContainer = plate,
        onPrimaryContainer = text,
        secondaryContainer = plate,
        onSecondaryContainer = text,
        tertiaryContainer = plate,
        onTertiaryContainer = text,
    )
}

private fun contrast(
    first: Color,
    second: Color,
): Float {
    val a = first.luminance() + 0.05f
    val b = second.luminance() + 0.05f
    return maxOf(a, b) / minOf(a, b)
}

private fun wallpaperIsLight(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return false
    val colors =
        runCatching { WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull() ?: return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0) return true
    return Color(colors.primaryColor.toArgb()).luminance() > LIGHT_WALLPAPER
}

/** The surface under everything else. */
internal fun RemoteViews.setWidgetSurface(
    context: Context,
    viewId: Int,
    schemes: WidgetColorSchemes,
) {
    setWidgetTint(context, viewId, schemes, ::widgetSurfaceRole)
    setInt(viewId, "setImageAlpha", (schemes.surfaceAlpha * 255).roundToInt())
}

/** The spots under single buttons. They clear up together with the surface, but a hint of the button stays. */
internal fun RemoteViews.setWidgetPlateAlpha(
    schemes: WidgetColorSchemes,
    vararg viewIds: Int,
) = viewIds.forEach { setInt(it, "setImageAlpha", (maxOf(schemes.surfaceAlpha, MIN_PLATE_ALPHA) * 255).roundToInt()) }

private val DarkText = Color(0xFF13242B)
private const val SEE_THROUGH = 0.5f
private const val LIGHT_COLOR = 0.36f
private const val LIGHT_WALLPAPER = 0.5f
private const val MIN_ACCENT_CONTRAST = 1.8f
private const val MIN_PLATE_ALPHA = 0.3f
