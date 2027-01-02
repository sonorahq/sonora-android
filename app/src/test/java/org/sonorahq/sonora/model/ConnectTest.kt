package org.sonorahq.sonora.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sonorahq.sonora.views.player.ambientSpectrum

class ConnectTest {
    @Test
    fun aSliderBelowZeroIsSilence() {
        assertEquals(0, stepConnectVolume(-0.5f))
        assertEquals(0, stepConnectVolume(-1f))
        assertEquals(0, stepConnectVolume(-120f))
    }

    @Test
    fun aSliderAboveHundredIsTheMost() {
        assertEquals(100, stepConnectVolume(100.5f))
        assertEquals(100, stepConnectVolume(101f))
        assertEquals(100, stepConnectVolume(137f))
    }

    @Test
    fun aSliderRoundsToTheNearestStep() {
        assertEquals(5, stepConnectVolume(2.5f))
        assertEquals(0, stepConnectVolume(2.4f))
        assertEquals(5, stepConnectVolume(3.5f))
        assertEquals(40, stepConnectVolume(42f))
        assertEquals(45, stepConnectVolume(43f))
        assertEquals(100, stepConnectVolume(97.6f))
    }

    @Test
    fun aSliderInRangeKeepsItsValue() {
        assertEquals(0, stepConnectVolume(0f))
        assertEquals(100, stepConnectVolume(100f))
    }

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

    @Test
    fun aSocialSessionLinkIsAJamLink() {
        val link = "https://open.spotify.com/socialsession/abc123"
        assertEquals(link, normalizeJamLink(link))
    }

    @Test
    fun aSpotifyShortLinkIsAJamLink() {
        val link = "https://spotify.link/xyz789"
        assertEquals(link, normalizeJamLink(link))
    }

    @Test
    fun aSessionsInviteIsAJamLink() {
        val link = "https://sono.rs/sessions/join/room42"
        assertEquals(link, normalizeJamLink(link))
    }

    @Test
    fun aPastedJamLinkIsTrimmed() {
        assertEquals(
            "https://open.spotify.com/socialsession/abc123",
            normalizeJamLink("  https://open.spotify.com/socialsession/abc123\n"),
        )
    }

    @Test
    fun blankAndUnrelatedLinksAreNoJamLink() {
        assertNull(normalizeJamLink(""))
        assertNull(normalizeJamLink("   "))
        assertNull(normalizeJamLink("https://open.spotify.com/track/abc123"))
        assertNull(normalizeJamLink("https://example.com/hello"))
    }
}
