package org.sonorahq.sonora.views.settings

import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.BuildConfig
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Preferences
import org.sonorahq.sonora.look.LocalUnseen
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.SettingsModel
import org.sonorahq.sonora.model.SettingsRoom
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.parts.LinkRow
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.SubPage

val LocalSettings = compositionLocalOf<SettingsModel> { error("no settings") }

/** Whether anything about the playback can be set. */
private val Preferences.shapesPlayback: Boolean
    get() = normalisation != null || gapless != null || sponsorblock != null || blockAi != null || stream != null || spotifyConnect != null

/** The page a route of the settings leads to. */
@Composable
fun SettingsRoute(room: SettingsRoom) {
    val app = LocalApp.current
    val settings = remember(app.session) { app.settings() }
    CompositionLocalProvider(LocalSettings provides settings) {
        when (room) {
            SettingsRoom.Home -> SettingsHome()
            SettingsRoom.Appearance -> AppearanceSettings()
            SettingsRoom.Playback -> PlaybackSettings()
            is SettingsRoom.Stream -> StreamSettings(room.network)
            SettingsRoom.Equalizer -> EqualizerSettings()
            SettingsRoom.Lyrics -> LyricsSettings()
            SettingsRoom.LyricsSources -> LyricsSources()
            SettingsRoom.Romanization -> Romanization()
            SettingsRoom.Scrobbling -> ScrobblingSettings()
            is SettingsRoom.Scrobbler -> ScrobblerPage(room.id)
            SettingsRoom.Sessions -> SessionSettings()
            SettingsRoom.Storage -> StorageSettings()
            SettingsRoom.About -> AboutPage()
            SettingsRoom.Notices -> NoticesPage()
        }
    }
}

/** What opens another page of the settings over this one. */
@Composable
internal fun rooms(): (SettingsRoom) -> Unit {
    val shell = LocalApp.current.shell
    return { shell.go(Route.Settings(it)) }
}

/** One page of the settings: its panels in a list under an app bar. [back] stands for a step back on the page itself. */
@Composable
internal fun SettingsPage(title: String, back: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = SubPage(title, back = back) {
    item { Column(Modifier.fillMaxWidth().padding(horizontal = Theme.gutter), content = content) }
}

/** The name of the panel under it, closer to the app bar where it is the [first] thing on its page. */
@Composable
internal fun PanelHead(title: String, first: Boolean = false) =
    Text(title, Modifier.padding(start = Theme.inset - Theme.gutter, top = if (first) 4.dp else 24.dp, bottom = 4.dp).semantics { heading() }, style = Type.titleSmall, color = playingPalette.accent)

/** The first page, which says under a name what is set there. */
@Composable
private fun SettingsHome() {
    val app = LocalApp.current
    val context = LocalContext.current
    val model = LocalSettings.current
    val set = model.preferences
    val open = rooms()
    val usage = app.downloads.usage
    LaunchedEffect(model) { model.refresh() }
    LaunchedEffect(LocalUnseen.current) { app.downloads.count() }
    SettingsPage(stringResource(R.string.nav_settings)) {
        Panel {
            if (set.shapesPlayback) {
                LinkRow(stringResource(R.string.settings_page_playback), R.drawable.ic_play) { open(SettingsRoom.Playback) }
            }
            set.equalizer?.let { sound ->
                LinkRow(stringResource(R.string.settings_equalizer), R.drawable.ic_sliders_horizontal, state(sound.on)) { open(SettingsRoom.Equalizer) }
            }
            LinkRow(stringResource(R.string.lyrics_title), R.drawable.ic_mic_vocal, state(set.lyrics.on)) { open(SettingsRoom.Lyrics) }
        }
        Panel(Modifier.padding(top = 16.dp)) {
            val linked = model.scrobblers.filter { it.linked && it.on }.joinToString(" · ") { it.name }
            LinkRow(stringResource(R.string.settings_page_scrobbling), R.drawable.ic_send, linked.ifEmpty { state(false) }) { open(SettingsRoom.Scrobbling) }
            LinkRow(stringResource(R.string.player_sessions), R.drawable.ic_users_round_collaboration, if (set.sessions.official) "" else set.sessions.address) { open(SettingsRoom.Sessions) }
        }
        Panel(Modifier.padding(top = 16.dp)) {
            LinkRow(stringResource(R.string.settings_page_appearance), R.drawable.ic_palette, stringResource(app.looks.theme.title)) { open(SettingsRoom.Appearance) }
            val taken = usage?.let { Formatter.formatShortFileSize(context, (it.downloads + it.played).toLong()) }
            LinkRow(stringResource(R.string.settings_page_storage), R.drawable.ic_download, taken ?: " ") { open(SettingsRoom.Storage) }
        }
        Panel(Modifier.padding(top = 16.dp)) {
            LinkRow(stringResource(R.string.settings_page_about), R.drawable.ic_info, stringResource(R.string.settings_soloist_ready, "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")) { open(SettingsRoom.About) }
        }
    }
}

@Composable
private fun state(on: Boolean) = stringResource(if (on) R.string.on else R.string.settings_sleep_off)
