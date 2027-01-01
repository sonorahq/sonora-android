package org.sonorahq.sonora.views.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.SessionServerAnswer
import org.sonorahq.sonora.model.attempt
import org.sonorahq.sonora.model.failure
import org.sonorahq.sonora.views.parts.CapsuleButton
import org.sonorahq.sonora.views.parts.FailureNote
import org.sonorahq.sonora.views.parts.Fields
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelField
import org.sonorahq.sonora.views.parts.ToggleRow

/**
 * The server Sonora Sessions go through: the official one, or one of the listener's own, whose address is
 * kept once it answers.
 */
@Composable
internal fun SessionSettings() {
    val model = LocalSettings.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val server = model.preferences.sessions
    var address by remember { mutableStateOf(server.address) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<Int?>(null) }
    val changed = address.isNotBlank() && address.trim() != server.address
    val save = {
        if (changed && !busy) {
            focus.clearFocus()
            busy = true
            failure = null
            scope.launch {
                val answer = attempt { model.core.saveSessionServer(address) } ?: SessionServerAnswer.SILENT
                busy = false
                failure = answer.failure
                model.change {}
            }
        }
    }
    SettingsPage(stringResource(R.string.player_sessions)) {
        Panel {
            ToggleRow(stringResource(R.string.settings_sessions_official), server.official) { on -> model.change { it.setOfficialSessionServer(on) } }
        }
        if (!server.official) {
            Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(16.dp)) {
                failure?.let { FailureNote(stringResource(it)) }
                Fields {
                    PanelField(
                        address,
                        {
                            address = it
                            failure = null
                        },
                        stringResource(R.string.settings_sessions_server_hint),
                        keyboard = KeyboardType.Uri, action = ImeAction.Done, onDone = save,
                    )
                }
                CapsuleButton(stringResource(R.string.common_save), filled = changed, busy = busy, enabled = changed, action = save)
            }
        }
    }
}
