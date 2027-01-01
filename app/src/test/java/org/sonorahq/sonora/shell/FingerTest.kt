package org.sonorahq.sonora.shell

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Test

class FingerTest {
    private fun speed(vararg points: Pair<Long, Float>) = Finger().apply { for ((time, x) in points) at(time, Offset(x, 0f)) }.speed().x

    @Test
    fun twoPointsAreEnough() {
        assertEquals(-2000f, speed(0L to 0f, 30L to -60f), 1f)
    }

    @Test
    fun aLateFirstStepCounts() {
        assertEquals(-1500f, speed(0L to 0f, 60L to -90f), 1f)
        assertEquals(-1500f, speed(0L to 0f, 50L to -60f, 70L to -90f), 1f)
    }

    @Test
    fun anEvenFingerHasItsOwnSpeed() {
        assertEquals(1600f, speed(0L to 0f, 10L to 16f, 20L to 32f, 30L to 48f), 5f)
    }

    @Test
    fun aFingerThatTurnedRoundIsJudgedByItsEnd() {
        assertEquals(1, speed(0L to 0f, 50L to -90f, 70L to -60f).compareTo(0f))
        assertEquals(1, speed(0L to 0f, 15L to -60f, 30L to -90f, 45L to -60f, 60L to -10f).compareTo(0f))
    }

    @Test
    fun aRestBeforeTheLastStepMakesItSlow() {
        assertEquals(-50f, speed(0L to 0f, 400L to -20f), 1f)
        assertEquals(0f, speed(0L to 0f), 0f)
        assertEquals(0f, speed(0L to 0f, 4L to -20f), 0f)
    }
}
