/**
 * VibeBox, GPL-3.0
 */

package com.metrolist.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.metrolist.android.App
import com.metrolist.android.MainActivity
import com.metrolist.android.R
import com.metrolist.android.utils.launchAsync
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/** Four shortcuts: liked songs, the offline screen, search and a mix that starts playing at once. */
class QuickWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) = refresh(context)

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) = refresh(context)

    private fun refresh(context: Context) {
        launchAsync {
            try {
                (context.applicationContext as App).startup.await()
                QuickWidgets.update(context)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Timber.e(error, "Failed to refresh quick widgets")
            }
        }
    }

    companion object {
        const val ACTION_MIX = "com.metrolist.music.widget.MIX"
    }
}

internal object QuickWidgets {
    private const val TWO_ROWS_MIN_HEIGHT_DP = 100
    private const val REQUEST_LIKED = 720
    private const val REQUEST_OFFLINE = 721
    private const val REQUEST_SEARCH = 722
    private const val REQUEST_MIX = 723

    private class Tile(
        val container: Int,
        val background: Int,
        val icon: Int,
        val label: Int,
        val intent: PendingIntent,
        val isMain: Boolean = false,
    )

    fun update(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(context, QuickWidgetReceiver::class.java))
        if (ids.isEmpty()) return
        // These buttons do not show a song, so they never take its colors.
        val schemes = resolveWidgetColorSchemes(context, artworkSeed = null)
        ids.forEach { id ->
            val options = manager.getAppWidgetOptions(id)
            val sizes = appWidgetSizes(options)
            val views = sizes.map { (_, height) -> create(context, height, schemes.forWidget(context, id)) }
            manager.updateAppWidget(id, sizedRemoteViews(sizes, views, hasExactAppWidgetSizes(options)))
        }
    }

    private fun create(
        context: Context,
        height: Int,
        schemes: WidgetColorSchemes,
    ): RemoteViews {
        val layout = if (height in 1 until TWO_ROWS_MIN_HEIGHT_DP) R.layout.widget_quick_row else R.layout.widget_quick
        val views = RemoteViews(context.packageName, layout)
        views.setWidgetSurface(context, R.id.widget_surface_background, schemes)
        tiles(context).forEach { tile ->
            views.setOnClickPendingIntent(tile.container, tile.intent)
            val foreground: (ColorScheme) -> Color =
                if (tile.isMain) ::widgetOnButtonRole else ({ it.onSecondaryContainer })
            views.setWidgetTint(context, tile.background, schemes) {
                if (tile.isMain) widgetButtonRole(it) else it.secondaryContainer
            }
            if (!tile.isMain) views.setWidgetPlateAlpha(schemes, tile.background)
            views.setWidgetTint(context, tile.icon, schemes, foreground)
            views.setWidgetTextColor(context, tile.label, schemes, foreground)
        }
        return views
    }

    private fun tiles(context: Context): List<Tile> =
        listOf(
            Tile(
                R.id.widget_quick_liked,
                R.id.widget_quick_liked_background,
                R.id.widget_quick_liked_icon,
                R.id.widget_quick_liked_label,
                open(context, REQUEST_LIKED, MainActivity.ACTION_OPEN_WIDGET_TARGET) {
                    putExtra(MainActivity.EXTRA_WIDGET_TARGET_TYPE, PlaylistWidgetReceiver.TARGET_TYPE_LIKED)
                    putExtra(MainActivity.EXTRA_WIDGET_TARGET_ID, "auto:liked")
                },
                isMain = true,
            ),
            Tile(
                R.id.widget_quick_offline,
                R.id.widget_quick_offline_background,
                R.id.widget_quick_offline_icon,
                R.id.widget_quick_offline_label,
                open(context, REQUEST_OFFLINE, MainActivity.ACTION_OFFLINE),
            ),
            Tile(
                R.id.widget_quick_search,
                R.id.widget_quick_search_background,
                R.id.widget_quick_search_icon,
                R.id.widget_quick_search_label,
                open(context, REQUEST_SEARCH, MainActivity.ACTION_SEARCH),
            ),
            Tile(
                R.id.widget_quick_mix,
                R.id.widget_quick_mix_background,
                R.id.widget_quick_mix_icon,
                R.id.widget_quick_mix_label,
                widgetActionPendingIntent(context, QuickWidgetReceiver.ACTION_MIX, REQUEST_MIX),
            ),
        )

    private fun open(
        context: Context,
        requestCode: Int,
        action: String,
        extras: Intent.() -> Unit = {},
    ): PendingIntent =
        PendingIntent.getActivity(
            context,
            requestCode,
            Intent(context, MainActivity::class.java)
                .setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .apply(extras),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
