package org.sonorahq.sonora.views.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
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
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Album
import org.sonorahq.sonora.core.AlbumList
import org.sonorahq.sonora.core.Arrangement as Wanted
import org.sonorahq.sonora.core.BrowseDetail
import org.sonorahq.sonora.core.BrowsePage
import org.sonorahq.sonora.core.BrowseSink
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.Novelty
import org.sonorahq.sonora.core.ReleaseStep
import org.sonorahq.sonora.core.SortField
import org.sonorahq.sonora.core.Sorting
import org.sonorahq.sonora.look.Filling
import org.sonorahq.sonora.look.GhostGrid
import org.sonorahq.sonora.look.GhostHead
import org.sonorahq.sonora.look.GhostShelf
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.NoticeDrop
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.model.NewReleases
import org.sonorahq.sonora.model.OpenSieve
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.loading
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.parts.OnReturn
import org.sonorahq.sonora.views.parts.ShelfView
import org.sonorahq.sonora.views.parts.TabPage
import org.sonorahq.sonora.views.parts.albumGrid
import org.sonorahq.sonora.views.parts.load

/** How many albums of a server are shown. */
private const val MOST_ALBUMS = 100

/** How many new releases stand over the editors' picks. */
private const val MOST_RELEASES = 20

/** The albums of a server, the newest first. */
private val Newest = Wanted(Sorting(SortField.YEAR, true), OpenSieve, 0u)

/** What a service has of new music. */
private sealed interface Fresh {
    /** The picks of its editors, with the releases of the artists the listener follows over them. */
    data class Picks(val detail: BrowseDetail) : Fresh

    /** Those releases alone. */
    data object Releases : Fresh

    /** The newest albums of the listener's own server. */
    data class Library(val albums: AlbumList) : Fresh
}

/** Drops the first shelves of a page that comes whole. */
private object Unheard : BrowseSink {
    override fun page(page: BrowseDetail) = Unit
}

/** New music, made of what the service of the account on show has. [scope] runs what a tap on the page starts. */
@Composable
fun NewPage(scope: CoroutineScope) {
    val app = LocalApp.current
    val slug = app.active?.slug.orEmpty()
    var load by remember { mutableStateOf<Load<Fresh>>(Load.Loading) }

    /** The session the page is made for. */
    var shown by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    val releases = remember(app.session) { NewReleases(app.core, slug, scope) }

    suspend fun read() {
        val asked = app.active?.slug ?: return
        val session = app.session
        val answer = loading {
            when (app.core.novelty(asked)) {
                Novelty.PICKS -> Fresh.Picks(app.core.browse(asked, BrowsePage.Picks, Unheard))
                Novelty.RELEASES -> Fresh.Releases
                Novelty.LIBRARY -> Fresh.Library(app.core.libraryAlbums(asked, Newest))
            }
        }
        if (session != app.session || answer is Load.Failed && load is Load.Loaded) return
        load = answer
        if (answer is Load.Loaded) shown = session
    }

    LaunchedEffect(app.session, attempt) {
        if (shown == app.session) return@LaunchedEffect
        load = Load.Loading
        read()
    }

    /** Whether the account on show has releases to read. What another account left on the page says nothing about it. */
    fun feeds() = shown == app.session && load.loaded.let { it != null && it !is Fresh.Library }
    LaunchedEffect(releases, feeds()) { if (feeds() && releases.feed == null) releases.step(ReleaseStep.OPEN) }
    LaunchedEffect(app.catalogue.revisions[slug]) { if (shown == app.session && load.loaded is Fresh.Library) read() }
    OnReturn(load) { attempt += 1 }
    OnReturn(releases.failed) { releases.ask(ReleaseStep.OPEN) }

    TabPage(
        stringResource(R.string.nav_novelty),
        refresh = {
            read()
            if (feeds()) releases.step(ReleaseStep.OPEN)
        },
        tool = { if (load.loaded == Fresh.Releases && releases.feed?.supported == true) ReleaseFilterButton(releases) },
    ) {
        load(
            load, retry = { attempt += 1 },
            // A server has nothing but its own albums, under the year each came out in.
            waiting = { if (app.active?.catalog == true) GhostYears() else GhostPicks() },
        ) { fresh ->
            when (fresh) {
                is Fresh.Picks -> picks(fresh.detail, releases)
                Fresh.Releases -> releaseList(releases)
                is Fresh.Library -> library(fresh.albums)
            }
        }
    }
}

private fun LazyListScope.picks(detail: BrowseDetail, releases: NewReleases) {
    val newest = releases.feed?.groups.orEmpty().flatMap { it.releases }.take(MOST_RELEASES)
    if (newest.isNotEmpty() || releases.reads) {
        item(key = "releases") {
            Box(Modifier.padding(bottom = 26.dp)) {
                Filling(newest.isEmpty(), ghosts = { GhostShelf(head = 120.dp, leads = true) }) {
                    ShelfView(stringResource(R.string.nav_releases), newest.map(Item::Album), more = Route.Releases(releases.provider))
                }
            }
        }
    }
    shelves(detail, releases.provider)
}

@Composable
private fun GhostYears() {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        GhostHead(60.dp)
        GhostGrid()
    }
}

@Composable
private fun GhostPicks() {
    Column(verticalArrangement = Arrangement.spacedBy(26.dp)) {
        GhostShelf(head = 120.dp, leads = true)
        GhostShelf()
    }
}

private fun LazyListScope.library(albums: AlbumList) {
    if (albums.rows.isEmpty()) {
        item { Notice(R.drawable.ic_disc_3, stringResource(R.string.genre_empty), Modifier.padding(top = NoticeDrop)) }
    } else {
        albumGrid(albums.rows.take(MOST_ALBUMS), albums.headings.take(MOST_ALBUMS))
    }
}
