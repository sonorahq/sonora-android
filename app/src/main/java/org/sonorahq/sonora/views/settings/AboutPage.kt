package org.sonorahq.sonora.views.settings

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import org.sonorahq.sonora.BuildConfig
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.model.SettingsRoom
import org.sonorahq.sonora.model.Words
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.parts.LinkRow
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PanelRow

/** What the app is, under which licence, whose work is in it, and its log. */
@Composable
internal fun AboutPage() {
    val app = LocalApp.current
    val context = LocalContext.current
    val open = rooms()
    SettingsPage(stringResource(R.string.settings_page_about)) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Text("Sonora", style = Type.headlineSmall, color = Theme.title)
            Text(stringResource(R.string.settings_soloist_ready, "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"), style = Type.bodyMedium, color = Theme.muted)
        }
        Panel {
            LinkRow(stringResource(R.string.settings_license), R.drawable.ic_info, "GPL-3.0") { app.visit("https://www.gnu.org/licenses/gpl-3.0.html") }
            LinkRow(stringResource(R.string.settings_source), R.drawable.ic_square_arrow_out_up_right, "github.com/sonorahq/sonora-android") { app.visit("https://github.com/sonorahq/sonora-android") }
            LinkRow(stringResource(R.string.rust_libraries), R.drawable.ic_library_big) { open(SettingsRoom.Notices) }
        }
        Panel(Modifier.padding(top = 16.dp)) {
            PanelRow(stringResource(R.string.share_log), icon = R.drawable.ic_share_2, modifier = Modifier.rowPressable {
                val file = File(context.cacheDir, "logs/sonora.log").apply { parentFile?.mkdirs() }
                try {
                    app.core.exportLog(file.path)
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send, null))
                } catch (_: Exception) {
                    app.say(Words(R.string.log_failed))
                }
            })
        }
    }
}
