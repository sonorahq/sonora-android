package org.sonorahq.sonora.model

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.sonorahq.sonora.look.ColourSource
import org.sonorahq.sonora.look.Palette
import org.sonorahq.sonora.look.ThemeChoice
import org.sonorahq.sonora.look.Wallpaper
import org.sonorahq.sonora.shell.BarLook

/** How the app looks, which the phone remembers. */
class Appearance(private val kept: SharedPreferences) {
    /** Told when something else colours the pages than before. */
    var onColour: () -> Unit = {}
    var theme by mutableStateOf(ThemeChoice.entries.firstOrNull { it.name == kept.getString("theme", null) } ?: ThemeChoice.System)
        private set

    /** What colours the pages. It was a switch between the song and nothing at first. */
    var source by mutableStateOf(
        ColourSource.offered.firstOrNull { it.name == kept.getString("colours", null) }
            ?: if (kept.getBoolean("adaptive-theme", true)) ColourSource.Song else ColourSource.Neutral,
    )
        private set

    /** The colours of the phone's wallpaper, or null before anybody read them and where there are none. */
    var wallpaper by mutableStateOf<Wallpaper?>(null)
        private set

    /** Whether the dark theme lies on pure black. Without it the dark theme is grey and takes the tint of the [source] as well. */
    var amoled by mutableStateOf(kept.getBoolean("amoled", false))
        private set

    /** Whether the screen stays on while the player is open and music plays. Lyrics keep it on in any case. */
    var staysOn by mutableStateOf(kept.getBoolean("keep-screen-on", false))
        private set

    /** How the bar with the song and the tabs is put together. */
    var bar by mutableStateOf(BarLook.entries.firstOrNull { it.name == kept.getString("bar-look", null) } ?: BarLook.Plain)
        private set

    fun shape(choice: BarLook) {
        bar = choice
        kept.edit { putString("bar-look", choice.name) }
    }

    fun paint(choice: ThemeChoice) {
        theme = choice
        kept.edit { putString("theme", choice.name) }
    }

    fun colour(choice: ColourSource) {
        source = choice
        kept.edit { putString("colours", choice.name) }
        onColour()
    }

    /** Takes in the colours of the phone, which change with its wallpaper. */
    fun readWallpaper(context: Context) {
        wallpaper = Wallpaper.of(context)
    }

    /** What the pages wear in the place of the colours of a [cover]. */
    fun worn(cover: Palette): Palette = when (source) {
        ColourSource.Song -> cover
        ColourSource.System -> wallpaper?.palette ?: Palette.Neutral
        ColourSource.Neutral -> Palette.Neutral
    }

    fun blacken(on: Boolean) {
        amoled = on
        kept.edit { putBoolean("amoled", on) }
    }

    fun keepOn(on: Boolean) {
        staysOn = on
        kept.edit { putBoolean("keep-screen-on", on) }
    }
}
