package org.sonorahq.sonora.model

import kotlin.math.roundToInt

/**
 * The volume of another device in the steps Android counts it in. The system moves its volume panel by one step for every
 * press of a button before anybody answers, so one press has to be exactly that.
 */
object VolumeSteps {
    /** How many steps there are between silence and full volume. */
    const val MOST = 20

    /** How many percent one step has. */
    const val SIZE = 100 / MOST

    /** The step nearest to [percent]. Only silence is step zero. */
    fun of(percent: Int): Int = if (percent <= 0) 0 else (percent / SIZE.toFloat()).roundToInt().coerceIn(1, MOST)

    /** How loud [step] is in percent. */
    fun percent(step: Int): Int = step.coerceIn(0, MOST) * SIZE

    /** How loud a device at [percent] is after one press of a button. */
    fun pressed(percent: Int, up: Boolean): Int = percent(of(percent) + if (up) 1 else -1)
}
