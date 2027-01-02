package org.sonorahq.sonora.views.parts

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.PlaybackDeviceKind
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.TapBox
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.playingPalette

/** What each kind of device looks like, wherever one is named. */
val PlaybackDeviceKind.icon: Int
    @DrawableRes get() = when (this) {
        PlaybackDeviceKind.COMPUTER -> R.drawable.ic_monitor
        PlaybackDeviceKind.PHONE -> R.drawable.ic_smartphone
        PlaybackDeviceKind.TABLET -> R.drawable.ic_tablet
        PlaybackDeviceKind.SPEAKER, PlaybackDeviceKind.OTHER -> R.drawable.ic_speaker
        PlaybackDeviceKind.TV -> R.drawable.ic_tv
    }

/**
 * The way to the list of the places the music can play. It is in the accent while the music plays elsewhere, on a
 * device of Sonora Remote or of Spotify, or as long as it is [lit], and a ring turns in it while a device takes over.
 */
@Composable
fun DevicesButton(size: DpSize, glyph: Dp, modifier: Modifier = Modifier, lit: Boolean = false) {
    val app = LocalApp.current
    val away = app.player.away
    val remote = app.connect.remoteDevice
    val connecting = app.own.rows.any { it.pending }
    val state = when {
        connecting -> stringResource(R.string.devices_connecting)
        away != null -> stringResource(R.string.playing_on, away.name)
        remote != null -> stringResource(R.string.playing_on, remote.name)
        else -> stringResource(R.string.this_phone)
    }
    // A device of the service itself has nothing to do with Sonora Remote.
    val words = stringResource(if (app.own.remote) R.string.sonora_remote else R.string.devices)
    TapBox(words, size, modifier.semantics { stateDescription = state }, onClick = app::showDevices) {
        if (connecting) {
            Connecting(glyph)
        } else {
            Icon(R.drawable.ic_monitor_speaker, glyph, if (lit || away != null || remote != null) playingPalette.accent else Theme.title)
        }
    }
}

/** The ring that turns while a device takes the music over. The words beside it say so. */
@Composable
fun Connecting(size: Dp) = CircularProgressIndicator(Modifier.size(size).clearAndSetSemantics {}, playingPalette.accent, 2.dp)
