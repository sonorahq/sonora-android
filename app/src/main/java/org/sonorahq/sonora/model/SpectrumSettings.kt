package org.sonorahq.sonora.model

import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.sonorahq.sonora.R

private const val ENABLED = "spectrum-enabled"
private const val STYLE = "spectrum-style"

/** The ways the player can draw its spectrum. */
enum class SpectrumStyle(@StringRes val title: Int, val wave: Boolean, val bars: Boolean) {
    Wave(R.string.settings_visualizer_style_wave, wave = true, bars = false),
    Both(R.string.settings_visualizer_style_both, wave = true, bars = true),
    Bars(R.string.settings_visualizer_style_bars, wave = false, bars = true),
}

/** The visualizer's appearance on this phone, shared by the player and settings. */
class SpectrumSettings(private val kept: SharedPreferences) {
    var enabled by mutableStateOf(kept.getBoolean(ENABLED, false))
        private set
    var style by mutableStateOf(SpectrumStyle.entries.firstOrNull { it.name == kept.getString(STYLE, null) } ?: SpectrumStyle.Wave)
        private set

    fun enable(on: Boolean) {
        enabled = on
        kept.edit { putBoolean(ENABLED, on) }
    }

    fun choose(choice: SpectrumStyle) {
        style = choice
        kept.edit { putString(STYLE, choice.name) }
    }
}
