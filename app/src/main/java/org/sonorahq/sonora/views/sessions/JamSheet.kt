package org.sonorahq.sonora.views.sessions

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Jam
import org.sonorahq.sonora.core.JamMember
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.parts.Badge
import org.sonorahq.sonora.views.parts.CapsuleButton
import org.sonorahq.sonora.views.parts.LinkRow
import org.sonorahq.sonora.views.parts.LocalSheet
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelField
import org.sonorahq.sonora.views.parts.PanelRow
import org.sonorahq.sonora.views.parts.StackPage

/** Listening together on Spotify: the way into a Jam, the one a link leads to, and who is in it once the listener is. */
@Composable
fun JamSheet() {
    val state = LocalApp.current.jams.state
    StackPage(stringResource(R.string.devices_spotify_jams)) {
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
            val (jam, invite) = state.jam to state.invite
            when {
                jam != null -> Room(jam)
                invite != null -> Invite(invite.jam)
                else -> Door()
            }
        }
    }
}

/** Starts a Jam or takes the link of a friend's. */
@Composable
private fun Door() {
    val jams = LocalApp.current.jams
    val focus = LocalFocusManager.current
    var link by remember { mutableStateOf("") }
    val typed = link.isNotBlank()
    val look = {
        focus.clearFocus()
        if (typed) jams.peek(link)
    }
    Text(stringResource(R.string.devices_jam_join_detail), style = Type.bodyMedium, color = Theme.body)
    PanelField(link, { link = it }, stringResource(R.string.devices_jam_link_hint), keyboard = KeyboardType.Uri, action = ImeAction.Go, onDone = look)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CapsuleButton(stringResource(R.string.devices_jam_join_title), filled = typed, busy = jams.busy && typed, enabled = typed && !jams.busy, action = look)
        CapsuleButton(stringResource(R.string.devices_jam_start), filled = !typed, busy = jams.busy && !typed, enabled = !jams.busy, action = jams::start)
    }
}

/** The Jam a link leads to, for the listener to join or not. */
@Composable
private fun Invite(jam: Jam) {
    val jams = LocalApp.current.jams
    val host = jam.members.firstOrNull { it.host }?.name.orEmpty()
    val count = jam.members.size
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            if (host.isEmpty()) stringResource(R.string.devices_jam_invite_title_anonymous) else stringResource(R.string.devices_jam_invite_title, host),
            style = Type.titleMedium, color = Theme.title,
        )
        Text(pluralStringResource(R.plurals.devices_jam_invite_detail, count, count), style = Type.bodyMedium, color = Theme.muted)
    }
    Members(jam, removes = false)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CapsuleButton(stringResource(R.string.devices_jam_invite_join), busy = jams.busy, action = jams::join)
        CapsuleButton(stringResource(R.string.common_cancel), filled = false, action = jams::dismiss)
    }
}

/** The Jam the listener is in, with its link for the one who started it. */
@Composable
private fun Room(jam: Jam) {
    val app = LocalApp.current
    val context = LocalContext.current
    Members(jam, removes = jam.owner)
    jam.link?.let { link ->
        var copied by remember(link) { mutableStateOf(false) }
        val words = stringResource(R.string.devices_jam_copy)
        Panel {
            LinkRow(words, if (copied) R.drawable.ic_check else R.drawable.ic_copy) {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(words, link))
                copied = true
            }
            LinkRow(stringResource(R.string.share), R.drawable.ic_share_2) { app.send(link) }
        }
    }
    CapsuleButton(stringResource(if (jam.owner) R.string.devices_jam_end else R.string.devices_jam_leave), filled = false, action = app.jams::leave)
}

/** Everybody in [jam]. A tap on somebody else opens their profile, and the one who started it [removes] them. */
@Composable
private fun Members(jam: Jam, removes: Boolean) {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    Panel {
        for (member in jam.members) {
            key(member.id) {
                val open = {
                    sheet.close()
                    app.shell.go(Route.ProfilePage("spotify", member.username, member.name, member.image))
                }
                Member(member, open.takeIf { !member.you && member.username.isNotEmpty() }, removes && !member.you)
            }
        }
    }
}

@Composable
private fun Member(member: JamMember, open: (() -> Unit)?, removes: Boolean) {
    val jams = LocalApp.current.jams
    val view = LocalView.current
    val name = if (member.you) stringResource(R.string.devices_jam_you) else member.name.ifEmpty { stringResource(R.string.guest) }
    PanelRow(
        name, if (open != null) Modifier.rowPressable(onClick = open) else Modifier,
        if (member.host) stringResource(R.string.devices_jam_host) else "",
        faces = true, lead = { Badge(member.name, member.image) },
    ) {
        if (removes) {
            val words = stringResource(R.string.devices_jam_remove_member, name)
            TextButton(
                {
                    Haptic.tap(view)
                    jams.remove(member.id)
                },
                Modifier.semantics { contentDescription = words },
            ) { Text(stringResource(R.string.devices_jam_remove)) }
        }
    }
}
