package org.sonorahq.sonora.views.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.BrowseDetail
import org.sonorahq.sonora.core.BrowsePage
import org.sonorahq.sonora.core.BrowseSink
import org.sonorahq.sonora.core.Featured
import org.sonorahq.sonora.core.Genre
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.ReleaseFeed
import org.sonorahq.sonora.core.ReleaseFilter
import org.sonorahq.sonora.core.ReleasePeriod
import org.sonorahq.sonora.core.ReleaseStep
import org.sonorahq.sonora.look.GhostGrid
import org.sonorahq.sonora.look.GhostHead
import org.sonorahq.sonora.look.GhostShelf
import org.sonorahq.sonora.look.Ghosts
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.NoticeDrop
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.Waiting
import org.sonorahq.sonora.look.month
import org.sonorahq.sonora.look.translated
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.model.NewReleases
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.loading
import org.sonorahq.sonora.model.route
import org.sonorahq.sonora.model.song
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.views.parts.ActionMenu
import org.sonorahq.sonora.views.parts.GenreTile
import org.sonorahq.sonora.views.parts.ItemCard
import org.sonorahq.sonora.views.parts.Keeps
import org.sonorahq.sonora.views.parts.Line
import org.sonorahq.sonora.views.parts.LooseRow
import org.sonorahq.sonora.views.parts.MoreButton
import org.sonorahq.sonora.views.parts.OnReturn
import org.sonorahq.sonora.views.parts.PairRow
import org.sonorahq.sonora.views.parts.Pick
import org.sonorahq.sonora.views.parts.SectionHead
import org.sonorahq.sonora.views.parts.ShelfView
import org.sonorahq.sonora.views.parts.SubPage
import org.sonorahq.sonora.views.parts.albumGrid
import org.sonorahq.sonora.views.parts.load
import org.sonorahq.sonora.views.parts.rests

/** Genres two to a line. */
fun LazyListScope.genreGrid(genres: List<Genre>) = items(genres.chunked(2)) { pair ->
    PairRow(pair, 12.dp, 12.dp) { genre, modifier -> GenreTile(genre, modifier) }
}

/** Everything of a shelf at once: songs as rows, anything else two to a line. */
internal fun LazyListScope.itemGrid(items: List<Item>) {
    val tracks = items.mapNotNull(Item::song)
    val genres = items.mapNotNull { (it as? Item.Genre)?.genre }
    when (items.size) {
        genres.size -> genreGrid(genres)
        tracks.size -> items(tracks) { LooseRow(it) }
        else -> items(items.chunked(2)) { pair -> PairRow(pair) { item, modifier -> ItemCard(item, modifier) } }
    }
}

/** A page of shelves: a genre, what the editors picked, or one shelf of the home page in full. */
@Composable
fun BrowseView(route: Route.Browse) {
    val app = LocalApp.current
    val card = LocalCard.current
    val scope = rememberCoroutineScope()
    val whole = route.what is BrowsePage.Shelf

    /** The page as it was read a short while ago, which is there from the first frame. */
    val kept = remember { app.core.keptBrowse(route.provider, route.what) }
    var load by remember { mutableStateOf<Load<BrowseDetail>>(if (kept == null) Load.Loading else Load.Loaded(kept)) }

    /** Whether the whole page is in and not only its first shelves. */
    var done by remember { mutableStateOf(kept != null) }
    var attempt by remember { mutableIntStateOf(0) }
    val visits = card?.visits ?: 0
    LaunchedEffect(attempt, visits) {
        val bare = load.loaded?.let { it.featured.isEmpty() && it.shelves.isEmpty() } == true
        if (done && load is Load.Loaded && !bare) return@LaunchedEffect
        // A page that turned out empty is read anew as it is opened again.
        done = false
        if (load !is Load.Loaded || bare) load = Load.Loading
        val sink = object : BrowseSink {
            override fun page(page: BrowseDetail) {
                scope.launch {
                    card.rests()
                    if (!done) load = Load.Loaded(page)
                }
            }
        }
        val answer = loading { app.core.browse(route.provider, route.what, sink) }
        card.rests()
        done = answer is Load.Loaded || load is Load.Loaded
        if (answer is Load.Loaded || load !is Load.Loaded) load = answer
    }
    OnReturn(load) { attempt += 1 }
    val ghosts = @Composable {
        if (whole) GhostGrid() else Column(verticalArrangement = Arrangement.spacedBy(26.dp)) {
            GhostShelf()
            GhostShelf(head = 170.dp)
            GhostShelf(head = 110.dp)
        }
    }
    SubPage(translated(load.loaded?.name?.ifEmpty { null } ?: route.name)) {
        load(load, retry = { attempt += 1 }, waiting = ghosts) { detail ->
            if (detail.featured.isEmpty() && detail.shelves.isEmpty()) {
                item { if (done) Notice(R.drawable.ic_library_big, stringResource(R.string.genre_empty), Modifier.padding(top = NoticeDrop)) else Ghosts(content = ghosts) }
                return@load
            }
            shelves(detail, route.provider, tiles = whole)
            if (!done) item(key = "more") { Waiting() }
        }
    }
}

/** What a page of shelves shows: the cards it leads with, then one shelf under the other. With [tiles] all of every shelf is there rather than a row of it. */
fun LazyListScope.shelves(detail: BrowseDetail, provider: String, tiles: Boolean = false) {
    if (detail.featured.isNotEmpty()) item(key = "featured") { FeaturedRail(detail.featured) }
    for (shelf in detail.shelves) {
        if (tiles || detail.directory) {
            // The page is named after its one shelf already.
            if (detail.shelves.size > 1 && shelf.title.isNotEmpty()) item { SectionHead(translated(shelf.title), Modifier.padding(top = 14.dp, bottom = 12.dp)) }
            itemGrid(shelf.items)
        } else {
            item {
                val title = translated(shelf.title)
                Box(Modifier.padding(bottom = 26.dp)) { ShelfView(title, shelf.items, more = shelf.more?.route(provider, title)) }
            }
        }
    }
}

/** The cards a page leads with, larger than those of a shelf and with the editors' word over each. */
@Composable
private fun FeaturedRail(cards: List<Featured>) {
    Column(Modifier.padding(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHead(stringResource(R.string.genre_featured))
        LazyRow(contentPadding = PaddingValues(horizontal = Theme.gutter), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(cards) { card ->
                Column(Modifier.width(226.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Line(card.badge.ifEmpty { " " }, Type.bodyMedium, Theme.muted)
                    ItemCard(card.item)
                }
            }
        }
    }
}

/** What the artists the account follows brought out lately, by when it came out. */
@Composable
fun ReleasesPage(provider: String) {
    val app = LocalApp.current
    val card = LocalCard.current
    val scope = rememberCoroutineScope()
    val releases = remember { NewReleases(app.core, provider, scope) { card.rests() }.also(NewReleases::recall) }
    LaunchedEffect(releases, card?.visits) { releases.step(ReleaseStep.OPEN) }
    Keeps(releases.feed != null && releases.failed == null)
    OnReturn(releases.failed) { releases.ask(ReleaseStep.OPEN) }
    SubPage(stringResource(R.string.nav_releases), tool = { ReleaseFilterButton(releases) }) { releaseList(releases) }
}

/** Picks which kinds of releases show. */
@Composable
fun ReleaseFilterButton(releases: NewReleases) {
    var menu by remember { mutableStateOf(false) }
    Box {
        RoundButton(R.drawable.ic_funnel, stringResource(R.string.filter)) { menu = true }
        ActionMenu(menu, { menu = false }) {
            for ((title, filter) in Filters) Pick(stringResource(title), filter in releases.kinds) { releases.toggle(filter) }
        }
    }
}

/** The releases by when they came out, or why there are none. */
fun LazyListScope.releaseList(releases: NewReleases) {
    val now = releases.feed
    val fault = releases.failed
    val load = when {
        now != null && now.groups.isNotEmpty() -> Load.Loaded(now)
        releases.reads || now == null && fault == null -> Load.Loading
        else -> fault ?: Load.Loaded(now!!)
    }
    load(load, retry = { releases.ask(ReleaseStep.OPEN) }, waiting = { GhostReleases() }) { feed ->
        if (feed.groups.isEmpty()) {
            item(key = "none") { NoReleases(feed, releases) }
            return@load
        }
        for (group in feed.groups) {
            item(key = "period-${group.period}") { SectionHead(title(group.period), Modifier.padding(top = 12.dp, bottom = 12.dp)) }
            albumGrid(group.releases)
        }
        item(key = "end") { if (releases.reads) Waiting() else End(feed, releases::ask) }
    }
}

@Composable
private fun GhostReleases() {
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GhostHead()
        GhostGrid()
    }
}

/** Why nothing is in the list, with what helps where something does. */
@Composable
private fun NoReleases(feed: ReleaseFeed, releases: NewReleases) {
    val app = LocalApp.current
    val guest = !feed.supported && app.active?.authenticated == false
    val action = when {
        guest -> stringResource(R.string.settings_provider_sign_in) to { app.sheet = app.signInSheet(releases.provider) }
        feed.more -> stringResource(R.string.releases_load_more) to { releases.ask(ReleaseStep.OLDER) }
        else -> null
    }
    val words = when {
        guest -> R.string.releases_sign_in
        !feed.supported -> R.string.releases_unsupported
        feed.followed == 0u -> R.string.releases_no_artists
        feed.any -> R.string.releases_filtered
        else -> R.string.releases_empty
    }
    Notice(R.drawable.ic_disc_3, stringResource(words), Modifier.padding(top = NoticeDrop), action = action)
}

private val Filters: List<Pair<Int, ReleaseFilter>> = listOf(
    R.string.nav_albums to ReleaseFilter.ALBUMS,
    R.string.releases_filter_singles to ReleaseFilter.SINGLES,
    R.string.releases_filter_compilations to ReleaseFilter.COMPILATIONS,
    R.string.artist_appears_on to ReleaseFilter.APPEARS_ON,
)

/** What can be done at the end of the releases: read what did not come, or older ones. */
@Composable
private fun End(feed: ReleaseFeed, step: (ReleaseStep) -> Unit) {
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        if (feed.incomplete) {
            Text(stringResource(R.string.releases_incomplete), style = Type.bodyMedium, color = Theme.muted)
            MoreButton(stringResource(R.string.trouble_retry)) { step(ReleaseStep.RETRY) }
        }
        if (feed.more) MoreButton(stringResource(R.string.releases_load_more)) { step(ReleaseStep.OLDER) }
    }
}

@Composable
private fun title(period: ReleasePeriod): String = when (period) {
    ReleasePeriod.ThisWeek -> stringResource(R.string.releases_this_week)
    ReleasePeriod.LastWeek -> stringResource(R.string.releases_last_week)
    is ReleasePeriod.Month -> LocalDate.of(period.year.toInt(), period.month.toInt(), 1).month(LocalConfiguration.current.locales[0])
}
