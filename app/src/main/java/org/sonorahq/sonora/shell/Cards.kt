package org.sonorahq.sonora.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.layout.LayoutCoordinates
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlinx.coroutines.flow.first
import org.sonorahq.sonora.model.Route

/**
 * One cover that a page can grow out of and shrink back into. The link around the cover owns it, and it
 * lives only as long as the link is part of its list.
 */
class CardSource {
    /** Whether a page holds this cover at the moment, which leaves its place in the list empty. */
    var lifted by mutableStateOf(false)
        internal set

    /** The page the cover opens. */
    var route: Route? = null

    /** How round the cover is, in pixels. */
    var radius = 0f
    var round = false

    /** The page the cover is on, or null on the first page of a tab. */
    var page: PageCard? = null

    /** The place of the cover in the layout, or null once it is gone. */
    var place: LayoutCoordinates? = null

    /** The pile the cover is in, whose floor beneath the page the places below are measured on. */
    var stack: CardStack? = null

    private val floor: LayoutCoordinates?
        get() = (page?.floor ?: stack?.floor.takeIf { page == null })?.takeIf(LayoutCoordinates::isAttached)

    /**
     * Where the cover is drawn at this moment, or null once it is gone. This leaves out how far the page over it has
     * moved its own aside, see [Passage].
     */
    val frame: Rect?
        get() {
            val at = place?.takeIf(LayoutCoordinates::isAttached) ?: return null
            return floor?.localBoundingBoxOf(at, clipBounds = false)?.takeIf { it.width > 1 }
        }

    /** How the page of the cover stands under the one that lies on it, which may be another one than the cover opens. */
    internal val stand: Stand
        get() = stack?.run { cards.getOrNull(page?.let(cards::indexOf)?.plus(1) ?: 0) }?.takeIf(PageCard::moving)?.passage?.now ?: Stand.Rest

    /** The part of [frame] that no list cuts off. */
    private val clear: Rect?
        get() = place?.takeIf(LayoutCoordinates::isAttached)?.let { floor?.localBoundingBoxOf(it, clipBounds = true) }

    /** The shade of the page the cover is on. */
    var eaves: Eaves? = null

    private val strip: Rect? get() = floor?.let { eaves?.strip(it) }

    /** Where the list of the cover begins, over which nothing of it shows. A list that dropped a cover it scrolled past still has that. */
    private val edge: Float
        get() {
            strip?.let { return it.top }
            val whole = frame ?: return 0f
            return clear?.top?.takeIf { it > whole.top + 0.5f } ?: 0f
        }

    /** Whether the list has scrolled the cover out over its upper end. */
    val gone: Boolean get() = frame.let { it == null || it.bottom <= edge }

    /** What the page hides of the cover at the top of its list, or null while all of it is in sight. */
    val cut: Cut?
        get() {
            val whole = frame
            val light = eaves?.light?.invoke() ?: 0f
            val strip = strip?.takeIf { light > 0 }
            return Cut(edge, strip, eaves?.solid ?: 0f, light).takeIf { whole == null || it.end > whole.top }
        }

    /** The part of the cover that is on [screen] and under no app bar. */
    fun seen(screen: Rect): Rect? {
        val part = clear?.intersect(screen) ?: return null
        val strip = eaves?.takeIf { it.light() > 0.5f }?.let { strip } ?: return part
        return part.copy(top = maxOf(part.top, strip.top + strip.height * eaves!!.solid))
    }
}

/**
 * The screen a card moves on, in pixels. [density] is how many of them make a dp, [corner] how round the glass is and [dim]
 * how dark the gesture for going back makes the page beneath.
 */
data class CardScreen(val size: Size = Size.Zero, val density: Float = 1f, val corner: Float = 0f, val dim: Float = 0f) {
    val middle: Offset get() = size.center
}

/** How a page stands between its cover and the whole screen. */
data class CardPose(
    /** The middle of the visible part, on the screen. */
    val centre: Offset = Offset.Zero,
    val scale: Float = 1f,
    /** 0 is the whole page, 1 nothing but its cover. */
    val shrunk: Float = 0f,
    /** Fades the page where the phone asks for less motion. */
    val opacity: Float = 1f,
)

/** The numbers of a pose, for the sums of a spring. */
private class Sum(val x: Float, val y: Float, val scale: Float, val shrunk: Float, val opacity: Float) {
    constructor(pose: CardPose) : this(pose.centre.x, pose.centre.y, pose.scale, pose.shrunk, pose.opacity)

    operator fun plus(o: Sum) = Sum(x + o.x, y + o.y, scale + o.scale, shrunk + o.shrunk, opacity + o.opacity)
    operator fun minus(o: Sum) = Sum(x - o.x, y - o.y, scale - o.scale, shrunk - o.shrunk, opacity - o.opacity)
    operator fun times(by: Float) = Sum(x * by, y * by, scale * by, shrunk * by, opacity * by)
    fun pose() = CardPose(Offset(x, y), scale, shrunk, opacity)

    companion object {
        val Zero = Sum(0f, 0f, 0f, 0f, 0f)
    }
}

/**
 * An open page and its place on the screen. A finger moves it directly and a spring takes over with the
 * finger's speed, a step a frame, so it can be caught wherever it is drawn. A closed one is kept for a while and
 * opened again as it is.
 */
class PageCard internal constructor(route: Route, private val stack: CardStack) {
    /** Whether the page has its cover in sight and shrinks into it, or comes and goes as the system's own pages do. */
    enum class Manner { Card, Slide }

    private enum class Goal { Rest, Source, Away }

    /** The link the page was opened by last. Links to a page may name it differently. */
    var route by mutableStateOf(route)
        private set

    /** The way of the system, which a page without a cover goes whole. Under a card it moves only the page beneath. */
    internal val passage = Passage()

    /** Where the page lies in the pile, whatever its own way does to it. */
    var floor: LayoutCoordinates? = null

    /** Whether the page is on its way as the system's own pages are. */
    val slides: Boolean get() = moving && manner == Manner.Slide

    /** How round the corners of the screen are, which are those of a page the gesture holds, in pixels. */
    val corner: Float get() = screen.corner

    /** How dark this page makes the one beneath it. */
    val dim: Float
        get() = passage.now.dim + if (passage.dims) 0f else shade

    /** The darkness a card comes with. It is gone as the card lands on its cover or leaves the screen. */
    private val shade: Float
        get() {
            if (manner == Manner.Slide || screen.size.width <= 0) return 0f
            val away = (pose.centre - screen.middle).getDistance()
            return pose.opacity * 0.5f * (1 - pose.shrunk.coerceIn(0f, 1f)) * (1 - away / screen.size.width).coerceIn(0f, 1f)
        }

    /** The page this one was opened from, or null for the first page of the tab. */
    private var below: PageCard? = null

    /** Whether the page is worth keeping once it is closed. One that did not load is made anew instead. */
    var keeps = true

    /** Whether the page is closed and kept out of sight. */
    var shut by mutableStateOf(false)
        internal set

    /** Goes up when a closed page is opened again, for what may have changed meanwhile. */
    var visits by mutableIntStateOf(0)
        private set

    /** When the page was closed. The clock on the wall counts, since the others stand still while a phone sleeps. */
    internal var closed = 0L

    var pose by mutableStateOf(CardPose(opacity = 0f))
        private set
    var manner by mutableStateOf(Manner.Card)
        private set

    /** Whether the page is anywhere but at rest over the whole screen. */
    var moving by mutableStateOf(true)
        private set

    /** Whether the page is on its way out. The pages under it already answer the finger. */
    var leaving by mutableStateOf(false)
        private set

    /** Whether it turns into its own cover, or into the visible page as a picture when the cover has scrolled away. */
    var keepsCover by mutableStateOf(true)
        private set

    /** Whether the page has come to its place since it was opened, wherever a finger has it now. */
    var near by mutableStateOf(false)
        private set

    /** Whether the page is within a few points of its place. */
    private var close by mutableStateOf(false)

    /** Where the page's large cover is on the screen of the page, which its header reports as it scrolls. */
    var hero: Rect? = null
    var source: CardSource? = null
        private set

    private var goal = Goal.Rest

    /** Where the page goes. A cover in a list that scrolls takes this along. */
    private var end = Sum.Zero

    /** What is left of the way there, and how fast that changes. */
    private var way = Sum.Zero
    private var speed = Sum.Zero

    /** The seconds since the page set off. */
    private var flown = 0f
    private var landed = false

    /** Where the cover to go back to was seen last, and whether its list has scrolled it away for good. */
    private var seat: Rect? = null
    private var lost = false
    private var started = false
    private var waited = 0

    /** Whether the system's gesture for going back has the page. */
    private var gripped by mutableStateOf(false)

    /** Whether a touch goes through the page to the one under it, since a page on its way out is no longer what a finger means. */
    val passes: Boolean get() = leaving && !gripped

    /** Counts up whenever the page sets off, which starts [run] again. */
    var runs by mutableIntStateOf(0)
        private set

    private val screen: CardScreen get() = stack.screen
    private val rest: CardPose get() = CardPose(screen.middle)
    private fun dp(value: Float) = value * screen.density

    /** The square of the page that ends up on the cover it came from, on the page's own screen. */
    val core: Rect get() = if (leaving) face else grown ?: face
    private var grown: Rect? = null

    /** Where the page shows its cover at this moment. */
    val face: Rect
        get() {
            val middle = screen.middle
            if (!keepsCover) return Rect(0f, middle.y - middle.x, screen.size.width, middle.y + middle.x)
            return hero ?: Rect(Offset(middle.x - dp(122f), 0f), Size(dp(244f), dp(244f)))
        }

    /**
     * The cover to go back to: the one that was tapped while it still opens this page, else another one of
     * the same page in sight.
     */
    private fun landing(): Rect? {
        inSight(source)?.let { return it }
        if (source == null) return null
        val other = stack.sources.firstOrNull { it.route == route && it.page === below && inSight(it) != null } ?: return null
        source?.lifted = false
        source = other
        return inSight(other)
    }

    private fun inSight(source: CardSource?): Rect? {
        val frame = source?.takeIf { it.route == route }?.frame ?: return null
        val seen = source.seen(Rect(Offset.Zero, screen.size)) ?: return null
        return frame.takeIf { seen.width > 1 && seen.height > 1 }
    }

    /** The page drawn as nothing but its cover, exactly over [frame] of the page beneath, wherever that stands. */
    private fun over(frame: Rect): CardPose {
        val under = source?.stand ?: Stand.Rest
        return CardPose(screen.middle + under.under + (frame.center - screen.middle) * under.underScale, frame.width * under.underScale / core.width, 1f)
    }

    /**
     * Returns once the page is as good as at rest, or gone. Whatever is heavy to build waits for this. The spring
     * takes a third of its time for the last few points, which nobody sees and nothing has to wait for. A page that a
     * finger took off its place is not at rest until it is back.
     */
    suspend fun rests() {
        snapshotFlow { !moving || close }.first { it }
    }

    /** Puts the page where every page starts, whether it is new or was closed before. */
    internal fun start(route: Route, source: CardSource?, below: PageCard?) {
        this.route = route
        this.source = source
        this.below = below
        if (shut) visits += 1
        shut = false
        pose = CardPose(opacity = 0f)
        manner = Manner.Card
        moving = true
        leaving = false
        keepsCover = true
        near = false
        close = false
        hero = null
        grown = null
        gripped = false
        speed = Sum.Zero
        started = false
        waited = 0
        passage.put(Stand.Rest)
    }

    /** Sends the page from where it is drawn to [pose], with whatever speed it has. */
    private fun aim(goal: Goal, pose: CardPose) {
        this.goal = goal
        end = Sum(pose)
        way = Sum(this.pose) - end
        flown = 0f
        landed = false
        seat = null
        lost = false
    }

    /** Brings the page to rest, from its cover when it has only just been opened. */
    internal fun open() {
        leaving = false
        if (started && Calm.on) return settle()
        if (started) {
            if (lost) pose = pose.copy(opacity = 1f)
            passage.open(screen, aside = manner == Manner.Slide, shade = shade)
            aim(Goal.Rest, rest)
        }
        moving = true
        runs += 1
    }

    /** Whether the page is laid out, so that its cover is known and can sit on the tapped one. */
    private val known: Boolean get() = screen.size.width > 0 && (hero != null || source == null || route.cover == null)

    private fun enter() {
        started = true
        if (Calm.on) return settle()
        val frame = landing()
        if (frame != null) {
            source?.lifted = true
            grown = face
            pose = over(frame)
        } else {
            manner = Manner.Slide
            passage.enter(screen)
            passage.open(screen)
            follow()
        }
        aim(Goal.Rest, rest)
    }

    /** Draws the page where the way of the system has it. */
    private fun follow() {
        val now = passage.now
        pose = CardPose(screen.middle + Offset(now.x, now.y), now.scale, now.shrunk, now.light)
    }

    /** Sends the page back into its cover, or away as the system does when its cover is not there. */
    fun close() = leave()

    /** Sends the page off sideways even though its cover may be in sight, for a page whose cover is on another page that goes away too. */
    internal fun slideOff() = leave(home = false)

    private fun leave(home: Boolean = true) {
        if (passes) return
        val frame = if (home) landing() else null
        // A cover that went out of the list under the finger leaves a whole page, which goes the other way then.
        val whole = !moving
        if (whole || gripped && frame == null && pose.shrunk == 0f) manner = if (frame != null) Manner.Card else Manner.Slide
        val meant = gripped
        gripped = false
        leaving = true
        near = false
        close = false
        moving = true
        if (Calm.on) {
            settle()
            return stack.leaves()
        }
        if (manner == Manner.Slide) {
            source?.lifted = false
            goal = Goal.Away
            if (meant) passage.commit() else passage.close(screen, whole)
        } else if (frame != null) {
            if (pose.shrunk < 0.05f) keepsCover = (hero?.center?.y ?: 0f) > dp(20f)
            source?.lifted = true
            if (meant) passage.commit(LONGEST, flies = true)
            aim(Goal.Source, over(frame))
        } else {
            source?.lifted = false
            if (meant) passage.commit(LONGEST, flies = true)
            aim(Goal.Away, beyond())
        }
        runs += 1
        stack.leaves()
    }

    /** A pose off the right side of the screen, far enough for the spring to still be fast when the last of the page leaves. */
    private fun beyond(): CardPose = pose.copy(centre = pose.centre.copy(x = pose.centre.x + (screen.size.width * (1 + pose.scale / 2) - pose.centre.x) * 1.3f))

    /** Takes the page off its place, and its cover out of the list when it is one that goes back into it. */
    private fun lift() {
        val frame = landing()
        if (!moving) manner = if (frame != null) Manner.Card else Manner.Slide
        close = false
        moving = true
        source?.lifted = manner == Manner.Card && frame != null
    }

    /** Hands the page to the system's gesture for going back, from wherever it is drawn. Without animations it stays where it is, as the system's own pages do. */
    fun grip() {
        if (Calm.on) return
        if (!started) enter()
        val whole = !moving
        val card = manner == Manner.Card
        val dim = dim
        lift()
        if (whole || !card) {
            passage.grab(screen, whole, aside = !card)
        } else {
            val from = Stand(pose.centre.x - screen.middle.x, pose.centre.y - screen.middle.y, pose.scale, shrunk = pose.shrunk, light = pose.opacity)
            val under = passage.now
            passage.grab(
                screen, whole = false, aside = false, from.copy(underX = under.underX, underY = under.underY, underScale = under.underScale, dim = dim),
                Stand(speed.x, speed.y, speed.scale, shrunk = speed.shrunk),
            )
        }
        speed = Sum.Zero
        gripped = true
        leaving = false
        runs += 1
        follow()
    }

    /** Follows that gesture, see [Passage.follow]. */
    fun preview(progress: Float, left: Boolean, drop: Float) {
        if (!gripped) return
        passage.follow(progress, left, drop)
        follow()
    }

    /** Puts a page back that the system's gesture had moved but not dismissed. */
    fun stay() {
        if (!gripped) return
        gripped = false
        // The system has brought the page back by then, unless it was not at rest before.
        if (passage.whole) settle() else open()
    }

    /** Moves the page a step a frame until it is where it goes. The pile runs it again whenever [runs] changes. */
    internal suspend fun run() = eachFrame { time ->
        if (moving) step(time)
        moving
    }

    private fun step(time: Float) {
        if (screen.size.width <= 0) return
        if (!started) {
            waited += 1
            if (!known && waited <= 6) return
            enter()
            if (!moving) return
        }
        if (landed) return settle()
        passage.step(time)
        if (gripped || manner == Manner.Slide) {
            follow()
            if (gripped) return
            val off = passage.now
            if (goal == Goal.Rest && hypot(off.x, off.y) < dp(6f) && abs(1 - off.scale) < 0.015f) arrive()
            if (passage.done) settle()
            return
        }
        if (lost) {
            if (passage.done) settle()
            return
        }
        flown += time
        val steps = max(1, ceil(time * 480).toInt())
        val slice = time / steps
        repeat(steps) {
            speed -= (way * STIFFNESS + speed * DAMPING) * slice
            way += speed * slice
        }
        var left = way
        if (goal == Goal.Source) {
            // A cover that scrolled out of its list keeps the last place it was seen at.
            seat = source?.frame ?: seat
            seat?.let { end = Sum(over(it)) }
            left *= 1 - segment(flown, LONGEST * 0.7f, LONGEST)
        }
        pose = (end + left).pose()
        // There is nothing left to land on, and a cover over a list that runs on under it would hang in the air.
        if (goal == Goal.Source && pose.shrunk > 0.85f && source?.gone != false) {
            lost = true
            pose = pose.copy(opacity = 0f)
            if (passage.done) settle()
            return
        }
        if (goal == Goal.Rest && hypot(left.x, left.y) < dp(6f) && abs(left.scale) < 0.015f && abs(left.shrunk) < 0.015f) arrive()
        if (!arrived(left)) return
        if (goal != Goal.Source) return settle()
        // The last frame of the way shows the cover right where the list draws its own in the next one.
        landed = true
        way = Sum.Zero
        pose = end.pose()
    }

    /** Tells whoever waits for it that the page is as good as in its place. */
    private fun arrive() {
        near = true
        close = true
    }

    private fun arrived(left: Sum): Boolean {
        if (flown > 0.8f) return true
        // The page beneath has to be in its place too, or it would jump there as this one is gone.
        if (!passage.done) return false
        if (goal == Goal.Away) {
            val half = screen.size * pose.scale / 2f
            return pose.centre.x - half.width > screen.size.width || pose.centre.x + half.width < 0 ||
                pose.centre.y - half.height > screen.size.height || pose.centre.y + half.height < 0
        }
        // Anything the cover is off by as it gives way to the one in the list shows as a jump.
        if (goal == Goal.Source) return flown >= LONGEST || hypot(left.x, left.y) < OFF && abs(left.scale) * core.width < OFF
        return hypot(left.x, left.y) < dp(1f) && abs(left.scale) < 0.002f && abs(left.shrunk) < 0.004f &&
            abs(left.opacity) < 0.01f && hypot(speed.x, speed.y) < dp(20f)
    }

    private fun settle() {
        speed = Sum.Zero
        moving = false
        if (leaving) {
            source?.lifted = false
            stack.gone(this)
        } else {
            pose = rest
            keepsCover = true
            arrive()
            grown = null
            passage.put(Stand.Rest)
            source?.lifted = false
        }
    }

    /** Fills a screen that changed its size. */
    internal fun refit() {
        if (!moving) pose = rest
    }

    /** Drops the page at once, with nothing to see. */
    internal fun drop() {
        moving = false
        leaving = true
        source?.lifted = false
    }

    private companion object {
        /** The desktop's spring for everything a hand sets off. */
        const val STIFFNESS = 360f
        const val DAMPING = 38f

        /** A page is on its cover after this long, whatever the list with the cover does meanwhile. */
        const val LONGEST = 0.4f

        /** How far a cover may be from the one it lands on, in pixels. */
        const val OFF = 0.25f
    }
}

/**
 * The pages opened in one tab, the first one lowest. A page that leaves stays in the pile until it is off the screen.
 * The pages closed last are [kept] whole beside it, so one that is opened again is there with everything it had.
 * [stored] is told of each, which may be one too many.
 */
class CardStack(val tab: TabID, internal val leaves: () -> Unit, private val stored: () -> Unit) {
    val cards = mutableStateListOf<PageCard>()

    /** The closed pages that are kept, the one closed last at the end. */
    val kept = mutableStateListOf<PageCard>()
    var screen = CardScreen()
        set(value) {
            if (field == value) return
            field = value
            cards.forEach(PageCard::refit)
        }

    /** Where the first page of the tab lies, whatever a page over it does to it. */
    var floor: LayoutCoordinates? = null

    /** Every cover that may be on screen. */
    private val known = mutableSetOf<CardSource>()

    /** The page that answers the finger, or null when the tab's first page does. */
    val top: PageCard? get() = cards.lastOrNull { !it.leaving }

    /** How many pages at the bottom of the pile, the tab's own one included, are covered whole. */
    val covered: Int get() = cards.indexOfLast { !it.moving } + 1

    internal val sources: Set<CardSource> get() = known

    fun know(source: CardSource) {
        source.stack = this
        known += source
    }

    /** Lets go of a cover whose link has left its list. */
    fun forget(source: CardSource) {
        known -= source
    }

    fun open(route: Route, from: CardSource?) {
        val last = cards.lastOrNull()
        if (last != null && last.leaving && last.route.leadsTo(route)) return last.open()
        val below = top
        if (below?.route?.leadsTo(route) == true) return
        val card = take(route) ?: PageCard(route, this)
        card.start(route, from, below)
        cards += card
        card.open()
    }

    /** The kept page of a route, which is no longer beside the pile then, or null when it has to be made. */
    private fun take(route: Route): PageCard? {
        val now = System.currentTimeMillis()
        kept.removeAll { now - it.closed !in 0..FRESH }
        return kept.lastOrNull { it.route.leadsTo(route) }?.also(kept::remove)
    }

    /**
     * Goes back to the first page. One open page returns to its cover. The pages in between would only flash
     * by, so of several the top one slides off and shows the first page at once.
     */
    fun home() {
        val open = cards.filter { !it.leaving }
        val last = open.lastOrNull() ?: return
        if (open.size == 1) return last.close()
        open.dropLast(1).forEach {
            it.drop()
            gone(it)
        }
        last.slideOff()
    }

    /** Drops every page at once, open or kept. */
    fun clear() {
        kept.clear()
        if (cards.isEmpty()) return
        cards.forEach(PageCard::drop)
        cards.clear()
        leaves()
    }

    /** Takes a page out of the pile that is off the screen, and keeps it for the next time. */
    internal fun gone(card: PageCard) {
        cards.remove(card)
        // The settings are small and always as they are now.
        if (!card.keeps || card.route is Route.Settings) return
        kept.removeAll { it.route.leadsTo(card.route) }
        card.closed = System.currentTimeMillis()
        card.shut = true
        kept += card
        stored()
    }

    private companion object {
        /** How long a closed page is kept in milliseconds, which is as long as the core keeps what it read. */
        const val FRESH = 60 * 60 * 1000L
    }
}
