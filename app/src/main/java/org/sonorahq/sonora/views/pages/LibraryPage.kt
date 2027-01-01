package org.sonorahq.sonora.views.pages

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Album
import org.sonorahq.sonora.core.Arrangement as Wanted
import org.sonorahq.sonora.core.ArtistCard
import org.sonorahq.sonora.core.Choices
import org.sonorahq.sonora.core.ListState
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.PlaylistFolder
import org.sonorahq.sonora.core.PlaylistRow
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.core.findAlbums
import org.sonorahq.sonora.core.findArtists
import org.sonorahq.sonora.core.findPlaylists
import org.sonorahq.sonora.look.GhostGrid
import org.sonorahq.sonora.look.GhostRows
import org.sonorahq.sonora.look.GhostSongs
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.NoticeDrop
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.model.AppSheet
import org.sonorahq.sonora.model.Arranging
import org.sonorahq.sonora.model.Downloadable
import org.sonorahq.sonora.model.LibraryShelf
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.attempt
import org.sonorahq.sonora.model.loading
import org.sonorahq.sonora.model.origin
import org.sonorahq.sonora.model.route
import org.sonorahq.sonora.model.standsFor
import org.sonorahq.sonora.model.whole
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.parts.ArrangeButton
import org.sonorahq.sonora.views.parts.DownloadButton
import org.sonorahq.sonora.views.parts.Finding
import org.sonorahq.sonora.views.parts.OnReturn
import org.sonorahq.sonora.views.parts.PageLink
import org.sonorahq.sonora.views.parts.PlayCapsule
import org.sonorahq.sonora.views.parts.RowBody
import org.sonorahq.sonora.views.parts.SectionHead
import org.sonorahq.sonora.views.parts.ShuffleButton
import org.sonorahq.sonora.views.parts.SubPage
import org.sonorahq.sonora.views.parts.TabPage
import org.sonorahq.sonora.views.parts.TileRow
import org.sonorahq.sonora.views.parts.albumGrid
import org.sonorahq.sonora.views.parts.groupHead
import org.sonorahq.sonora.views.parts.headed
import org.sonorahq.sonora.views.parts.load
import org.sonorahq.sonora.views.parts.placed
import org.sonorahq.sonora.views.parts.rests
import org.sonorahq.sonora.views.parts.searchAction
import org.sonorahq.sonora.views.parts.songRows

/** The lists of the account and what was added to it lately. */
@Composable
fun LibraryPage() {
    val app = LocalApp.current

    /** Null until the account has told what it has. */
    var recent by remember { mutableStateOf<List<Album>?>(null) }

    /** The session whose albums are on the page. */
    var known by remember { mutableStateOf("") }
    val account = app.active
    val slug = account?.slug.orEmpty()

    suspend fun read() {
        val session = app.session
        if (known != session) {
            recent = null
            known = session
        }
        val shown = app.active?.takeIf { it.authenticated } ?: return
        val albums = attempt { app.core.libraryAlbums(shown.slug, LibraryShelf.ALBUMS.whole) }
        if (session != app.session) return
        // What came before stays, and the next change of the library asks again.
        if (albums == null) recent = recent.orEmpty()
        // Nothing so far is not an empty library while the first load still runs.
        else if (albums.rows.isNotEmpty() || !albums.state.loading) recent = albums.rows.take(30)
    }

    LaunchedEffect(app.session, app.catalogue.revisions[slug], app.downloads.returns) { read() }
    TabPage(
        stringResource(R.string.sidebar_library),
        refresh = {
            app.active?.let { app.catalogue.open(it.slug, refresh = true) }
            read()
        },
    ) {
        // The account knows from the start which rows it has, so none arrives late and moves the others.
        items(LibraryShelf.entries.filter { account?.catalog == true || it != LibraryShelf.FAVORITES }) { shelf ->
            Way(stringResource(shelf.title), shelf.icon, Route.Library(shelf))
        }
        if (account?.downloads == true || app.downloads.has(slug)) {
            item(key = "downloads") { Way(stringResource(R.string.settings_group_downloads), R.drawable.ic_download, Route.Downloads) }
        }
        item(key = "recents") { Way(stringResource(R.string.nav_history), R.drawable.ic_rotate_ccw_clock, Route.Recents) }
        if (account?.authenticated != true) return@TabPage
        val albums = recent
        if (albums?.isEmpty() == true) return@TabPage
        // The heading stands there from the first frame, and only what is under it is on its way.
        item(key = "recent") { SectionHead(stringResource(R.string.home_recently_added), Modifier.padding(top = 26.dp, bottom = 12.dp)) }
        load(if (albums == null) Load.Loading else Load.Loaded(albums), waiting = { GhostGrid() }) { albumGrid(it) }
    }
}

/** A row that leads to one of the lists. */
@Composable
private fun Way(title: String, @DrawableRes icon: Int, route: Route) {
    val shell = LocalApp.current.shell
    Row(
        Modifier.fillMaxWidth().rowPressable { shell.go(route) }.heightIn(min = 56.dp).padding(horizontal = Theme.inset),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, 24.dp, Theme.body)
        Text(title, style = Type.bodyLarge, color = Theme.title)
    }
}

/** The way to a new playlist at the top of a list of them. */
@Composable
fun NewPlaylistRow(open: () -> Unit) = TileRow(R.drawable.ic_plus, stringResource(R.string.menu_new_playlist), onClick = open)

/** The rows of a list as the core sorted and filtered them. */
private sealed interface Rows {
    data class Playlists(val rows: List<PlaylistRow>) : Rows
    data class Albums(val rows: List<Album>) : Rows
    data class Songs(val rows: List<Track>) : Rows
    data class Artists(val rows: List<ArtistCard>) : Rows

    val all: List<Any>
        get() = when (this) {
            is Playlists -> rows
            is Albums -> rows
            is Songs -> rows
            is Artists -> rows
        }

    /** The positions of the rows an in-page search finds. */
    fun hits(words: String, core: Sonora, provider: String): List<Int> = when (this) {
        is Playlists -> findPlaylists(rows, words)
        is Albums -> findAlbums(rows, words)
        is Songs -> core.findSongs(provider, rows.map(Track::id), words)
        is Artists -> findArtists(rows, words)
    }.map(UInt::toInt)

    fun pick(hits: List<Int>?): Rows {
        if (hits == null) return this
        return when (this) {
            is Playlists -> Playlists(rows.at(hits))
            is Albums -> Albums(rows.at(hits))
            is Songs -> Songs(rows.at(hits))
            is Artists -> Artists(rows.at(hits))
        }
    }
}

/** What stands at the places a search found, or everything while nothing is searched for. */
fun <T> List<T>.at(hits: List<Int>?): List<T> = hits?.mapNotNull(::getOrNull) ?: this

/** [headings] names the one each row stands under, or is empty in an order without headings. */
private class Listing(
    /** The order and the filters the rows are in. */
    val wanted: Wanted,
    val rows: Rows,
    val state: ListState,
    val headings: List<String> = emptyList(),
)

private val NoChoices = Choices(emptyList(), null, null, null, hideExplicit = false, favorites = false, byYou = false)

private suspend fun Sonora.list(shelf: LibraryShelf, slug: String, wanted: Wanted): Listing = when (shelf) {
    LibraryShelf.PLAYLISTS -> libraryPlaylists(slug, wanted).let { Listing(wanted, Rows.Playlists(it.rows), it.state) }
    LibraryShelf.ALBUMS -> libraryAlbums(slug, wanted).let { Listing(wanted, Rows.Albums(it.rows), it.state, it.headings) }
    LibraryShelf.SONGS -> librarySongs(slug, wanted).let { Listing(wanted, Rows.Songs(it.rows), it.state, it.headings) }
    LibraryShelf.ARTISTS -> libraryArtists(slug, wanted).let { Listing(wanted, Rows.Artists(it.rows), it.state, it.headings) }
    LibraryShelf.FAVORITES -> favoriteSongs(slug, wanted).let { Listing(wanted, Rows.Songs(it.rows), it.state, it.headings) }
}

/** A whole list of the library: every playlist, album, song or artist. */
@Composable
fun LibraryShelfPage(shelf: LibraryShelf) {
    val app = LocalApp.current
    val card = LocalCard.current
    val scope = rememberCoroutineScope()
    val name = "library-${shelf.name.lowercase()}"
    val arranging = remember { Arranging(app.kept, name, shelf.standard) }
    val finding = remember { Finding() }

    /** What the page had when it was last open, if it is in the order wanted now. */
    val last = remember { app.lastShown.value<Listing>(name, app.session)?.takeIf { it.wanted.standsFor(arranging.wanted) } }
    var load by remember { mutableStateOf(if (last == null) Load.Loading else Load.Loaded(last)) }

    /** The session whose list is on the page. */
    var shown by remember { mutableStateOf(if (last == null) "" else app.session) }
    var attempt by remember { mutableIntStateOf(0) }
    var hits by remember { mutableStateOf<List<Int>?>(null) }
    val account = app.active
    val slug = account?.slug.orEmpty()

    // Asks the core for the list as far as it is in. The page asks again with every change of the library
    // and every change of the order, and once it is opened again after it was closed.
    val shut = card?.shut == true
    LaunchedEffect(app.session, app.catalogue.revisions[slug], arranging.wanted, attempt, shut) {
        if (account == null || shut) return@LaunchedEffect
        if (shown != app.session) {
            load = Load.Loading
            shown = app.session
        }
        if (!account.authenticated) {
            load = Load.Loaded(Listing(arranging.wanted, Rows.Songs(emptyList()), ListState(0u, loading = false, catalog = false, choices = NoChoices)))
            return@LaunchedEffect
        }
        val session = app.session
        val answer = loading { app.core.list(shelf, slug, arranging.wanted) }
        card.rests()
        // Nothing so far is not an empty library while the first load still runs.
        val listing = answer.loaded
        if (listing != null && listing.rows.all.isEmpty() && listing.state.loading) return@LaunchedEffect
        load = answer
        if (listing != null) app.lastShown.keep(listing, name, session)
    }
    val listing = load.loaded
    LaunchedEffect(listing, finding.words) {
        val words = finding.words
        hits = if (words.isEmpty() || listing == null) null else withContext(Dispatchers.Default) { listing.rows.hits(words, app.core, slug) }
    }

    fun retry() {
        load = Load.Loading
        scope.launch {
            app.catalogue.open(slug, refresh = true)
            attempt += 1
        }
    }
    OnReturn(load, ::retry)

    val favorites = stringResource(R.string.library_liked_songs)
    val origin = shelf.origin(stringResource(shelf.title))
    val choices = listing?.state?.takeIf { it.total > 0u }?.choices
    SubPage(
        stringResource(shelf.title), finding = finding.takeIf { choices != null },
        tool = { if (choices != null) ArrangeButton(arranging, choices) },
    ) {
        load(load, retry = ::retry, waiting = { Waits(shelf) }) { found ->
            if (shelf == LibraryShelf.PLAYLISTS && hits == null && app.library.abilities.playlists) {
                item(key = "new") { NewPlaylistRow { app.sheet = AppSheet.Create } }
            }
            val rows = found.rows.pick(hits)
            if (found.state.total == 0u) {
                item(key = "empty") {
                    val guest = account?.authenticated == false
                    val action = when {
                        guest -> stringResource(R.string.settings_provider_sign_in) to { app.sheet = app.signInSheet(slug) }
                        shelf == LibraryShelf.PLAYLISTS -> null
                        else -> searchAction()
                    }
                    val words = if (guest) R.string.library_sign_in else shelf.empty(found.state.catalog)
                    Notice(shelf.icon, stringResource(words), Modifier.padding(top = NoticeDrop), action = action)
                }
            } else if (rows.all.isEmpty()) {
                item(key = "none") { Notice(R.drawable.ic_search, stringResource(R.string.library_no_matches), Modifier.padding(top = NoticeDrop)) }
            } else {
                // Every song of the listener's own server is too much to take along with one tap.
                val whole = Downloadable.favorites(slug, favorites).takeIf { shelf == LibraryShelf.FAVORITES || !found.state.catalog }
                // The library of a streaming service is made of the liked songs alone, where a heart on every row says nothing.
                val marked = shelf == LibraryShelf.SONGS && found.state.catalog
                list(rows, found.headings.at(hits), origin, plays = hits == null, marked, whole)
            }
        }
    }
}

@StringRes
private fun LibraryShelf.empty(catalog: Boolean): Int = when (this) {
    LibraryShelf.PLAYLISTS -> R.string.library_no_playlists
    LibraryShelf.ALBUMS -> if (catalog) R.string.library_no_catalog_albums else R.string.library_no_albums
    LibraryShelf.SONGS -> if (catalog) R.string.library_no_catalog_songs else R.string.library_no_songs
    LibraryShelf.ARTISTS -> if (catalog) R.string.library_no_catalog_artists else R.string.library_no_artists
    LibraryShelf.FAVORITES -> R.string.library_no_songs
}

@Composable
private fun Waits(shelf: LibraryShelf) = when (shelf) {
    LibraryShelf.ALBUMS -> GhostGrid()
    LibraryShelf.ARTISTS -> GhostRows(round = true, detailed = false)
    LibraryShelf.SONGS, LibraryShelf.FAVORITES -> GhostSongs()
    LibraryShelf.PLAYLISTS -> GhostRows()
}

/**
 * The rows of a list under their headings. Songs have the buttons that play them all over them with [plays], and the
 * one that downloads [whole] beside those. [marked] shows which of the songs are liked.
 */
private fun LazyListScope.list(rows: Rows, headings: List<String>, origin: Origin, plays: Boolean, marked: Boolean, whole: Downloadable?) {
    when (rows) {
        is Rows.Playlists -> playlistRows(rows.rows)
        is Rows.Albums -> albumGrid(rows.rows, headings)
        is Rows.Songs -> {
            if (plays) item(key = "play") { PlayHead(rows.rows, origin, whole) }
            songRows(rows.rows, headings, origin, showsLiked = marked)
        }
        is Rows.Artists -> rows.rows.placed(ArtistCard::id).headed(headings).forEachIndexed { part, group ->
            groupHead(group.title, first = part == 0)
            items(group.rows, key = { it.value.id }) { (_, placed) ->
                PageLink(placed.row.route, Modifier.animateItem(), row = true) {
                    RowBody(placed.row.name, placed.row.cover, icon = R.drawable.ic_user_round, round = true)
                }
            }
        }
    }
}

/**
 * The buttons that play a whole list of songs, and the one that downloads [whole] where the list is that. With [listed]
 * they play [tracks] as they are and not all that [origin] names.
 */
@Composable
fun PlayHead(tracks: List<Track>, origin: Origin, whole: Downloadable? = null, listed: Boolean = false) {
    val player = LocalApp.current.player
    Row(Modifier.padding(horizontal = Theme.gutter).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PlayCapsule(tracks, origin, playingPalette, listed = listed)
        ShuffleButton(tracks, origin, listed = listed)
        if (whole != null) DownloadButton(whole, playingPalette)
    }
}

/** Tells the rows apart, where a folder and a playlist may share an id. */
private val PlaylistRow.key: String
    get() = when (this) {
        is PlaylistRow.Folder -> "folder/${folder.id}"
        is PlaylistRow.Playlist -> playlist.id
    }

/** Playlists and the folders they are filed into, a row each. */
fun LazyListScope.playlistRows(rows: List<PlaylistRow>) {
    items(rows.placed { it.key }, key = { it.id }) { placed ->
        when (val row = placed.row) {
            is PlaylistRow.Folder -> PageLink(Route.Folder(row.folder.provider, row.folder.id, row.folder.name), Modifier.animateItem(), row = true) {
                RowBody(row.folder.name, null, detail = holding(row.folder), icon = R.drawable.ic_folder)
            }
            is PlaylistRow.Playlist -> PageLink(row.playlist.route, Modifier.animateItem(), row = true) {
                val list = row.playlist
                // Who made a playlist, or how long an own one is where the service says so.
                val detail = if (!list.owned) list.owner else if (list.trackCount > 0u) songCount(list.trackCount.toInt()) else stringResource(R.string.devices_jam_you)
                RowBody(list.name, list.cover, detail = detail, icon = R.drawable.ic_list_music)
            }
        }
    }
}

/** What sits directly inside a folder, in words. */
@Composable
private fun holding(folder: PlaylistFolder): String {
    val lists = pluralStringResource(R.plurals.count_playlists, folder.playlists.toInt(), folder.playlists.toInt())
    if (folder.folders == 0u) return lists
    return "$lists · " + pluralStringResource(R.plurals.count_folders, folder.folders.toInt(), folder.folders.toInt())
}

/** The folders and playlists directly inside one folder. */
@Composable
fun FolderPage(route: Route.Folder) {
    val app = LocalApp.current
    val card = LocalCard.current

    val name = "folder/${route.provider}/${route.id}"
    val last = remember { app.lastShown.value<List<PlaylistRow>>(name, app.session) }

    /** The rows, or null inside when the library has no such folder any more. */
    var load by remember { mutableStateOf<Load<List<PlaylistRow>?>>(if (last == null) Load.Loading else Load.Loaded(last)) }
    var attempt by remember { mutableIntStateOf(0) }
    val shut = card?.shut == true
    LaunchedEffect(app.catalogue.revisions[route.provider], attempt, shut) {
        if (shut) return@LaunchedEffect
        val session = app.session
        val answer = loading { app.core.folderPlaylists(route.provider, route.id) }
        card.rests()
        if (answer is Load.Loaded || load !is Load.Loaded) load = answer
        answer.loaded?.let { app.lastShown.keep(it, name, session) }
    }
    OnReturn(load) { attempt += 1 }
    SubPage(route.name) {
        load(load, retry = { attempt += 1 }, waiting = { GhostRows() }) { rows ->
            if (rows.isNullOrEmpty()) {
                item {
                    Notice(R.drawable.ic_folder, stringResource(if (rows == null) R.string.folder_missing else R.string.folder_empty), Modifier.padding(top = NoticeDrop))
                }
            } else {
                playlistRows(rows)
            }
        }
    }
}
