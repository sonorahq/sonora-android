package org.sonorahq.sonora.views.player

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import org.sonorahq.sonora.model.Seek

/** When one line of a song is sung, in seconds. */
class Cue(
    val start: Double,
    /** When its own words end, and when the last voice behind them does. */
    val end: Double,
    val sungEnd: Double,
    /** Whether its letters light up one after the other. */
    val worded: Boolean,
)

/** What of a song is being sung. */
data class Moment(
    /** The line sung now, or the last one that was. Minus one before the first. */
    val line: Int = -1,
    /** The line a long wait leads up to, while that wait lasts. */
    val pause: Int? = null,
    /** Whether the sheet still makes room for that wait. It closes just before the line starts. */
    val open: Boolean = false,
    /** The lines whose letters still move, which may be more than the sung one. */
    val moving: Set<Int> = emptySet(),
    /** The lines still being sung under a later one. */
    val under: Set<Int> = emptySet(),
) {
    /** The line the sheet keeps in its place, which during a wait is the one after it. */
    val focus: Int get() = pause ?: max(0, line)

    /** Whether every line has the same place in both. They may still differ in the letters that move. */
    fun placesLike(other: Moment) = line == other.line && pause == other.pause && open == other.open
}

/** The times of all lines of a song, which is all the sheet has to know about their words. */
class Cues(val cues: List<Cue>) {
    /** When everything before a line has been sung, which may be later than the end of the line right before it. */
    private val hush: DoubleArray

    /** Every place at which [moment] may turn into another, in order. */
    private val turns: DoubleArray

    init {
        var last = 0.0
        hush = DoubleArray(cues.size) { index -> last.also { last = max(last, cues[index].sungEnd) } }
        turns = cues.flatMapIndexed { index, cue ->
            buildList {
                add(cue.start)
                add(cue.end)
                add(cue.sungEnd + TAIL)
                if (cue.start - hush[index] >= LONG_PAUSE) {
                    add(hush[index])
                    add(cue.start - CLOSING)
                }
            }
        }.sorted().toDoubleArray()
    }

    /** Where the silence before a line starts. */
    fun rest(before: Int): Double = hush[before]

    /** What is being sung [now] seconds into the song. */
    fun moment(now: Double): Moment {
        val line = cues.indexOfLast { it.start <= now }
        val ahead = line + 1
        val waits = ahead < cues.size && cues[ahead].start - hush[ahead] >= LONG_PAUSE && now >= hush[ahead]
        val moving = mutableSetOf<Int>()
        val under = mutableSetOf<Int>()
        for (index in max(0, line - 3)..max(0, line)) {
            val cue = cues.getOrNull(index) ?: continue
            if (cue.worded && now >= cue.start && (index == line && !waits || now < cue.sungEnd + TAIL)) moving += index
            if (index < line && now < cue.end) under += index
        }
        return Moment(line, if (waits) ahead else null, waits && now < cues[ahead].start - CLOSING, moving, under)
    }

    /** The seconds from [now] until [moment] may tell something else, or null once nothing more comes. */
    fun rests(now: Double): Double? {
        val at = turns.binarySearch(now)
        var next = if (at < 0) -at - 1 else at + 1
        while (next < turns.size && turns[next] <= now) next++
        return if (next < turns.size) turns[next] - now else null
    }

    private companion object {
        /** The shortest silence that shows as a pause of its own. */
        const val LONG_PAUSE = 5.0

        /** How long before the next line the room of a pause closes. */
        const val CLOSING = 0.32

        /** How long a line's letters go on moving after its last word. */
        const val TAIL = 1.25
    }
}

/** How tall a line is by itself and with the voices behind it, which show only while it is sung. */
class Tall(val alone: Double, val whole: Double)

/**
 * The measures of the sheet, which follow the size of its text. Every length is a whole number of pixels. Lines pass between
 * them on their way, but come to rest where their text is sharp.
 */
class Measures(gap: Double, dots: Double, private val pixel: Double) {
    /** The space from one line to the next. */
    val gap = whole(gap)

    /** How tall the row of dots in a wait is. */
    val dots = whole(dots)

    /** The room of a wait. */
    val room = this.dots + this.gap

    /** How much of a gap may close while lines trail. */
    val give = this.gap * 0.5

    /** The closest length of whole pixels. */
    fun whole(length: Double): Double = round(length / pixel) * pixel
}

/**
 * Where everything on the sheet of timed lyrics is, frame by frame. It knows nothing of views or clocks, which hand it the
 * place of the song, the heights of the lines and the time. Lengths are in dp and times in seconds.
 *
 * One line is the anchor and has a place on the screen, which a spring or a finger moves. Every other line hangs on it by the
 * heights in between, so no line can pass another, and a height that changes elsewhere never moves the anchor. While the song
 * leads, the anchor is the sung line. While a finger does, it is the first line in view. On top of that the lines further on
 * trail behind, and [straighten] keeps them from trailing into each other.
 */
class SheetMotion(val cues: Cues) {
    /** How much of the sheet's way the lowest line trails it by. */
    private enum class Way(val trail: Double) {
        /** From one line to the next with the song. */
        Walk(0.9),

        /** To a place the listener asked for, with the lines closer together. */
        Jump(0.27),
    }

    /** A length on its way to another. */
    private class Room {
        var now = 0.0
        var goal = 0.0
        var speed = 0.0
        val calm: Boolean get() = abs(now - goal) < NEAR && abs(speed) < SLOW

        fun land() {
            now = goal
            speed = 0.0
        }

        fun step(dt: Double) {
            if (now == goal && speed == 0.0) return
            speed += (STIFFNESS * (goal - now) - DAMPING * speed) * dt
            now = max(0.0, now + speed * dt)
        }
    }

    /** A line, or the credits after the last one. */
    private class Row {
        var tall = Tall(0.0, 0.0)
        var sung = false

        /** The room it takes and the room of a wait before it. */
        val room = Room()
        val pad = Room()

        /** How far it trails its place, and how fast that changes on its own. */
        var lag = 0.0
        var drift = 0.0

        /** How far down the sheet it is, 0 at the edge the sheet moves to. */
        var along = 0.0
        var alongGoal = 0.0
        val calm: Boolean get() = abs(lag) < NEAR && abs(drift) < SLOW && room.calm && pad.calm

        fun fit() {
            room.goal = if (sung) tall.whole else tall.alone
        }

        fun land() {
            room.land()
            pad.land()
            lag = 0.0
            drift = 0.0
        }
    }

    private val rows = Array(cues.cues.size + 1) { Row() }
    private val last = rows.size - 1

    /** What is being sung. */
    var moment = Moment()
        private set

    /** Whether the lines are measured and stand where the song is. */
    var placed = false
        private set

    /** Whether the listener reads ahead with a finger. */
    var browsing = false
        private set

    /** Where the top of each line is drawn, the credits last. */
    val tops = DoubleArray(rows.size)

    /** Where each comes to rest. */
    val goals = DoubleArray(rows.size)

    /** Whether anything still moves. */
    var moves = false
        private set

    /** The room over the controls. The place of the sung line is reckoned from it. */
    var height = 0.0
        private set
    var measures = Measures(0.0, 0.0, 1.0)
        private set

    /** The line everything hangs on, with the place of its room on the screen. */
    private var anchor = 0
    private var place = 0.0
    private var goal = 0.0
    private var speed = 0.0
    private var way = Way.Walk
    private val pulls = DoubleArray(rows.size)

    /** The place the song was last seen at. */
    private var seen: Double? = null
    private var sought: Seek? = null

    /** The place the listener sent the song to and since when, until it is heard from there. */
    private var awaited: Double? = null
    private var since = 0.0

    /** How long it has played since then, and when that was last counted. */
    private var played = 0.0
    private var asked: Double? = null

    /** When a sheet left alone goes back to the song. */
    private var returns: Double? = null

    /** Where the sung line is kept. */
    val pin: Double get() = measures.whole(height * PIN)

    // What it is told.

    /** Takes in the room the lines have, the measures of their text and how tall each of them is. */
    fun fit(height: Double, measures: Measures, talls: List<Tall>) {
        this.height = height
        this.measures = measures
        for (index in 0 until last) {
            rows[index].tall = talls[index]
            rows[index].fit()
            rows[index].room.land()
        }
        if (placed) arrange(null)
    }

    /** How tall a line is where it comes to rest. */
    fun tall(index: Int): Double = rows[index].room.goal

    /** Puts the sheet where the song is, at once, for the time nobody sees it. */
    fun stand(reported: Double, seek: Seek, playing: Boolean, clock: Double) {
        if (height <= 0) return
        hear(reported, seek, playing, clock)
        val next = cues.moment(now)
        if (placed && next == moment && !browsing && !moves) return
        returns = null
        browsing = false
        placed = true
        moment = next
        arrange(null)
    }

    /** Takes in where the song is. Answers whether anything on the sheet changes. */
    fun see(reported: Double, seek: Seek, playing: Boolean, clock: Double): Boolean {
        if (!placed) return false
        val sent = hear(reported, seek, playing, clock)
        val returning = returns?.let { clock >= it } == true
        if (returning) {
            returns = null
            browsing = false
        }
        val next = cues.moment(now)
        if (!returning && next == moment) return false
        val stays = !returning && next.placesLike(moment)
        moment = next
        // Arranged anew on its way, the sheet would brake and set off again.
        if (!stays) arrange(if (browsing) way else if (returning || sent || step < 0 || step >= 1) Way.Jump else Way.Walk)
        return true
    }

    /** Goes along with a finger on the seek bar, which may go either way at any speed. Answers whether anything on the sheet changes. */
    fun scrub(to: Double): Boolean {
        if (!placed) return false
        val next = cues.moment(to)
        val returning = browsing
        returns = null
        browsing = false
        awaited = null
        seen = to
        if (!returning && next == moment) return false
        val stays = !returning && next.placesLike(moment)
        moment = next
        if (!stays) arrange(Way.Jump)
        return true
    }

    /** The place the sheet goes by, and how far that is from the one before. [hear] works both out. */
    private var now = 0.0
    private var step = 0.0

    /**
     * Tells the place the sheet goes by from the reported one. After a seek that is the place the song was sent to until it is
     * heard from there, and a small step back only waits. Answers whether the listener sent it somewhere since the last time.
     */
    private fun hear(reported: Double, seek: Seek, playing: Boolean, clock: Double): Boolean {
        now = max(0.0, reported)
        val sent = sought != null && sought != seek
        if (sent) await(max(0.0, seek.place), clock)
        sought = seek
        awaited?.let { wish ->
            // The player itself says the wished place until a report comes, which proves nothing yet.
            if (playing) played += clock - max(asked ?: clock, since)
            val near = now >= wish && now < wish + played + 0.3
            // A song that has not played since cannot be further than its place.
            if (near && played > 0 && now > wish + 0.05 || clock - since > PATIENCE) {
                awaited = null
            } else if (!near || played == 0.0 && !playing) {
                now = wish
            }
        }
        asked = clock
        val before = seen ?: now
        step = now - before
        if (!sent && step < 0 && step > -SLACK) now = before
        seen = now
        return sent
    }

    private fun await(place: Double, clock: Double) {
        awaited = place
        since = clock
        played = 0.0
    }

    /** Whether the song was sent somewhere and is not heard from there yet, which [see] has to be asked about until it is. */
    val awaits: Boolean get() = awaited != null

    /** The seconds from [clock] until [see] may have news for a song that plays on by itself, or null while there is nothing to wait for. */
    fun rests(playing: Boolean, clock: Double): Double? {
        val back = returns?.let { max(0.0, it - clock) }
        val turn = if (playing) seen?.let(cues::rests) else null
        return if (back == null || turn == null) back ?: turn else min(back, turn)
    }

    /** Goes to a line the listener tapped, before the core has heard of it. */
    fun aim(index: Int, clock: Double) {
        if (!placed || index !in 0 until last) return
        val start = cues.cues[index].start
        returns = null
        browsing = false
        seen = start
        await(start, clock)
        moment = cues.moment(start)
        arrange(Way.Jump)
    }

    /** Puts everything where it goes, for a sheet nobody sees or a listener who wants less motion. */
    fun land() {
        place = goal
        speed = 0.0
        for (row in rows) row.land()
        moves = false
        draw()
    }

    // How it moves.

    /**
     * Gives everything its place for the current moment and sends it there, or puts it there at once without a [wanted] way. This
     * is the only thing that decides where the song has the sheet.
     */
    private fun arrange(wanted: Way?) {
        for (index in 0 until last) {
            val row = rows[index]
            row.pad.goal = if (moment.pause == index && moment.open) measures.room else 0.0
            row.sung = moment.pause == null && moment.line == index
            row.fit()
        }
        if (last == 0) return
        if (!browsing) {
            hang(min(moment.focus, last - 1))
            goal = pin
        }
        val rested = !moves
        way = wanted ?: way
        settle()
        val stride = place - goal
        for (index in rows.indices) {
            val share = ((goals[index] + stride / 2) / max(1.0, height)).coerceIn(0.0, 1.0)
            rows[index].alongGoal = if (stride >= 0) share else 1 - share
            if (rested) rows[index].along = rows[index].alongGoal
        }
        moves = true
        if (wanted == null) land() else draw()
    }

    /** Makes another line the anchor. Nothing moves by that, and everything keeps its goal and speed. */
    private fun hang(index: Int) {
        if (index == anchor) return
        val sign = if (index > anchor) 1 else -1
        for (at in min(anchor, index) until max(anchor, index)) {
            val row = rows[at]
            place += sign * (row.pad.now + row.room.now + measures.gap)
            goal += sign * (row.pad.goal + row.room.goal + measures.gap)
            speed += sign * (row.pad.speed + row.room.speed)
        }
        anchor = index
    }

    /** Works out where everything comes to rest. */
    private fun settle() = lay(goal, measures.gap, goals) { it.goal }

    /** Writes the top of every line into [tops] when the anchor's room is at [place], from one [kind] of its lengths. */
    private inline fun lay(place: Double, gap: Double, tops: DoubleArray, kind: (Room) -> Double) {
        var y = place
        for (index in anchor until rows.size) {
            y += kind(rows[index].pad)
            tops[index] = y
            y += kind(rows[index].room) + gap
        }
        y = place
        for (index in anchor - 1 downTo 0) {
            y -= kind(rows[index].room) + gap
            tops[index] = y
            y -= kind(rows[index].pad)
        }
    }

    /** Moves everything on by the time since the last frame. */
    fun step(passed: Double) {
        if (!moves || passed <= 0) return
        val count = max(1, ceil(passed * 480).toInt())
        repeat(count) { advance(passed / count) }
        if (browsing) hang(firstInView())
        if (abs(place - goal) < NEAR && abs(speed) < SLOW && rows.all { it.calm }) land() else draw()
    }

    private fun advance(dt: Double) {
        speed += (STIFFNESS * (goal - place) - DAMPING * speed) * dt
        place += speed * dt
        for (row in rows) {
            row.room.step(dt)
            row.pad.step(dt)
        }
        // A sheet that goes further than its own height moves faster than a line can trail it.
        val most = height * 5.5
        val ease = 1 - exp(-dt / 0.06)
        lay(speed, 0.0, pulls) { it.speed }
        for (index in rows.indices) {
            val row = rows[index]
            row.along += (row.alongGoal - row.along) * ease
            val pace = 1 - 0.35 * row.along
            row.drift += (-210 * pace * pace * row.lag - 22 * pace * row.drift) * dt
            pulls[index] = pulls[index].coerceIn(-most, most) * way.trail * row.along
            row.lag += (row.drift - pulls[index]) * dt
        }
        straighten()
    }

    /** Keeps lines that trail from closing more of a gap than they may, going out from the anchor. */
    private fun straighten() {
        for (index in anchor + 1 until rows.size) {
            val (row, near) = rows[index] to rows[index - 1]
            if (row.lag >= near.lag - measures.give) continue
            row.lag = near.lag - measures.give
            row.drift = max(row.drift, near.drift - pulls[index - 1] + pulls[index])
        }
        for (index in anchor - 1 downTo 0) {
            val (row, near) = rows[index] to rows[index + 1]
            if (row.lag <= near.lag + measures.give) continue
            row.lag = near.lag + measures.give
            row.drift = min(row.drift, near.drift - pulls[index + 1] + pulls[index])
        }
    }

    private fun draw() {
        lay(place, measures.gap, tops) { it.now }
        for (index in rows.indices) tops[index] += rows[index].lag
    }

    /** Where the dots of the wait are, right under the line before them, or null while nothing is waited for. */
    val dots: Double?
        get() {
            val index = moment.pause ?: return null
            return if (index > 0) tops[index - 1] + rows[index - 1].room.now + measures.gap else tops[0] - rows[0].pad.now
        }

    // A finger reads ahead. The sheet goes back to the song a while after it is at rest.

    private fun firstInView(): Int = (0 until last).firstOrNull { tops[it] + rows[it].room.now > 0 } ?: max(0, last - 1)

    private inline fun length(until: Int, kind: (Room) -> Double): Double {
        var sum = 0.0
        for (index in 0 until until) sum += kind(rows[index].pad) + kind(rows[index].room) + measures.gap
        return sum
    }

    /** How far the sheet is scrolled. It is 0 with the first line where a sung one stands. */
    val scroll: Double get() = length(anchor) { it.now } - place + pin

    /** How far it can be, which leaves the credits in view. */
    val reach: Double get() = max(0.0, measures.whole(pin + length(last) { it.goal } - height * 0.6))

    /** Whether the listener still scrolls the sheet, or it coasts from that. */
    val held: Boolean get() = browsing && returns == null

    /** Hands the sheet to the listener, who scrolls it from now on. */
    fun grab() {
        if (!placed) return
        returns = null
        browsing = true
        hang(firstInView())
        goal = place
        speed = 0.0
        way = Way.Walk
        settle()
        moves = true
        draw()
    }

    /** Goes along with a finger that scrolled on by [distance]. Everything moves at once, whatever it is still doing. */
    fun scrolled(distance: Double) {
        if (!placed || !browsing) return
        place -= distance
        goal = place
        draw()
        hang(firstInView())
        settle()
        moves = true
    }

    /** The sheet has come to rest and nobody holds it. It goes on to the closest whole pixel, where its text is sharp. */
    fun release(clock: Double) {
        if (!held) return
        returns = clock + STAY
        goal = measures.whole(place)
        settle()
        moves = true
    }

    companion object {
        /** The desktop's spring from one line to the next. */
        private const val STIFFNESS = 170.0
        private const val DAMPING = 23.0

        /**
         * How far from its place and how fast, in dp and dp a second, something may still be when it is put there. That is so
         * little of a pixel that nobody sees the last step.
         */
        private const val NEAR = 0.005
        private const val SLOW = 0.2

        /** How far down the pane the sung line is kept, with room for one line before it. */
        const val PIN = 0.16

        /**
         * How far the reported place may fall back without a seek. The player counts on by itself for 1.5 seconds when no report
         * comes, and the next one may take all of that back.
         */
        private const val SLACK = 1.6

        /** How long the song may take to be heard from where it was sent. */
        private const val PATIENCE = 2.0

        /** How long the listener's place is kept after the finger let go. */
        private const val STAY = 4.0
    }
}
