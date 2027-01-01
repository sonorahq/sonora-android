package org.sonorahq.sonora.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeStepsTest {
    /** Where the system moves its volume panel for a press before it hears from the app. */
    private fun guess(shown: Int, up: Boolean) = (shown + if (up) 1 else -1).coerceIn(0, VolumeSteps.MOST)

    @Test
    fun thePanelGuessesEveryPressRight() {
        for (start in 0..100) for (up in listOf(true, false)) {
            var panel = VolumeSteps.of(start)
            var there = start
            repeat(VolumeSteps.MOST + 2) {
                panel = guess(panel, up)
                there = VolumeSteps.pressed(there, up)
                assertEquals("from $start, up $up", panel, VolumeSteps.of(there))
                assertEquals("from $start, up $up", VolumeSteps.percent(panel), there)
            }
            assertEquals(if (up) 100 else 0, there)
        }
    }

    @Test
    fun pressesAreEvenAndTakeEachOtherBack() {
        assertEquals(listOf(25, 20, 15, 10, 5), generateSequence(25) { VolumeSteps.pressed(it, up = false) }.take(5).toList())
        for (step in 1 until VolumeSteps.MOST) {
            val here = VolumeSteps.percent(step)
            assertEquals(here, VolumeSteps.pressed(VolumeSteps.pressed(here, up = false), up = true))
        }
    }

    @Test
    fun aPressNeverGoesTheOtherWay() {
        for (percent in 0..100) {
            assertTrue(VolumeSteps.pressed(percent, up = true) >= percent)
            assertTrue(VolumeSteps.pressed(percent, up = false) <= percent)
        }
    }

    @Test
    fun theSliderStaysWhereItIsLet() {
        for (step in 0..VolumeSteps.MOST) assertEquals(step, VolumeSteps.of(VolumeSteps.percent(step)))
    }

    @Test
    fun aPressFromBetweenTwoStepsLandsWhereThePanelSays() {
        assertEquals(7, VolumeSteps.of(33))
        assertEquals(40, VolumeSteps.pressed(33, up = true))
        assertEquals(30, VolumeSteps.pressed(33, up = false))
    }

    @Test
    fun onlySilenceIsStepZero() {
        assertEquals(0, VolumeSteps.of(0))
        for (percent in 1..7) assertEquals(1, VolumeSteps.of(percent))
        assertEquals(0, VolumeSteps.pressed(1, up = false))
        assertEquals(10, VolumeSteps.pressed(1, up = true))
        assertEquals(VolumeSteps.MOST, VolumeSteps.of(100))
    }
}
