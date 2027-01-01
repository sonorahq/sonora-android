package org.sonorahq.sonora.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.SessionMember
import org.sonorahq.sonora.core.SessionNotice
import org.sonorahq.sonora.core.SessionServerAnswer
import org.sonorahq.sonora.core.SharedSession
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.Together

/**
 * The Sonora Session the listener is in, as the core tells it. The core keeps playback in step. This passes
 * on what the listener asks for and puts what the core says into words.
 */
class Sessions(private val core: Sonora) {
    private var together by mutableStateOf<Together>(Together.Apart)

    /** Why the last start or join did not go through, for the sheet it was asked for in. */
    var failure by mutableStateOf<Words?>(null)
        private set

    /** Whether that sheet is open. */
    var watched = false
        set(value) {
            field = value
            if (!value) failure = null
        }

    /** Shows the listener a few words. */
    var say: (Words) -> Unit = {}

    val current: SharedSession? get() = (together as? Together.Here)?.session
    val joining: Boolean get() = together == Together.Joining

    /** Whether play and pause wait for the session to go on from a song that cannot play here. */
    val holds: Boolean get() = current?.wait != null

    /** Whether going to another song waits too, which it does for everybody but the host. */
    val holdsSteps: Boolean get() = current?.let { it.wait != null && !it.hosting } ?: false

    /** What the player waits for. */
    val waiting: Words?
        get() = current?.wait?.let { Words(if (it.looking) R.string.player_session_looking else R.string.player_session_held, it.song) }

    fun apply(next: Together) {
        together = next
    }

    fun start() {
        failure = null
        core.startSession()
    }

    fun join(code: String) {
        failure = null
        core.joinSession(code)
    }

    fun leave() = core.leaveSession()

    fun remove(member: SessionMember) = core.removeFromSession(member.id)

    fun forgetFailure() {
        failure = null
    }

    fun tell(notice: SessionNotice) {
        if (watched && notice.failsEntry) failure = notice.words else say(notice.words)
    }
}

/** Whether it is about a start or a join. */
private val SessionNotice.failsEntry: Boolean
    get() = when (this) {
        SessionNotice.StartNeedsAccount, SessionNotice.JoinNeedsAccount, SessionNotice.NotFound,
        is SessionNotice.NeedsService, SessionNotice.Unsupported, SessionNotice.Full, SessionNotice.TooManyTries,
        SessionNotice.TooManySessions, SessionNotice.Unreachable, SessionNotice.Failed,
        -> true
        SessionNotice.Lost, SessionNotice.Ended, SessionNotice.Left, SessionNotice.Removed,
        is SessionNotice.SongMissing, is SessionNotice.SongNotLooked, is SessionNotice.SongClean, is SessionNotice.SongFailed,
        -> false
    }

private val SessionNotice.words: Words
    get() = when (this) {
        SessionNotice.StartNeedsAccount -> Words(R.string.toast_session_needs_provider)
        SessionNotice.JoinNeedsAccount -> Words(R.string.toast_session_join_needs_provider)
        SessionNotice.NotFound -> Words(R.string.toast_session_not_found)
        is SessionNotice.NeedsService -> Words(R.string.toast_session_provider, service)
        SessionNotice.Unsupported -> Words(R.string.toast_session_unsupported)
        SessionNotice.Full -> Words(R.string.toast_session_full)
        SessionNotice.TooManyTries -> Words(R.string.toast_session_rate_limited)
        SessionNotice.TooManySessions -> Words(R.string.toast_session_too_many)
        SessionNotice.Unreachable -> Words(R.string.toast_session_unreachable)
        SessionNotice.Failed -> Words(R.string.toast_session_failed)
        SessionNotice.Lost -> Words(R.string.toast_session_lost)
        SessionNotice.Ended -> Words(R.string.toast_session_ended)
        SessionNotice.Left -> Words(R.string.toast_session_left)
        SessionNotice.Removed -> Words(R.string.toast_session_kicked)
        is SessionNotice.SongMissing -> Words(R.string.toast_session_not_here, song)
        is SessionNotice.SongNotLooked -> Words(R.string.toast_session_lookup_failed, song)
        is SessionNotice.SongClean -> Words(R.string.toast_session_clean_only, song)
        is SessionNotice.SongFailed -> Words(R.string.toast_session_track_failed, song)
    }

/** Why an address was not saved, or null when it was. */
val SessionServerAnswer.failure: Int?
    get() = when (this) {
        SessionServerAnswer.SAVED -> null
        SessionServerAnswer.EMPTY -> R.string.toast_sessions_server_empty
        SessionServerAnswer.MALFORMED -> R.string.toast_sessions_server_malformed
        SessionServerAnswer.SILENT -> R.string.toast_sessions_server_silent
    }
