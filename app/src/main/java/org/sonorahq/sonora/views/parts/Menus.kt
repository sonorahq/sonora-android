package org.sonorahq.sonora.views.parts

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.DownloadState
import org.sonorahq.sonora.core.ItemKind
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.QueuePlace
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.ThemeChoice
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.model.Addition
import org.sonorahq.sonora.model.AppSheet
import org.sonorahq.sonora.model.PageRef
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.albumRoute
import org.sonorahq.sonora.model.isRecents
import org.sonorahq.sonora.model.origin
import org.sonorahq.sonora.model.routes
import org.sonorahq.sonora.model.songRoute
import org.sonorahq.sonora.shell.CardSource
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.player.showOutputs

/** Closes the menu an action is in. */
private val LocalClose = compositionLocalOf<() -> Unit> { {} }

/** Whether the actions around lie in a sheet, which gives each more room than a menu does. */
private val LocalRoomy = compositionLocalOf { false }

/** Holds the actions of a menu or a sheet, which [close] takes away. */
@Composable
internal fun Actions(close: () -> Unit, roomy: Boolean, actions: @Composable () -> Unit) =
    CompositionLocalProvider(LocalClose provides close, LocalRoomy provides roomy, content = actions)

/** Material's menu for a handful of actions, beside what opened it. More of them go into an [ActionSheet]. */
@Composable
fun ActionMenu(open: Boolean, onClose: () -> Unit, actions: @Composable () -> Unit) {
    DropdownMenu(open, onClose, offset = DpOffset(Theme.gutter, 0.dp), shape = Radius.thumb, containerColor = Theme.slab, tonalElevation = 0.dp) {
        Actions(onClose, roomy = false, actions)
    }
}

/** What a sheet of actions is about: the cover, the name and the line under it. */
@Composable
fun ActionHead(title: String, detail: String, cover: String?, round: Boolean = false, @DrawableRes icon: Int = R.drawable.ic_music) {
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(cover, Modifier.size(Theme.art), shape = if (round) CircleShape else Radius.thumb, icon = icon)
        Column(Modifier.weight(1f)) {
            Line(title, Type.titleMedium, Theme.title, Modifier.semantics { heading() })
            if (detail.isNotEmpty()) Line(detail, Type.bodyMedium, Theme.muted)
        }
    }
}

/** The sheet with everything that can be done with a song. [actions] stand for the usual ones where there are more. */
@Composable
fun TrackSheet(track: Track, open: Boolean, onClose: () -> Unit, actions: @Composable () -> Unit = { TrackActions(track) }) =
    ActionSheet(open, onClose, { ActionHead(track.name, track.artists, track.cover) }, actions)

/** The sheet with everything that can be done with an album, a playlist or an artist. */
@Composable
fun PageSheet(page: PageRef, open: Boolean, onClose: () -> Unit, actions: @Composable () -> Unit = { PageActions(page) }) = ActionSheet(
    open, onClose,
    {
        val artist = page.kind == ItemKind.ARTIST
        ActionHead(page.name, stringResource(page.word), page.cover, artist, if (artist) R.drawable.ic_user_round else R.drawable.ic_music)
    },
    actions,
)

/** One line of a menu or a sheet. */
@Composable
fun Action(@DrawableRes icon: Int, title: String, danger: Boolean = false, closes: Boolean = true, run: () -> Unit) {
    val close = LocalClose.current
    val roomy = LocalRoomy.current
    val ink = if (danger) Theme.danger else Theme.title
    Row(
        Modifier
            .rowPressable {
                if (closes) close()
                run()
            }
            .fillMaxWidth()
            .widthIn(min = 200.dp)
            .heightIn(min = if (roomy) 52.dp else 48.dp)
            .padding(horizontal = if (roomy) 24.dp else 16.dp),
        horizontalArrangement = Arrangement.spacedBy(if (roomy) 20.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, 24.dp, if (danger) Theme.danger else Theme.body)
        Text(title, Modifier.padding(end = 12.dp), style = Type.bodyLarge, color = ink)
    }
}

/** The line between two groups of a menu. */
@Composable
fun ActionLine() = HorizontalDivider(Modifier.padding(horizontal = if (LocalRoomy.current) 24.dp else 12.dp, vertical = 8.dp), thickness = 1.dp, color = Theme.hairline)

/** The quick ways to another account and to other colours, for the picture of the account on every tab. */
@Composable
fun AccountActions() {
    val app = LocalApp.current
    if (app.accounts.size > 1) {
        for (account in app.accounts) {
            Pick("${app.name(account)} · ${account.service}", account.slug == app.active?.slug, closes = true) { app.choose(account.slug) }
        }
        ActionLine()
    }
    Text(stringResource(R.string.settings_theme), Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp), style = Type.titleSmall, color = Theme.muted)
    ThemeActions()
}

/** The colours the pages can be in, with a tick at the chosen ones. */
@Composable
fun ThemeActions() {
    val app = LocalApp.current
    for (choice in ThemeChoice.entries) Pick(stringResource(choice.title), choice == app.looks.theme, closes = true) { app.looks.paint(choice) }
}

/**
 * What can be done with one song, the same wherever the song is. [origin] is the list it was pressed in,
 * which decides what can be taken out of where. [forget] takes one play of the song out of the history.
 * [sleeps] marks the player's own menu, which holds the sleep timer as well. A play from another account can do no more
 * than leave the history.
 */
@Composable
fun TrackActions(
    track: Track,
    origin: Origin? = null,
    forget: (() -> Unit)? = null,
    sleeps: Boolean = false,
    /** Whether the menu is on the song's own page, which has no way to itself. */
    paged: Boolean = false,
    /** The cover the song's page grows out of, where the song shows one. */
    source: CardSource? = null,
) {
    val app = LocalApp.current
    if (forget != null && app.foreign(track) != null) {
        return Action(R.drawable.ic_trash_2, stringResource(R.string.search_forget), danger = true, run = forget)
    }
    val library = app.library
    // Whether the song is the shown account's, whose hearts and playlists the app knows.
    val own = track.provider == library.slug && track.id.isNotEmpty()
    if (library.canLike(track)) HeartAction(library.isLiked(track)) { library.toggleLike(track) }
    if (own) HeldAction(ItemKind.TRACK, track.id, track.name, track)
    if (own && library.abilities.playlists) {
        Action(R.drawable.ic_plus, stringResource(R.string.menu_add_to_playlist_1)) {
            app.sheet = AppSheet.Add(Addition(track.provider, track.name, tracks = listOf(track.id)))
        }
    }
    DownloadActions(app.downloads.state(track), track.playable && app.downloads.offers(track.provider), { app.downloads.download(listOf(track)) }) {
        app.downloads.remove(listOf(track))
    }
    if (track.playable) {
        ActionLine()
        QueueActions { app.queue(listOf(track), it) }
    }
    if (sleeps) {
        ActionLine()
        if (app.hasDevices) Action(R.drawable.ic_monitor_speaker, stringResource(R.string.devices), run = app::showDevices)
        // The speakers and the timer are those of this phone.
        if (app.player.away == null) {
            if (app.player.playback.device == null) {
                val context = LocalContext.current
                Action(R.drawable.ic_speaker, stringResource(R.string.settings_group_output)) { showOutputs(context) }
            }
            Action(R.drawable.ic_moon, stringResource(R.string.settings_sleep)) { app.sheet = AppSheet.Sleep }
        }
    }
    ActionLine()
    val album = track.albumRoute
    if (album != null && (origin?.kind != OriginKind.ALBUM || origin.id != track.albumId)) {
        Action(R.drawable.ic_disc_3, stringResource(R.string.menu_go_to_album)) { app.shell.go(album) }
    }
    ArtistActions(track, origin)
    if (track.playable && app.core.abilities(track.provider).radio) {
        Action(R.drawable.ic_radio, stringResource(R.string.menu_start_radio)) { app.player.radio(track) }
    }
    ActionLine()
    if (!paged && track.id.isNotEmpty()) Action(R.drawable.ic_info, stringResource(R.string.menu_view_details)) { app.shell.go(track.songRoute, source) }
    ShareActions(ItemKind.TRACK, track.provider, track.id)
    val list = if (own && origin?.kind == OriginKind.PLAYLIST) library.playlist(origin.id, track.provider) else null
    if (list?.rights?.songs == true) {
        ActionLine()
        Action(R.drawable.ic_minus, stringResource(R.string.remove_from_playlist), danger = true) { library.drop(track, list) }
    }
    if (origin?.isRecents == true) {
        ActionLine()
        Action(R.drawable.ic_trash_2, stringResource(R.string.search_forget), danger = true) {
            if (forget != null) forget() else library.forget(track)
        }
    }
}

/** The way to the artist of a song, or to each of several once that is asked for. */
@Composable
private fun ArtistActions(track: Track, origin: Origin?) {
    val app = LocalApp.current
    val routes = track.artistRefs.routes(track.provider).filter { origin?.kind != OriginKind.ARTIST || it.id != origin.id }
    var open by remember { mutableStateOf(false) }
    when {
        routes.isEmpty() -> {}
        routes.size == 1 -> Action(R.drawable.ic_guitar, stringResource(R.string.menu_go_to_artist)) { app.shell.go(routes[0]) }
        open -> for (artist in routes) Action(R.drawable.ic_guitar, artist.name) { app.shell.go(artist) }
        else -> Action(R.drawable.ic_guitar, stringResource(R.string.menu_go_to_artist), closes = false) { open = true }
    }
}

/** Who made something. A tap goes there, or asks which one when [artists] are several. */
@Composable
fun ArtistLink(
    text: String,
    artists: List<Route.Someone>,
    style: TextStyle,
    color: Color,
    /** Whether names with no room for their end run past, or null for a line that ends in dots. */
    runs: Boolean? = null,
) {
    val shell = LocalApp.current.shell
    var asks by remember { mutableStateOf(false) }
    Box {
        val opens = Modifier.pressable(0.98f, enabled = artists.isNotEmpty()) { if (artists.size > 1) asks = true else shell.go(artists[0]) }
        if (runs == null) Line(text, style, color, opens) else RunningLine(text, style, color, runs, opens)
        ActionMenu(asks, { asks = false }) { for (artist in artists) Action(R.drawable.ic_guitar, artist.name) { shell.go(artist) } }
    }
}

/** What can be done with an album, a playlist or an artist, on its card, its row and its own page. */
@Composable
fun PageActions(page: PageRef) {
    val app = LocalApp.current
    val library = app.library
    val own = page.provider == library.slug
    val list = if (page.kind == ItemKind.PLAYLIST) library.playlist(page.id, page.provider) else null
    // A playlist of one's own is in the library for as long as it exists.
    if (own && library.likes && list?.owned != true) {
        HeartAction(library.isSaved(page.kind, page.id, page.provider), library = page.kind == ItemKind.PLAYLIST) { library.toggleSaved(page) }
    }
    if (own && page.kind == ItemKind.ALBUM) {
        HeldAction(ItemKind.ALBUM, page.id, page.name)
        if (library.abilities.playlists) {
            Action(R.drawable.ic_plus, stringResource(R.string.menu_add_to_playlist_1)) {
                app.sheet = AppSheet.Add(Addition(page.provider, page.name, album = page.id))
            }
        }
    }
    page.downloadable?.let { whole ->
        DownloadActions(app.downloads.state(whole)?.state, app.downloads.offers(whole.provider), { app.downloads.download(whole) }) {
            app.downloads.remove(whole)
        }
    }
    ActionLine()
    Action(R.drawable.ic_play, stringResource(R.string.common_play)) { app.player.play(page.origin, page.provider) }
    Action(R.drawable.ic_shuffle, stringResource(R.string.player_shuffle)) { app.player.play(page.origin, page.provider, shuffled = true) }
    if (app.core.abilities(page.provider).radio) {
        Action(R.drawable.ic_radio, stringResource(R.string.menu_start_radio)) { app.player.radio(page.origin, page.provider) }
    }
    ActionLine()
    QueueActions { app.queue(page, it) }
    if (list != null && (list.rights.edit || list.rights.songs || list.rights.visibility)) {
        ActionLine()
        if (list.rights.edit || list.rights.songs) {
            Action(R.drawable.ic_pencil, stringResource(R.string.playlist_edit_title)) { app.sheet = AppSheet.Edit(list) }
        }
        if (list.rights.visibility) {
            val words = if (list.public) R.string.menu_make_playlist_private else R.string.menu_make_playlist_public
            Action(if (list.public) R.drawable.ic_lock else R.drawable.ic_user, stringResource(words)) { library.setPublic(list, !list.public) }
        }
    }
    ActionLine()
    ShareActions(page.kind, page.provider, page.id)
    if (list?.rights?.edit == true) {
        Action(R.drawable.ic_trash_2, stringResource(R.string.playlist_delete_title), danger = true) { app.deleting = list }
    }
}

/** The three places of the queue. */
@Composable
private fun QueueActions(add: (QueuePlace) -> Unit) {
    Action(R.drawable.ic_list_start, stringResource(R.string.menu_play_next_1)) { add(QueuePlace.NEXT) }
    Action(R.drawable.ic_list_plus, stringResource(R.string.menu_add_to_queue_1)) { add(QueuePlace.END) }
    Action(R.drawable.ic_list_end, stringResource(R.string.menu_play_last_1)) { add(QueuePlace.LAST) }
}

@Composable
private fun HeartAction(on: Boolean, library: Boolean = false, toggle: () -> Unit) {
    val words = when {
        library && on -> R.string.menu_remove_playlist_from_library
        library -> R.string.menu_add_playlist_to_library
        on -> R.string.menu_remove_from_library
        else -> R.string.menu_add_to_library
    }
    Action(if (on) R.drawable.ic_heart_filled else R.drawable.ic_heart, stringResource(words), run = toggle)
}

/** Puts a song or an album into a library that is apart from the favorites. */
@Composable
private fun HeldAction(kind: ItemKind, id: String, name: String, track: Track? = null) {
    val library = LocalApp.current.library
    val held = library.holds(kind, id, library.slug) ?: return
    val words = if (held) R.string.menu_remove_playlist_from_library else R.string.menu_add_playlist_to_library
    Action(if (held) R.drawable.ic_library_big_off else R.drawable.ic_library_big, stringResource(words)) {
        library.toggleHeld(kind, id, name, track)
    }
}

/** Downloads something, or takes the download away. Empty where the service allows no downloads. */
@Composable
private fun DownloadActions(state: DownloadState?, offered: Boolean, download: () -> Unit, remove: () -> Unit) {
    when (state) {
        DownloadState.DONE -> Action(R.drawable.ic_trash_2, stringResource(R.string.menu_remove_download), run = remove)
        DownloadState.WAITING, DownloadState.RUNNING -> Action(R.drawable.ic_x, stringResource(R.string.downloads_cancel), run = remove)
        DownloadState.FAILED -> {
            Action(R.drawable.ic_refresh_cw, stringResource(R.string.trouble_retry), run = download)
            Action(R.drawable.ic_trash_2, stringResource(R.string.menu_remove_download), run = remove)
        }
        null -> if (offered) Action(R.drawable.ic_download, stringResource(R.string.menu_download), run = download)
    }
}

/** Shares an item: its page on the service, or the one on sono.rs that opens on any service. */
@Composable
private fun ShareActions(kind: ItemKind, provider: String, id: String) {
    val app = LocalApp.current
    if (id.isEmpty()) return
    val ways = remember(provider, kind, id) { app.core.shareWays(provider, kind, id) }
    val own = ways.page != null || ways.onRequest
    var open by remember { mutableStateOf(false) }
    when {
        own && ways.universal && open -> {
            Action(R.drawable.ic_link, app.serviceName(provider)) { app.share(kind, provider, id, universal = false) }
            Action(R.drawable.ic_link, "Sonora") { app.share(kind, provider, id, universal = true) }
        }
        own && ways.universal -> Action(R.drawable.ic_share_2, stringResource(R.string.share), closes = false) { open = true }
        own || ways.universal -> Action(R.drawable.ic_share_2, stringResource(R.string.share)) { app.share(kind, provider, id, universal = !own) }
    }
}
