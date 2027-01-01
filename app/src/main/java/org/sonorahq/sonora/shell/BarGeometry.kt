package org.sonorahq.sonora.shell

import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.Radius

/** How the bar is put together, which the listener picks. */
enum class BarLook(@StringRes val title: Int) {
    /** A floating slab with the song above the tabs. */
    Plain(R.string.bar_plain),

    /** One slab across the whole screen that ends at its lower edge. */
    Docked(R.string.bar_docked),

    /** The song and the tabs in a piece each, one above the other. The search has a round one beside the tabs. */
    Separate(R.string.bar_separate);

    /** The tabs that share a piece of the bar. */
    val row: List<TabID> get() = if (this == Separate) TabID.entries - TabID.Search else TabID.entries
}

/** Where the middle of a tab's icon stands in the bar, how large it is and how much of it shows. */
class TabPlace(val centre: Offset, val scale: Float, val light: Float)

/**
 * Where every part of the bar stands on a screen of [size], for any point between its poses. The bar and the
 * player read the same numbers, so the player grows out of exactly what is drawn. Everything is in dp, and
 * [bottom] is what the system's navigation takes off the end of the screen. The measures of the floating looks
 * are those of the iOS app.
 */
class BarGeometry(
    val size: Size,
    /** 0 is the open bar, 1 the folded one, which leaves the screen to the song and, where the bar floats, the current tab. */
    val fold: Float,
    /** Whether the song row is there, from 0 with nothing playing to 1. */
    val song: Float,
    private val bottom: Float,
    val look: BarLook,
    /** How far the names have made room for the button for the devices, from 0 to 1. */
    val away: Float = 0f,
) {
    private val docked get() = look == BarLook.Docked
    private val separate get() = look == BarLook.Separate

    /** The line the floating pieces keep their distance from, which is the end of the screen or a little over it to clear the system's navigation. */
    private val floor = size.height - max(0f, bottom - EDGE)

    /** How far a floating bar has moved aside, which leads, and how far it has come down, which follows. A song in a piece of its own waits until the tabs have made room. */
    private val aside = segment(fold, 0f, if (separate) 0.55f else 0.7f)
    private val down = segment(fold, if (separate) 0.42f else 0.22f, 1f)

    /** The side of the song's cover, and the space from it to the names. */
    val art: Float get() = if (docked) 44f else 40f
    val artGap: Float get() = if (separate) 10f else 12f

    /** From the middle of one button beside the song to that of the next. */
    private val button: Float
        get() = when (look) {
            BarLook.Docked -> 48f
            BarLook.Plain -> 46f
            BarLook.Separate -> 44f
        }

    /** The middle of the button for playing, and of the heart before it, which draws in to that one where a folded bar has no room for it. */
    val play: Float get() = if (docked) row.right - ICON / 2 else row.right - button / 2
    val heart: Float get() = play - apart
    val heartLight: Float get() = if (separate) 1 - segment(fold, 0f, 0.3f) else 1f

    /** The same of the button for the devices, which stands before the heart or in its place. It comes once the names are out of its way. */
    fun devices(likes: Boolean): Float = last(likes) - apart
    val devicesLight: Float get() = heartLight * segment(away, 0.7f, 1f)

    /** Where the names have to end, with a heart after them or without one. */
    fun tail(likes: Boolean): Float = mix(last(likes), devices(likes), away) - button / 2

    /** The space between two buttons, which a folded bar takes back where it has no room for more than one. */
    private val apart: Float get() = button * if (separate) 1 - aside else 1f

    /** The button the names come to first while there is none for the devices. */
    private fun last(likes: Boolean): Float = if (likes) heart else play

    /** How much of the song shows. In a slab it waits until that has grown around it. */
    val light: Float get() = segment(song, if (separate) 0f else 0.5f, 1f)

    /** The same of the glass it lies on, which a song in a piece of its own brings along. */
    val ground: Float get() = if (separate) light else 1f

    /** The piece with the song in it, which the player grows out of. In a slab it has the tabs too. */
    val main: Rect
        get() = when (look) {
            BarLook.Docked -> {
                // Without a song a folded one is gone whole.
                val height = ROW * song + (TABS + bottom) * (1 - fold) + bottom * fold * song
                Rect(0f, size.height - height, size.width, size.height + ROUND)
            }
            BarLook.Separate -> {
                val left = mix(OUT, BESIDE, aside)
                val end = floor - mix(OUT + PILL + GAP, FOLDED_OUT, down) + RISE * (1 - song)
                Rect(left, end - PIECE, size.width - left, end)
            }
            BarLook.Plain -> {
                val height = mix(mix(LOW, 124f, song), LOW, down)
                val left = mix(EDGE, mix(EDGE, 84f, song), aside)
                val right = mix(size.width - EDGE, mix(EDGE + LOW, size.width - EDGE, song), aside)
                Rect(left, floor - EDGE - height, right, floor - EDGE)
            }
        }

    /** The upper end of everything the bar has on screen. */
    val top: Float get() = if (separate) mix(drop.top, main.top, song) else main.top

    /** The bar on its way to the player, which fills the screen. From over the tabs in a piece of their own it comes down to the end of the screen early, while they fade. */
    fun slab(open: Float): Rect {
        val grown = mix(main, Rect(Offset.Zero, size), open)
        if (!separate) return grown
        return Rect(grown.left, grown.top, grown.right, mix(main.bottom, size.height, 1 - (1 - open).pow(5)))
    }

    /** How round [main] is. A docked slab goes on under the screen by as much, which hides its lower corners. */
    val radius: Float
        get() = when (look) {
            BarLook.Docked -> ROUND * song
            BarLook.Separate -> PIECE / 2
            BarLook.Plain -> mix(mix(30f, 40f, song), 30f, down)
        }

    /** The drop with the current tab in it. It comes off a floating slab and hides inside the open one, and in a bar of separate pieces it is what the one with the tabs draws together into. */
    val drop: Rect
        get() {
            if (separate) {
                val edge = mix(OUT, FOLDED_OUT, aside)
                val height = mix(PILL, PIECE, aside)
                return Rect(edge, floor - edge - height, edge + mix(tabsWidth, PIECE, aside), floor - edge)
            }
            return Rect(Offset(44f, floor - 44f), mix(46f, LOW, segment(fold, 0.1f, 0.8f)) / 2)
        }

    /** The round piece with the search, or null where that is one of the tabs in the row. */
    val search: Rect?
        get() {
            if (!separate) return null
            val edge = mix(OUT, FOLDED_OUT, aside)
            val side = mix(PILL, PIECE, aside)
            return Rect(size.width - edge - side, floor - edge - side, size.width - edge, floor - edge)
        }

    /** The width of the open piece with the tabs, which ends short of the search. */
    private val tabsWidth: Float get() = size.width - OUT * 2 - PILL - GAP

    /** The [piece] beside a bar that is drawn at [slab] on its way to the player. With [out] at 0 it is wholly under the bar, and with 1 in its own place. */
    fun beside(piece: Rect, slab: Rect, out: Float): Rect {
        val left = max(slab.left + 3, min(piece.left, slab.right - 3 - piece.width))
        val top = min(piece.top, slab.bottom - 3 - piece.height)
        return Rect(Offset(mix(left, piece.left, out), mix(top, piece.top, out)), piece.size)
    }

    /** How strongly the slab and its drop pull on each other. It is nothing at both ends, where they are drawn exactly. */
    val pull: Float get() = if (docked || separate) 0f else 8.5f * sin(HALF_TURN * fold.coerceIn(0f, 1f))

    /** The pill behind the current tab. [place] counts tabs from the left and may lie between two. */
    fun pill(place: Float): Rect {
        val half = Offset(mix(pillWidth, drop.width, aside), mix(PILL - PAD * 2, drop.height, aside)) / 2f
        val middle = Offset(mix(inset + step * place, MIDDLE, aside), drop.center.y)
        return Rect(middle - half, middle + half)
    }
    val pillLight: Float get() = if (separate) 1 - segment(fold, 0f, 0.35f) else 0f
    val captionLight: Float get() = if (separate) 1 - segment(fold, 0f, 0.22f) else 0f
    private val pillWidth: Float get() = (tabsWidth - PAD * 2 + BETWEEN) / look.row.size - BETWEEN

    /** The line of the song, from the left of its cover to the end of the last button. */
    val row: Rect
        get() = when (look) {
            BarLook.Docked -> line(EDGE_DOCKED, size.width - EDGE_DOCKED, main.top + ROW / 2)
            BarLook.Separate -> line(main.left + PIECE / 2 - Radius.THUMB, main.right - 8, main.center.y)
            BarLook.Plain -> line(mix(column - art / 2, 84 + LOW / 2 - Radius.THUMB, aside), size.width - mix(column - button / 2, 20f, down), floor - mix(100f, 44f, down))
        }

    private fun line(left: Float, right: Float, middle: Float) = Rect(left, middle - art / 2, right, middle + art / 2)

    /** From the side of the screen to the middle of the cover in an open floating slab. */
    private val column: Float get() = EDGE + 20 + art / 2

    /** From the side of the screen to the middle of the first tab. */
    private val inset: Float
        get() = when (look) {
            BarLook.Docked -> step / 2
            BarLook.Plain -> column
            BarLook.Separate -> OUT + PAD + pillWidth / 2
        }

    /** From the middle of one tab to the middle of the next in the open bar. */
    val step: Float
        get() = when (look) {
            BarLook.Docked -> size.width / look.row.size
            BarLook.Plain -> (size.width - inset * 2) / (look.row.size - 1)
            BarLook.Separate -> pillWidth + BETWEEN
        }

    fun icon(tab: TabID, selected: Boolean): TabPlace {
        val home = inset + step * tab.ordinal
        // The tabs of a docked bar leave the screen downwards.
        if (docked) return TabPlace(Offset(home, main.top + ROW * song + TABS / 2), 1f, 1 - segment(fold, 0f, 0.55f))
        search?.let { if (tab == TabID.Search) return TabPlace(it.center, 1f, 1f) }
        val gone = segment(fold, 0f, 0.34f)
        val small = if (selected) 1f else mix(1f, 0.6f, gone)
        if (separate) {
            // They draw together with their piece, and its end passes the last ones before they are gone.
            val x = mix(home, MIDDLE, aside)
            val y = drop.top + mix(24f, drop.height / 2, aside)
            return TabPlace(Offset(x, y), small, if (selected) 1f else (1 - gone) * segment(drop.right - x, 14f, 40f))
        }
        if (selected) {
            val turned = segment(fold, 0f, 0.6f)
            return TabPlace(Offset(mix(home, 44f, turned), floor - 44f), 1f, 1f)
        }
        // The end of a bar without a song passes the icons before the fold has taken them.
        return TabPlace(Offset(home, floor - 44f), small, (1 - gone) * segment(main.right - home, 14f, 40f))
    }

    /** The tab of the row that is nearest to [x]. */
    fun tab(x: Float): TabID = look.row[((x - inset) / step).roundToInt().coerceIn(look.row.indices)]

    companion object {
        /** The height of the song's row in a docked bar, which is the room its buttons get in every other one, and that of the tabs. */
        const val ROW = 64f
        const val TABS = 56f
        const val ICON = 26f

        /** From the middle of an icon to the middle of its caption. */
        const val CAPTION = 21f

        /** The space between the row of a docked bar and either side of the screen, and how round its upper corners are. */
        private const val EDGE_DOCKED = 16f
        private const val ROUND = 24f

        /** The space between a floating slab and three edges of the screen, and the side of the folded one and of its drop. */
        private const val EDGE = 14f
        private const val LOW = 60f

        /** From the edges of the screen to the separate pieces, open and folded, and to a song between the folded ones. */
        private const val OUT = 21f
        private const val FOLDED_OUT = 24f
        private const val BESIDE = 90f

        /** The height of the piece with the tabs, that of every other one, and the space between two. */
        private const val PILL = 62f
        private const val PIECE = 56f
        private const val GAP = 8f

        /** From the side of the screen to the middle of the folded tabs, where they all go straight while their piece draws together. */
        private const val MIDDLE = FOLDED_OUT + PIECE / 2

        /** From the edge of the tabs to the pill behind the current one, and the least room between two. */
        private const val PAD = 4f
        private const val BETWEEN = 6f

        /** How far a song in a piece of its own comes up while it fades in. */
        private const val RISE = 10f
    }
}

/**
 * Where the parts of the full player stand, in dp. The margins and the distances are Apple Music's,
 * read off a screen of 402 by 874. The line above the cover pushes everything down and takes up most
 * of the room Apple gives the volume, and the gaps share the rest. Vertical places are middles unless
 * they say otherwise. While it is [paired] the menu stands beside the heart under the large cover too.
 */
data class PlayerLayout(val size: Size, val safeTop: Float, val safeBottom: Float, val look: BarLook, val paired: Boolean) {
    /** The bar as it stands open with a song in it. */
    val bottomBar: BarGeometry get() = BarGeometry(size, 0f, 1f, safeBottom, look)

    val grabber: Float get() = safeTop + 9f

    /** The top of the line that says where the song plays from. */
    val source: Float get() = grabber + 11f

    /** The top of the small cover. */
    val corner: Float get() = grabber + 24f

    val cover: Rect
        get() {
            val top = source + 44f
            val room = modes - top - LINES_LARGE - GAPS * TIGHTEST
            // The screen has no size worth the name for a moment while it changes.
            val side = max(1f, min(size.width - COVER_MARGIN * 2, room))
            return Rect(Offset((size.width - side) / 2, top), Size(side, side))
        }

    /** How much the gaps stretch to fill this screen. */
    private val stretch: Float get() = (modes - cover.bottom - LINES_LARGE) / GAPS

    val title: Float get() = cover.bottom + GAP_TITLE * stretch
    val bar: Float get() = title + LINES_LARGE + GAP_BAR * stretch
    val transport: Float get() = bar + GAP_TRANSPORT * stretch
    val modes: Float get() = size.height - max(safeBottom, 8f) - 32f

    val cornerCover: Rect get() = Rect(Offset(MARGIN, corner), Size(CORNER_ART, CORNER_ART))

    /** The room between the header and the seek bar, where the lyrics and the queue scroll. */
    val pane: Rect
        get() {
            val top = corner + CORNER_ART + 8f
            return Rect(0f, top, size.width, bar - 18f)
        }

    /** The same down to the end of the screen, for lyrics that are read while the controls are away. */
    val page: Rect get() = Rect(0f, pane.top, size.width, size.height)

    companion object {
        /** From the edge of the screen to everything but the large cover. */
        const val MARGIN = 32f

        /** The side of a button beside the name or over the cover, and from the edge of the screen to the last one. */
        const val AID = 48f
        const val AID_MARGIN = 23f

        /** From the edge of the screen to the large cover, whose round corners make it look narrower. */
        const val COVER_MARGIN = 24f
        const val CORNER_ART = 72f

        /** From the title to the artist, in the middle of the player. */
        const val LINES_LARGE = 24f

        /** The gaps under the cover: to the title, from the artist to the bar, on to the buttons and on to the capsule. */
        private const val GAP_TITLE = 59f
        private const val GAP_BAR = 51f
        private const val GAP_TRANSPORT = 95f
        private const val GAP_MODES = 99f
        private const val GAPS = GAP_TITLE + GAP_BAR + GAP_TRANSPORT + GAP_MODES

        /** How far the gaps shrink on a low screen before the cover has to. */
        private const val TIGHTEST = 0.78f
    }
}

fun mix(a: Rect, b: Rect, t: Float): Rect =
    Rect(mix(a.left, b.left, t), mix(a.top, b.top, t), mix(a.right, b.right, t), mix(a.bottom, b.bottom, t))
