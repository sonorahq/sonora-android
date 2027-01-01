package org.sonorahq.sonora.views.settings

import android.text.format.Formatter
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelRow
import org.sonorahq.sonora.views.parts.PickRow
import org.sonorahq.sonora.views.parts.Question
import org.sonorahq.sonora.views.parts.ToggleRow

/** What songs take on the phone, and how they are kept there. */
@Composable
internal fun StorageSettings() {
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val kept = app.downloads.settings
    val usage = app.downloads.usage
    var asks by remember { mutableStateOf(false) }
    LaunchedEffect(kept) { app.downloads.count() }

    /** Runs what makes room and counts again. */
    fun empty(work: suspend () -> Unit) {
        scope.launch {
            work()
            app.downloads.count()
        }
    }

    @Composable
    fun space(taken: ULong?, action: String, run: () -> Unit) {
        val some = (taken ?: 0u) > 0u
        PanelRow(stringResource(R.string.settings_space_used), detail = taken?.let { Formatter.formatShortFileSize(context, it.toLong()) } ?: " ") {
            TextButton(run, enabled = some) { Text(action) }
        }
    }
    SettingsPage(stringResource(R.string.settings_page_storage)) {
        PanelHead(stringResource(R.string.settings_group_downloads), first = true)
        Panel {
            space(usage?.downloads, stringResource(R.string.settings_downloads_remove)) { asks = true }
            ToggleRow(stringResource(R.string.wifi_only), kept.wifiOnly) { app.downloads.settings = kept.copy(wifiOnly = it) }
        }
        PanelHead(stringResource(R.string.settings_group_cache))
        Panel {
            space(usage?.played, stringResource(R.string.common_clear)) { empty(app.downloads::clearPlayed) }
            if (LocalSettings.current.preferences.keepsPlayed) {
                ToggleRow(stringResource(R.string.settings_keep_tracks), kept.keepsPlayed) { app.downloads.settings = kept.copy(keepsPlayed = it) }
                if (kept.keepsPlayed) {
                    val sizes = listOf(1, 2, 4, 8, 16, 32, 64)
                    PickRow(stringResource(R.string.settings_cache_size), sizes.map { stringResource(R.string.unit_gb, it) }, sizes.indexOf(kept.cacheGigabytes.toInt())) {
                        app.downloads.settings = kept.copy(cacheGigabytes = sizes[it].toUInt())
                    }
                }
            }
        }
    }
    if (asks) {
        Question(stringResource(R.string.confirm_remove_downloads_title), stringResource(R.string.remove_all_detail), stringResource(R.string.settings_downloads_remove), { asks = false }) { empty(app.downloads::removeAll) }
    }
}
