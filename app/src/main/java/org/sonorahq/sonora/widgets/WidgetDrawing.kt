package org.sonorahq.sonora.widgets

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.LayoutRes
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import java.io.File
import org.sonorahq.sonora.MainActivity
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.ColourSource
import org.sonorahq.sonora.look.Colours
import org.sonorahq.sonora.look.Palette
import org.sonorahq.sonora.model.Appearance
import org.sonorahq.sonora.model.TileName
import org.sonorahq.sonora.model.WidgetBoard

/** How round a cover is, as a share of its side: one that fills much of the widget and a small one. */
private const val LARGE_CORNER = 0.09f
private const val SMALL_CORNER = 0.16f

/** The least height in dp at which a widget without music shows the mark of the app. */
private const val MARKED = 110

/** What the widgets open in the app. Any app can ask for these too, so none of them plays anything. */
object Doors {
    const val PLAYER = "org.sonorahq.sonora.widget.PLAYER"

    /** Says that the tile in the data needs its account back. */
    const val HINT = "org.sonorahq.sonora.widget.HINT"
}

/** The colours of a widget in the light theme or the dark one of the phone. */
private class Ink(colours: Colours, palette: Palette) {
    // A picture takes a colour over its own white, so none of them may let that through.
    val ground = colours.surface
    val title = colours.title.compositeOver(ground)
    val muted = colours.muted.compositeOver(ground)
    val wash = colours.fill.compositeOver(ground)
    val band = colours.panel.compositeOver(ground)
    val disc = palette.accent
    val sign = palette.ink
}

/** Draws one [board]. Make a new one for each, since it keeps the pictures it has read. */
class WidgetDrawing(
    private val context: Context,
    private val board: WidgetBoard,
    private val folder: File,
    private val looks: Appearance,
    /** The accounts that can play. */
    private val homes: Set<String> = emptySet(),
) {
    private val wallpaper = looks.wallpaper.takeIf { looks.source == ColourSource.System }
    private val adaptive = looks.source == ColourSource.Song

    /** The colours in the light theme and the dark one. Those of [playing] come from the song. */
    private var inks = inks(Palette.Neutral)
    private val pictures = mutableMapOf<Pair<String, Float>, Bitmap?>()

    /** Measures the names under the covers, as their layout writes them. */
    private val names = Paint().apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, context.resources.displayMetrics)
    }

    private fun inks(cover: Palette): Pair<Ink, Ink> {
        val palette = looks.worn(cover)
        fun ink(dark: Boolean) =
            Ink(wallpaper?.colours(dark, amoled = false) ?: Colours.of(dark, amoled = false, adaptive, palette.tint), palette.on(dark))
        return ink(dark = false) to ink(dark = true)
    }

    fun playing(shape: PlayingShape): RemoteViews {
        inks = inks(board.song?.tint?.let(Palette::of) ?: Palette.Neutral)
        val song = board.song ?: return none(R.string.player_nothing_playing, shape.height)
        // Without anything played before it, the song has the whole of a large widget.
        val look = if (shape.rows > 0 && board.recents.isEmpty()) PlayingShape.Tower else shape
        return when (look) {
            PlayingShape.Chip, PlayingShape.Strip, PlayingShape.Bar -> page(R.layout.widget_bar) {
                song(song, skips = look == PlayingShape.Bar, corner = SMALL_CORNER)
                if (look == PlayingShape.Chip) for (extra in listOf(R.id.cover, R.id.explicit)) setViewVisibility(extra, View.GONE)
            }
            PlayingShape.Square -> page(R.layout.widget_square) { song(song, skips = null, corner = SMALL_CORNER) }
            PlayingShape.Poster -> page(R.layout.widget_poster) { song(song, skips = null) }
            PlayingShape.Tower -> page(R.layout.widget_tower) { song(song, skips = true) }
            PlayingShape.Wide, PlayingShape.Broad -> page(R.layout.widget_wide) {
                song(song, skips = true)
                if (look == PlayingShape.Broad) {
                    setInt(R.id.cover, "setMaxWidth", dp(160))
                    setInt(R.id.title, "setMaxLines", 2)
                }
            }
            else -> page(R.layout.widget_page) {
                song(song, skips = true)
                paint(R.id.band, Ink::band)
                write(R.id.heading, context.getString(R.string.home_recently_played), Ink::muted)
                tiles(board.recents, look.rows, ::recent)
            }
        }
    }

    /**
     * The quick picks, which wear no colours of the song: they keep the place the listener scrolled to only while nobody draws
     * them for every song.
     */
    fun picks(shape: PicksShape): RemoteViews {
        if (board.picks.isEmpty()) return none(R.string.home_quick_picks, shape.height)
        val layout = when (shape) {
            PicksShape.Low -> R.layout.widget_low
            PicksShape.Tall -> R.layout.widget_tall
            PicksShape.Shelf -> R.layout.widget_shelf
            PicksShape.Broad -> R.layout.widget_broad
            PicksShape.Narrow, PicksShape.List -> R.layout.widget_list
        }
        return page(layout) {
            if (shape != PicksShape.Low && shape != PicksShape.Tall) write(R.id.heading, context.getString(R.string.home_quick_picks), Ink::title)
            if (whole) fill(shape) else {
                @Suppress("DEPRECATION")
                setRemoteAdapter(R.id.tiles, PicksService.asks(context, shape))
            }
            // All picks are of one account, and a receiver could not open the app for the hint.
            val plays = board.picks.any { TileName.of(it.id)?.provider in homes }
            setPendingIntentTemplate(R.id.tiles, if (plays) Press.template(context) else door(Doors.HINT, open = true))
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun RemoteViews.fill(shape: PicksShape) {
        val items = RemoteViews.RemoteCollectionItems.Builder().setViewTypeCount(1)
        board.picks.forEachIndexed { place, tile -> items.addItem(place.toLong(), pick(tile, shape)) }
        setRemoteAdapter(R.id.tiles, items.build())
    }

    /** One of the quick picks as [shape] shows it, or its place before it has come. */
    fun pick(tile: WidgetBoard.Tile?, shape: PicksShape): RemoteViews {
        val layout = when (shape) {
            PicksShape.Low -> R.layout.widget_cover_low
            PicksShape.Tall -> R.layout.widget_cover_tall
            PicksShape.Shelf, PicksShape.Broad -> R.layout.widget_cell
            PicksShape.Narrow, PicksShape.List -> R.layout.widget_pick
        }
        return tile(layout, tile) {
            if (layout == R.layout.widget_cell || layout == R.layout.widget_pick) write(R.id.title, it.title, Ink::title)
            if (layout == R.layout.widget_cell) setInt(R.id.title, "setMaxLines", if (breaks(it.title, shape.column)) 1 else 2)
            if (layout == R.layout.widget_pick) row(it, plays = shape == PicksShape.List)
            setOnClickFillInIntent(R.id.tile, Intent().setData(tileAddress(it.id)))
        }
    }

    /**
     * Whether the first word of [title] may be wider than a column of that many dp. Android would go on with the rest of the word
     * on the next line, where the end of a single line has an ellipsis.
     */
    private fun breaks(title: String, column: Int) = names.measureText(title.substringBefore(' ')) > dp(column)

    /** A widget with nothing to show yet, which leads to the app. */
    private fun none(title: Int, height: Int) = page(R.layout.widget_none) {
        write(R.id.title, context.getString(title), Ink::title)
        write(R.id.detail, context.getString(R.string.common_open_named, context.getString(R.string.app_name)), Ink::muted)
        setViewVisibility(R.id.mark, shown(height >= MARKED))
        paint(R.id.mark, Ink::title)
        setOnClickPendingIntent(android.R.id.background, door(null))
    }

    private fun page(@LayoutRes layout: Int, fill: RemoteViews.() -> Unit) = RemoteViews(context.packageName, layout).apply {
        paint(R.id.ground, Ink::ground)
        fill()
    }

    /** Fills in the song with its buttons. [skips] tells whether those beside the play button are there, or is null where the layout has none. */
    private fun RemoteViews.song(song: WidgetBoard.Song, skips: Boolean?, corner: Float = LARGE_CORNER) {
        cover(song.cover, corner)
        write(R.id.title, song.title, Ink::title)
        val device = song.device?.let { if (song.playing) context.getString(R.string.playing_on, it) else it }
        detail(device ?: song.artists, song.explicit)
        paint(R.id.disc, Ink::disc)
        paint(R.id.sign, Ink::sign)
        setImageViewResource(R.id.sign, if (song.playing) R.drawable.ic_pause_filled else R.drawable.ic_play_filled)
        setContentDescription(R.id.toggle, context.getString(if (song.playing) R.string.play_pause else R.string.common_play))
        val there = song.device != null
        press(R.id.toggle, Press(if (song.playing) Press.Kind.Pause else Press.Kind.Play, song.id, there))
        if (skips != null) {
            for ((button, kind) in listOf(R.id.previous to Press.Kind.Previous, R.id.next to Press.Kind.Next)) {
                setViewVisibility(button, shown(skips))
                paint(button, Ink::title)
                press(button, Press(kind, there = there))
            }
            setInt(R.id.next, "setImageAlpha", if (song.next) 255 else 90)
            setBoolean(R.id.next, "setEnabled", song.next)
        }
        setOnClickPendingIntent(android.R.id.background, door(Doors.PLAYER))
    }

    /** Puts [count] of [tiles] into the widget. The place of one that is missing stays empty, so that the others keep their size. */
    private fun RemoteViews.tiles(tiles: List<WidgetBoard.Tile>, count: Int, draw: (WidgetBoard.Tile?) -> RemoteViews) {
        removeAllViews(R.id.tiles)
        repeat(count) { addView(R.id.tiles, draw(tiles.getOrNull(it))) }
    }

    private fun recent(tile: WidgetBoard.Tile?) = tile(R.layout.widget_row, tile) {
        write(R.id.title, it.title, Ink::title)
        row(it, plays = true)
        // An app out of sight cannot open itself, so the tap has to lead there from the start.
        val home = TileName.of(it.id)?.provider
        setOnClickPendingIntent(R.id.tile, if (home in homes) Press(Press.Kind.Tile, it.id).pending(context) else door(Doors.HINT, it.id))
    }

    /** What a row of a list has beside the cover and the name. */
    private fun RemoteViews.row(tile: WidgetBoard.Tile, plays: Boolean) {
        detail(tile.detail, tile.explicit && plays)
        if (plays) paint(R.id.play, Ink::muted) else setViewVisibility(R.id.play, View.GONE)
    }

    private fun tile(@LayoutRes layout: Int, tile: WidgetBoard.Tile?, fill: RemoteViews.(WidgetBoard.Tile) -> Unit) = RemoteViews(context.packageName, layout).apply {
        if (tile == null) return@apply setViewVisibility(R.id.tile, View.INVISIBLE)
        cover(tile.cover, if (tile.round) 0.5f else SMALL_CORNER)
        setContentDescription(R.id.tile, listOf(context.getString(R.string.common_play), tile.title, tile.detail).filter(String::isNotEmpty).joinToString())
        fill(tile)
    }

    private fun RemoteViews.press(id: Int, press: Press) = setOnClickPendingIntent(id, press.pending(context))

    /** Opens the app, at the place [action] names. An [open] one is for a list, whose tiles the system fills in. */
    private fun door(action: String?, tile: String? = null, open: Boolean = false): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).setAction(action ?: Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (tile != null) intent.setData(tileAddress(tile))
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or if (open) Press.OPEN else PendingIntent.FLAG_IMMUTABLE)
    }

    private fun RemoteViews.detail(text: String, explicit: Boolean) {
        write(R.id.detail, text, Ink::muted)
        setViewVisibility(R.id.explicit, shown(explicit))
        paint(R.id.patch, Ink::wash)
        paint(R.id.letter, Ink::muted)
    }

    private fun RemoteViews.write(id: Int, text: String, colour: (Ink) -> Color) {
        setTextViewText(id, text)
        colour(id, "setTextColor", colour)
    }

    private fun RemoteViews.paint(id: Int, colour: (Ink) -> Color) = colour(id, "setColorFilter", colour)

    /** Hands over a colour for both themes of the phone, or on older ones the one for the theme it is in now. */
    private fun RemoteViews.colour(id: Int, method: String, of: (Ink) -> Color) {
        val (light, dark) = of(inks.first).toArgb() to of(inks.second).toArgb()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setColorInt(id, method, light, dark) else setInt(id, method, if (context.night) dark else light)
    }

    private fun RemoteViews.cover(file: String?, corner: Float) {
        val picture = file?.let { name -> pictures.getOrPut(name to corner) { BitmapFactory.decodeFile(File(folder, name).path)?.rounded(corner) } }
        if (picture == null) setImageViewResource(R.id.cover, R.drawable.widget_blank) else setImageViewBitmap(R.id.cover, picture)
    }

    private fun shown(on: Boolean) = if (on) View.VISIBLE else View.GONE

    private fun dp(size: Int): Int = (size * context.resources.displayMetrics.density).toInt()

    companion object {
        /**
         * Whether a list takes all of its tiles at once, and scrolls without the app. Android 12 itself would take their covers
         * again for every layout, so up to there a service hands them over.
         */
        @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S_V2)
        val whole: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2
    }
}

/** The picture with corners of a [share] of its side. Older phones cannot round a view of a widget. */
private fun Bitmap.rounded(share: Float): Bitmap {
    val round = createBitmap(width, height)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(this@rounded, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    Canvas(round).drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), width * share, height * share, paint)
    recycle()
    return round
}
