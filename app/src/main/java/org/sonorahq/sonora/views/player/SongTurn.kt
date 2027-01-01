package org.sonorahq.sonora.views.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.max
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.model.Player
import org.sonorahq.sonora.model.same
import org.sonorahq.sonora.shell.Calm
import org.sonorahq.sonora.shell.Drag
import org.sonorahq.sonora.shell.StageCurve
import org.sonorahq.sonora.shell.StageMotion
import org.sonorahq.sonora.shell.StageNumber

/**
 * Turns from the playing song to its neighbours like pages, under a finger or by itself. The covers of the open player and
 * the song in the bar each have one and draw what it says lies in their [places].
 */
class SongTurn(
    /** The number that says how far the places are pulled, in dp. */
    private val number: StageNumber,
    private val motion: StageMotion,
    private val player: Player,
    /** Whether the places can be seen turning. */
    private val seen: () -> Boolean,
) {
    /**
     * What the three places hold while a finger or a spring moves them, so a song that starts halfway does not change them
     * under the finger. After a turn it stays until the player reports the new song.
     */
    private data class Hand(
        val before: Track? = null,
        val middle: Track? = null,
        val after: Track? = null,
        /** The way they are turning with no finger on them, 1 for the next song, or 0. */
        val turning: Int = 0,
        /** Whether they move by themselves, which they also do on their way back to the middle. */
        val loose: Boolean = false,
        /** Whether the turn is over and the player has yet to report the song it led to. */
        val waiting: Boolean = false,
    )

    /** A song and its place: 0 in the middle, 1 after it and -1 before it. One that [leaves] goes out under the song that took over from it. */
    class Place(val track: Track, val at: Int, val leaves: Boolean = false)

    private var hand by mutableStateOf<Hand?>(null)

    /** The song in the middle while nothing turns. */
    private var shown by mutableStateOf(player.track)

    /** The song before it, for as long as the one that came from somewhere else fades in over it. */
    private var left by mutableStateOf<Track?>(null)

    /** Whether the neighbours are there. */
    val turns: Boolean get() = hand != null

    /** What there is to draw, with the song in the middle last. */
    val places: List<Place>
        get() {
            val hand = hand
            if (hand == null) return listOfNotNull(left?.let { Place(it, 0, leaves = true) }, shown?.let { Place(it, 0) })
            return listOfNotNull(hand.before?.let { Place(it, -1) }, hand.after?.let { Place(it, 1) }, hand.middle?.let { Place(it, 0) })
        }

    /** How far it is from one place to the next, in dp. It keeps still while they turn. */
    var width = 1f
        private set

    /** Where the places were when the finger took them, which may be halfway through a spring. */
    private var grabbed = 0f

    /** The song the player had when this was told last. */
    private var known: Track? = player.track

    /** Takes in the [width] of the places, which waits for the end of a turn. */
    fun fit(width: Float) {
        if (hand == null) this.width = max(1f, width)
    }

    /** Takes in the playing song. Another one turns the places the way a swipe does, where a swipe could have, and [fades] in otherwise. */
    fun refresh(track: Track?, fades: Boolean) {
        val last = known
        known = track
        if (last != null && track != null && !same(last, track) && !turnsTo(track)) {
            val forward = way(last, track)
            if (forward != null && turn(track, forward)) return
        }
        if (hand?.waiting == true) hand = null
        if (hand != null) return
        if (!same(shown, track)) left = shown.takeIf { fades && track != null }
        shown = track
    }

    /** Whether the places are on their way to [track] already, or a finger has them. */
    private fun turnsTo(track: Track): Boolean {
        val hand = hand ?: return false
        if (!hand.loose) return true
        if (hand.waiting) return same(hand.middle, track)
        val goal = if (hand.turning > 0) hand.after else if (hand.turning < 0) hand.before else hand.middle
        return goal == null || same(goal, track)
    }

    /** Where [track] lies from the song before it, or null for one from somewhere else. The queue may have gone on to it already. */
    private fun way(last: Track, track: Track): Boolean? {
        player.stepped?.let { return it }
        val past = player.queue.past.map { it.track }
        val upcoming = player.queue.upcoming.map { it.track }
        return when {
            same(upcoming.firstOrNull(), track) || same(past.lastOrNull(), last) -> true
            same(past.lastOrNull(), track) || same(upcoming.firstOrNull(), last) -> false
            upcoming.any { same(it, track) } || past.any { same(it, last) } -> true
            past.any { same(it, track) } || upcoming.any { same(it, last) } -> false
            else -> null
        }
    }

    /** Turns to [track] from wherever the places are drawn. False where nobody would see it. */
    private fun turn(track: Track, forward: Boolean): Boolean {
        if (!seen() || Calm.on) return false
        val here = motion.now(number)
        var place = here
        var next = hand?.takeIf { !it.waiting } ?: Hand(middle = hand?.middle ?: shown)
        if (same(next.middle, track)) {
            next = next.copy(turning = 0)
        } else if (forward) {
            // One that is on screen already becomes the middle one, and the new one follows it.
            if (!same(next.after, track) && here < -1 && next.after != null) {
                next = Hand(before = next.middle, middle = next.after)
                place += width
            }
            next = next.copy(after = track, turning = 1)
        } else {
            if (!same(next.before, track) && here > 1 && next.before != null) {
                next = Hand(middle = next.before, after = next.middle)
                place -= width
            }
            next = next.copy(before = track, turning = -1)
        }
        left = null
        hand = next.copy(loose = true)
        val speed = motion.speed(number)
        if (place != here) motion.set(number, place)
        motion.spring(number to -next.turning * width, curve = StageCurve.Direct, speed = speed) { turned(track) }
        return true
    }

    /** Takes the places from where they are drawn. A turn that is still finishing counts as done. */
    fun take(tick: () -> Unit): Drag {
        val past = player.queue.past.lastOrNull()?.track
        val next = player.queue.upcoming.firstOrNull()?.track
        val here = motion.now(number)
        val old = hand
        if (old != null && old.turning != 0) {
            val forward = old.turning > 0
            grabbed = here + old.turning * width
            hand = Hand(if (forward) old.middle else past, if (forward) old.after else old.before, if (forward) next else old.middle)
        } else {
            grabbed = here
            hand = Hand(past, old?.middle ?: player.track, next)
        }
        left = null
        motion.set(number, grabbed)
        return Drag(::pull) { way, speed -> letGo(way, speed, tick) }
    }

    /** Whether there is a song that way. The player may know of one the queue does not show yet. */
    private fun leads(forward: Boolean) = if (forward) hand?.after != null || player.playback.hasNext else hand?.before != null

    private fun pull(way: Offset) {
        val distance = grabbed + way.x
        motion.set(number, if (leads(distance < 0)) distance else distance * 0.22f)
    }

    /** Lets go of the places. The song changes at once and they finish their turn. */
    private fun letGo(way: Offset, speed: Offset, tick: () -> Unit) {
        val turning = turnFor(way.x, speed.x, grabbed, width)
        val forward = turning > 0
        if (turning == 0 || !leads(forward)) {
            hand = hand?.copy(loose = true)
            motion.spring(number to 0f, curve = StageCurve.Direct.calm, speed = speed.x) { rest() }
            return
        }
        tick()
        val goal = if (forward) hand?.after else hand?.before
        hand = hand?.copy(turning = turning, loose = true)
        motion.spring(number to -turning * width, curve = StageCurve.Direct.calm, speed = speed.x) { turned(goal) }
        if (forward) player.next() else player.stepBack()
    }

    private fun rest() {
        hand = null
        shown = player.track
    }

    private fun turned(goal: Track?) {
        if (goal == null || same(player.track, goal)) rest() else hand = Hand(middle = goal, loose = true, waiting = true)
        motion.set(number, if (goal == null) width else 0f)
        // One nobody had seen before the turn comes in after the old one has gone.
        if (goal == null) motion.spring(number to 0f, curve = StageCurve.Direct.calm)
    }

    /**
     * Keeps the places up with the playing song, and answers how much of a song from somewhere else shows over the one it
     * took over from, from 0 to 1. Songs that nobody sees changing do so at once where [fades] says so.
     */
    @Composable
    fun follow(track: Track?, fades: () -> Boolean): () -> Float {
        // What the places hold and how far they are pulled have to change in one frame.
        LaunchedEffect(track) { withFrameNanos { refresh(track, fades()) } }
        // The core may have answered with another song than the one a turn led to.
        val astray = hand?.waiting == true && !player.waits
        LaunchedEffect(astray) { if (astray) withFrameNanos { refresh(track, fades()) } }
        val leaving = left
        val light = remember(leaving) { Animatable(if (leaving == null) 1f else 0f) }
        LaunchedEffect(leaving) {
            if (leaving == null) return@LaunchedEffect
            light.animateTo(1f, tween(250))
            left = null
        }
        return { light.value }
    }
}

/**
 * The way the places turn when a finger lets go of them, 1 for the next song, -1 for the last one and 0 for back to the middle.
 * A quick finger turns the way it went, though the places may still be behind on the turn before.
 */
internal fun turnFor(way: Float, speed: Float, grabbed: Float, width: Float): Int {
    if (abs(speed) > 380) return if (way * speed <= 0) 0 else if (speed < 0) 1 else -1
    val distance = grabbed + way
    return if (abs(distance) <= width * 0.28f) 0 else if (distance < 0) 1 else -1
}
