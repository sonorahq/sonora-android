package org.sonorahq.sonora.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import org.sonorahq.sonora.core.BrowserCheck
import org.sonorahq.sonora.core.Sonora

/**
 * Shows the listener the page a service wants a person to get past, such as a captcha, before it takes a comment or a
 * like. The core's call waits meanwhile and goes on with the cookies the page left.
 */
class Checks(private val core: Sonora) {
    /** The check on screen. */
    var open by mutableStateOf<BrowserCheck?>(null)
        private set

    /** Runs for the life of the app and sleeps in the core until a check is asked for. */
    suspend fun run() {
        while (true) {
            core.checkAsked()
            val check = core.checkWanted() ?: continue
            open = check
            // The call behind a page may give up before the listener is through with it.
            while (open === check) {
                if (core.checkOver()) answer(null)
                delay(BEAT)
            }
        }
    }

    /** Takes the page away with the [cookies] it left, or with null when it was closed before that. */
    fun answer(cookies: String?) {
        if (open == null) return
        open = null
        core.checkAnswer(cookies)
    }

    private companion object {
        const val BEAT = 1_000L
    }
}
