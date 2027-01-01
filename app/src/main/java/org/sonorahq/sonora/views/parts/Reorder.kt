package org.sonorahq.sonora.views.parts

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.Theme

/**
 * A list whose rows a finger can carry to another place by a handle. The held row follows the finger and
 * those it passes step aside for it. [pitch] is how far apart two rows are, in pixels.
 */
@Stable
class Reorder(val pitch: Float, internal val plate: Color, private val scope: CoroutineScope) {
    /** The key of the row a finger carries. */
    var held by mutableStateOf<Any?>(null)
        private set

    /** How far the finger took it. */
    var shift by mutableFloatStateOf(0f)
        private set

    /** How far from its own place a list keeps the held row once that place has rolled out of sight. */
    private var astray by mutableFloatStateOf(0f)
    /** Goes up with every row that was let go of. Its place and those of the rows around it are counted anew then. */
    internal var turn by mutableIntStateOf(0)
        private set

    /** The row that was let go of last and how far from its own place the finger left it. */
    internal var fallen: Pair<Any, Float>? = null
        private set

    /**
     * Whether a list leaves every move of its rows to the finger. A list that animates its rows by itself waits for
     * a dropped one to be at rest, as it would take the new order for rows that come from out of sight.
     */
    var busy by mutableStateOf(false)
        private set
    private var resting: Job? = null

    /** The list that scrolls the rows, for those that lie in one. */
    internal var list: LazyListState? = null
    private var from by mutableIntStateOf(0)
    private var to by mutableIntStateOf(0)
    private var count = 0

    /** Takes hold of the row at [index], which can go to any of the first [count] places. */
    fun take(key: Any, index: Int, count: Int) {
        this.count = count
        resting?.cancel()
        busy = true
        from = index
        to = index
        held = key
    }

    /** Carries the row on and tells whether it hangs over another place now. */
    fun carry(step: Float): Boolean {
        // The first steps of a drag may come before word that it has begun.
        shift += step
        if (held == null) return false
        shift = shift.coerceIn(-from * pitch - pitch / 2, (count - 1 - from) * pitch + pitch / 2)
        val over = (from + (shift / pitch).roundToInt()).coerceIn(0, count - 1)
        return (over != to).also { to = over }
    }

    /** Lets go of the row and calls [move] with its old and its new place where those differ. */
    fun drop(move: (from: Int, to: Int) -> Unit) {
        release()
        if (to == from) return
        // A list keeps the row at its top where it is and would scroll along with that one.
        list?.run { requestScrollToItem(firstVisibleItemIndex, firstVisibleItemScrollOffset) }
        move(from, to)
    }

    /** Lets go of the row, which goes back to where it was. */
    fun release() {
        val key = held ?: return
        fallen = key to shift
        turn += 1
        held = null
        resting = scope.launch {
            delay(FALL)
            busy = false
        }
        shift = 0f
        astray = 0f
    }

    /** Takes in that the rows of a list from [first] to [last] show while the held one has the place [place]. */
    fun shows(first: Int, last: Int, place: Int) {
        // A list puts a pinned row right beside the ones that show, however far away its place is.
        astray = if (place < first) (place - first + 1) * pitch else if (place > last) (place - last - 1) * pitch else 0f
    }

    /** How far the finger has the row with this [key] from its place. Read it while laying out. */
    internal fun pulled(key: Any): Float = if (held == key) shift + astray else 0f

    /** How far the row at [index] steps aside for the held one. */
    internal fun aside(key: Any, index: Int): Float = when {
        held == null || held == key -> 0f
        index in (from + 1)..to -> -pitch
        index in to until from -> pitch
        else -> 0f
    }
}

@Composable
fun rememberReorder(pitch: Dp): Reorder {
    val pixels = with(LocalDensity.current) { pitch.toPx() }
    val plate = Theme.lifted
    val scope = rememberCoroutineScope()
    return remember(pixels, plate) { Reorder(pixels, plate, scope) }
}

/** Where a row was seen last, so that a new order of the list moves it from there. */
private class Stand(var index: Int, var turn: Int) {
    /** How far it is from where it goes, apart from what the finger does. */
    var place by mutableFloatStateOf(0f)
}

/**
 * Stands a row where [reorder] has it, on a plate of its own while a finger carries it. The rows it passes step aside
 * for it, and it falls into its place from where the finger left it.
 */
fun Modifier.carried(reorder: Reorder, key: Any, index: Int, inset: Dp = 0.dp): Modifier = composed {
    val stand = remember { Stand(index, reorder.turn) }
    if (stand.turn != reorder.turn) {
        // The list has the new order from this frame on, and the row goes on from where it was seen.
        val left = reorder.fallen?.takeIf { it.first == key }?.second ?: 0f
        stand.place += left + (stand.index - index) * reorder.pitch
        stand.turn = reorder.turn
    }
    stand.index = index
    val goal = reorder.aside(key, index)
    LaunchedEffect(goal, stand.turn) {
        if (stand.place != goal) animate(stand.place, goal, animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f)) { value, _ -> stand.place = value }
    }
    val lifted = reorder.held == key
    val lift by animateFloatAsState(if (lifted) 1f else 0f, tween(if (lifted) 90 else 220), label = "lift")
    val over by remember { derivedStateOf { lift > 0f } }
    zIndex(if (lifted || over) 1f else 0f)
        .offset { IntOffset(0, (reorder.pulled(key) + stand.place).roundToInt()) }
        .drawBehind {
            if (lift <= 0f) return@drawBehind
            val edge = inset.toPx()
            drawRoundRect(reorder.plate, Offset(edge, 0f), Size(size.width - edge * 2, size.height), CornerRadius(Radius.CARD.dp.toPx()), alpha = lift)
        }
}

/** How long a dropped row may take into its place, in milliseconds. */
private const val FALL = 450L

/** The handle of a row. [move] is called with the old and the new place once the finger lets go over another one. */
@Composable
fun Grip(reorder: Reorder, key: Any, index: Int, count: Int, size: DpSize, enabled: Boolean = true, move: (from: Int, to: Int) -> Unit) {
    val view = LocalView.current
    val drag = rememberDraggableState { step -> if (reorder.carry(step)) Haptic.tick(view) }
    if (reorder.held == key) {
        // A list drops a row that has rolled out of sight, and the finger with it, unless the row is pinned.
        val list = LocalPinnableContainer.current
        DisposableEffect(list) {
            val pin = list?.pin()
            onDispose {
                pin?.release()
                if (reorder.held == key) reorder.release()
            }
        }
    }
    Box(
        Modifier.size(size).draggable(
            drag, Orientation.Vertical, enabled = enabled, startDragImmediately = true,
            onDragStarted = {
                Haptic.tap(view)
                reorder.take(key, index, count)
            },
            onDragStopped = { reorder.drop(move) },
        ),
        contentAlignment = Alignment.Center,
    ) {
        val light = if (reorder.held == key) 0.8f else if (enabled) 0.38f else 0.12f
        Icon(R.drawable.ic_grip_vertical, 18.dp, Theme.tone.copy(alpha = light))
    }
}

/** Rolls a list on while the held row is near one of its ends, and has it stay where it is when the row is dropped. */
@Composable
fun RollsAlong(reorder: Reorder, state: LazyListState) {
    reorder.list = state
    val pace = with(LocalDensity.current) { 320.dp.toPx() }
    LaunchedEffect(reorder.held) {
        val key = reorder.held ?: return@LaunchedEffect
        val place = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.index ?: return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val step = pace * (now - last) / 1e9f
            last = now
            val info = state.layoutInfo
            // Its own place may be out of sight by now, so it is counted from the nearest row that is not.
            val near = info.visibleItemsInfo.minByOrNull { abs(it.index - place) } ?: continue
            val top = near.offset + (place - near.index) * reorder.pitch + reorder.shift
            val way = if (top < reorder.pitch * 0.4f) -step else if (top > info.viewportEndOffset - reorder.pitch * 1.6f) step else continue
            reorder.carry(state.scrollBy(way))
            val shown = state.layoutInfo.visibleItemsInfo
            if (shown.isNotEmpty()) reorder.shows(shown.first().index, shown.last().index, place)
        }
    }
}
