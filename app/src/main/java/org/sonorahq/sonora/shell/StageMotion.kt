package org.sonorahq.sonora.shell

import androidx.compose.animation.core.Spring
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The numbers the bar and the player are drawn from. Each goes between two poses, all but [Lens], [Slide] and [Turn] from 0 to 1. */
enum class StageNumber {
    /** 0 is the open bar, 1 the folded one. */
    Fold,

    /** The place of the pill behind the current tab, counted in tabs from the left. */
    Lens,

    /** 0 is the song in the bar, 1 the full player. */
    Open,

    /** How far the system's gesture for going back has the player in hand, on its way into the bar. */
    Dip,

    /** The same on the way from the lyrics, the queue or the comments to the cover. */
    Lean,

    /** 0 is the large cover, 1 the small one in the corner over the lyrics, the queue or the comments. */
    Corner,

    /** Whether a song is there. */
    Song,

    /** Whether the music plays on another device, which gives the bar a button for that. */
    Away,
    Lyrics,
    Queue,
    Comments,

    /** Whether the controls have stepped aside for lyrics that are read ahead or for the keyboard. */
    Aside,

    /** How far the covers of the player are pulled sideways, in dp. */
    Slide,

    /** How far the song in the bar is pulled sideways, in dp. */
    Turn,
}

/** One value for every [StageNumber]. */
class StageNumbers(private val values: FloatArray = FloatArray(StageNumber.entries.size)) {
    operator fun get(name: StageNumber): Float = values[name.ordinal]
}

/** Whether the phone was asked for less motion, which the app reads when it comes to the front. */
object Calm {
    var on by mutableStateOf(false)
}

/** How a number gets to its goal. */
sealed interface StageCurve {
    data class Spring(val stiffness: Double, val damping: Double) : StageCurve

    /** An even start and end over so many seconds. */
    data class Ease(val seconds: Double) : StageCurve

    /** The same change without a throw for people who asked the phone for less motion. */
    val calm: StageCurve get() = if (Calm.on) Ease(0.2) else this

    /**
     * The speed something may leave with and still not pass its goal, which is [off] away the other
     * way. Everything comes to rest in one movement, however hard it was thrown.
     */
    fun held(speed: Double, off: Double): Double {
        if (this !is Spring) return speed
        val most = 0.9 * sqrt(stiffness) * abs(off)
        return if (off < 0) min(most, speed) else max(-most, speed)
    }

    companion object {
        /** The desktop's spring for a direct change. */
        val Direct = Spring(360.0, 38.0)

        /** The same without a bounce for a small change, which looks finished after 0.2 s. */
        val Small = Spring(900.0, 60.0)

        /** Ends a way that a finger let go of slowly. It is as good as there after a quarter of a second. */
        val Finish = Spring(560.0, 45.0)

        /** The pill behind the current tab, which goes a little too far and swings back. */
        val Lens = Spring(420.0, 29.0)

        /** The spring that takes the bar from one end to the other. */
        val Fold = Spring(300.0, 33.0)

        /** The same for a bar that floats, whose parts have further to go. */
        val Float = Spring(240.0, 29.5)
    }
}

/**
 * Moves the numbers of the stage. A finger sets them directly. A spring is a sum of the time since it
 * began, so the same sum tells where it is when a finger catches it. Reading [now] while drawing
 * redraws for every frame a number moves.
 */
class StageMotion {
    private class Run(
        val goal: Double,
        /** Where it set out, counted from the goal, and how fast. */
        val off: Double,
        val speed: Double,
        val began: Long,
        val curve: StageCurve,
        val arrived: (() -> Unit)?,
        least: Double,
    ) {
        val length: Double = end(least)

        fun offset(time: Double): Double {
            val t = max(0.0, time)
            return when (curve) {
                is StageCurve.Ease -> {
                    val share = min(1.0, t / curve.seconds)
                    off * (1 - share * share * (3 - 2 * share))
                }
                is StageCurve.Spring -> {
                    val pace = sqrt(curve.stiffness)
                    val drag = curve.damping / (2 * pace)
                    if (drag >= 0.999) return exp(-pace * t) * (off + (speed + pace * off) * t)
                    val turn = pace * sqrt(1 - drag * drag)
                    exp(-drag * pace * t) * (off * cos(turn * t) + (speed + drag * pace * off) / turn * sin(turn * t))
                }
            }
        }

        /** When it is as good as there. [least] is a distance nobody sees. */
        private fun end(least: Double): Double {
            if (curve is StageCurve.Ease) return curve.seconds
            var last = 0
            for (tick in 0 until 240) if (abs(offset(tick / 120.0)) > least) last = tick
            return (last + 1) / 120.0
        }
    }

    private val goals = FloatArray(StageNumber.entries.size)
    private val runs = arrayOfNulls<Run>(StageNumber.entries.size)

    /** The time the numbers were last drawn for. Whatever reads it is drawn again when they move. */
    private var clock by mutableLongStateOf(0L)

    /** Whether any number is on its way, for the loop that calls [run]. */
    var isMoving by mutableStateOf(false)
        private set

    fun goal(name: StageNumber): Float = goals[name.ordinal]

    fun runs(name: StageNumber): Boolean = runs[name.ordinal] != null

    /** Where a number is drawn at this moment. */
    fun now(name: StageNumber): Float {
        clock
        return value(name, System.nanoTime())
    }

    /** How fast a number moves at this moment, in its own unit a second. */
    fun speed(name: StageNumber): Float = pace(name, System.nanoTime()).toFloat()

    /** Every number for the frame being drawn. */
    fun numbers(): StageNumbers {
        clock
        val time = System.nanoTime()
        return StageNumbers(FloatArray(goals.size) { value(StageNumber.entries[it], time) })
    }

    private fun value(name: StageNumber, time: Long): Float {
        val run = runs[name.ordinal] ?: return goals[name.ordinal]
        val passed = (time - run.began) / 1e9
        return if (passed >= run.length) goals[name.ordinal] else (run.goal + run.offset(passed)).toFloat()
    }

    private fun pace(name: StageNumber, time: Long): Double =
        (value(name, time + 2_000_000) - value(name, time)) / 0.002

    /** Puts a number somewhere at once and ends the spring that moved it, which then never arrives. */
    fun set(name: StageNumber, to: Float) {
        runs[name.ordinal] = null
        goals[name.ordinal] = to
        redraw()
    }

    /**
     * Sends numbers to their goals from wherever they are drawn. [speed] is how fast they leave, in
     * their own unit a second, and without one they keep the speed they have. [arrived] is called once
     * the first of them is there, unless something else moves it before that.
     */
    fun spring(vararg wanted: Pair<StageNumber, Float>, curve: StageCurve, speed: Float? = null, arrived: (() -> Unit)? = null) {
        val now = System.nanoTime()
        wanted.forEachIndexed { index, (name, goal) ->
            val off = (value(name, now) - goal).toDouble()
            val leaving = curve.held(speed?.toDouble() ?: pace(name, now), off)
            runs[name.ordinal] = Run(
                goal = goal.toDouble(),
                off = off,
                speed = leaving,
                began = now,
                curve = curve,
                arrived = if (index == 0) arrived else null,
                least = if (name == StageNumber.Slide || name == StageNumber.Turn) 0.3 else 0.0005,
            )
            goals[name.ordinal] = goal
        }
        redraw()
    }

    private fun redraw() {
        clock = System.nanoTime()
        isMoving = runs.any { it != null }
    }

    /**
     * Runs the springs until all have arrived. The stage calls it from an effect while [isMoving]. What an arrival changes
     * is composed in the frame that draws the number at its goal, so the two are never seen apart.
     */
    suspend fun run() {
        while (runs.any { it != null }) withFrameNanos { step() }
    }

    private fun step() {
        val now = System.nanoTime()
        val done = StageNumber.entries.mapNotNull { name ->
            val run = runs[name.ordinal] ?: return@mapNotNull null
            if ((now - run.began) / 1e9 < run.length) return@mapNotNull null
            runs[name.ordinal] = null
            run
        }
        redraw()
        for (run in done) run.arrived?.invoke()
    }
}

/** A number moved from [a] to [b] by [t]. */
fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/** How far [p] is through the stretch from [a] to [b], from 0 to 1 and eased at both ends. */
fun segment(p: Float, a: Float, b: Float): Float {
    val t = ((p - a) / (b - a)).coerceIn(0f, 1f)
    return t * t * (3 - 2 * t)
}

internal const val HALF_TURN = PI.toFloat()
