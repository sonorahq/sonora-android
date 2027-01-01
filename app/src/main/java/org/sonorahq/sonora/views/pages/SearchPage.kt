package org.sonorahq.sonora.views.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Album
import org.sonorahq.sonora.core.Genre
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.Playlist
import org.sonorahq.sonora.core.SearchResults
import org.sonorahq.sonora.core.SearchSink
import org.sonorahq.sonora.core.Station
import org.sonorahq.sonora.look.GhostDeck
import org.sonorahq.sonora.look.GhostHead
import org.sonorahq.sonora.look.GhostShelf
import org.sonorahq.sonora.look.GhostTiles
import org.sonorahq.sonora.look.Ghosts
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Touchable
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.answers
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.model.attempt
import org.sonorahq.sonora.model.face
import org.sonorahq.sonora.model.loading
import org.sonorahq.sonora.model.route
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.TabID
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.parts.AccountButton
import org.sonorahq.sonora.views.parts.BackButton
import org.sonorahq.sonora.views.parts.Cover
import org.sonorahq.sonora.views.parts.Deck
import org.sonorahq.sonora.views.parts.DefaultLead
import org.sonorahq.sonora.views.parts.GenreHeight
import org.sonorahq.sonora.views.parts.GenreTile
import org.sonorahq.sonora.views.parts.Line
import org.sonorahq.sonora.views.parts.LooseRow
import org.sonorahq.sonora.views.parts.BackWay
import org.sonorahq.sonora.views.parts.PageBack
import org.sonorahq.sonora.views.parts.PageLink
import org.sonorahq.sonora.views.parts.PlayingVeil
import org.sonorahq.sonora.views.parts.SearchField
import org.sonorahq.sonora.views.parts.SectionHead
import org.sonorahq.sonora.views.parts.ShelfView
import org.sonorahq.sonora.views.parts.TabFrame
import org.sonorahq.sonora.views.parts.TrackActions
import org.sonorahq.sonora.views.parts.TrackSheet
import org.sonorahq.sonora.views.parts.line
import org.sonorahq.sonora.views.parts.load
import org.sonorahq.sonora.views.parts.zoomSource

private const val ASKED = "searches"

/** Whether nothing was found. An account a link points at stands among no kind, only as what fits best. */
private val SearchResults.isEmpty: Boolean get() = best == null && tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()

/** The results without the one that fits best, which stands above them. */
private val SearchResults.rest: SearchResults
    get() = when (val best = best) {
        is Item.Track -> copy(tracks = tracks.filter { it.id != best.track.id })
        is Item.Album -> copy(albums = albums.filter { it.id != best.album.id })
        is Item.Artist -> copy(artists = artists.filter { it.id != best.artist.id })
        is Item.Playlist -> copy(playlists = playlists.filter { it.id != best.playlist.id })
        is Item.Genre, is Item.Station, is Item.Account, null -> this
    }

/** What an answer belongs to. */
private data class Ask(val session: String, val text: String)

/** The search over everything the service has, with what was searched for before and its genres while nothing is typed. */
@Composable
fun SearchPage(scope: CoroutineScope) {
    val app = LocalApp.current
    var query by remember { mutableStateOf("") }
    var load by remember { mutableStateOf<Load<SearchResults>?>(null) }
    var answered by remember { mutableStateOf(Ask("", "")) }

    /** Whether more of the answer is on its way. */
    var searching by remember { mutableStateOf(false) }
    var genres by remember { mutableStateOf<Pair<String, List<Genre>>>("" to emptyList()) }
    var attempt by remember { mutableIntStateOf(0) }
    var asked by remember {
        val kept = JSONArray(app.kept.getString(ASKED, "[]"))
        mutableStateOf(List(kept.length(), kept::getString))
    }
    val focus = remember { FocusRequester() }
    val words = query.trim()

    fun remembers(next: List<String>) {
        asked = next
        app.kept.edit { putString(ASKED, JSONArray(next).toString()) }
    }

    /** Remembers what was searched for once it led somewhere. */
    fun keep() {
        if (words.isNotEmpty()) remembers((listOf(words) + asked.filter { !it.equals(words, ignoreCase = true) }).take(10))
    }

    // Asks the core, which waits for a pause in the typing by itself. The library's own songs are ranked at
    // once and each kind the service finds joins them as it lands.
    LaunchedEffect(app.session, attempt, words) {
        val slug = app.active?.slug ?: return@LaunchedEffect
        val ask = Ask(app.session, words)
        var last: SearchResults? = null
        val sink = object : SearchSink {
            override fun results(results: SearchResults) {
                last = results
                scope.launch {
                    if (searching && ask == Ask(app.session, query.trim())) {
                        answered = ask
                        load = Load.Loaded(results)
                    }
                }
            }
        }
        if (words.isEmpty()) {
            load = null
            searching = false
            attempt { app.core.search(slug, "", sink) }
            return@LaunchedEffect
        }
        if (load is Load.Loaded) {
            if (answered == ask && !searching) return@LaunchedEffect
            if (answered.session != ask.session) load = Load.Loading
        } else {
            load = Load.Loading
        }
        if (app.core.leadsElsewhere(slug, words)) {
            // A link may still be growing under the listener's fingers.
            delay(300)
            query = ""
            app.open(words)
            return@LaunchedEffect
        }
        searching = true
        val answer = loading { app.core.search(slug, words, sink) }
        searching = false
        answered = ask
        // Songs of the library may fit even when the service did not answer.
        val found = last?.takeIf { answer is Load.Loaded || !it.isEmpty }
        load = if (found != null) Load.Loaded(found) else answer as? Load.Failed ?: load
    }
    LaunchedEffect(app.session, app.downloads.returns) {
        val slug = app.active?.slug ?: return@LaunchedEffect
        val session = app.session
        if (genres.first == session && genres.second.isNotEmpty()) return@LaunchedEffect
        genres = session to attempt { app.core.genres(slug) }.orEmpty()
    }
    val ascents = app.shell.ascents[TabID.Search] ?: 0
    LaunchedEffect(ascents) { if (ascents > 0) focus.requestFocus() }

    // Going back takes away what is typed before it leaves the tab.
    val way = remember { BackWay() }
    PageBack(query.isNotEmpty(), way) { query = "" }

    TabFrame(
        way = way,
        bar = {
            SearchField(
                query, { query = it }, stringResource(R.string.search_placeholder),
                Modifier.statusBarsPadding().padding(horizontal = Theme.gutter, vertical = 8.dp), focus, onSearch = ::keep,
                lead = if (query.isEmpty()) DefaultLead else ({ BackButton { query = "" } }),
                end = { if (query.isEmpty()) AccountButton() },
                way = way,
            )
        },
    ) {
        val now = load
        if (now != null) {
            load(now, retry = { attempt += 1 }, waiting = { SearchGhosts() }) { found -> results(found, searching, ::keep) }
        } else {
            earlier(asked, { query = it }, { gone -> remembers(asked.filter { it != gone }) }) { remembers(emptyList()) }
            val waits = genres.first != app.session
            if (waits || genres.second.isNotEmpty()) {
                item(key = "browse") { SectionHead(stringResource(R.string.search_browse), Modifier.padding(top = if (asked.isEmpty()) 0.dp else 28.dp, bottom = 12.dp)) }
                load(if (waits) Load.Loading else Load.Loaded(genres.second), waiting = { GhostTiles(GenreHeight) }) { genreGrid(it) }
            }
        }
    }
}

/** What was searched for before, a tap away from being searched again. */
private fun LazyListScope.earlier(asked: List<String>, pick: (String) -> Unit, forget: (String) -> Unit, clear: () -> Unit) {
    if (asked.isEmpty()) return
    item(key = "earlier") {
        SectionHead(stringResource(R.string.search_recent), Modifier.padding(bottom = 3.dp)) {
            TextButton(clear) { Text(stringResource(R.string.common_clear)) }
        }
    }
    items(asked, key = { "asked-$it" }) { text ->
        Row(
            Modifier.animateItem().fillMaxWidth().rowPressable { pick(text) }.heightIn(min = 56.dp).padding(start = Theme.inset, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(R.drawable.ic_rotate_ccw_clock, 24.dp, Theme.muted)
            Line(text, Type.bodyLarge, Theme.body, Modifier.weight(1f))
            RoundButton(R.drawable.ic_x, stringResource(R.string.search_forget), tint = Theme.muted, glyph = 20.dp) { forget(text) }
        }
    }
}

private fun LazyListScope.results(found: SearchResults, searching: Boolean, keep: () -> Unit) {
    if (found.isEmpty) {
        item(key = "none") { if (searching) Ghosts { SearchGhosts() } else Notice(R.drawable.ic_search, stringResource(R.string.library_no_matches), Modifier.padding(top = 70.dp)) }
        return
    }
    val rest = found.rest
    val here = listOf(rest.tracks, rest.artists, rest.albums, rest.playlists).map { it.isNotEmpty() }
    // While the kinds land one by one only those with nothing missing above them show.
    val ready = if (searching) here.indexOf(false).let { if (it < 0) here.size else it } else here.size
    val gap = Modifier.padding(bottom = 28.dp)
    found.best?.let { best ->
        item(key = "best") {
            Column(gap, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHead(stringResource(R.string.search_best_match))
                BestMatch(best, keep)
            }
        }
    }
    if (here[0]) {
        item(key = "songs") {
            Column(gap, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                SectionHead(stringResource(R.string.nav_songs))
                Deck(rest.tracks) { _, track -> LooseRow(track, swipes = false) }
            }
        }
    }
    if (here[1] && ready > 1) item(key = "artists") { Box(gap) { ShelfView(stringResource(R.string.nav_artists), rest.artists.map(Item::Artist), faces = true) } }
    if (here[2] && ready > 2) item(key = "albums") { Box(gap) { ShelfView(stringResource(R.string.nav_albums), rest.albums.map(Item::Album)) } }
    if (here[3] && ready > 3) item(key = "playlists") { Box(gap) { ShelfView(stringResource(R.string.nav_playlists), rest.playlists.map(Item::Playlist)) } }
    if (ready < here.size) item(key = "more") { Ghosts { if (ready == 0) GhostDeck() else GhostShelf(faces = ready == 1, head = 90.dp) } }
}

@Composable
private fun SearchGhosts() {
    Column(verticalArrangement = Arrangement.spacedBy(28.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostHead()
            Box(Modifier.padding(horizontal = Theme.gutter).fillMaxWidth().height(96.dp).background(Theme.mist, RoundedCornerShape((Radius.THUMB + 10).dp)))
        }
        GhostDeck()
    }
}

/** What fits the search best, larger than the rows under it. A song goes on with songs like it. */
@Composable
private fun BestMatch(item: Item, keep: () -> Unit) {
    val player = LocalApp.current.player
    when (item) {
        is Item.Track -> {
            val track = item.track
            var menu by remember { mutableStateOf(false) }
            val play = {
                keep()
                player.tap(track)
            }
            Touchable(Modifier.alpha(if (track.playable) 1f else 0.4f), track.playable, { menu = true }, play) { BestCard(item, current = player.plays(track)) }
            TrackSheet(track, menu, { menu = false }) { TrackActions(track) }
        }
        is Item.Album, is Item.Playlist, is Item.Artist, is Item.Account -> item.route?.let { PageLink(it) { BestCard(item) } }
        is Item.Genre -> GenreTile(item.genre, Modifier.padding(horizontal = Theme.gutter))
        // No search finds a station.
        is Item.Station -> {}
    }
}

/** The outline of the card around the best match, whose corners follow those of the cover in it. */
private val BestShape = RoundedCornerShape((Radius.THUMB + 10).dp)

@Composable
private fun BestCard(item: Item, current: Boolean = false) {
    val face = item.face
    Row(
        Modifier.padding(horizontal = Theme.gutter).fillMaxWidth().answers(BestShape).background(Theme.surface).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayingVeil(current, face.round) {
            Cover(
                face.cover, Modifier.size(76.dp).zoomSource(Radius.THUMB, face.round), shape = if (face.round) CircleShape else Radius.thumb,
                icon = if (face.round) R.drawable.ic_user_round else R.drawable.ic_music,
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val tint = if (current) playingPalette.accent else Theme.title
            Text(face.title, style = Type.titleMedium, color = tint, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Line(item.line(), Type.bodyMedium, Theme.muted)
        }
    }
}
