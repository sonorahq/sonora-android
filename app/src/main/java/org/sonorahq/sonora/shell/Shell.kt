package org.sonorahq.sonora.shell

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.max
import org.sonorahq.sonora.R
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.views.parts.Cover

/** The four places of the app in the bar. */
enum class TabID(@StringRes val title: Int, @DrawableRes val icon: Int) {
    Home(R.string.nav_home, R.drawable.ic_house),
    New(R.string.nav_novelty, R.drawable.ic_layout_grid),
    Library(R.string.sidebar_library, R.drawable.ic_library_big),
    Search(R.string.nav_search, R.drawable.ic_search),
}

/** What the player shows in its middle. */
enum class PlayerMode { Cover, Lyrics, Queue, Comments }

/**
 * Where the bar and the player stand. Both are one number between two poses in [motion], which a finger
 * moves directly and a spring finishes, so a gesture can be caught, turned round or let go at any point.
 * What views read here only changes when something starts or comes to rest. Distances are in dp.
 */
class Shell {
    var tab by mutableStateOf(TabID.Home)
        private set
    var mode by mutableStateOf(PlayerMode.Cover)
        private set

    /** The last open tab that is not the search, which keeps the pill where the search has a piece of its own. */
    var resident by mutableStateOf(TabID.Home)
        private set

    /** Goes up when the selected tab is tapped again on its first page, which scrolls it to the top. */
    val ascents = mutableStateMapOf<TabID, Int>()

    /** Whether any of the player is on screen. */
    var present by mutableStateOf(false)
        private set

    /** Whether the player and not the page is what the listener deals with. */
    var covering by mutableStateOf(false)
        private set

    /** Whether the player is resting fully open and the layers beneath it can sleep. */
    var covered by mutableStateOf(false)
        private set

    /** Whether the player's controls have made room for lyrics that are read ahead. */
    var aside by mutableStateOf(false)
        private set

    /** Whether a comment is being written in the player, whose controls make room for the keyboard meanwhile. */
    var writing by mutableStateOf(false)
        private set

    /** How often a finger has left the player. */
    var touches by mutableIntStateOf(0)
        private set
    var pressed by mutableStateOf(false)
        private set

    /** Whether the bar stays whole, for whoever explores the screen by touch and would lose the tabs with it. */
    var steady = false
        set(value) {
            field = value
            if (value) unfold()
            if (value) step(aside = false)
        }

    /** The tab that the system's gesture for going back takes away from over Home, until it is gone or back in its place. */
    var homingFrom by mutableStateOf<TabID?>(null)
        private set

    /** Whether a finger has that tab. */
    private var homes = false

    /** The way that tab and Home under it go, which is that of any two pages. */
    internal val homing = Passage()

    /** Whether the bar floats. Its parts pass each other as it folds, so that goes slower than the way of a docked one down the screen. */
    var floats = false
        set(value) {
            if (field == value) return
            field = value
            stride = Stride(foldTravel)
        }
    private val folds get() = if (floats) StageCurve.Float else StageCurve.Fold
    private val foldTravel get() = if (floats) FLOAT_TRAVEL else FOLD_TRAVEL
    private val foldLimit get() = if (floats) FLOAT_LIMIT else FOLD_LIMIT

    /** Told when the page is left, so the typing on it ends. */
    var dropKeyboard: () -> Unit = {}

    val motion = StageMotion()

    /** The open pages of each tab, which stay as they were left. */
    private val stacks = TabID.entries.associateWith { tab -> CardStack(tab, leaves = ::unfold, stored = ::trim) }

    /** Whether the bar was opened on purpose while a page may still coast, which would fold it again. */
    private var coasting = false

    /** Where the finger took the player, while it holds it, and how far it went on past the end of the way. */
    private var grabbed: Float? = null
    private var spare = 0f
    private var stride = Stride(FOLD_TRAVEL)

    /** The number that the system's gesture for going back has taken hold of, and where that was then. */
    private var dipped: StageNumber? = null
    private var dippedFrom = 0f

    private class Stride(private val travel: Float) {
        var at = 0L

        /** In dp a second. */
        var speed = 0f

        /** The same in folds a second. */
        val pace: Float get() = speed / travel

        /** How far the page went against the bar's own movement. */
        var back = 0f

        /** The pose a quick scroll sent the bar to. */
        var goal: Float? = null

        fun takes(step: Float) {
            val now = System.nanoTime()
            val passed = (now - at) / 1e9f
            at = now
            speed = if (passed > 0.1f) step * 60 else speed * 0.4f + step / max(1f / 120, passed) * 0.6f
        }
    }

    fun stack(tab: TabID): CardStack = stacks.getValue(tab)

    /** Takes every tab back to its first page at once, for another account. */
    fun clear() = stacks.values.forEach(CardStack::clear)

    /** Drops the closed pages that are kept, all of them or those [which] names. */
    fun forget(which: (Route) -> Boolean = { true }) = stacks.values.forEach { stack -> stack.kept.removeAll { which(it.route) } }

    /** Drops the pages that were closed first, once too many are kept. */
    private fun trim() {
        val old = stacks.values.flatMap { it.kept }.sortedByDescending { it.closed }.drop(MOST_KEPT)
        for (stack in stacks.values) stack.kept.removeAll(old)
    }

    private fun turn(target: TabID) {
        tab = target
        if (target != TabID.Search) resident = target
    }

    /** Goes to the first tab, for whoever signs in after the last account is gone. */
    fun restart() {
        turn(TabID.Home)
        unfold()
    }

    /**
     * Answers a tap on the bar. A folded bar opens first, unless the tab is [whole] in it too, and the tab already shown
     * goes back to its first page and then to its top.
     */
    fun tapped(target: TabID, whole: Boolean = false) {
        when {
            motion.goal(StageNumber.Fold) > 0.5f && !(whole && target != tab) -> unfold()
            target != tab -> {
                dropKeyboard()
                // A tab that is still on its way off comes back from there.
                if (target == homingFrom) homing.open(stack(target).screen) else homed()
                turn(target)
                unfold()
            }
            stack(tab).top != null -> stack(tab).home()
            else -> ascents[tab] = (ascents[tab] ?: 0) + 1
        }
    }

    /** Hands the shown tab to that gesture, from wherever it is drawn. Without animations it stays where it is. */
    internal fun grip() {
        if (Calm.on) return
        val whole = homingFrom != tab
        homes = true
        homingFrom = tab
        homing.grab(stack(tab).screen, whole)
    }

    /** Follows the gesture that has the tab, see [Passage.follow]. */
    internal fun preview(progress: Float, left: Boolean, drop: Float) {
        if (homes) homing.follow(progress, left, drop)
    }

    /** Lets a tab go that the gesture does not take away after all. */
    internal fun stay() {
        if (!homes) return
        homes = false
        if (homing.whole) homed() else homing.open(stack(tab).screen)
    }

    /** Shows Home and sends the tab over it away. */
    internal fun goHome() {
        if (homes) homing.commit()
        homes = false
        show(TabID.Home)
    }

    /** Moves that tab on by [time] seconds and tells whether it has further to go. */
    internal fun homeward(time: Float): Boolean {
        homing.step(time)
        if (!homes && homing.done) homed()
        return homingFrom != null
    }

    /** Puts every tab back in its place. */
    private fun homed() {
        homes = false
        homingFrom = null
        homing.put(Stand.Rest)
    }

    /** Shows a tab as it was left, for a page that sends the listener there. */
    fun show(target: TabID) {
        if (target == tab) return
        dropKeyboard()
        turn(target)
        unfold()
    }

    /**
     * Opens a page in the current tab, from anywhere in the app. [from] is the cover that was tapped, where
     * there was one, for the page to grow out of.
     */
    fun go(route: Route, from: CardSource? = null) {
        if (present) settle(open = false)
        dropKeyboard()
        unfold()
        stack(tab).open(route, from)
    }

    /** Follows a page that scrolls. [offset] counts from its top, and [held] tells whether a finger moves it. */
    fun scrolled(offset: Float, step: Float, held: Boolean) {
        if (offset < 4) {
            if (motion.goal(StageNumber.Fold) > 0) motion.spring(StageNumber.Fold to 0f, curve = folds.calm)
            return
        }
        if (steady || abs(step) > 400 || step == 0f) return
        if (held) coasting = false
        if (coasting) return
        stride.takes(step)
        val here = motion.now(StageNumber.Fold)
        val goal = if (step > 0) 1f else 0f
        if (!held) {
            // The bar ends its way by itself once the finger is up. The page only sends it off when it still has far to go.
            if (motion.goal(StageNumber.Fold) != goal && landing(here, stride.pace) == goal) finish(goal, stride.pace)
            return
        }
        val sent = stride.goal
        if (sent != null && motion.runs(StageNumber.Fold) && motion.goal(StageNumber.Fold) == sent) {
            stride.back = if ((step > 0) == (sent > 0)) 0f else stride.back + abs(step)
            if (stride.back <= TURN) return
        }
        stride.goal = null
        stride.back = 0f
        val speed = stride.pace
        if (abs(speed) > foldLimit && (speed > 0) == (step > 0)) {
            if (motion.goal(StageNumber.Fold) == goal && !motion.runs(StageNumber.Fold)) return
            stride.goal = goal
            return finish(goal, speed)
        }
        val next = (here + step / foldTravel).coerceIn(0f, 1f)
        if (next != motion.goal(StageNumber.Fold) || motion.runs(StageNumber.Fold)) motion.set(StageNumber.Fold, next)
    }

    /** The finger is up. The bar goes on to an end at once, however slowly the page moves on. */
    fun lifted() {
        val fold = motion.goal(StageNumber.Fold)
        if (fold == 0f || fold == 1f) return
        val moving = !coasting && System.nanoTime() - stride.at < 80_000_000
        val speed = if (moving) stride.pace else 0f
        finish(landing(fold, speed), speed)
    }

    /** The page rests, with whatever moved it gone. */
    fun rested() {
        lifted()
        coasting = false
    }

    /** The end the bar would come to rest nearer to if it slowed down the way a page does. */
    private fun landing(fold: Float, speed: Float) = if (fold + speed / 2 > 0.5f) 1f else 0f

    /** Takes the bar to an end from where it is drawn and at the speed it has. */
    private fun finish(pose: Float, speed: Float) {
        // A whole way is never quicker than the eye, and the end of one never lingers.
        val curve = if (abs(pose - motion.now(StageNumber.Fold)) > 0.6f) folds else StageCurve.Finish
        motion.spring(StageNumber.Fold to pose, curve = curve.calm, speed = speed.coerceIn(-foldLimit, foldLimit))
    }

    /** Opens the bar and keeps it open until a finger scrolls a page again. */
    fun unfold() {
        if (motion.goal(StageNumber.Fold) <= 0) return
        coasting = true
        motion.spring(StageNumber.Fold to 0f, curve = folds.calm)
    }

    /** Grows the bar for the first song, or shrinks it when there is none any more. */
    fun seat(song: Boolean, still: Boolean) {
        val goal = if (song) 1f else 0f
        if (motion.goal(StageNumber.Song) == goal) return
        if (still) motion.set(StageNumber.Song, goal) else motion.spring(StageNumber.Song to goal, curve = folds.calm)
    }

    /** Makes room in the bar for the button for the devices while the music plays [away] from this phone, or takes it back. */
    fun lend(away: Boolean, still: Boolean) {
        val goal = if (away) 1f else 0f
        if (motion.goal(StageNumber.Away) == goal) return
        if (still) motion.set(StageNumber.Away, goal) else motion.spring(StageNumber.Away to goal, curve = folds.calm)
    }

    /**
     * Takes hold of the player where it is drawn, which may be halfway through a spring. While a comment is written the
     * pull only puts the keyboard away.
     */
    fun grab() {
        if (writing) return dropKeyboard()
        val here = motion.now(StageNumber.Open).coerceIn(0f, 1f)
        grabbed = here
        spare = 0f
        covered = false
        motion.set(StageNumber.Open, here)
        present = true
    }

    /**
     * Moves the held player so its top edge stays under the finger. [travel] is how far that edge goes
     * between the two poses, which it never leaves. A finger that went on past one of them moves the player
     * again as soon as it turns back.
     */
    fun drag(distance: Float, travel: Float) {
        val from = grabbed ?: return
        val wanted = from - distance / max(1f, travel) - spare
        val next = wanted.coerceIn(0f, 1f)
        spare += wanted - next
        if (next != motion.goal(StageNumber.Open)) motion.set(StageNumber.Open, next)
    }

    /**
     * Takes hold of the player with the system's gesture for going back, from wherever it is drawn. From the lyrics, the
     * queue or the comments the way leads to the cover, and from there into the bar. Without animations the player stays
     * where it is until the finger lifts, as a page does.
     */
    fun dip() {
        if (Calm.on) return
        if (mode == PlayerMode.Cover) {
            covered = false
            motion.set(StageNumber.Open, motion.now(StageNumber.Open))
        }
        val number = if (mode == PlayerMode.Cover) StageNumber.Dip else StageNumber.Lean
        dipped = number
        dippedFrom = motion.now(number)
    }

    /** Follows that gesture, whose way is [progress] from 0 to 1. */
    fun sink(progress: Float) {
        dipped?.let { motion.set(it, mix(dippedFrom, 1f, followed(progress))) }
    }

    /** Goes where that gesture leads. [pace] is how fast the finger was, in ways of the player from its top to the bar a second. */
    fun sunk(pace: Float) {
        dipped = null
        when {
            mode != PlayerMode.Cover -> show(mode)
            // The system's own button has no speed, and a player that still moves keeps what it has.
            pace <= 0 -> settle(open = false)
            else -> settle(open = false, -pace.coerceAtMost(SWIFTEST), if (pace < 2) StageCurve.Finish else StageCurve.Direct)
        }
    }

    /** Lets the player go that the gesture does not take away after all. */
    fun risen() {
        when (dipped) {
            StageNumber.Dip -> settle(open = true)
            StageNumber.Lean -> motion.spring(StageNumber.Lean to 0f, curve = StageCurve.Small.calm)
            else -> {}
        }
        dipped = null
    }

    /**
     * Lets go of the player. A small pull or a quick flick is enough to send it home, since putting the
     * player away is the most common thing done to it.
     */
    fun release(speed: Float, travel: Float) {
        val from = grabbed ?: return
        val moved = motion.goal(StageNumber.Open) - from
        val target = when {
            abs(speed) > 220 -> speed < 0
            from > 0.5f -> moved > -0.14f
            else -> moved > 0.14f
        }
        val pace = -speed / max(1f, travel)
        settle(target, pace.coerceIn(-SWIFTEST, SWIFTEST), if (abs(pace) < 2) StageCurve.Finish else StageCurve.Direct)
    }

    /**
     * Springs the player open or shut. [speed] is the finger's, in whole ways a second. Without one the
     * player keeps the speed it has.
     */
    fun settle(open: Boolean, speed: Float? = null, curve: StageCurve = StageCurve.Direct) {
        grabbed = null
        if (!open) covered = false
        // A player that the gesture made smaller covers the pages again once it has its size back.
        val dips = motion.now(StageNumber.Dip) != 0f
        motion.spring(StageNumber.Open to if (open) 1f else 0f, curve = curve.calm, speed = speed) { if (!open || !dips) settled(open) }
        if (dips) motion.spring(StageNumber.Dip to 0f, curve = curve.calm) { if (open) settled(true) }
        present = true
        covering = open
        if (open) {
            dropKeyboard()
            step(aside = false)
        }
    }

    private fun settled(opened: Boolean) {
        present = opened
        covered = opened
        if (!opened && aside) {
            aside = false
            motion.set(StageNumber.Aside, 0f)
        }
    }

    /** Takes in that a finger came down on the player or that the last one left it. */
    fun touch(down: Boolean) {
        if (down == pressed) return
        pressed = down
        if (!down) touches += 1
    }

    /**
     * Takes the controls away from under lyrics that are read ahead, or brings them back. They stay for whoever explores the screen
     * by touch, except under the keyboard.
     */
    fun step(aside: Boolean) {
        if (this.aside == aside || aside && !writing && (!reading || steady) || !aside && writing) return
        this.aside = aside
        motion.spring(StageNumber.Aside to if (aside) 1f else 0f, curve = StageCurve.Direct.calm)
    }

    /** Takes in that the field for a comment took the keyboard or gave it back. */
    fun write(on: Boolean) {
        if (writing == on) return
        writing = on
        step(aside = on)
    }

    /** Whether lyrics are on screen, which keeps the phone awake. */
    val reading: Boolean get() = covering && mode == PlayerMode.Lyrics

    /** Swaps the cover for the lyrics, the queue or the comments, or back when [target] already shows. */
    fun show(target: PlayerMode) {
        if (writing) dropKeyboard()
        val next = if (mode == target) PlayerMode.Cover else target
        motion.spring(
            StageNumber.Corner to if (next == PlayerMode.Cover) 0f else 1f,
            StageNumber.Lyrics to if (next == PlayerMode.Lyrics) 1f else 0f,
            StageNumber.Queue to if (next == PlayerMode.Queue) 1f else 0f,
            StageNumber.Comments to if (next == PlayerMode.Comments) 1f else 0f,
            StageNumber.Lean to 0f,
            curve = StageCurve.Small.calm,
        )
        mode = next
        step(aside = false)
    }

    private companion object {
        /** How many closed pages are kept in all tabs. Each holds its rows and the covers on them. */
        const val MOST_KEPT = 8

        /** The fastest a finger sends the player off, in ways a second. */
        const val SWIFTEST = 6f

        /** The distance of scrolling that folds the bar all the way. */
        const val FOLD_TRAVEL = 104f
        const val FLOAT_TRAVEL = 130f

        /** The fastest the bar follows a page, in folds a second. A quicker page only sets it off. */
        const val FOLD_LIMIT = 4f
        const val FLOAT_LIMIT = 3.5f

        /** How far a page has to turn back before a bar that was set off listens to it again. */
        const val TURN = 6f
    }
}
