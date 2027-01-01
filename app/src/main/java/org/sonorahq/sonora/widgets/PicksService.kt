package org.sonorahq.sonora.widgets

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import org.sonorahq.sonora.SonoraApplication
import org.sonorahq.sonora.model.WidgetBoard
import org.sonorahq.sonora.model.WidgetFeed

/** Hands the quick picks one by one to the lists of phones that do not take them all at once. Only the system can reach it. */
class PicksService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory {
        val shape = PicksShape.entries.firstOrNull { it.name == intent.data?.schemeSpecificPart } ?: PicksShape.Low
        return Picks(this, (application as SonoraApplication).app.widgets, shape)
    }

    companion object {
        /** What a list of that [shape] asks. Android takes two that only differ in extras for one. */
        fun asks(context: Context, shape: PicksShape): Intent =
            Intent(context, PicksService::class.java).setData(Uri.fromParts("shape", shape.name, null))
    }
}

/** The quick picks in one [shape]. The system calls it on threads of its own. */
private class Picks(private val context: Context, private val feed: WidgetFeed, private val shape: PicksShape) : RemoteViewsService.RemoteViewsFactory {
    @Volatile
    private var board = WidgetBoard()

    override fun onCreate() = Unit

    override fun onDataSetChanged() {
        board = feed.read()
    }

    override fun onDestroy() = Unit

    override fun getCount(): Int = board.picks.size

    /** A pick, or an empty place when the list has become shorter since it was counted. */
    override fun getViewAt(position: Int): RemoteViews = feed.widgets.drawing(board).pick(board.picks.getOrNull(position), shape)

    override fun getLoadingView(): RemoteViews = feed.widgets.drawing(board).pick(null, shape)

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long = position.toLong()

    override fun hasStableIds(): Boolean = false
}
