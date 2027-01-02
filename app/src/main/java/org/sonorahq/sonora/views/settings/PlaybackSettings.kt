package org.sonorahq.sonora.views.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.StreamAsk
import org.sonorahq.sonora.core.StreamChoice
import org.sonorahq.sonora.core.StreamFormat
import org.sonorahq.sonora.core.StreamLevel
import org.sonorahq.sonora.core.StreamNetwork
import org.sonorahq.sonora.model.SettingsRoom
import org.sonorahq.sonora.views.parts.CapsuleButton
import org.sonorahq.sonora.views.parts.ChoiceRow
import org.sonorahq.sonora.views.parts.Fields
import org.sonorahq.sonora.views.parts.LinkRow
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelField
import org.sonorahq.sonora.views.parts.PanelRow
import org.sonorahq.sonora.views.parts.PickRow
import org.sonorahq.sonora.views.parts.ToggleRow

/** Loudness, what is left out while music plays, and how the service on show streams on either network. A switch it has no use for is not there. */
@Composable
internal fun PlaybackSettings() {
    val model = LocalSettings.current
    val open = rooms()
    val set = model.preferences
    val turns: List<Triple<Int, Boolean, (Sonora, Boolean) -> Unit>> = listOfNotNull(
        set.normalisation?.let { Triple(R.string.settings_normalisation, it, Sonora::setNormalisation) },
        set.gapless?.let { Triple(R.string.settings_gapless, it, Sonora::setGapless) },
        set.sponsorblock?.let { Triple(R.string.settings_sponsorblock, it, Sonora::setSponsorblock) },
        set.blockAi?.let { Triple(R.string.settings_skip_ai_music, it, Sonora::setBlockAi) },
    )
    SettingsPage(stringResource(R.string.settings_page_playback)) {
        if (turns.isNotEmpty()) {
            Panel { for ((title, on, turn) in turns) { ToggleRow(stringResource(title), on) { to -> model.change { turn(it, to) } } } }
        }
        set.stream?.let { choice ->
            PanelHead(stringResource(R.string.settings_stream_quality), first = turns.isEmpty())
            Panel {
                val only = choice.offers.singleOrNull()
                if (!choice.converts && only != null) return@Panel PanelRow(stringResource(only.level.title), detail = only.encoding)
                for (network in StreamNetwork.entries) {
                    if (choice.converts) {
                        LinkRow(stringResource(network.title), value = words(choice.ask(network))) { open(SettingsRoom.Stream(network)) }
                    } else {
                        LevelRow(choice, network)
                    }
                }
            }
        }
        set.spotifyConnect?.let { connect ->
            PanelHead(stringResource(R.string.settings_group_spotify_connect), first = turns.isEmpty() && set.stream == null)
            Panel {
                ToggleRow(stringResource(R.string.settings_spotify_connect), connect.on, stringResource(R.string.spotify_connect_about)) { next ->
                    model.change { it.setSpotifyConnect(next) }
                }
            }
            if (connect.on) {
                val focus = LocalFocusManager.current
                val current = connect.name
                var draft by remember(current) { mutableStateOf(current) }
                val changed = draft.trim() != current
                val save = {
                    if (changed) {
                        focus.clearFocus()
                        model.change { it.setSpotifyConnectName(draft.trim()) }
                    }
                }
                Column(Modifier.padding(top = 16.dp, bottom = 16.dp), Arrangement.spacedBy(16.dp)) {
                    Fields {
                        PanelField(
                            draft,
                            { draft = it },
                            stringResource(R.string.settings_spotify_connect_custom_hint),
                            action = ImeAction.Done,
                            onDone = save,
                        )
                    }
                    CapsuleButton(stringResource(R.string.common_save), filled = changed, enabled = changed, action = save)
                }
            }
        }
    }
}

/** The level of a streaming service on one network, picked in a dialog. */
@Composable
private fun LevelRow(choice: StreamChoice, network: StreamNetwork) {
    val model = LocalSettings.current
    val level = choice.ask(network).level
    val names = choice.offers.map { stringResource(it.level.title) }
    PickRow(stringResource(network.title), names, choice.offers.indexOfFirst { it.level == level }, choice.offers.map { it.encoding }) { at ->
        model.change { it.setStream(choice.kind, network, StreamAsk(choice.offers[at].level, null, null)) }
    }
}

/** What a server of the listener's own is asked to convert songs to on one network. */
@Composable
internal fun StreamSettings(network: StreamNetwork) {
    val model = LocalSettings.current
    val choice = model.preferences.stream ?: return
    val ask = choice.ask(network)
    fun set(next: StreamAsk) = model.change { it.setStream(choice.kind, network, next) }
    SettingsPage(stringResource(network.title)) {
        PanelHead(stringResource(R.string.settings_stream_format), first = true)
        Panel(Modifier.selectableGroup()) {
            for (format in listOf(null, StreamFormat.MP3, StreamFormat.OPUS, StreamFormat.AAC)) {
                ChoiceRow(name(format), ask.format == format) { set(ask.copy(format = format)) }
            }
        }
        PanelHead(stringResource(R.string.settings_stream_bitrate))
        Panel(Modifier.selectableGroup()) {
            for (bitrate in listOf(null, 320, 256, 192, 160, 128, 96, 64)) {
                ChoiceRow(
                    bitrate?.let { stringResource(R.string.unit_kbps, it) } ?: stringResource(R.string.settings_stream_bitrate_unlimited), ask.bitrate?.toInt() == bitrate,
                    bitrate?.let { stringResource(R.string.settings_stream_bitrate_hourly, it * 3600 / 8 / 1000) } ?: stringResource(R.string.settings_stream_bitrate_unlimited_detail),
                ) { set(ask.copy(bitrate = bitrate?.toUInt())) }
            }
        }
    }
}

private fun StreamChoice.ask(network: StreamNetwork): StreamAsk = if (network == StreamNetwork.WIFI) wifi else mobile

/** What a server is asked for, on one line. */
@Composable
private fun words(ask: StreamAsk): String {
    val bitrate = ask.bitrate?.toInt() ?: return name(ask.format)
    return if (ask.format == null) stringResource(R.string.up_to_kbps, bitrate) else "${name(ask.format)}, ${stringResource(R.string.unit_kbps, bitrate)}"
}

@Composable
private fun name(format: StreamFormat?): String = when (format) {
    null -> stringResource(R.string.settings_stream_format_original)
    StreamFormat.MP3 -> "MP3"
    StreamFormat.OPUS -> "Opus"
    StreamFormat.AAC -> "AAC"
}

private val StreamNetwork.title: Int @StringRes get() = if (this == StreamNetwork.WIFI) R.string.wifi else R.string.mobile_data

private val StreamLevel.title: Int
    @StringRes get() = when (this) {
        StreamLevel.HI_RES -> R.string.settings_stream_quality_hi_res
        StreamLevel.LOSSLESS -> R.string.settings_stream_quality_lossless
        StreamLevel.HIGH -> R.string.settings_stream_quality_high
        StreamLevel.NORMAL -> R.string.settings_stream_quality_normal
        StreamLevel.LOW -> R.string.settings_stream_quality_low
    }
