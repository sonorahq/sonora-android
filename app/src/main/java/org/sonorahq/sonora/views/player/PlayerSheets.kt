package org.sonorahq.sonora.views.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.DeviceNote
import org.sonorahq.sonora.core.DeviceRow
import org.sonorahq.sonora.core.DeviceWatcher
import org.sonorahq.sonora.core.JamInvite
import org.sonorahq.sonora.core.JamMember
import org.sonorahq.sonora.core.PlaybackDevice
import org.sonorahq.sonora.core.SleepTimer
import org.sonorahq.sonora.core.SpotifyJam
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.RowShape
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.attempt
import org.sonorahq.sonora.model.normalizeJamLink
import org.sonorahq.sonora.model.stepConnectVolume
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.parts.Badge
import org.sonorahq.sonora.views.parts.CapsuleButton
import org.sonorahq.sonora.views.parts.ChoiceRow
import org.sonorahq.sonora.views.parts.Connecting
import org.sonorahq.sonora.views.parts.Cover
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
 * Every place the music can play: this phone's own speakers and headphones, the listener's other apps, the devices of
 * Spotify Connect and, for an account whose service [denied] it playback in Sonora, what it plays on instead. The
 * sheet stands even when only the phone's own output is left.
 */
@Composable
fun DeviceSheet(denied: String?) {
    val app = LocalApp.current
    val rows = app.own.rows
    val context = LocalContext.current
    val outputName = rememberActiveOutputName(stringResource(R.string.this_phone))
    val connect = app.connect.state
    StackPage(stringResource(R.string.devices)) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Panel {
                PanelRow(
                    stringResource(R.string.settings_group_output),
                    Modifier.rowPressable { showOutputs(context) },
                    outputName,
                    icon = R.drawable.ic_speaker,
                )
            }
            if (rows.isNotEmpty()) {
                Text(
                    stringResource(R.string.sonora_remote),
                    Modifier.padding(start = Theme.inset - Theme.gutter).semantics { heading() },
                    style = Type.titleSmall,
                    color = Theme.muted,
                )
                Panel(Modifier.selectableGroup()) { for (row in rows) key(row.id) { OwnDevice(row) } }
            }
            if (connect.available && connect.enabled) {
                ConnectDevices()
                SpotifyJamSection()
            }
            if (denied != null) ServiceDevices(denied)
        }
    }
}

/**
 * The devices of Spotify Connect, this phone among them, and the volume of the device Spotify plays on where that is
 * not this phone. A tap moves the Spotify playback to the device it names.
 */
@Composable
private fun ConnectDevices() {
    val app = LocalApp.current
    val sheet = LocalSheet.current
    val state = app.connect.state
    val remote = app.connect.remoteDevice
    Text(
        stringResource(R.string.settings_group_spotify_connect),
        Modifier.padding(start = Theme.inset - Theme.gutter).semantics { heading() },
        style = Type.titleSmall,
        color = Theme.muted,
    )
    val remoteTrack = state.remoteTrack
    if (app.player.track == null && remoteTrack != null) {
        RemoteNowPlaying(remoteTrack, state.remotePlaying)
    }
    Panel(Modifier.selectableGroup()) {
        ConnectChoice(stringResource(R.string.this_phone), R.drawable.ic_smartphone, remote == null) {
            app.connect.transfer(null)
            sheet.close()
        }
        for (device in state.devices) {
            key(device.id) {
                ConnectChoice(device.name, device.kind.icon, device.active) {
                    app.connect.transfer(device.id)
                    sheet.close()
                }
            }
        }
    }
    val volume = remote?.volume ?: return
    VolumeRow(remote.id, volume.toInt())
}

/** What Spotify plays on a device that is not this phone, with the keys to move it on from here. */
@Composable
private fun RemoteNowPlaying(track: Track, playing: Boolean) {
    val app = LocalApp.current
    val view = LocalView.current
    Panel {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Theme.inset, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(track.cover, Modifier.size(44.dp))
            Column(Modifier.weight(1f)) {
                Line(track.name, Type.bodyLarge, Theme.title)
                if (track.artists.isNotEmpty()) Line(track.artists, Type.bodyMedium, Theme.muted)
            }
            RoundButton(R.drawable.ic_skip_back_solid, stringResource(R.string.common_previous), tint = Theme.title) {
                Haptic.tick(view)
                app.connect.previous()
            }
            RoundButton(
                if (playing) R.drawable.ic_pause_filled else R.drawable.ic_play_filled,
                stringResource(if (playing) R.string.play_pause else R.string.common_play),
                tint = Theme.title,
            ) {
                Haptic.tick(view)
                app.connect.togglePlay()
            }
            RoundButton(R.drawable.ic_skip_forward_solid, stringResource(R.string.common_next), tint = Theme.title) {
                Haptic.tick(view)
                app.connect.next()
            }
        }
    }
}

/** How loud the device Spotify plays on is, set in steps of five percent with a tick at each one. */
@Composable
private fun VolumeRow(deviceId: String, volume: Int) {
    val app = LocalApp.current
    val view = LocalView.current
    var held by remember(deviceId) { mutableStateOf<Float?>(null) }
    var lastStep by remember(deviceId) { mutableIntStateOf(volume) }
    val shown = held ?: volume.toFloat()
    Panel {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Theme.inset, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(R.drawable.ic_speaker, 20.dp, Theme.muted)
            Slider(
                shown,
                {
                    held = it
                    val stepped = stepConnectVolume(it)
                    if (stepped != lastStep) {
                        lastStep = stepped
                        Haptic.tick(view)
                        app.connect.setVolume(stepped)
                    }
                },
                Modifier.weight(1f),
                valueRange = 0f..100f,
                onValueChangeFinished = {
                    held?.let { app.connect.setVolume(stepConnectVolume(it)) }
                    held = null
                },
                colors = sliderColours(),
            )
        }
    }
}

/**
 * Spotify Jam: the people in the Jam the listener is part of, or the invite a link named, with the ways to start one or
 * join another. Somebody else in the Jam opens their Spotify profile, and whoever hosts may send them out.
 */
@Composable
private fun SpotifyJamSection() {
    val app = LocalApp.current
    val state = app.connect.state
    Text(
        stringResource(R.string.spotify_jam),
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
private fun JamActive(jam: SpotifyJam) {
    val app = LocalApp.current
    val context = LocalContext.current
    val view = LocalView.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Panel {
            for (member in jam.members) key(member.id) {
                JamMemberRow(member, host = jam.owner) { app.connect.kickMember(member.id) }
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
            app.connect.leaveJam()
        }
    }
}

/** The Jam an invite link names: who is in it until the listener says yes, and the ways to say yes or no. */
@Composable
private fun JamInvited(invite: JamInvite) {
    val app = LocalApp.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Panel {
            for (member in invite.jam.members) key(member.id) { JamMemberRow(member, host = false, remove = null) }
        }
        CapsuleButton(stringResource(R.string.devices_jam_invite_join)) { app.connect.joinJam(invite.link) }
        CapsuleButton(stringResource(R.string.common_cancel), filled = false) { app.connect.dismissInvite() }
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
        link?.let { app.connect.peekJam(it) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        CapsuleButton(stringResource(R.string.devices_jam_start)) { app.connect.startJam() }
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

/** One device of Spotify Connect, taken once Spotify plays there. */
@Composable
private fun ConnectChoice(name: String, @DrawableRes icon: Int, chosen: Boolean, pick: () -> Unit) = PanelRow(
    name,
    Modifier.clip(RowShape).selectable(chosen, role = Role.RadioButton) { pick() },
    icon = icon,
) { if (chosen) Icon(R.drawable.ic_check, 24.dp, playingPalette.accent) }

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
        // A service that knows no device of the account leaves this part of the sheet empty; the sheet itself stays.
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
