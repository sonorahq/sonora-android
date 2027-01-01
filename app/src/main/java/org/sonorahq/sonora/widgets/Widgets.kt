package org.sonorahq.sonora.widgets

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.sonorahq.sonora.R
import org.sonorahq.sonora.SonoraApplication
import org.sonorahq.sonora.model.Appearance
import org.sonorahq.sonora.model.WIDGET_GRACE
import org.sonorahq.sonora.model.WidgetBoard
import org.sonorahq.sonora.model.WidgetPart

/** What the alarm sends once the song of another device should be over. */
private const val OVER = "org.sonorahq.sonora.widget.Over"

/** How long a press may keep the app awake, in milliseconds. The system ends an app whose receiver takes 10 seconds, and a song may load for longer. */
private const val HOLD = 9_000L

/** The widgets on the home screen, which take their covers from [folder]. */
class Widgets(private val context: Context, private val folder: File, private val looks: Appearance) {
    // A device without a home screen has none.
    private val manager: AppWidgetManager? = AppWidgetManager.getInstance(context)

    private fun ids(provider: Class<*>): IntArray = manager?.getAppWidgetIds(ComponentName(context, provider)) ?: IntArray(0)

    /** The parts of the board there is any widget for. */
    val placed: Set<WidgetPart>
        get() = setOfNotNull(
            WidgetPart.Playing.takeIf { ids(PlayingWidget::class.java).isNotEmpty() },
            WidgetPart.Picks.takeIf { ids(PicksWidget::class.java).isNotEmpty() },
        )

    /** Draws a [part] of [board] on the widgets for it. What belongs to none of the accounts in [homes] leads to the sign-in. */
    fun show(part: WidgetPart, board: WidgetBoard, homes: Set<String>) {
        looks.readWallpaper(context)
        val drawing = WidgetDrawing(context, board, folder, looks, homes)
        when (part) {
            WidgetPart.Playing -> {
                update(PlayingWidget::class.java, PlayingShape.entries, drawing::playing)
                wake(board.song?.ends ?: 0)
            }
            WidgetPart.Picks -> {
                update(PicksWidget::class.java, PicksShape.entries, drawing::picks)
                // The lists that ask the service keep what they have until they are told.
                @Suppress("DEPRECATION")
                if (!WidgetDrawing.whole) manager?.notifyAppWidgetViewDataChanged(ids(PicksWidget::class.java), R.id.tiles)
            }
        }
    }

    /** Draws single picks of [board], for a list that asks for them. */
    fun drawing(board: WidgetBoard) = WidgetDrawing(context, board, folder, looks)

    private fun <T : Shape> update(provider: Class<*>, shapes: List<T>, draw: (T) -> RemoteViews) {
        val manager = manager ?: return
        for (id in ids(provider)) {
            val views = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) sized(shapes, draw) else turned(shapes, manager.getAppWidgetOptions(id), draw)
            try {
                manager.updateAppWidget(id, views)
            } catch (error: RuntimeException) {
                // The system refuses a widget that takes too much, and may be restarting.
                Log.w("sonora", "a widget was not drawn", error)
            }
        }
    }

    /** All layouts at once, of which the home screen shows the one for the size a widget really has there. */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun <T : Shape> sized(shapes: List<T>, draw: (T) -> RemoteViews) =
        RemoteViews(shapes.associate { SizeF(it.width.toFloat(), it.height.toFloat()) to draw(it) })

    /** The layouts for a phone on its side and upright, by the sizes the launcher tells. */
    private fun <T : Shape> turned(shapes: List<T>, options: Bundle, draw: (T) -> RemoteViews): RemoteViews {
        fun shape(width: String, height: String) = shapes.fitting(options.getInt(width), options.getInt(height))
        return RemoteViews(
            draw(shape(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)),
            draw(shape(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)),
        )
    }

    /** Has the system wake the app once a song on another device should be over at [ends], or not any more. A phone that sleeps stays asleep. */
    private fun wake(ends: Long) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val over = PendingIntent.getBroadcast(
            context, 0, Intent(context, WidgetReceiver::class.java).setAction(OVER), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (ends == 0L) alarms.cancel(over) else alarms.set(AlarmManager.RTC, ends + WIDGET_GRACE, over)
    }
}

/** Whether the phone is in its dark theme. */
val Context.night: Boolean
    get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

/** Hands what the system tells of a widget to the feed, which draws both kinds. */
abstract class SonoraWidget : AppWidgetProvider() {
    private fun tell(context: Context) = (context.applicationContext as SonoraApplication).app.widgets.placed()

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = tell(context)

    override fun onDeleted(context: Context, ids: IntArray) = tell(context)

    /** Newer phones choose among the layouts by themselves. */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) tell(context)
    }
}

/** The song that plays with the ones before it. */
class PlayingWidget : SonoraWidget()

/** What the service picks for the listener. */
class PicksWidget : SonoraWidget()

/** Takes the presses of the widgets' buttons, also while the app is not running. It is closed to other apps. */
class WidgetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val sonora = context.applicationContext as SonoraApplication
        if (intent.action == OVER) return sonora.app.widgets.publish()
        val press = Press.of(intent) ?: return
        // The tile of a list is filled in outside of the app.
        if (press.kind == Press.Kind.Tile && press.tile?.let(sonora.app.widgets::title) == null) return
        val answer = goAsync()
        val work = sonora.scope.launch { sonora.media.press(press) }
        sonora.scope.launch {
            withTimeoutOrNull(HOLD) { work.join() }
            answer.finish()
        }
    }
}
