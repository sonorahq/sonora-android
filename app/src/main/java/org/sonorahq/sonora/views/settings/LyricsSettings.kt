package org.sonorahq.sonora.views.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.WritingSystem
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.tabular
import org.sonorahq.sonora.model.SettingsRoom
import org.sonorahq.sonora.model.key
import org.sonorahq.sonora.views.parts.Grip
import org.sonorahq.sonora.views.parts.LinkRow
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelRow
import org.sonorahq.sonora.views.parts.ToggleRow
import org.sonorahq.sonora.views.parts.carried
import org.sonorahq.sonora.views.parts.rememberReorder

/** How lyrics look in the player and where they are looked up. All of it is gone while they are off. */
@Composable
internal fun LyricsSettings() {
    val model = LocalSettings.current
    val open = rooms()
    val lyrics = model.preferences.lyrics
    SettingsPage(stringResource(R.string.lyrics_title)) {
        Panel { ToggleRow(stringResource(R.string.settings_lyrics), lyrics.on) { on -> model.change { it.setLyrics(on) } } }
        if (!lyrics.on) return@SettingsPage
        PanelHead(stringResource(R.string.settings_group_display))
        Panel {
            ToggleRow(stringResource(R.string.settings_karaoke_lyrics), lyrics.karaoke) { on -> model.change { it.setKaraoke(on) } }
            ToggleRow(stringResource(R.string.settings_blur_lyrics), lyrics.blur) { on -> model.change { it.setBlurLyrics(on) } }
            ToggleRow(stringResource(R.string.settings_scroll_plain_lyrics), lyrics.scrollPlain) { on -> model.change { it.setScrollPlainLyrics(on) } }
            ToggleRow(stringResource(R.string.settings_romanized_lyrics), lyrics.romanized) { on -> model.change { it.setRomanizedLyrics(on) } }
            if (lyrics.romanized) {
                ToggleRow(stringResource(R.string.settings_romanized_first), lyrics.romanizedFirst) { on -> model.change { it.setRomanizedFirst(on) } }
                LinkRow(stringResource(R.string.settings_romanization_writing_systems), value = stringResource(R.string.systems_selected, lyrics.systems.count { it.on })) { open(SettingsRoom.Romanization) }
            }
            PanelRow(stringResource(R.string.settings_fullscreen_lyrics_size)) {
                RoundButton(R.drawable.ic_minus, stringResource(R.string.settings_font_smaller), enabled = lyrics.smaller) { model.change { it.stepLyricsScale(false) } }
                Text("${lyrics.scale}%", style = Type.bodyLarge.tabular(), color = Theme.muted)
                RoundButton(R.drawable.ic_plus, stringResource(R.string.settings_font_larger), enabled = lyrics.larger) { model.change { it.stepLyricsScale(true) } }
            }
        }
        PanelHead(stringResource(R.string.settings_group_sources))
        Panel {
            LinkRow(stringResource(R.string.settings_lyrics_sources), value = lyrics.sources.count { it.on }.let { pluralStringResource(R.plurals.settings_lyrics_providers_selected, it, it) }) { open(SettingsRoom.LyricsSources) }
        }
    }
}

/** The writing systems that get a reading. */
@Composable
internal fun Romanization() {
    val model = LocalSettings.current
    SettingsPage(stringResource(R.string.settings_romanization_writing_systems)) {
        Panel {
            for (entry in model.preferences.lyrics.systems) {
                val title = when (entry.system) {
                    WritingSystem.JAPANESE -> R.string.language_ja
                    WritingSystem.CHINESE -> R.string.language_zh
                    WritingSystem.KOREAN -> R.string.language_ko
                    WritingSystem.CYRILLIC -> R.string.settings_romanization_cyrillic
                    WritingSystem.GREEK -> R.string.settings_romanization_greek
                    WritingSystem.ARABIC -> R.string.language_ar
                    WritingSystem.OTHER -> R.string.settings_romanization_other
                }
                ToggleRow(stringResource(title), entry.on) { on -> model.change { it.setRomanizedSystem(entry.system, on) } }
            }
        }
    }
}

/** The places lyrics are looked up, in the order they are preferred. A handle takes a source that is on to its place. */
@Composable
internal fun LyricsSources() {
    val model = LocalSettings.current
    val lyrics = model.preferences.lyrics
    val row = 56.dp
    val reorder = rememberReorder(row)
    SettingsPage(stringResource(R.string.settings_lyrics_sources)) {
        Panel { ToggleRow(stringResource(R.string.settings_lyrics_word_synced_first), lyrics.wordedFirst) { on -> model.change { it.setWordedLyricsFirst(on) } } }
        PanelHead(stringResource(R.string.settings_group_lyrics_order))
        Panel {
            Column {
                lyrics.sources.forEachIndexed { index, source ->
                    key(source.name) {
                        Row(Modifier.carried(reorder, source.name, index, inset = 8.dp).height(row), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                ToggleRow(if (source.on) "${index + 1}. ${source.title}" else source.title, source.on) { on -> model.change { it.setLyricsSource(source.name, on) } }
                            }
                            Grip(reorder, source.name, index, lyrics.sources.count { it.on }, DpSize(48.dp, row), enabled = source.on) { from, to ->
                                model.change { it.moveLyricsSource(source.name, (if (to > from) to + 1 else to).toUInt()) }
                            }
                        }
                    }
                }
            }
        }
    }
}
