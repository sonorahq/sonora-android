package org.sonorahq.sonora.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JamTest {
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
