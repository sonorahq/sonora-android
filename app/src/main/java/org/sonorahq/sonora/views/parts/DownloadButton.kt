package org.sonorahq.sonora.views.parts

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.max
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.DownloadState
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Palette
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.model.Downloadable
import org.sonorahq.sonora.model.PageRef
import org.sonorahq.sonora.shell.LocalApp

/**
 * What has the place of the heart on a page without one: the download, or the radio of a page that cannot be
 * downloaded. [hollow] dims it while there are no songs for it.
 */
@Composable
internal fun OtherButton(page: PageRef, palette: Palette, hollow: Boolean) {
    val app = LocalApp.current
    val view = LocalView.current
    val whole = page.downloadable
    if (whole != null && (app.downloads.offers(whole.provider) || app.downloads.state(whole) != null)) return DownloadButton(whole, palette, hollow)
    if (!app.core.abilities(page.provider).radio) return
    val words = stringResource(R.string.menu_start_radio)
    FilledTonalIconButton(
        {
            Haptic.tap(view)
            app.player.radio(page.origin, page.provider)
        },
        Modifier.size(Tall).alpha(if (hollow) 0.4f else 1f).semantics { contentDescription = words }, enabled = !hollow, colors = quietButton(),
    ) { Icon(R.drawable.ic_radio, 20.dp, Theme.title) }
}

/**
 * Downloads a collection, shows how far that is and takes the download away once the listener says so. It is empty
 * where nothing can be downloaded.
 */
@Composable
fun DownloadButton(whole: Downloadable, palette: Palette, hollow: Boolean = false) {
    val downloads = LocalApp.current.downloads
    val view = LocalView.current
    var asks by remember { mutableStateOf(false) }
    val download = downloads.state(whole)
    if (download == null && !downloads.offers(whole.provider)) return
    val state = download?.state
    val underway = state == DownloadState.WAITING || state == DownloadState.RUNNING
    val (icon, label) = when (state) {
        DownloadState.DONE -> R.drawable.ic_check to R.string.menu_remove_download
        DownloadState.WAITING, DownloadState.RUNNING -> R.drawable.ic_x to R.string.downloads_cancel
        DownloadState.FAILED -> R.drawable.ic_refresh_cw to R.string.trouble_retry
        null -> R.drawable.ic_download to R.string.menu_download
    }
    val words = stringResource(label)
    val idle = hollow && state == null
    FilledTonalIconButton(
        {
            Haptic.tap(view)
            when {
                underway -> downloads.remove(whole)
                state == DownloadState.DONE -> asks = true
                else -> downloads.download(whole)
            }
        },
        Modifier.size(Tall).alpha(if (idle) 0.4f else 1f).semantics { contentDescription = words }, enabled = !idle, colors = quietButton(),
    ) {
        Box(contentAlignment = Alignment.Center) {
            val rings by animateFloatAsState(if (underway) 1f else 0f, tween(250), label = "ring")
            if (rings > 0) Ring(download?.share ?: 0f, palette.accent, Modifier.alpha(rings))
            AnimatedContent(
                icon to underway,
                transitionSpec = { (fadeIn(tween(250)) + scaleIn(tween(250), 0.6f)) togetherWith fadeOut(tween(120)) },
                contentAlignment = Alignment.Center, label = "download",
            ) { (icon, small) -> Icon(icon, if (small) 12.dp else 20.dp, Theme.title) }
        }
    }
    if (asks) {
        Question(stringResource(R.string.menu_remove_download), whole.name, stringResource(R.string.settings_soloist_remove), { asks = false }) { downloads.remove(whole) }
    }
}

/** How much of a download has arrived, from 0 to 1. */
@Composable
fun Ring(share: Float, accent: Color, modifier: Modifier = Modifier) {
    val tone = Theme.tone
    val along by animateFloatAsState(share, tween(250), label = "share")
    Canvas(modifier.size(26.dp)) {
        val line = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(tone.copy(alpha = 0.16f), style = line)
        drawArc(accent, -90f, 360 * max(0.02f, along), false, style = line)
    }
}
