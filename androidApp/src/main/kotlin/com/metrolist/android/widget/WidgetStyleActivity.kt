/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color.HSVToColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.metrolist.android.R
import com.metrolist.android.ui.theme.MetrolistTheme
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.muzyka_widget_color
import com.metrolist.shared.generated.resources.muzyka_widget_color_app
import com.metrolist.shared.generated.resources.muzyka_widget_color_brightness
import com.metrolist.shared.generated.resources.muzyka_widget_color_hue
import com.metrolist.shared.generated.resources.muzyka_widget_color_number
import com.metrolist.shared.generated.resources.muzyka_widget_done
import com.metrolist.shared.generated.resources.muzyka_widget_none
import com.metrolist.shared.generated.resources.muzyka_widget_reset
import com.metrolist.shared.generated.resources.muzyka_widget_song
import com.metrolist.shared.generated.resources.muzyka_widget_artist
import com.metrolist.shared.generated.resources.muzyka_widget_transparency
import com.metrolist.shared.generated.resources.muzyka_widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject
import kotlin.math.roundToInt

/** The look of one widget. The home screen opens it for a widget, the settings of the app open it with the list of all. */
class WidgetStyleActivity : ComponentActivity() {
    private val widgetManager: MetrolistWidgetManager by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val asked = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (asked != AppWidgetManager.INVALID_APPWIDGET_ID) {
            // Going back must not cancel a widget that is being added.
            setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, asked))
        }
        val widgets = placedWidgets()
        if (asked == AppWidgetManager.INVALID_APPWIDGET_ID) WidgetStyles.keepOnly(this, widgets.map { it.first })
        setContent {
            MetrolistTheme(darkTheme = true, dynamicColor = false) {
                var selected by rememberSaveable { mutableIntStateOf(asked) }
                val fromList = asked == AppWidgetManager.INVALID_APPWIDGET_ID
                val leave = { if (fromList) selected = AppWidgetManager.INVALID_APPWIDGET_ID else finish() }
                BackHandler(enabled = fromList && selected != AppWidgetManager.INVALID_APPWIDGET_ID) { leave() }
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .safeDrawingPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                        if (selected == AppWidgetManager.INVALID_APPWIDGET_ID) {
                            WidgetList(widgets) { selected = it }
                        } else {
                            val title = widgets.firstOrNull { it.first == selected }?.second ?: stringResource(Res.string.muzyka_widgets)
                            StyleEditor(selected, title, ::refreshWidgets, leave)
                        }
                    }
                }
            }
        }
    }

    private fun refreshWidgets() {
        lifecycleScope.launch { widgetManager.refreshWidgetsTheme() }
    }

    override fun onStop() {
        super.onStop()
        // The last change may still wait for its turn when the screen goes away.
        get<CoroutineScope>().launch { widgetManager.refreshWidgetsTheme() }
    }

    private fun placedWidgets(): List<Pair<Int, String>> {
        val manager = AppWidgetManager.getInstance(this) ?: return emptyList()
        return manager.installedProviders
            .filter { it.provider.packageName == packageName }
            .flatMap { info ->
                val label = info.loadLabel(packageManager)
                manager.getAppWidgetIds(ComponentName(this, info.provider.className)).map { it to label }
            }
    }
}

@Composable
private fun WidgetList(
    widgets: List<Pair<Int, String>>,
    onOpen: (Int) -> Unit,
) {
    Title(stringResource(Res.string.muzyka_widgets))
    if (widgets.isEmpty()) {
        Text(stringResource(Res.string.muzyka_widget_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        widgets.forEach { (id, label) ->
            val style = remember(id) { WidgetStyles.of(context, id) }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable(role = Role.Button) { onOpen(id) }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
                Box(
                    Modifier
                        .size(28.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        .clip(CircleShape)
                        .background((style.color ?: MaterialTheme.colorScheme.surfaceContainerLow).copy(alpha = style.surfaceAlpha)),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StyleEditor(
    widgetId: Int,
    title: String,
    onChanged: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    var style by remember(widgetId) { mutableStateOf(WidgetStyles.of(context, widgetId)) }
    val saved = remember(widgetId) { style }
    val own = remember(widgetId) { style.color?.takeIf { it !in swatches }?.toHsv() }
    var hue by remember(widgetId) { mutableFloatStateOf(own?.get(0) ?: 200f) }
    var brightness by remember(widgetId) { mutableFloatStateOf(own?.get(2) ?: 0.55f) }
    LaunchedEffect(style) {
        WidgetStyles.save(context, widgetId, style)
        if (style == saved) return@LaunchedEffect
        // The widget on the home screen follows the slider without being redrawn at every step of it.
        delay(REFRESH_DELAY_MS)
        onChanged()
    }
    Title(title)
    Preview(style)
    Spacer(Modifier.height(24.dp))
    Label("${stringResource(Res.string.muzyka_widget_transparency)}: ${style.transparency}%")
    val transparencyLabel = stringResource(Res.string.muzyka_widget_transparency)
    Slider(
        value = style.transparency.toFloat(),
        onValueChange = { style = style.copy(transparency = it.roundToInt()) },
        valueRange = 0f..100f,
        modifier = Modifier.semantics { contentDescription = transparencyLabel },
    )
    Spacer(Modifier.height(16.dp))
    Label(stringResource(Res.string.muzyka_widget_color))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Swatch(null, style.color == null, stringResource(Res.string.muzyka_widget_color_app)) { style = style.copy(color = null) }
        swatches.forEachIndexed { index, color ->
            Swatch(color, style.color == color, stringResource(Res.string.muzyka_widget_color_number, index + 1)) {
                style = style.copy(color = color)
            }
        }
    }
    Spacer(Modifier.height(20.dp))
    val hueLabel = stringResource(Res.string.muzyka_widget_color_hue)
    Label(hueLabel)
    Rainbow(rainbow)
    Slider(
        value = hue,
        onValueChange = {
            hue = it
            style = style.copy(color = hsv(hue, brightness))
        },
        valueRange = 0f..360f,
        modifier = Modifier.semantics { contentDescription = hueLabel },
    )
    val brightnessLabel = stringResource(Res.string.muzyka_widget_color_brightness)
    Label(brightnessLabel)
    Rainbow(listOf(hsv(hue, 0.1f), hsv(hue, 1f)))
    Slider(
        value = brightness,
        onValueChange = {
            brightness = it
            style = style.copy(color = hsv(hue, brightness))
        },
        valueRange = 0.1f..1f,
        modifier = Modifier.semantics { contentDescription = brightnessLabel },
    )
    Spacer(Modifier.height(16.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { style = WidgetStyle() }) { Text(stringResource(Res.string.muzyka_widget_reset)) }
        Button(onClick = onDone) { Text(stringResource(Res.string.muzyka_widget_done)) }
    }
}

@Composable
private fun Title(text: String) {
    Text(
        text,
        Modifier.padding(bottom = 16.dp),
        color = MaterialTheme.colorScheme.onBackground,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        Modifier.padding(bottom = 8.dp),
        color = MaterialTheme.colorScheme.onBackground,
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun Rainbow(colors: List<Color>) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(CircleShape)
            .background(Brush.horizontalGradient(colors)),
    )
}

@Composable
private fun Swatch(
    color: Color?,
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(48.dp)
            .border(if (selected) 3.dp else 1.dp, if (selected) scheme.primary else scheme.outlineVariant, CircleShape)
            .padding(5.dp)
            .clip(CircleShape)
            .background(color ?: scheme.surfaceContainerLow)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val ink = if ((color ?: scheme.surfaceContainerLow).luminance() > 0.36f) Color.Black else Color.White
        // The first one is not a color of its own: it gives the widget back to the app.
        if (color == null) Text("A", color = scheme.primary, fontWeight = FontWeight.Bold)
        if (color != null && selected) Icon(painterResource(R.drawable.ic_widget_play), null, Modifier.size(16.dp), tint = ink)
    }
}

/** The same colors as on the home screen, over something that looks like a wallpaper. */
@Composable
private fun Preview(style: WidgetStyle) {
    val context = LocalContext.current
    val schemes = remember { resolveWidgetColorSchemes(context, artworkSeed = null) }
    val look = schemes.styled(style) { false }
    val colors = look.current(context)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF3B5B7A), Color(0xFF7A4B6B), Color(0xFF2B3A55))))
            .padding(20.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(widgetSurfaceRole(colors).copy(alpha = look.surfaceAlpha))
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(colors.primaryContainer))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(Res.string.muzyka_widget_song),
                    color = colors.onSurface,
                    maxLines = 1,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(stringResource(Res.string.muzyka_widget_artist), color = colors.onSurfaceVariant, maxLines = 1)
            }
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(widgetButtonRole(colors)),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_widget_play), null, Modifier.size(20.dp), tint = widgetOnButtonRole(colors)) }
            Icon(painterResource(R.drawable.ic_widget_skip_next), null, Modifier.size(24.dp).alpha(0.95f), tint = colors.onSurface)
        }
    }
}

private fun hsv(
    hue: Float,
    brightness: Float,
): Color = Color(HSVToColor(floatArrayOf(hue.coerceIn(0f, 360f), OWN_SATURATION, brightness)))

private fun Color.toHsv(): FloatArray =
    FloatArray(3).also {
        android.graphics.Color.RGBToHSV((red * 255).roundToInt(), (green * 255).roundToInt(), (blue * 255).roundToInt(), it)
    }

private val rainbow = List(7) { hsv(it * 60f, 0.9f) }
private val swatches =
    listOf(
        0xFF000000,
        0xFFFFFFFF,
        0xFF37474F,
        0xFF1E3A5F,
        0xFF1976D2,
        0xFF00838F,
        0xFF2E7D32,
        0xFF9CCC65,
        0xFFFFC24B,
        0xFFEF6C00,
        0xFFC62828,
        0xFFD81B60,
        0xFF6A1B9A,
        0xFF5D4037,
    ).map(::Color)
private const val OWN_SATURATION = 0.65f
private const val REFRESH_DELAY_MS = 250L
