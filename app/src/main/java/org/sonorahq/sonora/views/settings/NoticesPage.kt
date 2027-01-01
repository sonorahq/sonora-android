package org.sonorahq.sonora.views.settings

import android.content.res.AssetManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.Waiting
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.model.attempt
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelRow

/** The crates that share one licence text. */
private class CrateNotice(val crates: String, val text: String)

/** The licences of the Rust libraries inside the core, as `scripts/core` put them beside it. A tap on some libraries opens their text. */
@Composable
internal fun NoticesPage() {
    val assets = LocalContext.current.assets
    var notices by remember { mutableStateOf<List<CrateNotice>?>(null) }
    var open by remember { mutableStateOf<CrateNotice?>(null) }
    LaunchedEffect(assets) { notices = attempt { assets.notices() }.orEmpty() }
    SettingsPage(stringResource(R.string.rust_libraries)) {
        val all = notices ?: return@SettingsPage Waiting()
        Panel {
            for (notice in all) {
                val shown = notice === open
                Column(Modifier) {
                    PanelRow(notice.crates, Modifier.rowPressable { open = notice.takeIf { !shown } }.semantics { heading() })
                    if (shown) {
                        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), Arrangement.spacedBy(12.dp)) {
                            for (paragraph in paragraphs(notice.text)) Text(paragraph, style = Type.bodyMedium, color = Theme.body)
                        }
                    }
                }
            }
        }
    }
}

private fun AssetManager.notices(): List<CrateNotice> {
    val all = JSONArray(open("crates.json").bufferedReader().use { it.readText() })
    return List(all.length()) { index ->
        val notice = all.getJSONObject(index)
        val crates = notice.getJSONArray("crates")
        val names = List(crates.length()) { crates.getJSONObject(it).run { "${getString("name")} ${getString("version")}" } }
        CrateNotice(names.joinToString(", "), notice.getString("text"))
    }
}

/** A text by paragraph, with the line breaks a narrow screen has no use for taken out. */
private fun paragraphs(text: String): List<String> =
    text.split("\n\n").map { paragraph -> paragraph.lines().map(String::trim).filter(String::isNotEmpty).joinToString(" ") }.filter(String::isNotEmpty)
