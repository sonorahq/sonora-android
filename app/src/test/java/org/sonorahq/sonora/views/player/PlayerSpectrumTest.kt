package org.sonorahq.sonora.views.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerSpectrumTest {
    @Test
    fun ambientSpectrumStaysWithinRangeAndHasEnergy() {
        val frame = ambientSpectrum(0f)
        assertEquals(24, frame.left.size)
        assertEquals(24, frame.right.size)
        assertTrue(frame.left.all { it in 0f..1f })
        assertTrue(frame.right.all { it in 0f..1f })
        assertTrue(frame.left.max() > 0.05f)
        assertTrue(frame.right.max() > 0.05f)
    }

    @Test
    fun ambientSpectrumDiffersAcrossChannelsAndTime() {
        assertNotEquals(ambientSpectrum(0f).left, ambientSpectrum(0f).right)
        assertNotEquals(ambientSpectrum(0f).left, ambientSpectrum(1.5f).left)
    }
}
