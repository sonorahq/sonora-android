package org.sonorahq.sonora.views.sessions

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.SessionMember
import org.sonorahq.sonora.core.SharedSession
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.tabular
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.parts.Badge
import org.sonorahq.sonora.views.parts.CapsuleButton
import org.sonorahq.sonora.views.parts.FailureNote
import org.sonorahq.sonora.views.parts.Line
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.StackPage

/** How many digits a code has. */
private const val DIGITS = 6

/** Listening together: the way into a Sonora Session, and who is in it once the listener is. */
@Composable
fun SessionSheet() {
    val sessions = LocalApp.current.listening
    DisposableEffect(sessions) {
        sessions.watched = true
        onDispose { sessions.watched = false }
    }
    val session = sessions.current
    StackPage(stringResource(if (session == null) R.string.player_sessions else R.string.session)) {
        if (session == null) Door() else Room(session)
    }
}

/** Takes a friend's code or starts a session of the listener's own. */
@Composable
private fun Door() {
    val sessions = LocalApp.current.listening
    val resources = LocalContext.current.resources
    val focus = LocalFocusManager.current
    var code by remember { mutableStateOf("") }

    /** Whether the server was asked to join rather than to start, which decides the button that waits. */
    var joins by remember { mutableStateOf(false) }
    val whole = code.length == DIGITS
    val join = {
        if (whole && !sessions.joining) {
            joins = true
            focus.clearFocus()
            sessions.join(code)
        }
    }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            sessions.failure?.let { FailureNote(it.read(resources)) }
        }
        Text(stringResource(R.string.devices_session_join_detail), style = Type.bodyMedium, color = Theme.body, textAlign = TextAlign.Center)
        CodeSlots(code, join) {
            if (it != code) sessions.forgetFailure()
            code = it
        }
        Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp)) {
            CapsuleButton(stringResource(R.string.devices_session_join_confirm), filled = whole, busy = sessions.joining && joins, enabled = whole && !sessions.joining, action = join)
            CapsuleButton(stringResource(R.string.devices_session_start), filled = !whole, busy = sessions.joining && !joins, enabled = !sessions.joining) {
                joins = false
                focus.clearFocus()
                sessions.start()
            }
        }
    }
}

/** Six slots for the digits of a code, in two groups of three. They are the face of one text field, which takes what is typed and pasted. */
@Composable
private fun CodeSlots(code: String, onDone: () -> Unit, change: (String) -> Unit) {
    val words = stringResource(R.string.devices_session_code)
    var typing by remember { mutableStateOf(false) }
    // The slots show where the next digit goes, and a handle on a field nobody sees would hang in the air.
    CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(Color.Transparent, Color.Transparent)) {
        BasicTextField(
            TextFieldValue(code, TextRange(code.length)),
            { typed -> change(digits(code, typed.text)) },
            Modifier.onFocusChanged { typing = it.isFocused }.semantics { contentDescription = words },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onDone() }),
        ) { field ->
            Box {
                // The field has to be laid out for a long press to offer what was copied.
                Box(Modifier.alpha(0f)) { field() }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    repeat(DIGITS) { index ->
                        if (index == DIGITS / 2) Spacer(Modifier.width(2.dp))
                        val next = typing && index == code.length.coerceAtMost(DIGITS - 1)
                        Box(
                            Modifier
                                .weight(1f, fill = false)
                                .widthIn(max = 46.dp)
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .background(if (next) Theme.tone.copy(alpha = 0.18f) else Theme.fill, Radius.thumb),
                            contentAlignment = Alignment.Center,
                        ) { Text(code.getOrNull(index)?.toString().orEmpty(), style = Type.titleLarge.tabular(), color = Theme.title) }
                    }
                }
            }
        }
    }
}

/** The digits of [typed]. One that comes after a whole code is the first of another. */
private fun digits(before: String, typed: String): String {
    val again = before.length == DIGITS && typed.length > DIGITS && typed.startsWith(before)
    return (if (again) typed.drop(DIGITS) else typed).filter { it in '0'..'9' }.take(DIGITS)
}

/** The code of the session and everybody in it. */
@Composable
private fun Room(session: SharedSession) {
    val sessions = LocalApp.current.listening
    val view = LocalView.current
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Code(session.code)
            if (!session.anyService) {
                Text(stringResource(R.string.devices_session_code_detail, session.service), style = Type.bodyMedium, color = Theme.muted, textAlign = TextAlign.Center)
            }
        }
        Panel(Modifier.alpha(if (session.reconnecting) 0.5f else 1f)) {
            for (member in session.members) {
                val remove = {
                    Haptic.tap(view)
                    sessions.remove(member)
                }
                Member(member, remove.takeIf { session.hosting && !member.you })
            }
        }
        CapsuleButton(stringResource(if (session.hosting) R.string.devices_session_end else R.string.devices_session_leave), filled = false) { sessions.leave() }
        if (session.reconnecting) Text(stringResource(R.string.devices_session_reconnecting), style = Type.bodyMedium, color = Theme.muted)
    }
}

/** The code in two groups, the way it is read out. A tap copies it. */
@Composable
private fun Code(code: String) {
    val context = LocalContext.current
    var copied by remember(code) { mutableStateOf(false) }
    val title = stringResource(R.string.devices_session_code)
    val words = stringResource(R.string.devices_session_copy)
    Row(
        Modifier.pressable(0.97f, label = words, shape = Radius.thumb) {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(title, code))
            copied = true
        }.heightIn(min = 56.dp).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${code.take(DIGITS / 2)} ${code.drop(DIGITS / 2)}", style = Type.displaySmall.tabular(), color = Theme.title)
        Icon(if (copied) R.drawable.ic_check else R.drawable.ic_copy, 19.dp, Theme.muted)
    }
}

/** Somebody in the session. [remove] sends them out, and is null for whoever may not. */
@Composable
private fun Member(member: SessionMember, remove: (() -> Unit)?) {
    val name = if (member.you) stringResource(R.string.devices_jam_you) else member.name.ifEmpty { stringResource(R.string.guest) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Theme.pitch).padding(horizontal = Theme.gutter, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Badge(member.name, member.image)
        Column(Modifier.weight(1f)) {
            Line(name, Type.bodyLarge, Theme.title)
            member.service?.let { Text(it, style = Type.bodyMedium, color = Theme.muted) }
        }
        if (member.host) Text(stringResource(R.string.devices_jam_host), style = Type.bodyMedium, color = Theme.muted)
        if (remove != null) {
            val words = stringResource(R.string.devices_jam_remove_member, name)
            TextButton(remove, Modifier.semantics { contentDescription = words }) { Text(stringResource(R.string.devices_jam_remove)) }
        }
    }
}
