package org.sonorahq.sonora.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.JamNotice
import org.sonorahq.sonora.core.JamState
import org.sonorahq.sonora.core.JamWatcher
import org.sonorahq.sonora.core.Sonora

/** The Spotify Jam the listener is in or was invited to, mirrored from the core. */
class JamModel(private val core: Sonora, private val scope: CoroutineScope, private val say: (Words) -> Unit) {
    var state by mutableStateOf(core.jamState())
        private set

    init {
        core.watchJam(object : JamWatcher {
            override fun changed(state: JamState) {
                scope.launch { this@JamModel.state = state }
            }

            override fun notice(notice: JamNotice) {
                scope.launch { tell(notice) }
            }
        })
    }

    /** Starts a Jam with the music of the Spotify account. */
    fun start() = core.startJam()

    /** Looks up the Jam [raw] names without joining it, so the listener can be asked first. */
    fun peek(raw: String) {
        normalizeJamLink(raw)?.let(core::peekJam)
    }

    /** Joins the Jam of the invite on show. */
    fun join() = core.joinJam()

    /** Puts away the Jam invite on show without joining it. */
    fun dismissInvite() = core.dismissJamInvite()

    /** Leaves the Jam, which ends it for everyone when the listener started it. */
    fun leave() = core.leaveJam()

    /** Removes the member [id] from the listener's own Jam. */
    fun remove(id: String) = core.removeFromJam(id)

    private fun tell(notice: JamNotice) {
        val message = when (notice) {
            JamNotice.FAILED -> R.string.toast_jam_failed
            JamNotice.UNREADABLE -> R.string.toast_jam_unreadable
            JamNotice.LEAVE_FAILED -> R.string.toast_jam_leave_failed
            JamNotice.NEEDS_CONNECT -> R.string.toast_jam_needs_connect
            JamNotice.ENDED -> R.string.toast_jam_ended
            JamNotice.LEFT -> R.string.toast_jam_left
        }
        say(Words(message))
    }
}

/**
 * The trimmed invite [input], when it reads as a Spotify Jam link, or null for anything else. Only what Spotify and
 * Sonora hand out counts: a social session of the web player, a `spotify.link` short link, or a Sessions invite.
 */
fun normalizeJamLink(input: String): String? = input.trim().takeIf {
    it.isNotEmpty() && (it.contains("spotify.link/") || it.contains("socialsession/") || it.contains("sessions/join/"))
}
