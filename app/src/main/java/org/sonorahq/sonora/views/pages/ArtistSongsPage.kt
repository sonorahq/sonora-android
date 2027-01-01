package org.sonorahq.sonora.views.pages

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Arrangement
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.Sieve
import org.sonorahq.sonora.core.SongList
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.GhostRows
import org.sonorahq.sonora.look.GhostSongs
import org.sonorahq.sonora.look.Ghosts
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.NoticeDrop
import org.sonorahq.sonora.model.Arranging
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.model.OpenSieve
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.loading
import org.sonorahq.sonora.model.standsFor
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.views.parts.ArrangeButton
import org.sonorahq.sonora.views.parts.Broken
import org.sonorahq.sonora.views.parts.FailureNotice
import org.sonorahq.sonora.views.parts.Finding
import org.sonorahq.sonora.views.parts.Keeps
import org.sonorahq.sonora.views.parts.OnReturn
import org.sonorahq.sonora.views.parts.SubPage
import org.sonorahq.sonora.views.parts.filters
import org.sonorahq.sonora.views.parts.load
import org.sonorahq.sonora.views.parts.rests
import org.sonorahq.sonora.views.parts.songRows

/** The filter that leaves the liked songs of a list. */
private val OnlyFavorites = OpenSieve.copy(favorites = true)

/** Whether every song is read. */
private val Load<SongList>.whole: Boolean get() = loaded?.state?.loading == false

/** Every song of an artist, newest release first. The liked ones are there at once, all of them when they are read, and ghosts until then. */
@Composable
fun ArtistSongsPage(route: Route.ArtistSongs) {
    val app = LocalApp.current
    val card = LocalCard.current
    val scope = rememberCoroutineScope()
    val (provider, id) = route.provider to route.artist
    val name = "artist-songs/$provider/$id"
    val arranging = remember { Arranging(app.kept, "artist-songs", visit = if (route.favorites) OnlyFavorites else OpenSieve) }
    val finding = remember { Finding() }

    /** What the page had when it was last open, if it is in the order wanted now. */
    val last = remember { app.lastShown.value<Pair<Arrangement, SongList>>(name, app.session)?.takeIf { it.first.standsFor(arranging.wanted) }?.second }
    var load by remember { mutableStateOf(if (last == null) Load.Loading else Load.Loaded(last)) }
    var hits by remember { mutableStateOf<List<Int>?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var finishing by remember { mutableStateOf(false) }

    /** Why the rest of the songs did not come. */
    var broken by remember { mutableStateOf<Load.Failed?>(null) }

    /** The order and filters the songs on the page are in. */
    var made by remember { mutableStateOf(if (last == null) null else arranging.wanted) }

    val session = remember { app.session }

    suspend fun ask(wanted: Arrangement) = loading { app.core.artistSongs(provider, id, wanted) }

    fun show(answer: Load<SongList>, wanted: Arrangement) {
        load = answer
        made = wanted
        answer.loaded?.let { app.lastShown.keep(wanted to it, name, session) }
        if (answer.whole) broken = null
    }

    /** Reads the rest of the songs and shows them all. A filter that is set meanwhile does not stop it. */
    fun finish() {
        if (finishing) return
        finishing = true
        broken = null
        scope.launch {
            val read = loading { app.core.finishArtistSongs(provider, id) }
            var wanted: Arrangement
            var answer: Load<SongList>
            do {
                wanted = arranging.wanted
                answer = if (read is Load.Failed) read else ask(wanted)
            } while (wanted != arranging.wanted)
            if (answer.whole) {
                show(answer, wanted)
            } else {
                broken = answer as? Load.Failed ?: Load.Failed(null)
                attempt += 1
            }
            finishing = false
        }
    }

    // The page is opened again as it was asked for, whatever filters it was closed with.
    val visits = card?.visits ?: 0
    LaunchedEffect(visits) { if (visits > 0) arranging.revisit() }
    // Shows the songs as far as they are read, and again with every change of the library or of the order.
    val shut = card?.shut == true
    LaunchedEffect(app.catalogue.revisions[provider], arranging.wanted, attempt, shut) {
        if (shut) return@LaunchedEffect
        val wanted = arranging.wanted
        val answer = ask(wanted)
        card.rests()
        // The core lets go of the songs after a while. The page keeps its own until they are read again.
        val lost = load.whole && answer is Load.Loaded && !answer.whole && wanted == made
        when {
            lost && broken == null && !wanted.sieve.favorites -> finish()
            answer is Load.Loaded || load !is Load.Loaded -> show(answer, wanted)
        }
    }

    fun retry() {
        load = Load.Loading
        attempt += 1
    }

    // The liked songs are all there from the start, so only the other lists need the rest.
    val short = load is Load.Loaded && !load.whole && !arranging.sieve.favorites
    LaunchedEffect(short) { if (short && broken == null) finish() }
    OnReturn(load, ::retry)
    OnReturn(broken, ::finish)
    Keeps(load is Load.Loaded && broken == null)

    val songs = load.loaded
    LaunchedEffect(songs, finding.words) {
        val words = finding.words
        hits = if (words.isEmpty() || songs == null) null else withContext(Dispatchers.Default) { app.core.findSongs(provider, songs.rows.map(Track::id), words).map(UInt::toInt) }
    }

    val origin = Origin(OriginKind.ARTIST, id, route.name)
    val choices = load.loaded?.state?.takeIf { it.total > 0u || arranging.filters }?.choices
    val title = stringResource(if (arranging.sieve.favorites) R.string.library_liked_songs else R.string.nav_songs)
    // The core lists the songs only once it has read them all.
    val waits = short && broken == null && songs?.rows?.isEmpty() == true
    SubPage(title, under = route.name, finding = finding.takeIf { choices != null }, tool = { if (choices != null) ArrangeButton(arranging, choices) }) {
        load(if (waits) Load.Loading else load, ::retry, waiting = { GhostSongs() }) { found ->
            val rows = found.rows.at(hits)
            if (rows.isNotEmpty() && hits == null) item(key = "play") { PlayHead(rows, origin, listed = true) }
            songRows(rows, found.headings.at(hits), origin, showsLiked = !arranging.sieve.favorites)
            if (rows.isEmpty() && hits != null) {
                item(key = "none") { Notice(R.drawable.ic_search, stringResource(R.string.library_no_matches), Modifier.padding(top = NoticeDrop)) }
            } else {
                end(found, arranging.sieve, broken.takeIf { short }, short, ::finish)
            }
        }
    }
}

/**
 * What stands under the songs: ghosts while they are read, why they did not come, or a word about a list
 * without any.
 */
private fun LazyListScope.end(songs: SongList, sieve: Sieve, broken: Load.Failed?, short: Boolean, retry: () -> Unit) {
    val empty = songs.rows.isEmpty()
    when {
        broken != null && empty -> item(key = "failed") { FailureNotice(broken, Modifier.padding(top = NoticeDrop), retry = retry) }
        broken != null -> item(key = "broken") { Broken(retry) }
        short -> item(key = "more") { Ghosts { GhostRows() } }
        empty -> item(key = "empty") {
            val (icon, words) = when {
                sieve == OnlyFavorites -> R.drawable.ic_heart to R.string.library_no_songs
                songs.state.total == 0u -> R.drawable.ic_music to R.string.library_no_catalog_songs
                else -> R.drawable.ic_search to R.string.library_no_matches
            }
            Notice(icon, stringResource(words), Modifier.padding(top = NoticeDrop))
        }
    }
}
