package org.sonorahq.sonora.views.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Album
import org.sonorahq.sonora.core.AlbumDetail
import org.sonorahq.sonora.core.AlbumMore
import org.sonorahq.sonora.core.Arrangement as Wanted
import org.sonorahq.sonora.core.ArtistCard
import org.sonorahq.sonora.core.ArtistDetail
import org.sonorahq.sonora.core.ArtistMore
import org.sonorahq.sonora.core.ArtistSink
import org.sonorahq.sonora.core.DiscographyKind
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.KeptAlbum
import org.sonorahq.sonora.core.KeptArtist
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.Playlist
import org.sonorahq.sonora.core.ReleasePage
import org.sonorahq.sonora.core.SongList
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.GhostNumbers
import org.sonorahq.sonora.look.GhostRows
import org.sonorahq.sonora.look.Ghosted
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.Waiting
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.quantity
import org.sonorahq.sonora.look.runtime
import org.sonorahq.sonora.look.tabular
import org.sonorahq.sonora.model.Arranging
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.model.PlaylistChange
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.attempt
import org.sonorahq.sonora.model.loading
import org.sonorahq.sonora.model.ownerRoute
import org.sonorahq.sonora.model.routes
import org.sonorahq.sonora.model.word
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.views.comments.CommentsPage
import org.sonorahq.sonora.views.parts.ArtistLink
import org.sonorahq.sonora.views.parts.Broken
import org.sonorahq.sonora.views.parts.Deck
import org.sonorahq.sonora.views.parts.DetailPage
import org.sonorahq.sonora.views.parts.Keeps
import org.sonorahq.sonora.views.parts.Line
import org.sonorahq.sonora.views.parts.MoreButton
import org.sonorahq.sonora.views.parts.OnReturn
import org.sonorahq.sonora.views.parts.SectionHead
import org.sonorahq.sonora.views.parts.ShelfView
import org.sonorahq.sonora.views.parts.TrackRow
import org.sonorahq.sonora.views.parts.Unfolding
import org.sonorahq.sonora.views.parts.load
import org.sonorahq.sonora.views.parts.maker
import org.sonorahq.sonora.views.parts.placed
import org.sonorahq.sonora.views.parts.rememberArrived
import org.sonorahq.sonora.views.parts.rests
import org.sonorahq.sonora.views.parts.searchAction
import org.sonorahq.sonora.views.parts.settles
import org.sonorahq.sonora.views.settings.SettingsRoute
import org.sonorahq.sonora.views.song.SongPage

/** The page a route leads to. */
@Composable
fun RoutePage(route: Route) {
    when (route) {
        is Route.AlbumPage -> AlbumPage(route)
        is Route.PlaylistPage -> PlaylistPage(route)
        is Route.ArtistPage -> ArtistPage(route)
        is Route.ProfilePage -> ProfilePage(route)
        is Route.ProfileShelf -> ProfileShelfPage(route)
        is Route.People -> PeoplePage(route)
        is Route.SongPage -> SongPage(route)
        is Route.Comments -> CommentsPage(route)
        is Route.Library -> LibraryShelfPage(route.shelf)
        Route.Downloads -> DownloadsPage()
        Route.Recents -> RecentsPage()
        is Route.Folder -> FolderPage(route)
        is Route.ArtistSongs -> ArtistSongsPage(route)
        is Route.Browse -> BrowseView(route)
        is Route.Releases -> ReleasesPage(route.provider)
        is Route.Settings -> SettingsRoute(route.room)
    }
}

/** How many songs and how long, for the line under a page's name. */
@Composable
private fun tally(tracks: List<Track>): List<String> {
    if (tracks.isEmpty()) return emptyList()
    val total = tracks.sumOf { it.durationMs.toLong() }
    return listOfNotNull(songCount(tracks.size), if (total > 0) runtime(total) else null)
}

@Composable
fun songCount(count: Int): String = pluralStringResource(R.plurals.count_songs, count, count)

/**
 * The two quiet lines between a page's name and its buttons. A tap on the first one goes to who made it, and asks
 * which one when several did. A null has no line, and what is empty while the page [waits] stands there as a ghost, so
 * nothing under it jumps.
 */
@Composable
private fun Credit(who: String?, makers: List<Route.Someone> = emptyList(), facts: List<String>, waits: Boolean) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp).padding(top = 2.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (who != null) {
            Ghosted(waits && who.isEmpty(), Type.bodyLarge, 128.dp) { ArtistLink(who.ifEmpty { " " }, makers, Type.bodyLarge, Theme.body) }
        }
        val style = Type.bodyMedium.tabular()
        Ghosted(waits && facts.isEmpty(), style, 186.dp) { Line(facts.joinToString(" · ").ifEmpty { " " }, style, Theme.muted) }
    }
}

@Composable
private fun AlbumPage(route: Route.AlbumPage) {
    val app = LocalApp.current
    val card = LocalCard.current
    val (provider, id) = route.provider to route.id
    val name = "album/$provider/$id"
    var load by remember { mutableStateOf<Load<AlbumDetail>>(Load.Loading) }
    var more by remember { mutableStateOf<AlbumMore?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    /** The head the page had when it was last open. */
    val last = remember { app.lastShown.value<Album>(name, app.session) }
    LaunchedEffect(attempt) {
        load = Load.Loading
        val session = app.session
        // An album that was read a short while ago is at hand, but its songs are too much to copy before the first frame.
        val answer = loading { app.core.keptAlbum(provider, id) ?: KeptAlbum(app.core.album(provider, id), more = null) }
        card.settles()
        if (answer is Load.Failed) {
            load = answer
            return@LaunchedEffect
        }
        val kept = answer.loaded ?: return@LaunchedEffect
        app.lastShown.keep(kept.detail.album, name, session)
        load = Load.Loaded(kept.detail)
        more = kept.more
        if (more == null) {
            val found = attempt { app.core.albumMore(provider, id, kept.detail.album.artistRefs.firstOrNull()?.id) }
            card.rests()
            more = found
        }
    }
    OnReturn(load) { attempt += 1 }
    val album = load.loaded?.album ?: last
    val tracks = load.loaded?.tracks.orEmpty()
    val origin = Origin(OriginKind.ALBUM, id, album?.name ?: route.name)
    val shown = if (rememberArrived()) load else Load.Loading
    DetailPage(
        route.page, route.name.ifEmpty { album?.name.orEmpty() }, album?.cover ?: route.cover, route.cover, tracks, origin,
        numbered = true, under = album?.artists.orEmpty(), waits = load is Load.Loading,
        byline = {
            val facts = album?.let { listOfNotNull(stringResource(it.kind.word), it.year.takeIf { year -> year > 0 }?.toString()) + tally(tracks) }
            Credit(album?.artists.orEmpty(), album?.artistRefs?.routes(provider).orEmpty(), facts.orEmpty(), load is Load.Loading)
        },
    ) {
        load(shown, retry = { attempt += 1 }, waiting = { GhostNumbers() }) { detail -> songs(detail, origin, more) }
    }
}

/** The songs of an album under the disc each is on, then what follows them. */
private fun LazyListScope.songs(detail: AlbumDetail, origin: Origin, more: AlbumMore?) {
    val album = detail.album
    val discs = detail.tracks.distinctBy(Track::discNumber).size > 1
    itemsIndexed(detail.tracks) { index, track ->
        val opens = index == 0 || discs && detail.tracks[index - 1].discNumber != track.discNumber
        if (discs && opens) {
            Text(
                stringResource(R.string.album_disc, maxOf(1, track.discNumber.toInt())),
                Modifier.padding(horizontal = Theme.gutter).padding(top = 18.dp, bottom = 6.dp), style = Type.titleSmall, color = Theme.muted,
            )
        }
        TrackRow(
            track, detail.tracks, index, origin = origin, number = if (track.trackNumber > 0u) track.trackNumber.toInt() else index + 1,
            showsArtist = track.artists.isNotEmpty() && track.artists != album.artists, ruled = !opens,
        )
    }
    album.rights?.let { rights ->
        item(key = "rights") { Text(rights, Modifier.padding(horizontal = Theme.gutter).padding(top = 12.dp), style = Type.bodyMedium, color = Theme.muted) }
    }
    if (more != null && more.versions.isNotEmpty()) {
        item(key = "versions") { Part { ShelfView(stringResource(R.string.album_versions), more.versions.map(Item::Album), versions = true) } }
    }
    if (more != null && more.alsoLike.isNotEmpty()) {
        item(key = "also") {
            val own = more.alsoLike.all { it.artists == album.artists || it.artists.isEmpty() }
            Part {
                ShelfView(if (own) stringResource(R.string.album_more_by, album.artists) else stringResource(R.string.album_also_like), more.alsoLike.map(Item::Album), credits = !own)
            }
        }
    }
    if (more != null && more.similar.isNotEmpty()) item(key = "similar") { SimilarArtists(more.similar) }
}

@Composable
private fun SimilarArtists(artists: List<ArtistCard>) =
    Part { ShelfView(stringResource(R.string.album_similar_artists), artists.map(Item::Artist), faces = true) }

/** A playlist as a page shows it. [stale] says that it was read before, so the service may have changed it. */
private class Opened(val playlist: Playlist, val songs: SongList?, val stale: Boolean)

/** A playlist as it was read before with its songs arranged, or null when nobody has it. */
private suspend fun Sonora.snapshot(provider: String, id: String, wanted: Wanted): Opened? {
    val kept = keptPlaylist(provider, id, wanted) ?: return null
    // The core does not hand over a long list that way.
    return Opened(kept.playlist, kept.songs ?: attempt { playlistRows(provider, id, wanted) }, stale = true)
}

/** The playlist as the phone kept it, or else its first page. */
private suspend fun Sonora.openPlaylist(provider: String, id: String, wanted: Wanted): Opened {
    if (attempt { recallPlaylist(provider, id) } == true) snapshot(provider, id, wanted)?.let { return it }
    val playlist = playlist(provider, id).playlist
    return Opened(playlist, attempt { playlistRows(provider, id, wanted) }, stale = false)
}

@Composable
private fun PlaylistPage(route: Route.PlaylistPage) {
    val app = LocalApp.current
    val card = LocalCard.current
    val scope = rememberCoroutineScope()
    val (provider, id) = route.provider to route.id
    val name = "playlist/$provider/$id"
    val arranging = remember { Arranging(app.kept, "playlist-$provider-$id") }
    var load by remember { mutableStateOf<Load<Playlist>>(Load.Loading) }

    /** The head the page had when it was last open, and the session it belongs to. */
    val session = remember { app.session }
    val last = remember { app.lastShown.value<Playlist>(name, session) }

    /** The songs as far as they are read, in the order the listener wants them. */
    var list by remember { mutableStateOf<SongList?>(null) }

    /** Whether what is on the page was read before it opened, so the service may have changed it. */
    var stale by remember { mutableStateOf(false) }

    /** Whether the rest of a long playlist did not come. */
    var broken by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }

    /** Whether it was deleted, after which there is nothing to read. */
    var gone by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val visits = card?.visits ?: 0

    fun show(playlist: Playlist) {
        load = Load.Loaded(playlist)
        app.lastShown.keep(playlist, name, session)
    }

    suspend fun arrange() {
        val wanted = arranging.wanted
        val rows = attempt { app.core.playlistRows(provider, id, wanted) } ?: return
        card.rests()
        if (wanted == arranging.wanted) list = rows
    }

    /** Puts in what the core has of the playlist by now. */
    suspend fun update() {
        val wanted = arranging.wanted
        val now = attempt { app.core.snapshot(provider, id, wanted) } ?: return
        card.rests()
        if (gone) return
        if (now.songs != null && wanted == arranging.wanted) list = now.songs
        show(now.playlist)
    }

    /** Reads the rest of a long playlist, from where the last try stopped. */
    suspend fun finish() {
        if (finishing) return
        broken = false
        finishing = true
        try {
            broken = attempt { app.core.finishPlaylist(provider, id) } == null
            arrange()
        } finally {
            finishing = false
        }
    }

    // Shows the playlist as the phone kept it, or else its first page, and reads on to its end. A page that is opened
    // again has its songs and looks behind them for what changed.
    LaunchedEffect(attempt, visits) {
        if (load is Load.Loaded) {
            stale = stale || visits > 0
            broken = false
            if (stale) update()
        } else {
            load = Load.Loading
            val wanted = arranging.wanted
            val answer = loading { app.core.openPlaylist(provider, id, wanted) }
            card.settles()
            val first = answer.loaded
            if (first == null) {
                load = answer as? Load.Failed ?: Load.Failed(null)
                return@LaunchedEffect
            }
            stale = first.stale
            if (wanted == arranging.wanted) list = first.songs
            show(first.playlist)
        }
        if (list == null) arrange()
        card.rests()
        if (gone || card?.shut == true) return@LaunchedEffect
        if (list?.state?.loading == true) {
            finish()
        } else if (stale && attempt { app.core.renewPlaylist(provider, id) } != null) {
            stale = false
            update()
        }
    }
    LaunchedEffect(arranging.wanted) { if (load is Load.Loaded) arrange() }
    // The core takes in what changes about the library by itself, and the page asks for it.
    LaunchedEffect(app.catalogue.revisions[provider]) { if (load is Load.Loaded && !broken && !gone && card?.shut != true) finish() }
    val change = app.library.change
    LaunchedEffect(change) {
        val shown = load.loaded
        if (change == null || change.id != id || change.provider != provider || shown == null) return@LaunchedEffect
        when (val kind = change.kind) {
            PlaylistChange.Kind.Songs -> finish()
            // The library may list an older picture than the one the page has read.
            is PlaylistChange.Kind.Edited -> show(if (kind.cover) kind.playlist else kind.playlist.copy(cover = shown.cover))
            PlaylistChange.Kind.Deleted -> gone = true
        }
    }
    OnReturn(load) { attempt += 1 }
    Keeps(load is Load.Loaded && !gone)

    val playlist = load.loaded ?: last
    val maker = playlist?.let { maker(it) }.orEmpty()
    // The library tells before the page is read, so the heart has its place from the start.
    val own = playlist?.owned ?: app.library.playlist(id, provider)?.owned ?: false
    val songs = list
    val tracks = songs?.rows.orEmpty()
    val origin = Origin(OriginKind.PLAYLIST, id, playlist?.name ?: route.name)
    val choices = songs?.state?.takeIf { it.total > 0u }?.choices
    val shown = if (rememberArrived()) load else Load.Loading
    DetailPage(
        route.page, playlist?.name ?: route.name, playlist?.cover ?: route.cover, route.cover, tracks, origin,
        under = maker, hearts = !own, arrange = choices?.let { arranging to it },
        hollow = songs != null && songs.state.total == 0u && !songs.state.loading, waits = load is Load.Loading,
        byline = {
            // While the songs are on their way only their number is known, not how long they are.
            val counted = if (songs == null) playlist?.trackCount ?: 0u else if (songs.state.loading) songs.state.total else 0u
            val facts = if (counted > 0u) listOf(songCount(counted.toInt())) else tally(tracks)
            Credit(maker, listOfNotNull(playlist?.ownerRoute), facts, waits = load is Load.Loading)
        },
    ) {
        load(if (songs == null && shown is Load.Loaded) Load.Loading else shown, retry = { attempt += 1 }, waiting = { GhostRows() }) {
            if (songs == null) return@load
            if (tracks.isEmpty() && !songs.state.loading) {
                item(key = "empty") {
                    val none = songs.state.total == 0u
                    Notice(
                        if (none) R.drawable.ic_list_music else R.drawable.ic_search,
                        stringResource(if (none) R.string.no_songs else R.string.library_no_matches), Modifier.padding(top = 60.dp),
                        action = if (none && own) searchAction() else null,
                    )
                }
            }
            itemsIndexed(tracks.placed(Track::id), key = { _, placed -> placed.id }) { index, placed ->
                TrackRow(placed.row, tracks, index, origin = origin)
            }
            if (broken) {
                item(key = "broken") { Broken { scope.launch { finish() } } }
            } else if (songs.state.loading) {
                item(key = "more") { Waiting() }
            }
        }
    }
}

/** What the head of an artist's page says. */
private class ArtistHead(val name: String, val cover: String?, val listeners: ULong?)

/** An artist as they were read before, or their overview read now. */
private suspend fun Sonora.openArtist(provider: String, id: String): KeptArtist {
    val kept = keptArtist(provider, id) ?: return KeptArtist(artist(provider, id), more = null, releases = null)
    return kept.copy(detail = kept.detail.with(kept.more))
}

/** Puts the songs that came after the overview in the place of its own. */
private fun ArtistDetail.with(more: ArtistMore?): ArtistDetail = if (more == null || more.topTracks.isEmpty()) this else copy(topTracks = more.topTracks)

@Composable
private fun ArtistPage(route: Route.ArtistPage) {
    val app = LocalApp.current
    val card = LocalCard.current
    val scope = rememberCoroutineScope()
    val locale = LocalConfiguration.current.locales[0]
    val (provider, id) = route.provider to route.id
    val name = "artist/$provider/$id"
    var load by remember { mutableStateOf<Load<ArtistDetail>>(Load.Loading) }
    var similar by remember { mutableStateOf(emptyList<ArtistCard>()) }
    var appearsOn by remember { mutableStateOf(emptyList<Album>()) }
    var playlists by remember { mutableStateOf(emptyList<Playlist>()) }

    /** Whether the whole discography is in and not only the overview. */
    var whole by remember { mutableStateOf(false) }

    /**
     * The releases as the core lists them, or null until it has the whole discography. The overview names only a part
     * of them, which would change under the listener's eyes.
     */
    var releases by remember { mutableStateOf<ReleasePage?>(null) }
    val choice = remember { ReleaseChoice() }
    var attempt by remember { mutableIntStateOf(0) }

    /** The head the page had when it was last open. */
    val last = remember { app.lastShown.value<ArtistHead>(name, app.session) }

    /** Puts what came on the page. A list that came back empty leaves the one that is there. */
    fun take(more: ArtistMore) {
        val artist = load.loaded ?: return
        load = Load.Loaded(artist.with(more))
        similar = more.similar.ifEmpty { similar }
        appearsOn = more.appearsOn.ifEmpty { appearsOn }
        playlists = more.playlists.ifEmpty { playlists }
    }

    /** Has the core read whatever keeps a list of the releases from showing more. */
    suspend fun readOn(kind: DiscographyKind) {
        val page = attempt { app.core.growReleases(provider, id, kind) }
        card.rests()
        releases = page ?: releases?.ended ?: EmptyReleases
    }

    // Puts the overview up first and then the whole discography, which takes longer to gather.
    LaunchedEffect(attempt) {
        load = Load.Loading
        val session = app.session
        val answer = loading { app.core.openArtist(provider, id) }
        card.settles()
        val first = answer.loaded
        if (first == null) {
            load = answer as? Load.Failed ?: Load.Failed(null)
            return@LaunchedEffect
        }
        val artist = first.detail
        app.lastShown.keep(ArtistHead(artist.name, artist.cover, artist.monthlyListeners), name, session)
        load = Load.Loaded(artist)
        releases = first.releases
        whole = first.more != null
        first.more?.let(::take)
        if (whole) {
            if (releases == null) readOn(DiscographyKind.ALL)
            return@LaunchedEffect
        }
        val sink = object : ArtistSink {
            override fun more(more: ArtistMore) {
                scope.launch {
                    card.rests()
                    if (!whole) take(more)
                    more.releases?.let { releases = it }
                }
            }
        }
        val more = attempt { app.core.artistMore(provider, id, artist.topTracks.map(Track::id), artist.albums.firstOrNull()?.id, sink) }
        card.rests()
        if (more == null) {
            if (releases == null) releases = EmptyReleases
            return@LaunchedEffect
        }
        take(more)
        whole = true
    }
    OnReturn(load) { attempt += 1 }
    FillReleases(releases, choice, ::readOn)

    val artist = load.loaded
    val title = artist?.name ?: last?.name ?: route.name
    val origin = Origin(OriginKind.ARTIST, id, title)
    val favorites = remember(app.library.likedTracks, id) { app.favorites(id, provider) }
    val shown = if (rememberArrived()) load else Load.Loading
    DetailPage(
        route.page, title, artist?.cover ?: last?.cover ?: route.cover, route.cover, artist?.topTracks.orEmpty(), origin,
        waits = load is Load.Loading,
        byline = {
            val count = if (artist == null) last?.listeners else artist.monthlyListeners
            // Where the service counts the listeners their line has its place from the start.
            if (count != null || provider.startsWith("spotify") || provider.startsWith("deezer")) {
                val words = count?.let { pluralStringResource(R.plurals.artist_monthly_listeners, it.quantity, NumberFormat.getIntegerInstance(locale).format(it.toLong())) }
                Credit(null, facts = listOfNotNull(words), waits = load is Load.Loading)
            }
        },
    ) {
        load(shown, retry = { attempt += 1 }, waiting = { GhostArtist(marked = favorites.isNotEmpty()) }) { detail ->
            if (detail.topTracks.isNotEmpty()) item(key = "popular") { Popular(detail, favorites.size, origin, route) }
            artistReleases(releases, choice, ::readOn)
            if (appearsOn.isNotEmpty()) item(key = "appears") { Part { ShelfView(stringResource(R.string.artist_appears_on), appearsOn.map(Item::Album)) } }
            if (playlists.isNotEmpty()) item(key = "playlists") { Part { ShelfView(stringResource(R.string.nav_playlists), playlists.map(Item::Playlist)) } }
            if (similar.isNotEmpty()) item(key = "similar") { SimilarArtists(similar) }
            detail.biography?.takeIf(String::isNotEmpty)?.let { text ->
                item(key = "about") {
                    Part {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHead(stringResource(R.string.artist_about))
                            Unfolding(text, Modifier.padding(horizontal = Theme.gutter))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Part(content: @Composable () -> Unit) = Box(Modifier.padding(top = 30.dp)) { content() }

@Composable
private fun Popular(artist: ArtistDetail, favorites: Int, origin: Origin, route: Route.ArtistPage) {
    val app = LocalApp.current
    Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        SectionHead(stringResource(R.string.artist_popular)) {
            if (favorites > 0) {
                Row(
                    Modifier.pressable(0.97f, shape = CircleShape) { app.shell.go(Route.ArtistSongs(route.provider, route.id, artist.name, favorites = true)) }.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(R.drawable.ic_heart_filled, 16.dp, Theme.muted)
                    Text(pluralStringResource(R.plurals.artist_favorite_songs_count, favorites, favorites), style = Type.bodyMedium.tabular(), color = Theme.muted)
                }
            }
        }
        Deck(artist.topTracks) { index, track -> TrackRow(track, artist.topTracks, index, origin = origin, showsArtist = false, swipes = false) }
        MoreButton(stringResource(R.string.common_show_all), Modifier.padding(top = 7.dp)) { app.shell.go(Route.ArtistSongs(route.provider, route.id, artist.name)) }
    }
}
