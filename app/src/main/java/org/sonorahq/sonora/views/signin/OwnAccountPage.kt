package org.sonorahq.sonora.views.signin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.HistorySync
import org.sonorahq.sonora.core.SonoraAccount
import org.sonorahq.sonora.model.OwnAccount
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.parts.CapsuleButton
import org.sonorahq.sonora.views.parts.CodeSlots
import org.sonorahq.sonora.views.parts.FailureNote
import org.sonorahq.sonora.views.parts.Fields
import org.sonorahq.sonora.views.parts.LinkRow
import org.sonorahq.sonora.views.parts.LocalSheet
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelField
import org.sonorahq.sonora.views.parts.PanelNote
import org.sonorahq.sonora.views.parts.PanelRow
import org.sonorahq.sonora.views.parts.Question
import org.sonorahq.sonora.views.parts.StackPage
import org.sonorahq.sonora.views.parts.Steps
import org.sonorahq.sonora.views.parts.ToggleRow

/** The number of characters in a Sonora sign-in code. */
private const val CODE_LENGTH = 8

/** How far the listener is with their Sonora account. */
private sealed interface Step {
    data object Email : Step
    data class Code(val sent: OwnAccount.Sent) : Step
    data class Standing(val account: SonoraAccount) : Step
}

/**
 * The listener's Sonora account: the way in with a mailed code, then how its history stands. In a sheet that [closes]
 * after the sign-in the form of the code stays to the end.
 */
@Composable
fun OwnAccountPage(closes: Boolean = false) {
    val own = LocalApp.current.own
    val account = own.account
    var last by remember { mutableStateOf(own.sent) }
    SideEffect { own.sent?.let { last = it } }
    val sent = own.sent ?: last.takeIf { account != null }
    val steps = when {
        account != null && !closes -> listOf(Step.Standing(account))
        sent != null -> listOf(Step.Email, Step.Code(sent))
        else -> listOf(Step.Email)
    }
    Steps(steps, own::restart, same = { one, other -> one::class == other::class }) { step ->
        StackPage(stringResource(R.string.settings_account)) {
            when (step) {
                Step.Email -> EmailForm(own)
                is Step.Code -> CodeForm(own, step.sent)
                is Step.Standing -> Standing(own, step.account)
            }
        }
    }
}

/** The sign-in alone, for the way into the app. It closes its sheet once the listener is signed in. */
@Composable
fun OwnAccountSignIn() {
    val joined = LocalApp.current.own.account != null
    val path = LocalSheet.current
    LaunchedEffect(joined) { if (joined) path.close() }
    OwnAccountPage(closes = true)
}

@Composable
private fun Standing(own: OwnAccount, account: SonoraAccount) {
    val app = LocalApp.current
    var leaving by remember { mutableStateOf(false) }
    val state = when (account.sync) {
        HistorySync.SYNCING -> R.string.settings_account_syncing
        HistorySync.SYNCED -> R.string.settings_account_synced
        HistorySync.WAITING -> R.string.settings_account_waiting
    }
    Panel {
        PanelRow(account.name, detail = account.email, icon = R.drawable.ic_user_round)
        PanelRow(stringResource(R.string.nav_history), detail = stringResource(state), icon = R.drawable.ic_rotate_ccw_clock)
        LinkRow(stringResource(R.string.settings_account_profile), R.drawable.ic_square_arrow_out_up_right) { app.visit(account.page) }
        ToggleRow(stringResource(R.string.sonora_remote), account.remote, stringResource(R.string.sonora_remote_about), R.drawable.ic_monitor_speaker, own::takePart)
    }
    CapsuleButton(stringResource(R.string.settings_sign_out), Modifier.padding(top = 14.dp), filled = false) { leaving = true }
    if (leaving) {
        Question(
            stringResource(R.string.settings_account_leave), stringResource(R.string.account_leave_detail),
            stringResource(R.string.settings_sign_out), { leaving = false }, act = own::leave,
        )
    }
}

@Composable
private fun EmailForm(own: OwnAccount) {
    var email by rememberSaveable { mutableStateOf("") }
    var server by rememberSaveable { mutableStateOf("") }
    val ask = { if (email.isNotBlank()) own.ask(server, email) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PanelNote(stringResource(R.string.account_about))
        // The page of the code tells of its own failures.
        own.failure?.takeIf { own.sent == null }?.let { FailureNote(stringResource(it)) }
        Fields {
            PanelField(email, { email = it }, stringResource(R.string.account_email), keyboard = KeyboardType.Email, action = ImeAction.Go, onDone = ask)
            PanelField(server, { server = it }, stringResource(R.string.settings_scrobble_server_optional), keyboard = KeyboardType.Uri, action = ImeAction.Go, onDone = ask)
        }
        CapsuleButton(stringResource(R.string.account_send_code), busy = own.busy, enabled = email.isNotBlank(), action = ask)
    }
}

@Composable
private fun CodeForm(own: OwnAccount, sent: OwnAccount.Sent) {
    val entry = rememberTextFieldState()
    val code = entry.text.toString()
    val whole = code.length == CODE_LENGTH
    val enter = { if (whole && !own.busy) own.enter(code.uppercase()) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PanelNote(stringResource(R.string.account_code_sent, sent.email))
        own.failure?.let { FailureNote(stringResource(it)) }
        // Codes are in Latin letters, and this is the type for which every keyboard shows them.
        CodeSlots(entry, CODE_LENGTH, stringResource(R.string.account_code), KeyboardType.Email, enter) {
            it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9'
        }
        CapsuleButton(stringResource(R.string.settings_provider_sign_in), busy = own.busy, enabled = whole, action = enter)
        CapsuleButton(stringResource(R.string.account_other_email), filled = false, action = own::restart)
    }
}
