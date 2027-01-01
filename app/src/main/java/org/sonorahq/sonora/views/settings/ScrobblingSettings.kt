package org.sonorahq.sonora.views.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.LinkForm
import org.sonorahq.sonora.core.LinkOutcome
import org.sonorahq.sonora.core.LinkPage
import org.sonorahq.sonora.core.Scrobbler
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.model.SettingsRoom
import org.sonorahq.sonora.model.attempt
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.views.parts.CapsuleButton
import org.sonorahq.sonora.views.parts.FailureNote
import org.sonorahq.sonora.views.parts.Fields
import org.sonorahq.sonora.views.parts.LinkRow
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelField
import org.sonorahq.sonora.views.parts.PanelNote
import org.sonorahq.sonora.views.parts.Question
import org.sonorahq.sonora.views.parts.ToggleRow

private val Scrobbler.icon: Int
    get() = when (id) {
        "lastfm" -> R.drawable.ic_lastfm
        "librefm" -> R.drawable.ic_librefm
        "listenbrainz" -> R.drawable.ic_listenbrainz
        "maloja" -> R.drawable.ic_maloja
        "tealfm" -> R.drawable.ic_tealfm
        else -> R.drawable.ic_send
    }

/** The scrobbling services, and whether the plays of the account on show go to them. */
@Composable
internal fun ScrobblingSettings() {
    val app = LocalApp.current
    val model = LocalSettings.current
    val open = rooms()
    var leaving by remember { mutableStateOf<Scrobbler?>(null) }
    SettingsPage(stringResource(R.string.settings_page_scrobbling)) {
        Panel {
            for (scrobbler in model.scrobblers) {
                if (!scrobbler.linked) {
                    LinkRow(scrobbler.name, scrobbler.icon, stringResource(R.string.settings_scrobble_connect)) { open(SettingsRoom.Scrobbler(scrobbler.id)) }
                } else {
                    val state = when {
                        scrobbler.refused -> stringResource(R.string.settings_scrobble_key_refused)
                        scrobbler.account != null -> stringResource(R.string.settings_scrobble_as, scrobbler.account!!)
                        else -> stringResource(R.string.settings_scrobble_on)
                    }
                    Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            ToggleRow(scrobbler.name, scrobbler.on, state, scrobbler.icon) { on -> model.changeScrobblers { it.setScrobbler(scrobbler.id, on) } }
                        }
                        RoundButton(R.drawable.ic_log_out, stringResource(R.string.settings_scrobble_disconnect), tint = Theme.muted) { leaving = scrobbler }
                    }
                }
            }
        }
        val account = app.active
        val on = model.preferences.scrobbles
        if (on != null && account != null) {
            Panel(Modifier.padding(top = 16.dp)) {
                ToggleRow(stringResource(R.string.settings_scrobble_provider, account.service), on) { to -> model.change { it.setScrobbles(account.slug, to) } }
            }
        }
    }
    leaving?.let { one ->
        Question(stringResource(R.string.disconnect_question, one.name), null, stringResource(R.string.settings_scrobble_disconnect), { leaving = null }) { model.changeScrobblers { it.unlinkScrobbler(one.id) } }
    }
}

/** Links one scrobbling service: the fields it needs, then the page it is approved on. */
@Composable
internal fun ScrobblerPage(id: String) {
    val app = LocalApp.current
    val model = LocalSettings.current
    val card = LocalCard.current
    val scope = rememberCoroutineScope()
    val scrobbler = model.scrobblers.firstOrNull { it.id == id } ?: return

    /** Whether the listener links the second way, with an API key of their own. */
    var other by remember { mutableStateOf(false) }
    val form = scrobbler.alternative?.takeIf { other } ?: scrobbler.form
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Int?>(null) }
    val running by rememberUpdatedState(busy)
    DisposableEffect(Unit) { onDispose { if (running) model.core.cancelLink() } }
    val fields: Pair<Int, Int>? = when (form) {
        LinkForm.APPROVAL -> null
        LinkForm.KEYS -> R.string.common_api_key to R.string.settings_scrobble_secret
        LinkForm.TOKEN -> R.string.settings_scrobble_token to R.string.settings_scrobble_server_optional
        LinkForm.SERVER -> R.string.common_server_address to R.string.common_api_key
        LinkForm.PASSWORD -> R.string.settings_scrobble_handle to R.string.settings_scrobble_app_password
    }
    val filled = fields == null || first.isNotBlank() && (form == LinkForm.TOKEN || second.isNotBlank())
    val connect = {
        if (filled && !busy) {
            busy = true
            failure = null
            scope.launch {
                val page = object : LinkPage {
                    override fun approve(url: String) {
                        scope.launch { if (busy) app.visit(url) }
                    }
                }
                val outcome = attempt { model.core.linkScrobbler(id, form, first.trim(), second.trim(), page) }
                busy = false
                model.changeScrobblers {}
                failure = when (outcome) {
                    LinkOutcome.LINKED -> return@launch card?.close() ?: Unit
                    LinkOutcome.KEY_REFUSED -> R.string.settings_scrobble_key_refused
                    LinkOutcome.OFFLINE -> R.string.login_problem_network
                    LinkOutcome.CANCELLED -> null
                    LinkOutcome.FAILED, null -> R.string.settings_scrobble_failed
                }
            }
        }
    }
    SettingsPage(stringResource(R.string.settings_scrobble_title, scrobbler.name), back = { other = false }.takeIf { other && !busy }) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            failure?.let { FailureNote(stringResource(it)) }
            if (id == "lastfm" && form == LinkForm.KEYS) PanelNote(stringResource(R.string.lastfm_pro))
            fields?.let { (one, two) ->
                Fields {
                    PanelField(first, { first = it }, stringResource(one), secret = form == LinkForm.TOKEN, keyboard = if (form == LinkForm.SERVER) KeyboardType.Uri else KeyboardType.Text)
                    PanelField(second, { second = it }, stringResource(two), secret = form != LinkForm.TOKEN, action = ImeAction.Go, onDone = connect)
                }
            }
            CapsuleButton(stringResource(R.string.settings_scrobble_connect), busy = busy, enabled = filled, action = connect)
            if (scrobbler.alternative == LinkForm.KEYS && !other) {
                CapsuleButton(stringResource(R.string.settings_scrobble_own_key), filled = false, enabled = !busy) {
                    failure = null
                    other = true
                }
            }
            val signup = scrobbler.signup
            if (signup != null && form != LinkForm.APPROVAL) {
                val title = when (form) {
                    LinkForm.TOKEN -> R.string.settings_scrobble_token_request
                    LinkForm.PASSWORD -> R.string.settings_scrobble_password_request
                    else -> R.string.settings_scrobble_request
                }
                CapsuleButton(stringResource(title), filled = false, enabled = !busy) { app.visit(signup) }
            }
        }
    }
}
