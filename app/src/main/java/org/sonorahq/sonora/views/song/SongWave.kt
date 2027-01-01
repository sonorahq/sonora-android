package org.sonorahq.sonora.views.song

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.delay
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.SongComment
import org.sonorahq.sonora.core.TimedComment
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.clock
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.rememberTime
import org.sonorahq.sonora.look.seconds
import org.sonorahq.sonora.model.Discussion
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.model.key
import org.sonorahq.sonora.model.loading
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.shell.mix
import org.sonorahq.sonora.views.comments.Face
import org.sonorahq.sonora.views.comments.PassingFace
import org.sonorahq.sonora.views.comments.PassingHeight
import org.sonorahq.sonora.views.parts.rests

/** The width of a bar and how far each is from the next, in dp. */
private const val BAR = 2f
private const val PITCH = 4f

/** The share of the height the bars have while their levels are not known, and the least one of them keeps. */
private const val WAITING = 0.3f
private const val LEAST = 0.06f

/** The space between the bars and what stands under them. */
private val WaveGap = 8.dp

/**
 * How loud a song is along its length, as bars that fill while it plays. A finger that goes sideways over them takes the
 * song along and plays it from where it lifts, whichever song is playing. With [talk] the faces of whoever left a comment
 * at a moment stand under the bars, and the comment that is passing or nearest to the finger comes up over them, in a
 * place that is there from the first frame.
 */
@Composable
fun SongWave(
    track: Track,
    accent: Color,
    modifier: Modifier = Modifier,
    height: Dp = 64.dp,
    talk: Discussion? = null,
    /** Whether a tap on the bars plays from there, where nobody would brush them by accident. */
    taps: Boolean = true,
    /** What a tap on the comment that is up does. */
    open: (SongComment) -> Unit = {},
    /** Told that the service has drawn no waveform for this one song. */
    absent: () -> Unit = {},
) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val app = LocalApp.current
    val player = app.player
    val view = LocalView.current
    val count = ((maxWidth.value + PITCH - BAR) / PITCH).toInt().coerceAtLeast(1)

    /** The place a finger holds in a song that is not the playing one. */
    var held by remember(track.key) { mutableStateOf<Double?>(null) }
    val levels by rememberLevels(track, count, absent)
    val own by remember(track.key) { derivedStateOf { player.plays(track) } }
    val length = if (own && player.duration > 0) player.duration else track.durationMs.seconds
    val tick = rememberTime(own && player.isPlaying, 100)
    val runs by rememberUpdatedState(length)

    /** Where the song shows, or null for one that does not play and is not held. */
    fun place(): Double? {
        tick()
        return held ?: if (own) player.place() else null
    }

    fun at(x: Float, width: Int) = (x / width).coerceIn(0f, 1f) * runs
    val words = stringResource(R.string.song_waveform)
    val second by remember(track.key) { derivedStateOf { place()?.toInt() ?: 0 } }
    val told = if (own) stringResource(R.string.time_of, clock(second.toDouble()), clock(length)) else clock(length)
    Column {
        Bars(
            levels, count, { ((place() ?: 0.0) / runs.coerceAtLeast(0.001)).toFloat().coerceIn(0f, 1f) }, accent,
            Modifier
                .fillMaxWidth()
                .height(height)
                .semantics {
                    contentDescription = words
                    stateDescription = told
                    progressBarRangeInfo = ProgressBarRangeInfo((second / length.coerceAtLeast(0.001)).toFloat().coerceIn(0f, 1f), 0f..1f)
                    setProgress {
                        player.play(track, it * length)
                        true
                    }
                }
                .pointerInput(track.key, taps) {
                    if (taps && track.playable) detectTapGestures { point ->
                        Haptic.tap(view)
                        player.play(track, at(point.x, size.width))
                    }
                }
                .pointerInput(track.key) {
                    if (!track.playable || runs <= 0) return@pointerInput
                    // A song that ends under the finger does not turn its hold into one of another song.
                    var grabbed = false
                    detectHorizontalDragGestures(
                        onDragStart = {
                            Haptic.tick(view)
                            grabbed = player.plays(track)
                            if (grabbed) player.grabBar()
                        },
                        onDragEnd = {
                            if (grabbed) player.releaseBar() else held?.let { player.play(track, it) }
                            held = null
                        },
                        onDragCancel = {
                            if (grabbed) player.releaseBar(cancelled = true)
                            held = null
                        },
                    ) { change, _ ->
                        change.consume()
                        val to = at(change.position.x, size.width)
                        if (!grabbed) held = to else if (player.plays(track)) player.scrub(to)
                    }
                },
        )
        if (talk != null) FaceLine(talk, { runs }, ::place, { held ?: if (own) player.scrubbed else null }, own, open, Modifier.padding(top = WaveGap))
    }
    LaunchedEffect(talk) { talk?.needTimed() }
}

/** The levels of so many bars, or null until they are known. [absent] is told when the service has none for the song. */
@Composable
private fun rememberLevels(track: Track, count: Int, absent: () -> Unit) = LocalApp.current.core.let { core ->
    val card = LocalCard.current
    val levels = remember(track.key, count) { mutableStateOf(core.keptWaveform(track.provider, track.id, count.toUInt())) }
    val gone by rememberUpdatedState(absent)
    LaunchedEffect(track.key, count) {
        if (levels.value != null) return@LaunchedEffect
        val found = loading { core.songWaveform(track.provider, track.id, count.toUInt()) }
        card.rests()
        if (found !is Load.Loaded) return@LaunchedEffect
        levels.value = found.value
        if (found.value == null) gone()
    }
    levels
}

/** The bars, the played ones in the [accent]. Until the [levels] are known they all stand low and grow from there. */
@Composable
private fun Bars(levels: List<Float>?, count: Int, share: () -> Float, accent: Color, modifier: Modifier) {
    val risen = remember { Animatable(if (levels == null) 0f else 1f) }
    LaunchedEffect(levels != null) { risen.animateTo(if (levels == null) 0f else 1f, spring(1f, 90f)) }
    val rest by animateFloatAsState(if (levels == null) 0.14f else 0.26f, tween(300), label = "wave")
    val tone = Theme.tone
    Box(
        modifier.drawWithCache {
            val up = risen.value
            val bars = Path()
            val (bar, pitch) = BAR.dp.toPx() to PITCH.dp.toPx()
            for (index in 0 until count) {
                val level = max(LEAST, levels?.getOrNull(index) ?: WAITING)
                val tall = max(bar, size.height * mix(WAITING, level, up))
                bars.addRoundRect(RoundRect(Rect(index * pitch, (size.height - tall) / 2, index * pitch + bar, (size.height + tall) / 2), CornerRadius(bar / 2)))
            }
            onDrawBehind {
                drawPath(bars, tone.copy(alpha = rest))
                // Only how much of them is cut out changes while the song plays.
                clipRect(right = size.width * share()) { drawPath(bars, accent) }
            }
        },
    )
}

/** The size of a face under the bars and the least space between two of them, in dp. */
private const val FACE = 20f
private const val APART = 5f

/** How wide a comment that is up may get, and how much it wants before it leaves its face for more. */
private val Widest = 300.dp
private val Narrowest = 210.dp

/**
 * The faces of the listeners who commented along a song, each at its moment, and one of their comments over them. Where
 * they crowd only the first of a few shows. The whole line takes a tap and finds the nearest one.
 */
@Composable
private fun FaceLine(
    talk: Discussion,
    length: () -> Double,
    place: () -> Double?,
    finger: () -> Double?,
    own: Boolean,
    open: (SongComment) -> Unit,
    modifier: Modifier,
) = BoxWithConstraints(modifier.fillMaxWidth().height(PassingHeight)) {
    val view = LocalView.current
    val wide = maxWidth.value

    /** The comment a tap on the faces brought up. */
    var picked by remember(talk) { mutableStateOf<SongComment?>(null) }
    LaunchedEffect(picked) {
        delay(5_000)
        picked = null
    }

    /** The comment that shows: the one nearest to the finger, the one that was picked, or the one that passes. */
    val up by remember(talk, own) {
        derivedStateOf {
            val held = finger()
            if (held != null) talk.nearest(held) else picked ?: if (own) place()?.let(talk::passing) else null
        }
    }

    /** How far from the left a moment lies, in dp. */
    fun x(at: ULong) = if (length() > 0) (at.seconds / length()).coerceAtMost(1.0).toFloat() * wide else 0f
    val faces = remember(talk.timed, wide, length()) { spread(talk.timed, wide, ::x) }
    val light by animateFloatAsState(if (up == null) 1f else 0.3f, tween(200), label = "faces")
    Box(
        Modifier.fillMaxSize().pointerInput(talk, wide) {
            detectTapGestures { point ->
                val near = talk.timed.minByOrNull { abs(x(it.atMs) - point.x / density) } ?: return@detectTapGestures
                Haptic.tick(view)
                picked = near.comment
            }
        }.graphicsLayer { alpha = light }.clearAndSetSemantics {},
        contentAlignment = Alignment.CenterStart,
    ) { for ((at, comment) in faces) Face(comment.author, FACE.dp, Modifier.offset(x = (at - FACE / 2).dp)) }
    AnimatedContent(up, contentKey = { it?.id }, transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(200)) }, label = "comment") { shown ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            if (shown == null) return@Box
            val middle = x(shown.atMs ?: 0u).dp
            val room = (wide.dp - middle + PassingHeight / 2).coerceIn(Narrowest, Widest)
            PassingFace(
                shown, Theme.slab,
                Modifier.layout { face, constraints ->
                    // Its face stands where the one under it does, as far as the comment fits in.
                    val placed = face.measure(constraints.copy(minWidth = 0, maxWidth = room.roundToPx().coerceAtMost(constraints.maxWidth)))
                    val from = (middle - PassingHeight / 2).roundToPx().coerceAtMost(constraints.maxWidth - placed.width).coerceAtLeast(0)
                    layout(constraints.maxWidth, placed.height) { placed.place(from, 0) }
                }.pressable(0.98f, shape = CircleShape) { open(shown) },
            )
        }
    }
}

/** Where the faces stand that have room on a line of [wide] dp, each by its middle. */
private fun spread(comments: List<TimedComment>, wide: Float, x: (ULong) -> Float): List<Pair<Float, SongComment>> {
    var last = Float.NEGATIVE_INFINITY
    return comments.mapNotNull { timed ->
        val at = x(timed.atMs).coerceIn(FACE / 2, max(FACE / 2, wide - FACE / 2))
        if (at - last < FACE + APART) return@mapNotNull null
        last = at
        at to timed.comment
    }
}
