package org.sonorahq.sonora.views.player

import android.graphics.Canvas
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withTranslation
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.model.Player
import org.sonorahq.sonora.model.key
import org.sonorahq.sonora.shell.Calm
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.PlayerLayout
import org.sonorahq.sonora.shell.mix

/** The size timed or plain lyrics are set at: the room between the edges in pixels and everything that makes text larger. */
data class LyricsFit(val width: Int, val share: Float, val density: Float, val fontScale: Float)

/** One line of timed lyrics with everything under it, set in rows. Lengths are in pixels. */
class LineText(private val verse: Verse, faces: LyricsFaces, fit: LyricsFit) {
    private class Voice(val song: Lettering, val top: Int, val timed: Boolean)

    private val width = fit.width
    private val main: Lettering
    private val under: Voice?
    private val lanes: List<Pair<Voice, Voice?>>

    /** How tall the line is by itself and with the voices behind it. */
    val alone: Int
    val whole: Int
    private val stance = Stance()

    init {
        fun set(song: SungText, face: LyricsFaces.Face, top: Int, moves: Boolean = false) = Voice(Lettering(song, face, width, verse.trailing, moves), top, song.timed)
        val space = (4 * fit.density).roundToInt()
        main = set(verse.song, faces.sung(faces.fitted(verse.song.text, LyricsType.SIZE * fit.share, width)), 0, moves = true).song
        under = verse.under?.let { set(it, faces.reading(LyricsType.READING * fit.share), main.height + space) }
        alone = under?.let { it.top + it.song.height } ?: main.height
        var end = alone
        lanes = verse.lanes.map { lane ->
            val song = set(lane.song, faces.sung(LyricsType.BACKING * fit.share), end + space)
            end = song.top + song.song.height
            song to lane.under?.let { text ->
                set(text, faces.reading(LyricsType.BACKING_READING * fit.share), end + space / 2).also { end = it.top + it.song.height }
            }
        }
        whole = end
    }

    /** The seconds from [at] until any of its letters moves again, 0 while one does, or null once all rest. */
    fun rests(at: Double): Double? {
        var next = main.rests(at)
        fun take(rest: Double?) {
            if (rest != null) next = min(next ?: rest, rest)
        }
        under?.let { take(it.song.rests(at)) }
        for ((song, reading) in lanes) {
            take(song.song.rests(at))
            reading?.let { take(it.song.rests(at)) }
        }
        return next
    }

    val glows: Boolean get() = main.glows
    fun ready() = main.ready()
    fun rest() = main.rest()

    /** How many drawn lines need the pictures of its glow. One that comes back may do so before the last one is gone. */
    var shown = 0

    /**
     * Draws the line with its top at [top] as it stands [now] seconds into the song. [lead] is how far it is the sung one, [light]
     * how bright it is while it is not, and [voices] how much of the voices behind it shows. A line that [rings] has given the
     * lead away while its last words are still sung.
     */
    fun draw(canvas: Canvas, top: Float, now: Double, lead: Float, light: Float, voices: Float, rings: Boolean) {
        val open = mix(light, 1f, lead)
        stance.lead = lead
        stance.rings = rings
        stance.scale = mix(LyricsType.REST, 1f, lead)
        stance.pivotX = if (verse.trailing) width.toFloat() else 0f
        stance.pivotY = top + alone / 2f

        fun put(voice: Lettering, at: Int, timed: Boolean, share: Float) {
            if (timed && rings) {
                stance.dim = mix(light * share, LyricsType.UNSUNG, lead)
                stance.bright = 1f
            } else if (timed) {
                stance.bright = open * mix(share, 1f, lead)
                stance.dim = stance.bright * mix(1f, LyricsType.UNSUNG, lead)
            } else {
                stance.dim = open * share
            }
            voice.draw(canvas, top + at, now, stance)
        }
        put(main, 0, verse.song.timed, 1f)
        under?.let { put(it.song, it.top, it.timed, 0.7f) }
        if (voices <= 0) return
        stance.lead = 1f
        stance.rings = false
        fun lane(voice: Voice, timed: Float, plain: Float) {
            stance.bright = voices * timed
            stance.dim = voices * if (voice.timed) timed * LyricsType.UNSUNG else plain
            voice.song.draw(canvas, top + voice.top, now, stance)
        }
        for ((song, reading) in lanes) {
            lane(song, 1f, 0.66f)
            reading?.let { lane(it, 0.8f, 0.5f) }
        }
    }
}

/** All lines of a song set for one [fit], which takes too long for the main thread. */
class SheetText(verses: Verses, faces: LyricsFaces, val fit: LyricsFit) {
    val lines = verses.verses.map { LineText(it, faces, fit) }
    val measures = Measures((LyricsType.GAP * fit.share).toDouble(), (LyricsType.DOTS_HEIGHT * fit.share).toDouble(), 1.0 / fit.density)
    val talls = lines.map { Tall(it.alone / fit.density.toDouble(), it.whole / fit.density.toDouble()) }
}

/** What a line shows apart from its place. */
data class LineLook(
    val sung: Boolean = false,
    val played: Boolean = false,
    /** Whether its letters move. */
    val moving: Boolean = false,
    /** Whether it is still sung under a later line. */
    val under: Boolean = false,
    /** Whether the listener reads ahead, and whether a finger holds the seek bar. */
    val browsed: Boolean = false,
    val passed: Boolean = false,
    /** How far out of focus it is, from 0 at the sung line to 1 at an edge. */
    val haze: Float = 0f,
)

/** Something that lies on the sheet, such as a line. A line reads only its own, so one that changes redraws nothing else. */
class Spot {
    /** How far down the pane it is drawn, in dp. */
    var y by mutableFloatStateOf(0f)

    /** Whether any of it is in the part of the pane that answers a finger. */
    var inside by mutableStateOf(false)
    var look by mutableStateOf(LineLook())
}

/** A long wait that shows, with the dots in the room made for it. */
class Rest(
    /** The line it leads up to. */
    val index: Int,
    /** When it began in front of the listener, or null for one that was there already. */
    val came: Double?,
    val dots: PauseDots,
) {
    var y by mutableFloatStateOf(0f)

    /** Whether its room is open. Without one the dots have no place to stand. */
    var open by mutableStateOf(true)
}

/** How much of the lyrics shows and how far down that is, both from 0 to 1. A text pulled past an end counts as standing there. */
class LyricsExtent {
    var seen by mutableFloatStateOf(1f)
        private set
    var along by mutableFloatStateOf(0f)
        private set

    /** Takes in how far the text is scrolled, how far it can be, and how much of it shows at once. */
    fun take(gone: Double, reach: Double, height: Double) {
        if (reach <= 0 || height <= 0) return
        seen = (height / (height + reach)).toFloat()
        along = (gone / reach).coerceIn(0.0, 1.0).toFloat()
    }
}

/**
 * Runs the sheet of timed lines with the song and hands every line its place, which [SheetMotion] decides. [track] is the song
 * it belongs to, and the sheet stands still under any other while it leaves the screen. Use it from the main thread.
 */
class SheetModel(val verses: Verses, private val track: String?, text: SheetText) {
    private val motion = SheetMotion(verses.cues)

    /** The lines as they are set at the moment. */
    var text by mutableStateOf(text)
        private set
    val spots = verses.verses.map { Spot() }

    /** Where the credits under the last line are. */
    val credits = Spot()

    /** The lines that are close enough to the pane to be drawn, and whether the credits are. */
    var near by mutableStateOf(IntRange.EMPTY)
        private set
    var ends by mutableStateOf(false)
        private set
    var rest by mutableStateOf<Rest?>(null)
        private set

    /** Set while the listener reads ahead with a finger, which brings every line into focus. */
    var browsing by mutableStateOf(false)
        private set
    private var scrubbing = false

    /** What the scroll bar shows. It is kept up only while the listener reads ahead. */
    val extent = LyricsExtent()

    /** The place of the song that letters in motion are drawn for, in seconds. */
    var song by mutableDoubleStateOf(0.0)
        private set

    /** The time in seconds of the frame at hand, for what moves without the song. */
    var clock by mutableDoubleStateOf(now())
        private set

    /** How far down lines answer a finger, which is further while the controls are away, and how far down they are drawn. */
    private var reach = 0.0
    private var depth = 0.0

    /** Whether lines under the controls still wait to be drawn for the first time. */
    private var owing = false

    /** Whether nobody has seen the sheet since it was last put in its place. */
    private var unseen = true

    /** Goes up when something other than the song sets a sheet going that waits for nothing. */
    private var nudges by mutableIntStateOf(0)
    private var idle = false

    /** When the last frame was, in nanoseconds, or 0 for a sheet that has stood still since. */
    private var last = 0L

    /** Takes in the room over the controls, in dp, and the lines as they are set for the listener's size. */
    fun fit(stand: Double, next: SheetText) {
        if (stand == motion.height && next === text && motion.measures === next.measures) return
        text = next
        motion.fit(stand, next.measures, next.talls)
        if (motion.placed) show()
    }

    /** Keeps the sheet with the song until it is cancelled, and asks for frames only while something on it moves. */
    suspend fun follow(player: Player): Nothing {
        wake(player)
        try {
            // It starts anew with every place the count did not come to by itself.
            snapshotFlow { listOf(player.track?.key, player.isPlaying, player.parked, player.sought, player.scrubbed, player.place(), nudges) }.collectLatest {
                if (player.track?.key != track) return@collectLatest
                hear(player)
                while (true) {
                    val rest = rests(player)
                    idle = rest == null || rest > 0
                    if (idle) last = 0
                    when {
                        rest == null -> awaitCancellation()
                        rest <= 0 -> withFrameNanos { frame -> tick(frame, player) }
                        else -> {
                            delay(ceil(rest * 1000).toLong())
                            hear(player)
                        }
                    }
                }
            }
            awaitCancellation()
        } finally {
            last = 0
            unseen = true
            scrubbing = false
        }
    }

    /** Puts the sheet where the song is before it comes on screen. One that never left it goes on. */
    fun wake(player: Player) {
        if (!unseen || player.track?.key != track) return
        song = player.place()
        motion.stand(player.position(), player.sought, player.isPlaying, now())
        if (!motion.placed) return
        show()
        unseen = false
    }

    /** The seconds until something on the sheet moves, or null while nothing will by itself. */
    private fun rests(player: Player): Double? {
        if (motion.moves || owing) return 0.0
        val counts = player.isPlaying && !player.parked && player.scrubbed == null
        var next = motion.rests(counts, now())
        fun take(rest: Double?) {
            if (rest != null) next = min(next ?: rest, rest)
        }
        rest?.let { if (counts && it.open || it.came != null && now() - it.came < PauseDots.ENTRANCE) take(0.0) }
        if (counts) {
            if (motion.awaits) take(GLANCE)
            for (line in motion.moment.moving) take(text.lines[line].rests(song))
        }
        return next
    }

    /** Takes in where the song is, or where a finger holds its seek bar. */
    private fun hear(player: Player) {
        val held = player.scrubbed
        val turned = scrubbing != (held != null)
        scrubbing = held != null
        song = player.place()
        val news = if (held != null) motion.scrub(held) else motion.see(player.position(), player.sought, player.isPlaying, now())
        if (news || turned) turn()
    }

    /** Shows what [motion] has decided on. */
    private fun turn() {
        if (Calm.on && !motion.browsing) motion.land()
        show()
    }

    private fun tick(frame: Long, player: Player) {
        val passed = if (last == 0L) FIRST_STEP else min(LONGEST_STEP, (frame - last) / 1e9)
        last = frame
        clock = now()
        hear(player)
        motion.step(passed)
        draw()
    }

    /** Goes to a line the listener tapped, before the core has heard of it. */
    fun aim(index: Int) {
        motion.aim(index, now())
        turn()
    }

    /** Takes in how far down, in dp, lines answer a finger. */
    fun reaches(down: Double) {
        reach = down
        depth = max(depth, down)
        if (motion.placed) draw()
    }

    /**
     * Gives up the lines under the controls. They fade out with the end of the page as the controls come back and must not be gone
     * before that.
     */
    fun closes() {
        depth = reach
        if (motion.placed) draw()
    }

    /** Hands every line what it shows and where it goes. */
    private fun show() {
        val moment = motion.moment
        val pin = motion.height * SheetMotion.PIN
        browsing = motion.browsing
        for ((index, spot) in spots.withIndex()) {
            val sung = index == moment.line && moment.pause == null
            val travel = motion.goals[index] - pin
            val room = if (travel >= 0) motion.height - pin else pin
            spot.look = LineLook(
                sung = sung, played = index < moment.line || index == moment.line && moment.pause != null,
                moving = index in moment.moving, under = index in moment.under, browsed = browsing, passed = scrubbing,
                haze = if (browsing || sung) 0f else min(1.0, abs(travel) / max(1.0, room)).pow(0.45).toFloat(),
            )
        }
        val pause = moment.pause
        if (rest?.index != pause) {
            rest = pause?.let { Rest(it, if (unseen) null else now(), PauseDots(verses.cues.rest(it), verses.verses[it].start, moving = !Calm.on)) }
        }
        rest?.open = moment.open
        draw()
    }

    /** Draws everything where it is by now. */
    private fun draw() {
        val height = motion.height
        val tops = motion.tops
        val margin = height * 0.2
        var first = -1
        var end = -1
        for (index in spots.indices) {
            val y = tops[index]
            val tall = motion.tall(index)
            if (y < depth + margin && y + tall > -margin) {
                if (first < 0) first = index
                end = index
            }
            spots[index].inside = y < reach && y + tall > 0
        }
        owing = false
        // The first drawing of a line takes a while. Those that come out from under the controls do so one after the other, and
        // have theirs in frames of their own.
        if (!unseen && !near.isEmpty() && first <= near.last && end > near.last + 1 && tops[near.last + 1] > height) {
            end = near.last + 1
            owing = true
        }
        near = if (first < 0) IntRange.EMPTY else first..end
        for (index in near) spots[index].y = tops[index].toFloat()
        val under = tops[spots.size]
        ends = under < depth + margin
        credits.y = under.toFloat()
        credits.inside = under < reach
        val dots = motion.dots
        if (dots != null) rest?.y = dots.toFloat()
        if (motion.browsing) extent.take(motion.scroll, motion.reach, height)
        if (idle && (motion.moves || owing)) nudge()
    }

    private fun nudge() {
        idle = false
        nudges++
    }

    // A finger reads ahead.

    /** How far the sheet is scrolled, in dp. */
    val scroll: Double get() = motion.scroll.coerceIn(0.0, motion.reach)
    val span: Double get() = motion.reach

    /** Goes along with a finger that scrolls on by [distance] dp, or with what it threw. Answers how far the sheet went, which is less at its ends. */
    fun scrolled(distance: Double): Double {
        if (!motion.placed || unseen) return 0.0
        if (!motion.held) {
            val reads = motion.browsing
            motion.grab()
            if (!reads) show()
        }
        val here = motion.scroll
        // The song may have the sheet further on than a finger can take it.
        val there = (here + distance).coerceIn(min(0.0, here), max(motion.reach, here))
        motion.scrolled(there - here)
        draw()
        return there - here
    }

    /** The sheet has come to rest and nobody holds it any more. */
    fun release() {
        motion.release(now())
        nudge()
    }

    companion object {
        /** How often a sheet looks whether a song that was sent somewhere is heard from there. */
        private const val GLANCE = 0.025
        private const val LONGEST_STEP = 1.0 / 20
        private const val FIRST_STEP = 1.0 / 120

        private fun now(): Double = System.nanoTime() / 1e9
    }
}

/** The curve of the desktop for a line that takes the lead or leaves it. */
private val Lead = tween<Float>(200, easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f))
private val EaseOut = CubicBezierEasing(0f, 0f, 0.58f, 1f)
private val EaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

/** A line comes into focus or goes out of it. */
private val Focus = tween<Float>(400, easing = EaseOut)

/** The listener starts to read ahead or lets the song take over again. */
private val Browse = tween<Float>(350, easing = EaseInOut)

/** The voices behind a line wait until the lines below have made room. */
private val VoicesIn = tween<Float>(200, 200, EaseInOut)
private val VoicesOut = tween<Float>(100, easing = EaseOut)

/** Remembers which animation the last change of a [look] asks for. */
@Composable
private fun rememberChange(look: LineLook): FiniteAnimationSpec<Float> {
    val kept = remember { arrayOf<Any>(look, Focus) }
    if (kept[0] != look) {
        val before = kept[0] as LineLook
        if (before.browsed != look.browsed || before.passed != look.passed) kept[1] = Browse else if (before.haze != look.haze) kept[1] = Focus
        kept[0] = look
    }
    @Suppress("UNCHECKED_CAST")
    return kept[1] as FiniteAnimationSpec<Float>
}

/** A line on the sheet, out of focus as far as it is from the sung one. A tap goes there. */
@Composable
internal fun SheetLine(model: SheetModel, index: Int) {
    val app = LocalApp.current
    val player = app.player
    val view = LocalView.current
    val density = LocalDensity.current.density
    val spot = model.spots[index]
    val look = spot.look
    val verse = model.verses.verses[index]
    val text = model.text.lines[index]

    val change = rememberChange(look)
    val focus by animateFloatAsState(1 - 0.6f * look.haze, change, label = "line-focus")
    val hazy = player.look.blur && !look.passed
    val blur by animateFloatAsState(if (hazy) look.haze * (if (look.under) UNDER_BLUR else BLUR) else 0f, change, label = "line-blur")
    val lead by animateFloatAsState(if (look.sung) 1f else 0f, Lead, label = "line-lead")
    val light by animateFloatAsState(
        // A listener who reads ahead sees every line as dim as what is left of the sung one.
        if (look.browsed) LyricsType.UNSUNG else if (look.played) 0.4f else 0.6f, if (change === Browse) Browse else Lead, label = "line-light",
    )
    val voices by animateFloatAsState(if (look.sung) 1f else 0f, if (look.sung) VoicesIn else VoicesOut, label = "line-voices")

    if (text.glows) LaunchedEffect(text) {
        text.shown++
        try {
            withContext(Dispatchers.Default) { text.ready() }
            awaitCancellation()
        } finally {
            if (--text.shown == 0) text.rest()
        }
    }

    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.98f else 1f, tween(if (pressed) 120 else 300, easing = EaseOut), label = "line-press")

    /** The place its letters were drawn for last, which they keep once they stop so that their light can fade. */
    val stopped = remember { doubleArrayOf(-1.0) }
    val spill = (LyricsType.SIZE * 0.6f * model.text.fit.share * density).roundToInt()
    // The voices behind it keep their room until they are gone.
    val roomy by remember(look.sung) { derivedStateOf { look.sung || voices > 0 } }
    val tall = if (roomy) text.whole else text.alone
    val spoken = verse.under?.let { verse.line.text + "\n" + it.text } ?: verse.line.text
    Box(
        Modifier
            .graphicsLayer { translationY = spot.y * density }
            .fillMaxWidth()
            .height((tall / density).dp)
            .then(
                if (!spot.inside) Modifier.clearAndSetSemantics { } else Modifier.semantics { contentDescription = spoken }.clickable(source, null) {
                    Haptic.tap(view)
                    model.aim(index)
                    player.seek(verse.start)
                },
            ),
    ) {
        Spacer(
            Modifier
                .layout { line, room ->
                    // Letters and their glow reach past the line, and a layer cuts off what leaves it.
                    val placed = line.measure(room.copy(minWidth = room.maxWidth, minHeight = tall + 2 * spill, maxHeight = tall + 2 * spill))
                    layout(room.maxWidth, tall) { placed.place(0, -spill) }
                }
                .graphicsLayer {
                    // A picture of its own takes a line past whole pixels without its letters jumping from one to the next.
                    compositingStrategy = CompositingStrategy.Offscreen
                    translationY = -LINE_LIFT * density * model.text.fit.share * lead
                    alpha = focus
                    val radius = blurRadius(blur * density)
                    renderEffect = if (radius > 0) BlurEffect(radius, radius, TileMode.Decal) else null
                    scaleX = press
                    scaleY = press
                    transformOrigin = TransformOrigin(if (verse.trailing) 1f else 0f, 0.5f)
                }
                .drawBehind {
                    if (look.moving) stopped[0] = model.song
                    drawContext.canvas.nativeCanvas.withTranslation(PlayerLayout.MARGIN * density, 0f) {
                        text.draw(this, spill.toFloat(), stopped[0], lead, light, voices, rings = look.moving && !look.sung)
                    }
                },
        )
    }
}

/** How far a line at an edge is out of focus, and one that is still sung under a later one, in dp. */
private const val BLUR = 4.2f
private const val UNDER_BLUR = 0.75f

/** How far the highlighted line rises above its resting position, in dp before fitting. */
private const val LINE_LIFT = 2f

/** The dots of a long wait, in the room the sheet keeps for them. */
@Composable
internal fun RestDots(model: SheetModel, rest: Rest) {
    val share = model.text.fit.share
    val mirrored = model.verses.mirrored
    // They breathe out by themselves with the song. A song that stands still would keep them over the line that takes their room.
    val shows by animateFloatAsState(if (rest.open) 1f else 0f, tween(200, if (rest.open) 0 else 100, EaseOut), label = "dots")
    Spacer(
        Modifier
            .graphicsLayer {
                translationY = (rest.y - PauseDots.SPILL) * density
                alpha = shows
                compositingStrategy = CompositingStrategy.Offscreen
            }
            .fillMaxWidth()
            .height((LyricsType.DOTS_HEIGHT * share + 2 * PauseDots.SPILL).dp)
            .drawBehind {
                val shown = if (rest.came == null) Double.MAX_VALUE else max(0.0, model.clock - rest.came)
                val pixel = share * density
                val wide = LyricsType.DOTS_WIDTH * pixel
                val tall = size.height
                val from = if (mirrored) size.width - PlayerLayout.MARGIN * density - wide else PlayerLayout.MARGIN * density
                drawContext.canvas.nativeCanvas.withTranslation(from, 0f) { rest.dots.draw(this, wide, tall, pixel, model.song, shown, mirrored) }
            },
    )
}
