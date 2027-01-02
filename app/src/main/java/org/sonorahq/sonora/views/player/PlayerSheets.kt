package org.sonorahq.sonora.views.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.DeviceNote
import org.sonorahq.sonora.core.DeviceRow
import org.sonorahq.sonora.core.DeviceWatcher
import org.sonorahq.sonora.core.Jam
import org.sonorahq.sonora.core.JamInvite
import org.sonorahq.sonora.core.JamMember
import org.sonorahq.sonora.core.PlaybackDevice
import org.sonorahq.sonora.core.SleepTimer
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.RowShape
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.VolumeSteps
import org.sonorahq.sonora.model.attempt
import org.sonorahq.sonora.model.normalizeJamLink
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.parts.Badge
import org.sonorahq.sonora.views.parts.CapsuleButton
import org.sonorahq.sonora.views.parts.ChoiceRow
import org.sonorahq.sonora.views.parts.Connecting
import org.sonorahq.sonora.views.parts.Fields
import org.sonorahq.sonora.views.parts.Line
import org.sonorahq.sonora.views.parts.LinkRow
import org.sonorahq.sonora.views.parts.LocalSheet
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelField
import org.sonorahq.sonora.views.parts.PanelRow
import org.sonorahq.sonora.views.parts.StackPage
import org.sonorahq.sonora.views.parts.icon
import org.sonorahq.sonora.views.parts.sliderColours

/** Stops the music after a while or once the song is over, and says what is left until then. */
@Composable
fun SleepSheet() {
    val player = LocalApp.current.player
    val sheet = LocalSheet.current
    val timer = player.playback.sleep
    val left = player.sleepMinutes
    fun pick(act: () -> Unit) {
        act()
        sheet.close()
    }
    StackPage(stringResource(R.string.settings_sleep)) {
        Panel(Modifier.selectableGroup()) {
            ChoiceRow(stringResource(R.string.settings_sleep_off), timer == null) { pick(player::cancelSleep) }
            ChoiceRow(stringResource(R.string.settings_sleep_end_of_track), timer == SleepTimer.EndOfTrack) { pick(player::sleepAtEndOfTrack) }
            for (minutes in listOf(15, 30, 45, 60)) {
                ChoiceRow(pluralStringResource(R.plurals.settings_sleep_minutes, minutes, minutes), chosen = false) { pick { player.sleepAfter(minutes) } }
            }
        }
        if (left != null) Text(stringResource(R.string.sleep_left, left), Modifier.padding(16.dp), style = Type.bodyMedium, color = Theme.muted)
    }
}

/**
 * Every place the music can play: the speaker or the headphones of this phone, the listener's other devices, and for an
 * account whose service [denied] it playback in Sonora also what it plays on instead.
 */
@Composable
fun DeviceSheet(denied: String?) {
    val app = LocalApp.current
    val context = LocalContext.current
    val rows = app.own.rows
    StackPage(stringResource(R.string.devices)) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // The speakers are those of this phone.
            if (app.player.away == null && app.player.playback.device == null) {
                val output = rememberOutput(stringResource(R.string.this_phone))
                Panel {
                    PanelRow(
                        stringResource(R.string.settings_group_output), Modifier.rowPressable { showOutputs(context) }, output,
                        R.drawable.ic_speaker,
                    )
                }
            }
            if (rows.isNotEmpty()) Panel(Modifier.selectableGroup()) { for (row in rows) key(row.id) { OwnDevice(row) } }
            val away = app.player.away
            val volume = away?.volume?.toInt()
            if (away != null && volume != null) VolumeRow(away.id, volume)
            val jamState = app.jam.state
            if (jamState.available || jamState.jam != null || jamState.invite != null) SpotifyJamSection()
            if (denied != null) ServiceDevices(denied)
        }
    }
}

/**
 * The Spotify Jam section: the active Jam with its members and share/leave actions, an incoming invite, or controls to
 * start or join another. Somebody else in the Jam opens their Spotify profile, and whoever hosts may send them out.
 */
@Composable
private fun SpotifyJamSection() {
    val state = LocalApp.current.jam.state
    Text(
        stringResource(R.string.devices_spotify_jams),
        Modifier.padding(start = Theme.inset - Theme.gutter).semantics { heading() },
        style = Type.titleSmall,
        color = Theme.muted,
    )
    val jam = state.jam
    val invite = state.invite
    when {
        jam != null -> JamActive(jam)
        invite != null -> JamInvited(invite)
        else -> JamIdle()
    }
}

/** The Jam the listener is in: who is there, the link to share it and the way out of it. */
@Composable
private fun JamActive(jam: Jam) {
    val app = LocalApp.current
    val context = LocalContext.current
    val view = LocalView.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Panel {
            for (member in jam.members) key(member.id) {
                JamMemberRow(member, host = jam.owner) { app.jam.remove(member.id) }
            }
        }
        jam.link?.let { link ->
            var copied by remember(link) { mutableStateOf(false) }
            Panel {
                val words = stringResource(R.string.devices_jam_copy)
                LinkRow(words, icon = if (copied) R.drawable.ic_check else R.drawable.ic_copy) {
                    Haptic.tap(view)
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(words, link))
                    copied = true
                }
                LinkRow(stringResource(R.string.spotify_jam_share_link), icon = R.drawable.ic_share_2) { app.send(link) }
            }
        }
        CapsuleButton(stringResource(if (jam.owner) R.string.devices_jam_end else R.string.devices_jam_leave), filled = false) {
            app.jam.leave()
        }
    }
}

/** The Jam an invite link names: who is in it until the listener says yes, and the ways to say yes or no. */
@Composable
private fun JamInvited(invite: JamInvite) {
    val app = LocalApp.current
    val host = invite.jam.members.firstOrNull { it.host }?.name?.ifEmpty { null }
    val title = if (host != null) {
        stringResource(R.string.devices_jam_invite_title, host)
    } else {
        stringResource(R.string.devices_jam_invite_title_anonymous)
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(title, style = Type.bodyMedium, color = Theme.muted)
        Panel {
            for (member in invite.jam.members) key(member.id) { JamMemberRow(member, host = false, remove = null) }
        }
        CapsuleButton(stringResource(R.string.devices_jam_invite_join)) { app.jam.join() }
        CapsuleButton(stringResource(R.string.common_cancel), filled = false) { app.jam.dismissInvite() }
    }
}

/** No Jam yet: the way to start one, and to join one another listener sent a link to. */
@Composable
private fun JamIdle() {
    val app = LocalApp.current
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val view = LocalView.current
    var draft by remember { mutableStateOf("") }
    val link = normalizeJamLink(draft)
    val join: () -> Unit = {
        focus.clearFocus()
        link?.let { app.jam.peek(it) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        CapsuleButton(stringResource(R.string.devices_jam_start)) { app.jam.start() }
        Text(stringResource(R.string.devices_jam_join_detail), style = Type.bodyMedium, color = Theme.muted)
        Fields { PanelField(draft, { draft = it }, stringResource(R.string.devices_jam_link_hint), action = ImeAction.Done, onDone = join) }
        LinkRow(stringResource(R.string.devices_jam_paste), icon = R.drawable.ic_clipboard_paste) {
            Haptic.tap(view)
            draft = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        }
        CapsuleButton(stringResource(R.string.devices_jam_join_title), filled = false, enabled = link != null, action = join)
    }
}

/**
 * One person in the Jam or in the invite. Somebody other than the listener opens their Spotify profile, and [remove]
 * sends them out where the listener hosts it.
 */
@Composable
private fun JamMemberRow(member: JamMember, host: Boolean, remove: (() -> Unit)?) {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    val view = LocalView.current
    val name = if (member.you) stringResource(R.string.devices_jam_you) else member.name.ifEmpty { stringResource(R.string.guest) }
    val profileId = member.username.ifEmpty { member.id }
    val open = if (!member.you && profileId.isNotEmpty()) {
        Modifier.heightIn(min = Theme.pitch).rowPressable {
            sheet.close()
            app.shell.go(Route.ProfilePage("spotify", profileId, member.name, member.image))
        }
    } else {
        Modifier.heightIn(min = Theme.pitch)
    }
    PanelRow(name, open, faces = true, lead = { Badge(member.name, member.image) }) {
        if (member.host) Line(stringResource(R.string.devices_jam_host), Type.bodyMedium, Theme.muted)
        if (host && !member.you && remove != null) {
            val words = stringResource(R.string.devices_jam_remove_member, name)
            TextButton({
                Haptic.tap(view)
                remove()
            }, Modifier.semantics { contentDescription = words }) { Text(stringResource(R.string.devices_jam_remove)) }
        }
    }
}

/** How loud the device on show is, set in steps of five percent with a tick at each one. */
@Composable
private fun VolumeRow(deviceId: Long, volume: Int) {
    val player = LocalApp.current.player
    val view = LocalView.current
    var held by remember(deviceId) { mutableStateOf<Float?>(null) }
    var lastStep by remember(deviceId) { mutableIntStateOf(volume) }
    val shown = held ?: volume.toFloat()
    fun step(value: Float): Int = ((value / VolumeSteps.SIZE).roundToInt() * VolumeSteps.SIZE).coerceIn(0, 100)
    Panel {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Theme.inset, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                R.drawable.ic_speaker,
                20.dp,
                Theme.muted,
                Modifier.alpha(if (volume == 0) 0.4f else 1f).pressable(0.9f) {
                    Haptic.tap(view)
                    player.muteAway(volume > 0)
                },
            )
            Slider(
                shown,
                {
                    held = it
                    val stepped = step(it)
                    if (stepped != lastStep) {
                        lastStep = stepped
                        Haptic.tick(view)
                        player.setAwayVolume(stepped)
                    }
                },
                Modifier.weight(1f),
                valueRange = 0f..100f,
                onValueChangeFinished = {
                    held?.let { player.setAwayVolume(step(it)) }
                    held = null
                },
                colors = sliderColours(),
            )
        }
    }
}

/** One of the listener's own devices. A tap moves the music there, and one that cannot take it is dimmed. */
@Composable
private fun OwnDevice(row: DeviceRow) {
    val player = LocalApp.current.player
    val sheet = LocalSheet.current
    val note = when (val note = row.note) {
        DeviceNote.Playing -> stringResource(R.string.devices_playing)
        is DeviceNote.SignedOut -> stringResource(R.string.devices_signed_out, note.service)
        is DeviceNote.OtherAccount -> stringResource(R.string.devices_other_account, note.service)
        DeviceNote.Fixed -> stringResource(R.string.devices_fixed)
        null -> ""
    }
    val name = if (row.id == null) stringResource(R.string.this_phone) else row.name
    PanelRow(
        name,
        Modifier.clip(RowShape).selectable(row.current, enabled = row.reachable, role = Role.RadioButton) {
            if (!row.current) player.choose(row.id)
            sheet.close()
        }.alpha(if (row.reachable) 1f else 0.4f),
        if (row.pending) stringResource(R.string.devices_connecting) else note, row.kind.icon,
    ) {
        when {
            row.pending -> Connecting(20.dp)
            row.current -> Icon(R.drawable.ic_check, 24.dp, playingPalette.accent)
        }
    }
}

/**
 * Where an account plays that its service denies playback in Sonora: the service's own app on this phone, or
 * another device of the account.
 */
@Composable
private fun ServiceDevices(provider: String) {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf(emptyList<PlaybackDevice>()) }
    var opening by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val chosen = app.player.playback.device
    val service = app.serviceName(provider)
    val spotify = remember { context.packageManager.getLaunchIntentForPackage("com.spotify.music") }
    DisposableEffect(provider) {
        app.core.followDevices(provider, object : DeviceWatcher {
            override fun devices(found: List<PlaybackDevice>) {
                scope.launch { devices = found }
            }
        })
        onDispose { app.core.leaveDevices(provider) }
    }
    if (chosen == null) Text(stringResource(R.string.device_reason, service), style = Type.bodyMedium, color = Theme.body)
    if (devices.isNotEmpty()) {
        Panel {
            for (device in devices) {
                val plays = device.id == chosen?.id
                PanelRow(device.name, icon = device.kind.icon, modifier = Modifier.rowPressable {
                    if (!plays || !app.player.wantsPlay) app.player.playOn(provider, device)
                    sheet.close()
                }) { if (plays) Icon(R.drawable.ic_check, 24.dp, playingPalette.accent) }
            }
        }
    }
    if (failed) Text(stringResource(R.string.device_failed), style = Type.bodyMedium, color = Theme.muted)
    if (spotify != null) {
        CapsuleButton(stringResource(R.string.device_spotify), filled = chosen == null, busy = opening) {
            opening = true
            failed = false
            scope.launch {
                // The core has to wait for the Spotify app before that opens.
                val found = async { attempt { app.core.playOnThisPhone(provider) } == true }
                context.startActivity(spotify.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                opening = false
                if (found.await()) sheet.close() else failed = true
            }
        }
    }
    if (chosen == null) CapsuleButton(stringResource(R.string.toast_why), filled = false) { app.visit("https://sonorahq.org/faq#spotify-playback-keys") }
}
