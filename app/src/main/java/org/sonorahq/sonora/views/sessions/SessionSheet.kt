package org.sonorahq.sonora.views.sessions

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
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
import org.sonorahq.sonora.views.parts.CodeSlots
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
    val entry = remember { TextFieldState() }
    val code = entry.text.toString()
    LaunchedEffect(entry) {
        snapshotFlow { entry.text.toString() }.drop(1).collect { sessions.forgetFailure() }
    }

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
        CodeSlots(entry, DIGITS, stringResource(R.string.devices_session_code), KeyboardType.Number, join) { it in '0'..'9' }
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
