package org.sonorahq.sonora.views.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SongTurnTest {
    private val width = 400f

    @Test
    fun aQuickSwipeTurnsWhileTheTurnBeforeIsStillFinishing() {
        for (behind in listOf(0f, 50f, 150f, 300f, 399f)) {
            assertEquals("$behind behind on the next song", 1, turnFor(-120f, -1200f, behind, width))
            assertEquals("$behind behind on the last song", -1, turnFor(120f, 1200f, -behind, width))
        }
    }

    @Test
    fun aQuickSwipeTurnsBackTheTurnBefore() {
        assertEquals(-1, turnFor(120f, 1200f, 300f, width))
        assertEquals(1, turnFor(-120f, -1200f, -300f, width))
    }

    @Test
    fun aQuickFingerThatWentBackLeavesTheSong() {
        assertEquals(0, turnFor(-60f, 900f, 0f, width))
        assertEquals(0, turnFor(60f, -900f, 0f, width))
    }

    @Test
    fun aSlowDragLetGoEarlySpringsBack() {
        for (way in listOf(-110f, -40f, 0f, 40f, 110f)) for (speed in listOf(-300f, 0f, 300f)) assertEquals("$way at $speed", 0, turnFor(way, speed, 0f, width))
    }

    @Test
    fun aSlowDragTurnsOnceItIsFarEnough() {
        assertEquals(1, turnFor(-113f, 0f, 0f, width))
        assertEquals(-1, turnFor(113f, 0f, 0f, width))
    }
}
