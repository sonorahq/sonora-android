package org.sonorahq.sonora.views.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.HomeFeed
import org.sonorahq.sonora.core.HomeSink
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.look.Filling
import org.sonorahq.sonora.look.GhostRows
import org.sonorahq.sonora.look.GhostShelf
import org.sonorahq.sonora.look.Ghosts
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.NoticeDrop
import org.sonorahq.sonora.look.translated
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.model.isPlayed
import org.sonorahq.sonora.model.loading
import org.sonorahq.sonora.model.records
import org.sonorahq.sonora.model.route
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.TabID
import org.sonorahq.sonora.views.parts.Deck
import org.sonorahq.sonora.views.parts.ItemRow
import org.sonorahq.sonora.views.parts.OnReturn
import org.sonorahq.sonora.views.parts.SectionHead
import org.sonorahq.sonora.views.parts.ShelfView
import org.sonorahq.sonora.views.parts.TabPage
import org.sonorahq.sonora.views.parts.load

/** Receives the home feed from the core's thread and hands each lot to the page on the main one. */
private class FeedSink(
    private val scope: CoroutineScope,
    private val deliver: (HomeFeed) -> Unit,
    private val settle: (HomeFeed) -> Unit,
) : HomeSink {
    /** The last lot that came to be shown at once. */
    @Volatile
    var last: HomeFeed? = null

    override fun feed(feed: HomeFeed) {
        last = feed
        scope.launch { deliver(feed) }
    }

    override fun settled(feed: HomeFeed) {
        scope.launch { settle(feed) }
    }
}

/** What the account played lately and what the service picks for it, then the service's shelves. */
@Composable
fun HomePage(scope: CoroutineScope) {
    val app = LocalApp.current
    val slug = app.active?.slug
    val session = app.session
    var load by remember { mutableStateOf<Load<HomeFeed>>(Load.Loading) }

    /** The session whose feed is on the page. */
    var shown by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }

    /** Counts the reads, so what an older one still brings is dropped. */
    var turn by remember { mutableIntStateOf(0) }

    /** The read whose service has answered, whose later finds are shown as they come. */
    var answered by remember { mutableIntStateOf(0) }

    /** The feed in the service's own order, which goes in place while nobody looks. */
    var settled by remember { mutableStateOf<HomeFeed?>(null) }

    /** Puts a feed on the page. Quick picks that are there already stay until the feed has its own. */
    fun show(feed: HomeFeed) {
        val before = load.loaded?.quickPicks.orEmpty()
        val next = if (feed.picking && before.isNotEmpty()) feed.copy(quickPicks = before, picking = false) else feed
        load = Load.Loaded(next)
        app.widgets.follow(next)
    }

    /**
     * Fills an empty page lot by lot. A page that is read again keeps what it shows until the service has
     * answered, so nothing on it jumps. What the core still finds after that is added to it.
     */
    suspend fun read() {
        val asked = app.active?.slug ?: return
        val mine = ++turn
        val reading = app.session
        settled = null
        val sink = FeedSink(
            scope,
            { feed -> if (mine == turn && reading == app.session && (shown != reading || answered == mine)) show(feed) },
            { feed -> if (mine == turn && reading == app.session) settled = feed },
        )
        val answer = loading { app.core.home(asked, sink) }
        if (mine != turn || reading != app.session) return
        answered = mine
        if (answer is Load.Failed) {
            if (load !is Load.Loaded) load = answer
            return
        }
        // A provider with no home feed sends nothing at all.
        show(sink.last ?: HomeFeed(emptyList(), picking = false, emptyList()))
        shown = reading
    }

    LaunchedEffect(session, attempt) {
        if (shown == session) return@LaunchedEffect
        load = Load.Loading
        read()
    }
    // Home is the first page there is, so it has the library filled for the whole app, and what a lost
    // network left out filled in.
    LaunchedEffect(session, app.downloads.returns) {
        val account = app.active?.takeIf { it.authenticated } ?: return@LaunchedEffect
        if (app.library.likes) app.library.read()
        app.catalogue.open(account.slug)
    }
    val seen = app.shell.tab == TabID.Home
    LaunchedEffect(seen) {
        val feed = settled
        if (!seen && feed != null) {
            settled = null
            show(feed)
        }
    }
    OnReturn(load) { attempt += 1 }

    // The page stands from the first frame on, so only a failure takes the place of all of it.
    val standing: Load<HomeFeed?> = if (load is Load.Loading) Load.Loaded(null) else load
    TabPage(stringResource(R.string.nav_home), refresh = ::read) {
        load(standing, retry = { attempt += 1 }, waiting = {}) { feed ->
            val picks = feed?.quickPicks.orEmpty()
            if (feed != null && picks.isEmpty() && !feed.picking && feed.shelves.isEmpty()) {
                item(key = "empty") { Notice(R.drawable.ic_house, stringResource(R.string.genre_empty), Modifier.padding(top = NoticeDrop)) }
            } else {
                if (feed == null || feed.picking || picks.isNotEmpty()) item(key = "picks") { QuickPicks(picks) }
                if (feed == null) item(key = "waiting") { Ghosts { GhostShelf(head = 150.dp, leads = true) } }
                itemsIndexed(feed?.shelves.orEmpty()) { _, shelf ->
                    val items = remember(shelf) { if (shelf.isPlayed) shelf.records else shelf.items }
                    val title = translated(shelf.title)
                    Box(Modifier.padding(bottom = 26.dp)) { ShelfView(title, items, more = shelf.more?.route(slug.orEmpty(), title)) }
                }
            }
        }
    }
}

/**
 * What the account played lately and what the service picks for it, five to a column. Without [items] they are still on
 * their way, and ghosts keep their place.
 */
@Composable
private fun QuickPicks(items: List<Item>) {
    Column(Modifier.padding(bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        SectionHead(stringResource(R.string.home_quick_picks))
        Filling(items.isEmpty(), ghosts = { GhostRows(count = 5) }) { if (items.isNotEmpty()) Deck(items) { _, item -> ItemRow(item) } }
    }
}
