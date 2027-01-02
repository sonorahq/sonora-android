package org.sonorahq.sonora.model

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.ConnectDevice
import org.sonorahq.sonora.core.ConnectNotice
import org.sonorahq.sonora.core.ConnectState
import org.sonorahq.sonora.core.ConnectWatcher
import org.sonorahq.sonora.core.Sonora

/**
 * Spotify Connect: the Spotify devices of the listener's account, this phone as one of them, and the music Spotify
 * plays from there. The core decides what can be done; this holds what it reports as Compose state.
 */
class ConnectModel(private val core: Sonora, context: Context, private val scope: CoroutineScope, private val say: (Words) -> Unit) {
    /** Where Spotify Connect stands, which the core tells of as it changes. */
    var state by mutableStateOf(core.connectState())
        private set

    /** The device Spotify plays on when that is not this phone, or null while the music is here. */
    val remoteDevice: ConnectDevice? get() = state.activeDevice

    private val audio = context.getSystemService(AudioManager::class.java)

    init {
        core.setDeviceName(phoneName(context))
        core.watchConnect(object : ConnectWatcher {
            override fun stateChanged(state: ConnectState) {
                scope.launch { this@ConnectModel.state = state }
            }

            override fun volume(percent: UByte) {
                scope.launch { hear(percent.toInt()) }
            }

            override fun notice(notice: ConnectNotice) {
                scope.launch { tell(notice) }
            }
        })
    }

    /** Moves the Spotify playback to the device of [deviceId], or to this phone when it is null. */
    fun transfer(deviceId: String?) = core.connectTransfer(deviceId)

    /** Sets how loud the device Spotify plays on is, in percent. */
    fun setVolume(percent: Int) = core.connectSetVolume(percent.coerceIn(0, 100).toUByte())

    /** Toggles play or pause on the active remote Spotify Connect device. */
    fun togglePlay() = core.connectTogglePlay()

    /** Skips to the next track on the active remote Spotify Connect device. */
    fun next() = core.connectNext()

    /** Steps back on the active remote Spotify Connect device. */
    fun previous() = core.connectPrevious()

    /** Switches Spotify Connect on or off, which lets Spotify play from this phone. */
    fun setEnabled(on: Boolean) = core.setSpotifyConnect(on)

    /** Names this phone in Spotify, where an empty [name] leaves it the name of the phone. */
    fun setCustomName(name: String) = core.setSpotifyConnectName(name)

    /** Starts a Jam of this account, or resumes the one it hosts. */
    fun startJam() = core.startJam()

    /** Reads the Jam [link] names without joining it, so the listener can be asked first. */
    fun peekJam(link: String) = core.peekJam(link.trim())

    /** Joins the Jam [link] names. */
    fun joinJam(link: String) = core.joinJam(link.trim())

    /** Leaves the Jam this account hosts, ending it, or the one it was invited to. */
    fun leaveJam() = core.leaveJam()

    /** Removes the member of [memberId] from the Jam this account hosts. */
    fun kickMember(memberId: String) = core.kickJamMember(memberId)

    /** Puts away the Jam a link named, which this account does not join. */
    fun dismissInvite() = core.dismissJamInvite()

    /** Says what went wrong, for what is worth a word of its own. */
    private fun tell(notice: ConnectNotice) {
        when (notice) {
            ConnectNotice.TRANSFER_FAILED -> say(Words(R.string.spotify_connect_transfer_failed))
            ConnectNotice.JAM_FAILED -> say(Words(R.string.toast_jam_failed))
            ConnectNotice.JAM_LEAVE_FAILED -> say(Words(R.string.toast_jam_leave_failed))
            ConnectNotice.JAM_NEEDS_CONNECT -> say(Words(R.string.toast_jam_needs_connect))
        }
    }

    /**
     * Makes the phone's own volume what Spotify set on it. `OwnAccount` already tells the core of every change of the
     * phone's volume, so nothing else has to listen here.
     */
    private fun hear(percent: Int) {
        val most = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        try {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (percent * most / 100f).roundToInt(), 0)
        } catch (error: SecurityException) {
            // The system allows it to nobody while the phone may not be disturbed.
            Log.i("sonora", "the volume stays as it is: $error")
        }
    }
}

/** The volume of a device in percent, where the slider of its row was let go. */
fun stepConnectVolume(percent: Float): Int = ((percent / 5f).roundToInt() * 5).coerceIn(0, 100)

/**
 * The trimmed invite [input], when it reads as a Spotify Jam link, or null for anything else. Only what Spotify and
 * Sonora hand out counts: a social session of the web player, a `spotify.link` short link, or a Sessions invite.
 */
fun normalizeJamLink(input: String): String? = input.trim().takeIf {
    it.isNotEmpty() && (it.contains("spotify.link/") || it.contains("socialsession/") || it.contains("sessions/join/"))
}

/** What the listener calls this phone, or else its make. */
private fun phoneName(context: Context): String = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.ifBlank { null }
    ?: "${Build.MANUFACTURER} ${Build.MODEL}"
