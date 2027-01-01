package org.sonorahq.sonora.shell

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.util.VelocityTracker

/** The shortest time in ms to tell a speed from two points. */
private const val APART = 10

/** How many points are kept for that. The tracker wants three close ones, so more are never looked at. */
private const val KEPT = 4

/**
 * A finger from the moment it came down, in pixels. A quick one may be nearly done when the app sees its first step, so
 * that step counts for the speed as much as the later ones.
 */
internal class Finger {
    private class Point(val time: Long, val place: Offset)

    private val tracker = VelocityTracker()
    private val points = ArrayDeque<Point>()

    /** Takes in that the finger was at [place] at [time], in ms. Places count from where it came down. */
    fun at(time: Long, place: Offset) {
        tracker.addPosition(time, place)
        points += Point(time, place)
        if (points.size > KEPT) points.removeFirst()
    }

    /** Takes in a step that took the finger to [place], with the points the system gathered on the way. */
    fun at(change: PointerInputChange, place: Offset) {
        for (point in change.historical) at(point.uptimeMillis, place + point.position - change.position)
        at(change.uptimeMillis, place)
    }

    /** How fast it went at the end, in pixels a second. Where the tracker has too few points, the way between the last ones counts. */
    fun speed(): Offset {
        val tracked = tracker.calculateVelocity()
        if (tracked.x != 0f || tracked.y != 0f) return Offset(tracked.x, tracked.y)
        val end = points.lastOrNull() ?: return Offset.Zero
        val from = points.lastOrNull { end.time - it.time >= APART } ?: return Offset.Zero
        return (end.place - from.place) * (1000f / (end.time - from.time))
    }
}
