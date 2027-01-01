package org.sonorahq.sonora.shell

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.HistoricalChange
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.IntSize
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.startCoroutine
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sonorahq.sonora.views.player.turnFor

private const val DENSITY = 2.8125f

/** Hands touches to the gesture code the way a view does, pass by pass. */
private class Touches : PointerInputScope {
    override val density = DENSITY
    override val fontScale = 1f
    override val size = IntSize(1080, 1080)
    override val viewConfiguration = object : ViewConfiguration {
        override val longPressTimeoutMillis = 400L
        override val doubleTapTimeoutMillis = 300L
        override val doubleTapMinTimeMillis = 40L
        override val touchSlop = 8 * DENSITY
    }
    private var waits: Pair<PointerEventPass, Continuation<PointerEvent>>? = null
    private var last = 0L to Offset.Zero

    private val waiter = object : AwaitPointerEventScope {
        override val density = DENSITY
        override val fontScale = 1f
        override val size = this@Touches.size
        override val viewConfiguration = this@Touches.viewConfiguration
        override var currentEvent = PointerEvent(emptyList())

        override suspend fun awaitPointerEvent(pass: PointerEventPass): PointerEvent = suspendCoroutine { waits = pass to it }
    }

    override suspend fun <R> awaitPointerEventScope(block: suspend AwaitPointerEventScope.() -> R): R =
        suspendCancellableCoroutine { all -> block.startCoroutine(waiter, Continuation(EmptyCoroutineContext) { all.resumeWith(it) }) }

    /** One event with the finger at the last of the [points], in ms and dp. The points before it are those the system gathered. */
    fun send(pressed: Boolean, wasPressed: Boolean, vararg points: Pair<Long, Offset>) {
        val all = points.map { (time, place) -> time to place * DENSITY }
        val (time, place) = all.last()
        // Only the constructor of the system takes the gathered points.
        val make = PointerInputChange::class.java.declaredConstructors.first { made -> made.parameterTypes.any { it == List::class.java } && made.parameterCount == 14 }
        make.isAccessible = true
        val gathered = all.dropLast(1).map { HistoricalChange(it.first, it.second) }
        val change = make.newInstance(
            1L, time, place.packedValue, pressed, 1f, last.first, last.second.packedValue, wasPressed, false, 1, gathered, 0L, place.packedValue, null,
        ) as PointerInputChange
        check(change.id == PointerId(1) && change.type == PointerType.Touch && change.historical.size == gathered.size)
        val event = PointerEvent(listOf(change))
        waiter.currentEvent = event
        last = time to place
        for (pass in PointerEventPass.entries) {
            val (wanted, waiting) = waits ?: continue
            if (wanted != pass) continue
            waits = null
            waiting.resume(event)
        }
    }
}

class DragsTest {
    private val width = 384f
    private val touches = Touches()
    private val moves = mutableListOf<Offset>()
    private var ended: Pair<Offset, Offset>? = null
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    init {
        scope.launch { touches.drags { Drag({ moves += it }, { way, speed -> ended = way to speed }) } }
    }

    @After
    fun stop() = scope.cancel()

    /** A finger that comes down, takes these steps and lifts where the last one took it. */
    private fun swipe(vararg steps: List<Pair<Int, Float>>, along: (Float) -> Offset = { Offset(it, 0f) }): Pair<Offset, Offset>? {
        ended = null
        moves.clear()
        val began = 1000L
        touches.send(true, false, began to along(0f))
        for (step in steps) touches.send(true, true, *step.map { (time, way) -> began + time to along(way) }.toTypedArray())
        val (time, way) = steps.last().last()
        touches.send(false, true, began + time + 2 to along(way))
        return ended
    }

    private fun turn(vararg steps: List<Pair<Int, Float>>) = swipe(*steps)?.let { (way, speed) -> turnFor(way.x, speed.x, 0f, width) }

    @Test
    fun aSwipeSeenInOneStepTurns() {
        assertEquals(1, turn(listOf(58 to -97f)))
        assertEquals(-1, turn(listOf(58 to 97f)))
        assertEquals(1, turn(listOf(30 to -50f, 58 to -97f)))
        assertEquals(1, turn(listOf(8 to -13f, 16 to -27f, 24 to -40f, 32 to -53f, 40 to -67f, 48 to -80f, 58 to -97f)))
    }

    @Test
    fun aSwipeSeenInTwoStepsTurns() {
        assertEquals(1, turn(listOf(45 to -75f), listOf(58 to -97f)))
        assertEquals(-1, turn(listOf(20 to 33f), listOf(50 to 83f)))
        assertEquals(1, turn(listOf(4 to -7f), listOf(50 to -83f)))
    }

    @Test
    fun nothingJumpsWhenTheDragBegins() {
        val (way, _) = swipe(listOf(40 to -70f), listOf(48 to -74f), listOf(56 to -80f))!!
        assertEquals(listOf(-4f, -10f), moves.map { Math.round(it.x).toFloat() })
        assertEquals(-72f, way.x, 0.1f)
    }

    @Test
    fun aSlowShortDragSpringsBack() {
        for (way in listOf(-60f, 60f)) {
            assertEquals(0, turn(*Array(100) { listOf((it + 1) * 9 to way * (it + 1) / 100) }))
            assertEquals(0, turn(listOf(300 to way / 2), listOf(600 to way)))
        }
    }

    @Test
    fun aDragThatTurnsRoundIsJudgedByItsEnd() {
        assertEquals(0, turn(listOf(20 to -60f), listOf(40 to -90f), listOf(60 to -60f), listOf(80 to -20f)))
        assertEquals(0, turn(listOf(10 to -40f, 25 to -90f, 40 to -60f, 58 to -20f)))
        assertEquals(-1, turn(listOf(20 to -20f), listOf(40 to 10f), listOf(60 to 60f), listOf(80 to 110f)))
    }

    @Test
    fun aPullOfThePlayerKeepsItsSpeed() {
        for (speed in listOf(-900f, -300f, -150f, 150f, 300f, 900f)) {
            val steps = Array(24) { listOf((it * 2 + 1) * 4 to speed * (it * 2 + 1) * 0.004f, (it * 2 + 2) * 4 to speed * (it * 2 + 2) * 0.004f) }
            val (_, thrown) = swipe(*steps) { Offset(0f, it) }!!
            assertEquals(speed, thrown.y, 12f)
            assertTrue(moves.first().y * speed > 0)
        }
    }

    @Test
    fun aTapIsNoDrag() {
        assertEquals(null, swipe(listOf(50 to -6f)))
    }
}
