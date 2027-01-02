package org.sonorahq.sonora.model

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.DeviceRow
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.SonoraAccountWatcher
import org.sonorahq.sonora.core.SonoraEntry

/**
 * The listener's Sonora account, which keeps one history for all their devices, has them share one playback and stands
 * apart from the services they play from. A sign-in lives here and not in its page, since the listener leaves it to look
 * for the mailed code.
 */
class OwnAccount(private val core: Sonora, private val context: Context, private val scope: CoroutineScope, private val say: (Words) -> Unit) {
    /** Where a code was sent, for the sign-in to go on with. */
    class Sent(val server: String, val email: String)

    var account by mutableStateOf(core.sonoraAccount())
        private set

    /** Whether the phone takes part in Sonora Remote, the playback the devices of the account share. */
    val remote: Boolean get() = account?.remote == true
    var sent by mutableStateOf<Sent?>(null)
        private set

    /** Whether the server is being asked for a code or a sign-in. */
    var busy by mutableStateOf(false)
        private set

    /** Why the last step did not go through. */
    @get:StringRes
    var failure by mutableStateOf<Int?>(null)
        private set

    /** Goes up when the history holds other plays than before, as those of another device. */
    var plays by mutableIntStateOf(0)
        private set

    /** Called when the history holds other plays, with whether anybody is still signed in. */
    var onPlays: (signedIn: Boolean) -> Unit = {}

    /**
     * Where the music can play, this phone first: the listener's other Sonora apps and the devices of their services, such as
     * those of Spotify Connect, which need no Sonora account. Empty while there is no other.
     */
    var rows by mutableStateOf(emptyList<DeviceRow>())
        private set

    /** Called when [rows] may be others. */
    var onRows: () -> Unit = {}

    /** Whether another device has the playback, also one whose music this phone cannot show. */
    val elsewhere: Boolean get() = rows.any { it.id != null && it.current }

    private var step: Job? = null
    private val loudness = Loudness(context) { core.tellVolume(it.toUByte()) }

    init {
        core.watchSonoraAccount(object : SonoraAccountWatcher {
            override fun changed() {
                scope.launch { account = core.sonoraAccount() }
            }

            override fun historyChanged() {
                scope.launch {
                    plays += 1
                    onPlays(core.sonoraAccount() != null)
                }
            }

            override fun dismissed() {
                scope.launch { say(Words(R.string.toast_account_signed_out)) }
            }

            override fun elsewhere() {
                scope.launch { look() }
            }

            override fun volume(percent: UByte) {
                scope.launch { loudness.set(percent.toInt()) }
            }
        })
        core.tellPhoneName(phone())
        account = core.sonoraAccount()
        rows = core.deviceRows()
    }

    /** Reads anew where the music can play. */
    fun look() {
        rows = core.deviceRows()
        onRows()
    }

    /** Reads the signed-in listener's avatar when their server shares it with the app. */
    suspend fun avatar(): String? = attempt { core.sonoraAccountAvatar() }

    /** Has a code mailed to [email]. An empty [server] means the official one. */
    fun ask(server: String, email: String) = take({ core.askSonoraCode(server, email) }) { sent = Sent(server, email.trim()) }

    /** Signs the phone in with the mailed code. */
    fun enter(code: String) {
        val to = sent ?: return
        take({ core.enterSonoraAccount(to.server, to.email, code, phone()) }) {
            sent = null
            account = core.sonoraAccount()
        }
    }

    private fun take(ask: suspend () -> SonoraEntry, done: () -> Unit) {
        if (busy) return
        busy = true
        failure = null
        step = scope.launch {
            val answer = attempt { ask() } ?: SonoraEntry.UNREACHABLE
            busy = false
            if (answer == SonoraEntry.DONE) done() else failure = answer.words
        }
    }

    /** Goes back to the address, for another one. */
    fun restart() {
        step?.cancel()
        busy = false
        sent = null
        failure = null
    }

    fun forgetFailure() {
        failure = null
    }

    fun leave() {
        scope.launch { attempt { core.leaveSonoraAccount() } }
    }

    /** Switches Sonora Remote. Without it the phone plays by itself and the other devices do not see it. */
    fun takePart(on: Boolean) {
        core.setSonoraRemote(on)
        account = core.sonoraAccount()
        look()
    }

    /** What the listener calls this phone, or else its make. */
    private fun phone(): String = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.ifBlank { null }
        ?: "${Build.MANUFACTURER} ${Build.MODEL}"
}

private val SonoraEntry.words: Int
    @StringRes get() = when (this) {
        SonoraEntry.BAD_EMAIL -> R.string.account_bad_email
        SonoraEntry.BAD_SERVER -> R.string.settings_account_bad_address
        SonoraEntry.CLOSED -> R.string.account_closed
        SonoraEntry.WRONG_CODE -> R.string.account_wrong_code
        SonoraEntry.BUSY -> R.string.settings_account_busy
        SonoraEntry.DONE, SonoraEntry.UNREACHABLE -> R.string.settings_account_unreachable
    }
