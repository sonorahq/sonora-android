package org.sonorahq.sonora.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.shell.PlayerMode

/**
 * The settings as the core keeps them for the account on show, for the pages of the settings and
 * whatever else shows them. Every change goes to the core and is read back from there.
 */
class SettingsModel(private val app: AppModel) {
    val core: Sonora = app.core
    var preferences by mutableStateOf(core.preferences())
        private set
    var scrobblers by mutableStateOf(core.scrobblers())
        private set

    /** Reads everything again, for a page that opens after something else may have changed it. */
    fun refresh() {
        preferences = core.preferences()
        scrobblers = core.scrobblers()
    }

    /** Runs a change and shows what came of it. The player hears what is set about the lyrics. */
    fun change(change: (Sonora) -> Unit) {
        change(core)
        preferences = core.preferences()
        app.player.take(preferences.lyrics)
        if (!preferences.lyrics.on && app.shell.mode == PlayerMode.Lyrics) app.shell.show(PlayerMode.Lyrics)
    }

    fun changeScrobblers(change: (Sonora) -> Unit) {
        change(core)
        scrobblers = core.scrobblers()
    }
}
