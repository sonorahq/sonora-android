package org.sonorahq.sonora.model

import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Genre
import org.sonorahq.sonora.core.HomeFeed
import org.sonorahq.sonora.core.HomeSink
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.PlaylistRow
import org.sonorahq.sonora.core.SearchResults
import org.sonorahq.sonora.core.SearchSink
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.Station
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.translated

private const val ROOT = "root"
private const val HOME = "home"
private const val RECENTS = "recents"
private const val LIBRARY = "library"
private const val PLAYLISTS = "playlists"
private const val ALBUMS = "albums"
private const val SONGS = "songs"
private const val PLAYLIST = "playlist"
private const val ALBUM = "album"
private const val ARTIST = "artist"
private const val STATION = "station"
private const val FOUND = "found"

/** A song of a list, `play<SEP>list<SEP>place`, which plays the whole list from there. */
private const val PLAY = "play"

/** Joins the parts of an id. The ids of a service never hold it. */
private const val SEP = '\u001F'

/** How many cards of a shelf and how many rows of a list a car gets. */
private const val SHELF_LIMIT = 12
private const val LIST_LIMIT = 200

/** How many lists stay ready to be played from. Home alone has one a shelf. */
private const val LISTS_KEPT = 32

/** Turns on the search in Android Auto. */
private const val SEARCH_SUPPORTED = "android.media.browse.SEARCH_SUPPORTED"

/**
 * What Android Auto and every other media browser see of the account the pages show: Home, Recents and
 * Library as tabs, search, and playing by voice. A tap on a song queues the list around it the way the
 * phone does. Every call comes on the main thread.
 */
@OptIn(UnstableApi::class)
class BrowseTree(private val app: AppModel) {
    /** The lists a [PLAY] id plays from, by their name. Those nobody has opened for long are let go. */
    private val lists = object : LinkedHashMap<String, Pair<List<Track>, Origin?>>(LISTS_KEPT, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Pair<List<Track>, Origin?>>) = size > LISTS_KEPT
    }

    /** What was looked up last and what that found. */
    private var results: Pair<String, List<MediaItem>>? = null
    private val slug: String get() = app.active?.slug.orEmpty()
    private fun words(id: Int) = app.context.getString(id)

    val root: LibraryResult<MediaItem>
        get() {
            val extras = Bundle().apply {
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
                putBoolean(SEARCH_SUPPORTED, true)
            }
            return LibraryResult.ofItem(folder(ROOT, words(R.string.app_name)), LibraryParams.Builder().setExtras(extras).build())
        }

    /** What lies directly under [parent], a page of it at a time. */
    fun children(parent: String, page: Int, size: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = answer {
        LibraryResult.ofItemList(under(parent).page(page, size), params)
    }

    private fun List<MediaItem>.page(page: Int, size: Int): List<MediaItem> = drop(page * size).take(size)

    /** The core, once the library of the shown account is in it. A car may ask before any page has. */
    private suspend fun library(): Sonora {
        app.catalogue.open(slug)
        return app.core
    }

    private suspend fun under(parent: String): List<MediaItem> {
        val (kind, id) = parent.substringBefore(SEP) to parent.substringAfter(SEP, "")
        return when (kind) {
            ROOT -> listOf(
                folder(HOME, words(R.string.nav_home), R.drawable.ic_car_home),
                folder(RECENTS, words(R.string.nav_history), R.drawable.ic_car_recent),
                folder(LIBRARY, words(R.string.sidebar_library), R.drawable.ic_car_library),
            )
            HOME -> home()
            RECENTS -> songs(RECENTS, app.core.keptRecents(slug).plays.map { it.track }.filter { it.provider == slug }, recentsOrigin(words(R.string.nav_history)))
            LIBRARY -> listOf(
                folder(PLAYLISTS, words(R.string.nav_playlists), R.drawable.ic_car_browse),
                folder(ALBUMS, words(R.string.nav_albums), R.drawable.ic_car_library),
                folder(SONGS, words(R.string.nav_songs), R.drawable.ic_car_liked),
            )
            PLAYLISTS -> library().libraryPlaylists(slug, LibraryShelf.PLAYLISTS.whole).rows.take(LIST_LIMIT)
                .mapNotNull { (it as? PlaylistRow.Playlist)?.let { row -> item(Item.Playlist(row.playlist)) } }
            ALBUMS -> library().libraryAlbums(slug, LibraryShelf.ALBUMS.whole).rows.take(LIST_LIMIT).mapNotNull { item(Item.Album(it)) }
            SONGS -> songs(SONGS, library().librarySongs(slug, LibraryShelf.SONGS.whole).rows, LibraryShelf.SONGS.origin(words(R.string.nav_songs)))
            PLAYLIST -> app.core.playlist(slug, id).let { songs(parent, it.tracks, Origin(OriginKind.PLAYLIST, id, it.playlist.name)) }
            ALBUM -> app.core.album(slug, id).let { songs(parent, it.tracks, Origin(OriginKind.ALBUM, id, it.album.name)) }
            ARTIST -> app.core.artist(slug, id).let { artist ->
                songs(parent, artist.topTracks, Origin(OriginKind.ARTIST, id, artist.name)) + artist.albums.mapNotNull { item(Item.Album(it)) }
            }
            else -> emptyList()
        }
    }

    private suspend fun home(): List<MediaItem> {
        var feed: HomeFeed? = null
        app.core.home(slug, object : HomeSink {
            override fun feed(next: HomeFeed) {
                feed = next
            }

            override fun settled(next: HomeFeed) {}
        })
        val shown = feed ?: return emptyList()
        val picks = shown.quickPicks.mapNotNull(Item::song)
        val title = words(R.string.home_quick_picks)
        return songs("$HOME-picks", picks, quickPicksOrigin(title), title) +
            shown.shelves.withIndex().flatMap { (index, shelf) ->
                val tracks = shelf.items.mapNotNull(Item::song)
                lists["$HOME-$index"] = tracks to null
                shelf.items.take(SHELF_LIMIT).mapNotNull { item(it, app.context.resources.translated(shelf.title), "$HOME-$index", tracks) }
            }
    }

    /** The rows of a list of songs, which is kept under [name] so a tap on one can play it. */
    private fun songs(name: String, tracks: List<Track>, origin: Origin?, group: String? = null): List<MediaItem> {
        lists[name] = tracks to origin
        return tracks.take(LIST_LIMIT).mapIndexedNotNull { index, track -> song(track, name, index, group) }
    }

    private fun song(track: Track, list: String, index: Int, group: String?): MediaItem? {
        if (!track.playable) return null
        return entry("$PLAY$SEP$list$SEP$index", track.name, track.artists, track.cover, group, plays = true)
    }

    /** One card of a shelf, or null for what a car has no page for. */
    private fun item(item: Item, group: String? = null, list: String = "", tracks: List<Track> = emptyList()): MediaItem? {
        val id = when (item) {
            is Item.Track -> return song(item.track, list, tracks.indexOf(item.track), group)
            is Item.Album -> "$ALBUM$SEP${item.album.id}"
            is Item.Playlist -> "$PLAYLIST$SEP${item.playlist.id}"
            is Item.Artist -> "$ARTIST$SEP${item.artist.id}"
            is Item.Station -> "$STATION$SEP${item.station.id}$SEP${item.station.name}"
            is Item.Genre, is Item.Account -> return null
        }
        val face = item.face
        return entry(id, face.title, face.who, face.cover, group, plays = item is Item.Station)
    }

    private fun entry(id: String, title: String, detail: String, cover: String?, group: String?, plays: Boolean = false): MediaItem {
        val extras = Bundle().apply { group?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) } }
        val data = MediaMetadata.Builder().setTitle(title).setSubtitle(detail).setArtist(detail).setArtworkUri(cover?.let { SharedCovers.uri(app.context, it) })
            .setIsPlayable(plays).setIsBrowsable(!plays).setExtras(extras).build()
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(data).build()
    }

    private fun folder(id: String, title: String, icon: Int? = null): MediaItem {
        val picture = icon?.let { Uri.parse("android.resource://${app.context.packageName}/$it") }
        val data = MediaMetadata.Builder().setTitle(title).setArtworkUri(picture).setIsPlayable(false).setIsBrowsable(true).build()
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(data).build()
    }

    /** Looks something up and tells [browser] how much was found, which it then asks for with [found]. */
    fun search(session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?) {
        app.scope.launch {
            val items = trying({ find(query) }) { emptyList() }
            results = query to items
            session.notifySearchResultChanged(browser, query, items.size, params)
        }
    }

    /** What [search] found, a page of it at a time. */
    fun found(query: String, page: Int, size: Int, params: LibraryParams?): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = answer {
        val all = results?.takeIf { it.first == query }?.second ?: find(query)
        LibraryResult.ofItemList(all.page(page, size), params)
    }

    private suspend fun find(query: String): List<MediaItem> {
        var last: SearchResults? = null
        app.core.search(slug, query, object : SearchSink {
            override fun results(results: SearchResults) {
                last = results
            }
        })
        val found = last ?: return emptyList()
        return songs("$FOUND-$query", found.tracks, Origin(OriginKind.SEARCH, query, words(R.string.nav_search)), words(R.string.nav_songs)) +
            found.albums.take(SHELF_LIMIT).mapNotNull { item(Item.Album(it), words(R.string.nav_albums)) } +
            found.playlists.take(SHELF_LIMIT).mapNotNull { item(Item.Playlist(it), words(R.string.nav_playlists)) }
    }

    /** Plays what a car picked, or what somebody asked for by voice. */
    fun play(item: MediaItem) {
        val parts = item.mediaId.split(SEP)
        when {
            parts[0] == PLAY && parts.size == 3 -> lists[parts[1]]?.let { (tracks, origin) -> app.player.play(tracks, parts[2].toIntOrNull() ?: 0, origin) }
            parts[0] == STATION && parts.size == 3 -> app.player.radio(Origin(OriginKind.STATION, parts[1], parts[2]), slug)
            else -> item.requestMetadata.searchQuery?.let(::say)
        }
    }

    /** Plays the first song found for [words]. Asked to play nothing in particular, the last queue goes on. */
    fun say(words: String) {
        if (words.isBlank()) return app.player.resume()
        app.scope.launch { trying({ find(words) }) { emptyList() }.firstOrNull { it.mediaMetadata.isPlayable == true }?.let(::play) }
    }

    /** Runs [work] and answers a browser with what came of it, or with the reason nothing did. */
    private fun <T : Any> answer(work: suspend () -> LibraryResult<T>): ListenableFuture<LibraryResult<T>> {
        if (slug.isEmpty()) return Futures.immediateFuture(LibraryResult.ofError(SessionError(SessionError.ERROR_SESSION_AUTHENTICATION_EXPIRED, words(R.string.error_not_signed_in))))
        val waiting = SettableFuture.create<LibraryResult<T>>()
        app.scope.launch {
            waiting.set(
                trying({ work() }) { LibraryResult.ofError(SessionError(SessionError.ERROR_IO, words(it.reason ?: R.string.trouble_not_loaded))) },
            )
        }
        return waiting
    }
}
