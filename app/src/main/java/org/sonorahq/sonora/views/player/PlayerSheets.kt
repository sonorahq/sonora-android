package org.sonorahq.sonora.views.player

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.DeviceNote
import org.sonorahq.sonora.core.DeviceRow
import org.sonorahq.sonora.core.DeviceWatcher
import org.sonorahq.sonora.core.PlaybackDevice
import org.sonorahq.sonora.core.SleepTimer
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.RowShape
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.model.VolumeSteps
import org.sonorahq.sonora.model.attempt
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.parts.CapsuleButton
import org.sonorahq.sonora.views.parts.ChoiceRow
import org.sonorahq.sonora.views.parts.Connecting
import org.sonorahq.sonora.views.parts.LinkRow
import org.sonorahq.sonora.views.parts.LocalSheet
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelRow
import org.sonorahq.sonora.views.parts.SheetRoute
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
 * account whose service [denied] it playback in Sonora also what it plays on instead. Last come the ways to listen together.
 */
@Composable
fun DeviceSheet(denied: String?) {
    val app = LocalApp.current
    val sheet = LocalSheet.current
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
            app.player.away?.let { away -> away.volume?.let { key(away.id) { VolumeRow(it.toInt()) } } }
            if (denied != null) ServiceDevices(denied)
            Panel {
                LinkRow(stringResource(R.string.player_sessions), R.drawable.ic_users_round_collaboration) { sheet.open(SheetRoute.Session) }
                if (app.jams.state.available) {
                    LinkRow(stringResource(R.string.devices_spotify_jams), R.drawable.ic_users_round_collaboration) { sheet.open(SheetRoute.Jam) }
                }
            }
        }
    }
}

/** How loud the chosen device plays. It goes there in steps, since every one of them is a message to that device. */
@Composable
private fun VolumeRow(volume: Int) {
    val player = LocalApp.current.player
    val view = LocalView.current
    val words = stringResource(R.string.equalizer_status_volume)
    /** Where a finger holds the slider. */
    var held by remember { mutableStateOf<Float?>(null) }
    Panel {
        Row(Modifier.padding(horizontal = Theme.inset, vertical = 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Icon(R.drawable.ic_volume_2, 24.dp, Theme.muted)
            Slider(
                held ?: volume.toFloat(),
                { to ->
                    val before = VolumeSteps.of((held ?: volume.toFloat()).roundToInt())
                    held = to
                    val step = VolumeSteps.of(to.roundToInt())
                    if (step != before) {
                        Haptic.tick(view)
                        player.setAwayVolume(VolumeSteps.percent(step))
                    }
                },
                Modifier.weight(1f).semantics { contentDescription = words },
                onValueChangeFinished = { held = null }, valueRange = 0f..100f, colors = sliderColours(),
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
    // Those the list above has already are left out.
    val others = devices.filter { device -> app.own.rows.none { it.name == device.name && it.kind == device.kind } }
    if (others.isNotEmpty()) {
        Panel {
            for (device in others) {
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
