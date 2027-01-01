package org.sonorahq.sonora.views.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.ColourSource
import org.sonorahq.sonora.look.ThemeChoice
import org.sonorahq.sonora.model.SpectrumStyle
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.parts.LinkRow
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PickRow
import org.sonorahq.sonora.views.parts.ToggleRow

/** How the app looks on this phone. */
@Composable
internal fun AppearanceSettings() {
    val app = LocalApp.current
    val looks = app.looks
    val themes = ThemeChoice.entries
    val sources = remember { ColourSource.offered }
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    SettingsPage(stringResource(R.string.settings_page_appearance)) {
        Panel {
            PickRow(stringResource(R.string.settings_theme), themes.map { stringResource(it.title) }, themes.indexOf(looks.theme)) { looks.paint(themes[it]) }
            PickRow(stringResource(R.string.colours), sources.map { stringResource(it.title) }, sources.indexOf(looks.source)) { looks.colour(sources[it]) }
            // The light theme has nothing black to turn on.
            if (looks.theme != ThemeChoice.Light) ToggleRow(stringResource(R.string.amoled), looks.amoled, stringResource(R.string.amoled_detail), change = looks::blacken)
            // Android keeps the language of every app from 13 on, and before that an app follows the phone.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                LinkRow(stringResource(R.string.settings_language), value = locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }) { pickLanguage(context) }
            }
            val spectrum = app.spectrum
            val styles = listOf(SpectrumStyle.Bars, SpectrumStyle.Wave, SpectrumStyle.Both)
            PickRow(
                stringResource(R.string.settings_visualizer),
                listOf(stringResource(R.string.settings_visualizer_style_none)) + styles.map { stringResource(it.title) },
                if (spectrum.enabled) styles.indexOf(spectrum.style) + 1 else 0,
            ) { choice ->
                styles.getOrNull(choice - 1)?.let(spectrum::choose)
                spectrum.enable(choice != 0)
            }
        }
        PanelHead(stringResource(R.string.settings_page_player_bar))
        BarChoices(looks.bar, looks::shape)
    }
}

/** Opens the page of the system where the language of this app is chosen, which some makers leave out. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun pickLanguage(context: Context) {
    val page = Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))
    runCatching { context.startActivity(page) }
}
