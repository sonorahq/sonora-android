package org.sonorahq.sonora.views.parts

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.QueuePlace
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.playingPalette

/** How far a row has to be pulled for letting go to count. */
private val Reach = 72.dp

/** The disc behind a row that was pulled far enough. */
private val Disc = 40.dp

/** How much of a longer pull the row still follows. */
private const val GIVE = 0.3f

/** What a swipe does with a song, by the side the row leaves free. */
private enum class Side(val way: Int) {
    /** Pulled to the right, the song plays next. */
    Queue(1),

    /** Pulled to the left, it is liked or loses its like. */
    Like(-1),
}

/** Where a pulled row stands. */
@Stable
private class Pull {
    /** What the drag does, decided as it starts so that a finger turning back cannot do the other. */
    var side by mutableStateOf<Side?>(null)

    /** The icon of that, which outlives the change it leads to. */
    var mark by mutableStateOf(R.drawable.ic_list_start)

    /** How far the finger went, in pixels. */
    var far = 0f
        private set

    /** How far the row stands aside. It follows the finger to where that counts and drags behind it after that. */
    var place by mutableFloatStateOf(0f)

    /** Whether letting go now counts. */
    var armed by mutableStateOf(false)

    /** Brings the row back after the finger. */
    var settling: Job? = null

    fun reaches(next: Float, reach: Float) {
        far = max(0f, next)
        place = if (far < reach) far else reach + (far - reach) * GIVE
    }

    /** Has a finger go on from where the row is. */
    fun caught(reach: Float) {
        far = if (place < reach) place else reach + (place - reach) / GIVE
    }

    fun clear() {
        side = null
        armed = false
        place = 0f
        far = 0f
    }
}

/**
 * Lets the row of a song be pulled to the right to play it next, and to the left to like it or take the like away.
 * It stays put on a side the song has no use for, and for a finger that comes down where the system's own gesture
 * for going back begins.
 */
@Composable
internal fun RowSwipe(track: Track, enabled: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val app = LocalApp.current
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val reach = with(density) { Reach.toPx() }
    val edges = WindowInsets.systemGestures
    val pull = remember { Pull() }
    val song by rememberUpdatedState(track)

    /** Takes the drag for the side it sets off to, if the song can do what that side is for. */
    fun begins(way: Float): Boolean {
        val side = if (way < 0) Side.Like else Side.Queue
        if (if (side == Side.Queue) !song.playable else !app.library.canLike(song)) return false
        pull.settling?.cancel()
        // A row caught on its way back goes on from there.
        if (side == pull.side) pull.caught(reach) else pull.clear()
        pull.armed = false
        pull.side = side
        pull.mark = if (side == Side.Queue) R.drawable.ic_list_start else if (app.library.isLiked(song)) R.drawable.ic_heart_off else R.drawable.ic_heart
        return true
    }

    fun drag(step: Float) {
        val side = pull.side ?: return
        pull.reaches(pull.far + step * side.way, reach)
        if (pull.far > reach == pull.armed) return
        pull.armed = !pull.armed
        Haptic.tap(view)
    }

    /** Lets go of the row. A drag the system took away does nothing. */
    fun ends(counts: Boolean) {
        if (counts && pull.armed) {
            when (pull.side) {
                Side.Queue -> app.queue(listOf(song), QueuePlace.NEXT)
                Side.Like -> app.library.toggleLike(song)
                null -> {}
            }
        }
        pull.settling = scope.launch {
            animate(pull.place, 0f, animationSpec = spring(stiffness = 400f)) { value, _ -> pull.place = value }
            pull.clear()
        }
    }

    Box(
        if (!enabled) modifier else modifier.pointerInput(reach) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val spare = edges.getLeft(density, LayoutDirection.Ltr)
                if (down.position.x < spare || down.position.x > size.width - edges.getRight(density, LayoutDirection.Ltr)) return@awaitEachGesture
                val first = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                    if (begins(over)) {
                        change.consume()
                        drag(over)
                    }
                } ?: return@awaitEachGesture
                ends(
                    horizontalDrag(first.id) { change ->
                        drag(change.positionChange().x)
                        change.consume()
                    },
                )
            }
        },
    ) {
        pull.side?.let { side -> Behind(pull, side) }
        Box(Modifier.offset { IntOffset((pull.place * (pull.side?.way ?: 0)).roundToInt(), 0) }) { content() }
    }
}

/** The disc in the gap a pulled row leaves. It begins as a dot, grows with the gap and fills with the accent once letting go counts. */
@Composable
private fun BoxScope.Behind(pull: Pull, side: Side) {
    val pop by animateFloatAsState(if (pull.armed) 1.1f else 1f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "swipe-pop")
    val fill by animateFloatAsState(if (pull.armed) 1f else 0f, spring(stiffness = 900f), label = "swipe-fill")
    SwipeDisc(
        pull.mark,
        Modifier
            .align(if (side == Side.Queue) Alignment.CenterStart else Alignment.CenterEnd)
            .graphicsLayer {
                val gap = pull.place + Theme.gutter.toPx()
                val whole = Disc.toPx()
                val grown = min(1f, pull.place / whole)
                alpha = min(1f, grown * 2)
                scaleX = grown * pop
                scaleY = scaleX
                // It stands in the middle of the gap until that has room for the disc and the space beside it.
                translationX = (min(gap / 2, Theme.gutter.toPx() + whole / 2) - whole / 2) * side.way
            },
    ) { fill }
}

@Composable
private fun SwipeDisc(@DrawableRes icon: Int, modifier: Modifier, fill: () -> Float) {
    val palette = playingPalette
    Box(modifier.size(Disc).background(Theme.fill, CircleShape), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().graphicsLayer { alpha = fill().coerceIn(0f, 1f) }.background(palette.accent, CircleShape))
        Icon(icon, 20.dp, Theme.body, Modifier.graphicsLayer { alpha = 1 - fill().coerceIn(0f, 1f) })
        Icon(icon, 20.dp, palette.ink, Modifier.graphicsLayer { alpha = fill().coerceIn(0f, 1f) })
    }
}
