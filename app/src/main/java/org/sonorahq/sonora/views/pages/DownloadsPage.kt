package org.sonorahq.sonora.views.pages

import android.text.format.Formatter
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.DownloadPause
import org.sonorahq.sonora.core.DownloadState
import org.sonorahq.sonora.core.DownloadsLeft
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.LocalUnseen
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.TapBox
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.look.tabular
import org.sonorahq.sonora.model.Downloadable
import org.sonorahq.sonora.model.Downloads
import org.sonorahq.sonora.model.LibraryShelf
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.SettingsRoom
import org.sonorahq.sonora.model.face
import org.sonorahq.sonora.model.key
import org.sonorahq.sonora.model.route
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.parts.PageLink
import org.sonorahq.sonora.views.parts.Ring
import org.sonorahq.sonora.views.parts.RowBody
import org.sonorahq.sonora.views.parts.SectionHead
import org.sonorahq.sonora.views.parts.SubPage
import org.sonorahq.sonora.views.parts.TrackRow
import org.sonorahq.sonora.views.parts.line
import org.sonorahq.sonora.views.parts.placed
import org.sonorahq.sonora.views.parts.searchAction

/** Removes whatever a row of the page stands for, or cancels it while it is on its way. */
private fun Downloads.remove(item: Item) {
    if (item is Item.Track) remove(listOf(item.track)) else item.route?.page?.downloadable?.let(::remove)
}

private fun DownloadState.underway() = this == DownloadState.WAITING || this == DownloadState.RUNNING

/** What stands under the name of an item: who sings a song, and what anything else is. */
@Composable
private fun under(item: Item): String = if (item is Item.Track) item.track.artists else item.line()

/** Everything kept on the phone from the account the pages show, and what is still on its way. */
@Composable
fun DownloadsPage() {
    val app = LocalApp.current
    val provider = app.active?.slug.orEmpty()
    // What is on its way gets further several times a second, and the rest of the page has no use for that.
    val list by remember(provider) { derivedStateOf { app.downloads.list(provider) } }
    val favorites = Downloadable.favorites(provider, stringResource(R.string.library_liked_songs))
    val liked by remember(provider) { derivedStateOf { app.downloads.state(favorites)?.let { Liked(it.state, it.total.toInt()) } } }
    val busy by remember(provider) { derivedStateOf { liked?.state?.underway() == true || app.downloads.underway(provider).active.isNotEmpty() } }
    SubPage(stringResource(R.string.settings_group_downloads)) {
        val kept = liked?.takeIf { !it.state.underway() }
        val collections = list.collections.isNotEmpty() || kept != null
        if (busy) item(key = "underway") { Underway(provider, favorites) }
        if (!collections && list.songs.isEmpty() && !busy) {
            item(key = "none") {
                Notice(
                    R.drawable.ic_download, stringResource(R.string.no_downloads), Modifier.padding(top = 60.dp, bottom = 40.dp),
                    action = searchAction(),
                )
            }
        }
        if (kept != null) item(key = "favorites") { LikedRow(favorites.name, kept, Modifier.animateItem()) }
        items(list.collections.placed { it.item.key }, key = { it.id }) { (_, entry) ->
            val face = entry.item.face
            val route = entry.item.route ?: return@items
            PageLink(route, Modifier.animateItem(), row = true) {
                RowBody(face.title, face.cover, detail = if (entry.state == DownloadState.FAILED) stringResource(R.string.download_failed) else under(entry.item))
            }
        }
        if (list.songs.isNotEmpty()) {
            item(key = "songs") {
                if (collections) SectionHead(stringResource(R.string.nav_songs), Modifier.padding(top = 26.dp, bottom = 12.dp))
                PlayHead(list.songs, origin())
            }
            itemsIndexed(list.songs.placed(Track::id), key = { _, placed -> placed.id }) { index, placed ->
                TrackRow(placed.row, list.songs, index, Modifier.animateItem(), origin = origin())
            }
        }
        item(key = "storage") { StorageLink(list.songs.size) }
    }
}

@Composable
private fun origin() = Origin(OriginKind.LIBRARY, "downloads", stringResource(R.string.settings_group_downloads))

/** The downloaded favorites as the list knows them, which leaves out how far they are. */
private data class Liked(val state: DownloadState, val total: Int)

/** The favorites once they are on the phone. They lead to the shelf that lists them. */
@Composable
private fun LikedRow(name: String, liked: Liked, modifier: Modifier) {
    val shelf = if (LocalApp.current.active?.catalog == true) LibraryShelf.FAVORITES else LibraryShelf.SONGS
    PageLink(Route.Library(shelf), modifier, row = true) {
        RowBody(name, null, detail = if (liked.state == DownloadState.FAILED) stringResource(R.string.download_failed) else songCount(liked.total), icon = R.drawable.ic_heart)
    }
}

/** Everything on its way, under how long it should take. */
@Composable
private fun Underway(provider: String, favorites: Downloadable) {
    val downloads = LocalApp.current.downloads
    val now = downloads.underway(provider)
    val liked = downloads.state(favorites)?.takeIf { it.state.underway() }
    Column {
        Head(now.left) { downloads.cancelAll(provider) }
        if (liked != null) {
            Active(
                favorites.name, stringResource(R.string.downloads_active), null, R.drawable.ic_heart, liked.state, liked.done, liked.total, liked.share,
                retry = { downloads.retry(provider) }, remove = { downloads.remove(favorites) },
            )
        }
        for (entry in now.active) {
            key(entry.item.key) {
                val face = entry.item.face
                Active(
                    face.title, under(entry.item), face.cover, R.drawable.ic_music, entry.state, entry.done, entry.total, entry.share,
                    retry = { downloads.retry(provider) }, remove = { downloads.remove(entry.item) },
                )
            }
        }
    }
}

/** How long the downloads should take, or why they wait. */
@Composable
private fun Head(left: DownloadsLeft?, cancel: () -> Unit) {
    val seconds = left?.seconds
    val words = when (val pause = left?.pause) {
        DownloadPause.Offline -> stringResource(R.string.trouble_offline)
        DownloadPause.Metered -> stringResource(R.string.waiting_wifi)
        is DownloadPause.Resting -> stringResource(R.string.downloads_paused, pause.seconds.toInt())
        null -> if (seconds == null) stringResource(R.string.downloads_active) else stringResource(R.string.downloads_eta, max(1, (seconds.toDouble() / 60).roundToInt()))
    }
    Row(Modifier.heightIn(min = 48.dp).padding(start = Theme.gutter, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(words, Modifier.weight(1f), style = Type.bodyMedium.tabular(), color = Theme.muted)
        if (left != null) TextButton(cancel) { Text(stringResource(R.string.downloads_cancel_all)) }
    }
}

/** One album, playlist or song on its way, or the favorites. [detail] stands under its name while there is no count of songs. */
@Composable
private fun Active(
    title: String,
    detail: String,
    cover: String?,
    @DrawableRes icon: Int,
    state: DownloadState,
    done: UInt,
    total: UInt,
    share: Float,
    retry: () -> Unit,
    remove: () -> Unit,
) {
    val accent = playingPalette.accent
    val failed = state == DownloadState.FAILED
    val words = when {
        failed -> stringResource(R.string.download_failed)
        total > 1u -> stringResource(R.string.download_progress, done.toInt(), total.toInt())
        else -> detail
    }
    val label = stringResource(if (failed) R.string.trouble_retry else R.string.downloads_cancel)
    RowBody(title, cover, detail = words, icon = icon) {
        TapBox(label, DpSize(48.dp, 48.dp), onClick = if (failed) retry else remove) {
            if (!failed) Ring(share, accent)
            Icon(if (failed) R.drawable.ic_refresh_cw else R.drawable.ic_x, if (failed) 18.dp else 12.dp)
        }
    }
}

/** The last row of the page, which opens what the songs take and how they are kept. [songs] says when to count again. */
@Composable
private fun StorageLink(songs: Int) {
    val app = LocalApp.current
    val context = LocalContext.current
    val usage = app.downloads.usage
    LaunchedEffect(songs, LocalUnseen.current) { app.downloads.count() }
    Row(
        Modifier.padding(top = 12.dp).fillMaxWidth().rowPressable { app.shell.go(Route.Settings(SettingsRoom.Storage)) }.heightIn(min = Theme.pitch).padding(horizontal = Theme.inset),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) { Text(stringResource(R.string.settings_page_storage), style = Type.bodyLarge, color = Theme.body) }
        usage?.let { Text(Formatter.formatShortFileSize(context, (it.downloads + it.played).toLong()), style = Type.bodyLarge.tabular(), color = Theme.muted) }
    }
}
