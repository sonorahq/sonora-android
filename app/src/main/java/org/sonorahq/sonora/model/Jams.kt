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

/** The Jam of the Spotify account, which Spotify keeps and the phone takes part in as one of its devices. */
class Jams(private val core: Sonora, scope: CoroutineScope, private val say: (Words) -> Unit) {
    var state by mutableStateOf(core.jamState())
        private set

    /** Whether Spotify was asked for a Jam and has yet to answer. */
    var busy by mutableStateOf(false)
        private set

    init {
        core.watchJam(object : JamWatcher {
            override fun changed(state: JamState) {
                scope.launch {
                    this@Jams.state = state
                    busy = false
                }
            }

            override fun notice(notice: JamNotice) {
                scope.launch {
                    busy = false
                    say(Words(notice.words))
                }
            }
        })
    }

    private fun ask(ask: () -> Unit) {
        if (busy) return
        busy = true
        ask()
    }

    fun start() = ask(core::startJam)

    /** Looks up the Jam behind [link], which then is the invite of [state]. */
    fun peek(link: String) = ask { core.peekJam(link.trim()) }

    fun join() = ask(core::joinJam)
    fun dismiss() = core.dismissJamInvite()

    /** Leaves the Jam, which ends it for everybody when the listener started it. */
    fun leave() = core.leaveJam()
    fun remove(member: String) = core.removeFromJam(member)

    /** Whether [address] is the picture of somebody else who is in the Jam or invites to one. */
    fun pictures(address: String): Boolean =
        listOfNotNull(state.jam, state.invite?.jam).any { jam -> jam.members.any { !it.you && it.image == address } }
}

private val JamNotice.words: Int
    get() = when (this) {
        JamNotice.FAILED -> R.string.toast_jam_failed
        JamNotice.UNREADABLE -> R.string.toast_jam_unreadable
        JamNotice.LEAVE_FAILED -> R.string.toast_jam_leave_failed
        JamNotice.NEEDS_CONNECT -> R.string.toast_jam_needs_connect
        JamNotice.ENDED -> R.string.toast_jam_ended
        JamNotice.LEFT -> R.string.toast_jam_left
    }
