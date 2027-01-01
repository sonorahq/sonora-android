package org.sonorahq.sonora.shell

import android.view.animation.AnimationUtils
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext

/** How small the system's gesture for going back makes a page. */
internal const val PREVIEW = 0.9f

/** How far something follows a gesture for going back that has come so far, which is Android's `BackGestureInterpolator`. */
internal fun followed(progress: Float): Float = BACK.transform(progress.coerceIn(0f, 1f))
private val BACK = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)

/** How a page stands and how the one beneath it does, or a sum of such numbers. Lengths are in pixels. */
internal data class Stand(
    /** How far the middle of the page is from the middle of the screen. */
    val x: Float = 0f,
    val y: Float = 0f,
    val scale: Float = 0f,
    /** How far the page's own ground goes on past its left edge. */
    val fill: Float = 0f,
    /** The same of the page beneath. */
    val underX: Float = 0f,
    val underY: Float = 0f,
    val underScale: Float = 0f,
    /** How dark it is over the page beneath. */
    val dim: Float = 0f,
    /** How much of a card has turned into its cover. */
    val shrunk: Float = 0f,
    /** How clear the page is, which moves evenly and by a clock of its own. */
    val light: Float = 0f,
) {
    operator fun plus(o: Stand) = Stand(
        x + o.x, y + o.y, scale + o.scale, fill + o.fill, underX + o.underX, underY + o.underY, underScale + o.underScale,
        dim + o.dim, shrunk + o.shrunk, light + o.light,
    )

    operator fun minus(o: Stand) = this + o * -1f

    operator fun times(by: Float) = Stand(
        x * by, y * by, scale * by, fill * by, underX * by, underY * by, underScale * by, dim * by, shrunk * by, light * by,
    )

    val under: Offset get() = Offset(underX, underY)

    companion object {
        /** A page that is there whole, over one that is in its place too. */
        val Rest = Stand(scale = 1f, underScale = 1f, light = 1f)
        val Zero = Stand()
    }
}

/**
 * Moves a page and the one beneath it the way Android moves two activities. Opening and closing are its
 * `activity_open_enter`, `activity_open_exit`, `activity_close_enter` and `activity_close_exit`. The gesture for going
 * back and what follows it are `CrossActivityBackAnimation` and `DefaultCrossActivityBackAnimation` of its shell. Every way
 * begins where the page is drawn and with the speed it has, so each can be cut short by the next.
 */
internal open class Passage {
    var now by mutableStateOf(Stand.Rest)
        private set

    /** Whether the page is a window of its own with the corners of the screen, as the gesture makes it. */
    var loose by mutableStateOf(false)
        private set

    /** Whether the darkness is wholly the business of this passage and not of the page. */
    var dims by mutableStateOf(false)
        private set

    /** Whether everything is where it goes. A finger may still move that. */
    val done: Boolean get() = passed >= length

    /** Whether the page covers the one beneath as if nothing had moved it. */
    val whole: Boolean
        get() = done && abs(1 - now.scale) < 0.001f && abs(now.x) < 1 && abs(now.y) < 1 && now.light == 1f && now.shrunk == 0f

    private var goal = Stand.Rest

    /** What was left of the way there at its start, and the speed the page came with. */
    private var left = Stand.Zero
    private var carried = Stand.Zero
    private var speed = Stand.Zero

    private var passed = LENGTH
    private var length = LENGTH

    /** When the page starts to appear or to go, in seconds, and how much of it does in one. */
    private var wait = 0f
    private var fade = 0f

    /** How fast the finger was, in sizes of the page a second, which makes both pages smaller for a moment. */
    private var fling = 0f

    /** How far the finger has brought the gesture, when that was in milliseconds, and how much of it a second. */
    private var way = 0f
    private var at = 0L
    private var pace = 0f

    protected var screen = CardScreen()
        private set

    /** Whether a quick finger makes both pages smaller for a moment as it lets go. */
    protected open val squeezes = true

    /** Whether the gesture has the page beneath wait to the left of its place. Under a card, which goes back into its cover there, it does not. */
    private var aside = true

    /** Puts both pages where [stand] says, with nothing on its way. */
    fun put(stand: Stand) {
        now = stand
        goal = stand
        left = Stand.Zero
        carried = Stand.Zero
        speed = Stand.Zero
        passed = LENGTH
        length = LENGTH
        fade = 0f
        fling = 0f
        dims = false
        loose = false
    }

    /** Puts the page where one that opens comes from. */
    fun enter(screen: CardScreen) {
        val aside = ASIDE * screen.density
        put(Stand(x = aside, scale = 1f, fill = aside, underScale = 1f))
    }

    /** Brings the page to its place from wherever it is. The one beneath makes room, except under a card, which grows out of it. */
    fun open(screen: CardScreen, aside: Boolean = true, shade: Float = 0f) {
        val fresh = now.light == 0f && !loose
        undim(shade)
        aim(Stand.Rest.copy(underX = if (aside) -ASIDE * screen.density else 0f), wait = if (fresh) IN else 0f, fade = 1 / FADE)
    }

    /** Takes the page away as a tap on the way back does. [whole] tells that it lies at rest over the one beneath. */
    fun close(screen: CardScreen, whole: Boolean) {
        val aside = ASIDE * screen.density
        if (whole) put(Stand.Rest.copy(underX = -aside))
        undim(0f)
        aim(Stand(x = aside, scale = 1f, fill = if (loose) 0f else aside, underScale = 1f), wait = if (whole) OUT else 0f, fade = -1 / FADE)
    }

    /**
     * Takes hold of both pages for the gesture, from where they are drawn. A page that was moved by something else is at
     * [stand], [speed] fast. One that is there [whole] covers the one beneath, which comes in from [aside] or stays where it is.
     */
    fun grab(screen: CardScreen, whole: Boolean, aside: Boolean = true, stand: Stand = now, speed: Stand = this.speed) {
        this.screen = screen
        this.aside = aside
        this.speed = speed
        now = stand
        dims = true
        loose = true
        way = 0f
        at = 0L
        pace = 0f
        aim(preview(0f, left = true, drop = 0f), fade = 1 / FADE)
        if (!whole) return
        // Nothing of the page beneath is in sight yet, so it takes its place there at once.
        left = Stand.Zero
        carried = Stand.Zero
        passed = length
        now = goal
    }

    /**
     * Follows the gesture, whose way is [progress] from 0 to 1. The finger came from the [left] edge or the right one and
     * has gone [drop] pixels down.
     */
    fun follow(progress: Float, left: Boolean, drop: Float) {
        // Every event comes with a frame, so the time of that is the time of the event.
        val time = AnimationUtils.currentAnimationTimeMillis()
        if (at != 0L && time > at) pace = (progress - way) * 1000 / (time - at)
        if (time > at) {
            way = progress
            at = time
        }
        goal = preview(progress, left, drop)
        now = drawn()
    }

    /** The two pages under a finger, which get smaller together. */
    protected open fun preview(progress: Float, left: Boolean, drop: Float): Stand {
        val way = followed(progress)
        val scale = mix(1f, PREVIEW, way)
        val push = if (left) screen.size.width * (1 - PREVIEW) / 2 - RIM * screen.density else 0f
        val half = screen.size.height / 2
        val part = (abs(drop) / half).coerceAtMost(1f)
        val room = (screen.size.height * (1 - scale) / 2 - RIM * screen.density).coerceAtLeast(0f)
        // The square is Android's `DecelerateInterpolator`.
        val y = room * (1 - (1 - part) * (1 - part)) * if (drop < 0) -1 else 1
        return Stand(
            x = push * way, y = y, scale = scale,
            underX = if (aside) -ASIDE * screen.density else 0f, underY = y, underScale = scale,
            dim = screen.dim, light = 1f,
        )
    }

    /**
     * Takes the page away once the gesture is meant. A page that [flies] off by itself leaves only the one beneath to
     * this, which is back in its place after [length] seconds.
     */
    fun commit(length: Float = LENGTH, flies: Boolean = false) {
        speed = Stand.Zero
        val edge = now.x - screen.size.width * now.scale / 2 + screen.size.width / 2
        val goal = if (flies) Stand.Rest else Stand(x = edge + ASIDE * screen.density, scale = 1f, underScale = 1f)
        // A gesture as short as a flick still gives the pages a little push.
        val push = if (followed(way) < 0.1f) SLOWEST else pace
        aim(goal, length = length, fade = if (flies) 1 / FADE else -1 / GONE)
        if (squeezes) fling = -push.coerceIn(0f, FASTEST)
    }

    /** Leaves the darkness to the page again, which has [shade] of its own. */
    private fun undim(shade: Float) {
        if (dims) now = now.copy(dim = now.dim - shade)
        dims = false
    }

    private fun aim(goal: Stand, length: Float = LENGTH, wait: Float = 0f, fade: Float) {
        this.goal = goal
        this.length = length
        this.wait = wait
        this.fade = fade
        left = now - goal
        carried = speed
        passed = 0f
        fling = 0f
    }

    /** Moves everything on by [time] seconds. */
    fun step(time: Float) {
        if (done && speed === Stand.Zero) return
        val was = drawn()
        passed += time
        now = drawn()
        speed = if (done) Stand.Zero else (now - was) * (1 / time)
    }

    private fun drawn(): Stand {
        val light = (goal.light + left.light + fade * (passed - wait).coerceAtLeast(0f)).coerceIn(0f, 1f)
        if (done) return goal.copy(light = if (fade == 0f) goal.light else light)
        val part = (passed / length).coerceAtMost(1f)
        val here = goal + left * (1 - EMPHASIZED(part)) + carried * (passed * exp(-passed / CARRY))
        val push = squeezed()
        return here.copy(scale = here.scale * push, underScale = here.underScale * push, dim = goal.dim + left.dim * (1 - part), light = light)
    }

    /** How much smaller the speed of the finger makes both pages at this moment. That is a spring which comes back to 1 and stays there. */
    private fun squeezed(): Float {
        if (fling == 0f) return 1f
        val own = sqrt(STIFFNESS)
        val swing = own * sqrt(1 - DAMPING * DAMPING)
        if (swing * passed >= PI) return 1f
        return 1 + fling / swing * exp(-DAMPING * own * passed) * sin(swing * passed)
    }

    companion object {
        /** The length of every way in seconds. */
        const val LENGTH = 0.45f

        /** How far aside a page comes from and the one beneath it goes, in dp. */
        const val ASIDE = 96f

        /** How close the gesture brings a page to the edge of the screen, in dp. */
        const val RIM = 8f

        /** When a page begins to appear and to go, and how long both take, in seconds. */
        private const val IN = 0.05f
        private const val OUT = 0.035f
        private const val FADE = 0.083f

        /** How long a page takes to go after the gesture, which is a fifth of the way. */
        private const val GONE = LENGTH / 5

        /** The spring that a quick gesture pushes, and how fast that may be, in sizes of a page a second. */
        private const val STIFFNESS = 200f
        private const val DAMPING = 0.75f
        private const val SLOWEST = 1.2f
        private const val FASTEST = 10f

        /** How long the speed of what was cut short is still felt, in seconds. */
        private const val CARRY = 0.05f

        /** Android's `fast_out_extra_slow_in`, whose two halves meet at a sixth of the time and two fifths of the way. */
        private val EMPHASIZED = { part: Float ->
            if (part < 1 / 6f) 0.4f * RISE.transform(part * 6) else 0.4f + 0.6f * FALL.transform((part * 6 - 1) / 5)
        }
        private val RISE = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
        private val FALL = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    }
}

/**
 * Calls [step] a frame with the seconds that passed, until it returns false. Animations made slower or quicker in the
 * developer options are so here too, and with none of them the first frame ends everything.
 */
internal suspend fun eachFrame(step: (Float) -> Boolean) {
    val slow = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
    var last = 0L
    while (true) {
        val time = withFrameNanos { it }
        val passed = if (last == 0L) 1f / 120 else (time - last) / 1e9f
        last = time
        // A frame that came late moves everything on by a little, never by a leap.
        if (!step(if (slow > 0) (passed / slow).coerceIn(1f / 240 / slow, 1f / 30) else 1f)) return
    }
}
