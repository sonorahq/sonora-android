package org.sonorahq.sonora.shell

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import org.sonorahq.sonora.look.Radius

/** How strongly a part shows and how far it is from where it rests. */
class Shown(val light: Float, val shift: Offset = Offset.Zero)

/** Where everything on the stage stands for one set of numbers, in dp. It is only sums. */
class StagePose(numbers: StageNumbers, val layout: PlayerLayout, tab: TabID, resident: TabID) {
    private val size = layout.size

    /** How far the player is open, from 0 to 1. */
    val open = numbers[StageNumber.Open].coerceIn(0f, 1f)
    private val song = numbers[StageNumber.Song]
    private val corner = numbers[StageNumber.Corner]
    /** How far the gesture for going back has what lies under the small cover, and how far that cover is in its corner then. */
    private val lean = numbers[StageNumber.Lean].coerceIn(0f, 1f)
    private val nook = corner * (1 - LEANS * lean)
    val bar = BarGeometry(size, numbers[StageNumber.Fold], song, layout.safeBottom, layout.look, numbers[StageNumber.Away])

    /** How far the gesture for going back has the player, and how small it makes that, which is as small as a page gets. */
    val dip = numbers[StageNumber.Dip].coerceIn(0f, 1f)
    val shrink = mix(1f, PREVIEW, dip)

    /** The bar, which grows into the player. Under that gesture it stands closer to the lower edge, where it goes. */
    val slab: Rect = bar.slab(open).let { whole ->
        val top = whole.top + whole.height * (1 - shrink) - Passage.RIM * dip * open
        Rect(Offset(whole.left + whole.width * (1 - shrink) / 2, top), whole.size * shrink)
    }

    /** How round its corners are, of which a docked bar shows the upper ones alone. The open player fills the screen to its edges, so they grow as it comes off its place. */
    val radius: Float = mix(bar.radius, Radius.HERO, open) * max(segment(1 - open, 0f, 0.08f), segment(dip, 0f, 0.4f))

    /** How round the lower ones are, which only that gesture brings into sight where the bar is docked. */
    val foot: Float = if (layout.look == BarLook.Docked) radius * segment(dip, 0f, 0.4f) else radius
    val glassLight: Float = if (open < SOLID) bar.ground else 0f

    /** The pieces beside the song's, which go under the bar as that rises. */
    val drop: Rect
    val search: Rect?
    val beadLight: Float = if (open < SOLID) 1f else 0f

    /** How far the bar's top edge has risen, which everything of the bar rides on. */
    private val rise = slab.top - bar.main.top

    val rowTop: Float = bar.row.top + rise
    val rowLight: Float = bar.light * (1 - segment(open, 0f, 0.1f))

    /** Where the tabs are, which stay behind as the slab rises, and the pill behind the current one. */
    val tabs: List<TabPlace>
    val pill: Rect
    val pillLight: Float

    val cover: Rect
    /** The highest spectrum crest follows the cover and reaches the safe top when the lyrics open. */
    val spectrumTop = mix(
        layout.cover.bottom - layout.cover.height * 0.2f,
        mix(layout.cornerCover.bottom, layout.safeTop, numbers[StageNumber.Lyrics].coerceIn(0f, 1f)),
        nook.coerceIn(0f, 1f),
    )
    val coverRadius: Float
    val coverShadow: Float
    val coverLight: Float = bar.light
    val slide: Float = numbers[StageNumber.Slide]
    val turn: Float = numbers[StageNumber.Turn]

    val backdrop: Float = if (song > 0) segment(open, 0f, SOLID) else 0f

    /**
     * How much of the player's words and buttons shows. They are there early, since words that fade
     * halfway up the screen look like ghosts.
     */
    val content: Float = if (song > 0) segment(open, 0.08f, 0.42f) else 0f

    /** The handle, which waits until the cover has passed it. */
    val grabber: Float = segment(open, 0.35f, 0.6f)
    val source: Float = (1 - segment(corner, 0f, 0.5f)) * segment(open, 0.72f, 0.95f)

    /** The title under the large cover and the one beside the small cover. */
    val large: Shown
    val small: Shown

    /** How far the heart makes room for the menu beside it, and the middle of both. */
    val aids: Offset

    /** How much of that menu shows. */
    val menu: Float

    /** Each can be read before the cover is in its corner, and one fades into the other in about 0.1 s. */
    val lyrics = pane(numbers[StageNumber.Lyrics])
    val queue = pane(numbers[StageNumber.Queue])
    val comments = pane(numbers[StageNumber.Comments])

    val controls: Shown

    /** Where the lyrics fade out at either end, in shares of the page. */
    val fade: List<Float>

    init {
        val out = 1 - segment(open, 0f, SOLID)
        drop = bar.beside(bar.drop, slab, out)
        search = bar.search?.let { bar.beside(it, slab, out) }
        // What lies on the drop rides on it, as far as that has come off the bar.
        val ride = (drop.center - bar.drop.center) * when (layout.look) {
            BarLook.Docked -> 0f
            BarLook.Separate -> 1f
            BarLook.Plain -> bar.fold
        }
        val stays = 1 - segment(open, 0f, 0.14f)
        tabs = TabID.entries.map {
            val place = bar.icon(it, selected = it == if (layout.look == BarLook.Separate) resident else tab)
            val shift = if (it == TabID.Search && search != null) search.center - place.centre else ride
            TabPlace(place.centre + shift, place.scale, place.light * stays)
        }
        pill = bar.pill(numbers[StageNumber.Lens]).translate(ride)
        pillLight = bar.pillLight * stays * if (tab == TabID.Search) 0f else 1f

        val little = Rect(bar.row.topLeft.copy(y = rowTop), Size(bar.art, bar.art))
        val big = mix(layout.cover, layout.cornerCover, nook).let { Rect(it.topLeft * shrink + slab.topLeft, it.size * shrink) }
        // The cover keeps its size for most of a pull and goes into the bar at the end of it.
        val grown = 1 - (1 - open) * (1 - open)
        cover = mix(little, big, grown)
        coverRadius = mix(Radius.THUMB, mix(Radius.HERO, 16f, nook) * shrink, grown)
        coverShadow = segment(open, 0.2f, 1f) * mix(0.36f, 0.26f, corner)

        val half = PlayerLayout.LINES_LARGE / 2
        // A small cover that grows under the gesture for going back pushes the words beside it along.
        val pushed = mix(layout.cover, layout.cornerCover, nook).let { grown ->
            val still = mix(layout.cover, layout.cornerCover, corner)
            Offset(grown.right - still.right, grown.center.y - still.center.y)
        }
        val middle = mix(layout.title + half, layout.cornerCover.center.y, corner) + pushed.y
        val across = PlayerLayout.CORNER_ART + 13f
        large = Shown(1 - segment(corner, 0f, 0.3f), Offset(across * corner, middle - layout.title - half))
        small = Shown(segment(corner, 0.65f, 1f), Offset(across * (corner - 1) + pushed.x, middle - layout.cornerCover.center.y))
        aids = Offset(-PlayerLayout.AID * if (layout.paired) 1f else corner, middle)
        menu = if (layout.paired) 1f else small.light

        val aside = numbers[StageNumber.Aside]
        controls = Shown(1 - aside, Offset(0f, if (Calm.on) 0f else 24 * aside))
        val (pane, page) = layout.pane.height to layout.page.height
        fade = listOf(
            0f,
            0.06f * pane,
            mix(0.82f * pane, page - 0.45f * pane, aside),
            mix(pane, page - 20f, aside),
        ).map { it / page }
    }

    /** The lyrics, the queue or the comments, of which so much [shows]. */
    private fun pane(shows: Float) = Shown(segment(shows, 0.2f, 0.9f) * (1 - lean / 2), Offset(0f, 18 * (1 - shows * (1 - lean / 2))))

    /**
     * The outline of the glass the song lies on, at [density] pixels a dp. A floating slab has its drop in it, and while that
     * parts from it hollows on both sides of the gap join them by a neck, the way liquid does.
     */
    fun glass(density: Float): Path {
        val slab = slab.scaled(density)
        val round = min(radius * density, min(slab.height, slab.width) / 2)
        val path = slabPath(slab, round)
        if (layout.look != BarLook.Plain || bar.fold <= 0) return path
        val drop = drop.scaled(density)
        path.addPath(slabPath(drop, drop.height / 2))
        if (open <= 0) neck(slab, round, drop, bar.pull * density)?.let(path::addPath)
        return path
    }

    /** The outline of the pieces with the tabs and the search, where they have some of their own. */
    fun beads(density: Float): Path = Path().apply {
        for (piece in listOfNotNull(drop, search)) piece.scaled(density).let { addPath(slabPath(it, it.height / 2)) }
    }

    companion object {
        /** How far the player has to be open before its own background hides the bar's glass. */
        const val SOLID = 0.15f

        /** How much of its way to the large one a small cover goes with that gesture, which leaves the words beside it their room. */
        private const val LEANS = 0.08f
    }
}

private fun Rect.scaled(by: Float) = Rect(left * by, top * by, right * by, bottom * by)

/**
 * A rounded rectangle with smooth corners, made of the same pieces whatever its size and
 * radius. Its smoothness runs out little by little until a corner is a plain quarter of a circle.
 */
fun slabPath(rect: Rect, radius: Float): Path {
    val path = Path()
    val half = min(rect.width, rect.height) / 2
    if (half <= 0) return path
    val quarter = HALF_TURN / 4
    val round = max(0.01f, min(radius, half))
    // How far a corner reaches along its sides, beyond its radius and in shares of it.
    val smooth = min(0.6f, half / round - 1)
    val turn = quarter * smooth
    val long = round * (1 + smooth)
    // Each corner is an arc between two curves that lead into the sides. The first control points are
    // counted along the side, the last one also into the corner.
    val chord = sin(quarter * (1 - smooth)) * round * sqrt(2f)
    val near = round * tan(turn / 2) * cos(turn)
    val deep = near * tan(turn)
    val part = (long - chord - near - deep) / 3
    val handle = round * 4 / 3 * tan(HALF_TURN / 2 * (1 - smooth) / 4)

    /** Draws the corner at [tip], coming along [way] and leaving along [next]. */
    fun corner(tip: Offset, way: Offset, next: Offset) {
        fun at(along: Float, into: Float) = tip + way * along + next * into
        fun curve(one: Offset, two: Offset, to: Offset) = path.cubicTo(one.x, one.y, two.x, two.y, to.x, to.y)
        val from = at(-long, 0f)
        path.lineTo(from.x, from.y)
        val along = -long + part * 3 + near
        curve(at(-long + part * 2, 0f), at(-long + part * 3, 0f), at(along, deep))
        curve(
            at(along + cos(turn) * handle, deep + sin(turn) * handle),
            at(-deep - sin(turn) * handle, -along - cos(turn) * handle),
            at(-deep, -along),
        )
        curve(at(0f, long - part * 3), at(0f, long - part * 2), at(0f, long))
    }
    val (right, down) = Offset(1f, 0f) to Offset(0f, 1f)
    path.moveTo(rect.center.x, rect.top)
    corner(rect.topRight, right, down)
    corner(rect.bottomRight, down, -right)
    corner(rect.bottomLeft, -right, -down)
    corner(rect.topLeft, -down, right)
    path.close()
    return path
}

/**
 * The neck between the bar and its drop, or null where the drop still hides in the bar or has already
 * come off it. Each side of it is an arc that touches the drop and the bar's left end.
 */
private fun neck(slab: Rect, round: Float, drop: Rect, pull: Float): Path? {
    val hollow = pull * 0.9f
    val reach = drop.width / 2 + hollow
    if (hollow <= 0.5f || drop.left >= slab.left) return null

    /** The middle of the arc above the drop, or below it with [way] 1. */
    fun arc(way: Float): Offset? {
        val x = slab.left - hollow
        val square = reach * reach - (drop.center.x - x) * (drop.center.x - x)
        val end = if (way < 0) slab.top + round else slab.bottom - round
        if (square > 0) {
            val y = drop.center.y + way * sqrt(square)
            if ((end - y) * way >= 0) return Offset(x, y)
        }
        // It lies beside the bar's round corner instead of its straight end.
        val (dx, dy) = Offset(slab.left + round, end) - drop.center
        val apart = max(0.01f, hypot(dx, dy))
        val along = (apart * apart + reach * reach - (round + hollow) * (round + hollow)) / (2 * apart)
        if (along >= reach) return null
        val off = sqrt(reach * reach - along * along) * way
        return drop.center + Offset(dx / apart * along - dy / apart * off, dy / apart * along + dx / apart * off)
    }
    val top = arc(-1f) ?: return null
    val low = arc(1f) ?: return null
    if (low.y - top.y <= hollow * 2) return null

    /** The angles at which an arc touches the drop and the bar. */
    fun touches(at: Offset): Pair<Float, Float> {
        val near = Offset(slab.left + round, at.y.coerceIn(slab.top + round, max(slab.top + round, slab.bottom - round)))
        return atan2(drop.center.y - at.y, drop.center.x - at.x) to atan2(near.y - at.y, near.x - at.x)
    }

    /** Goes round [centre] against the clock from one angle to the other. */
    fun Path.around(centre: Offset, from: Float, to: Float, start: Boolean) {
        val whole = (2 * PI).toFloat()
        var sweep = to - from
        while (sweep > 0) sweep -= whole
        val degrees = 180f / HALF_TURN
        arcTo(Rect(centre, hollow), from * degrees, sweep * degrees, forceMoveTo = start)
    }
    val (above, below) = touches(top) to touches(low)
    return Path().apply {
        around(top, above.first, above.second, start = true)
        around(low, below.second, below.first, start = false)
        close()
    }
}
