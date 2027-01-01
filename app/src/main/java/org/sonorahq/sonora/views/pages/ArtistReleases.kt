package org.sonorahq.sonora.views.pages

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Album
import org.sonorahq.sonora.core.DiscographyKind
import org.sonorahq.sonora.core.DiscographyList
import org.sonorahq.sonora.core.ReleasePage
import org.sonorahq.sonora.look.Filling
import org.sonorahq.sonora.look.GhostCard
import org.sonorahq.sonora.look.GhostDeck
import org.sonorahq.sonora.look.GhostGrid
import org.sonorahq.sonora.look.GhostHead
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Waiting
import org.sonorahq.sonora.model.released
import org.sonorahq.sonora.model.route
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.views.parts.Card
import org.sonorahq.sonora.views.parts.MoreButton
import org.sonorahq.sonora.views.parts.PageLink
import org.sonorahq.sonora.views.parts.SectionHead
import org.sonorahq.sonora.views.parts.Segments

/** How many releases a list shows until all of it is asked for. */
private const val FEW = 8

/** The gap over each part of an artist's page. */
private val PartGap = 30.dp

/** Releases of an artist nobody found. */
val EmptyReleases = ReleasePage(albums = emptyList(), lists = emptyList(), settled = 0u, more = false)

/** The same releases with nothing left to wait for. */
val ReleasePage.ended: ReleasePage get() = copy(lists = lists.map { it.copy(whole = true) })

/** The list of an artist's releases that is picked, and whether all of it shows. */
class ReleaseChoice {
    var kind by mutableStateOf(DiscographyKind.ALL)
        private set
    var whole by mutableStateOf(false)

    fun pick(kind: DiscographyKind) {
        this.kind = kind
        whole = false
    }

    /** The picked list of [page], or its first one where the picked one has nothing. */
    fun list(page: ReleasePage?): DiscographyList? = page?.lists?.let { lists -> lists.firstOrNull { it.kind == kind } ?: lists.firstOrNull() }
}

/**
 * Asks for the first releases of the picked list through [readOn] until there are enough. One more than is shown tells
 * whether there is a rest to ask for.
 */
@Composable
fun FillReleases(page: ReleasePage?, choice: ReleaseChoice, readOn: suspend (DiscographyKind) -> Unit) {
    val list = choice.list(page)
    val shut = LocalCard.current?.shut == true
    val want = list?.takeIf { !shut && !it.whole && it.seats.size <= FEW }?.let { it.kind to it.seats.size }
    LaunchedEffect(want) { if (want != null) readOn(want.first) }
}

/**
 * An artist's releases in two columns, with the lists to pick from under the heading. The core says what each list
 * shows, and [page] is null until it does. What may still change has a ghost in its place, and [readOn] asks for more
 * of a list than the page has.
 */
fun LazyListScope.artistReleases(page: ReleasePage?, choice: ReleaseChoice, readOn: suspend (DiscographyKind) -> Unit) {
    if (page != null && page.lists.isEmpty()) return
    item(key = "releases") { Heading(page, choice) }
    val list = choice.list(page)
    val seats = list?.seats.orEmpty()
    val whole = list?.whole == true
    val albums = seats.take(if (choice.whole) seats.size else FEW).mapNotNull { page?.albums?.getOrNull(it.toInt()) }
    val places = albums.size + if (whole) 0 else maxOf(0, FEW - seats.size)
    items((places + 1) / 2, key = { "release-$it" }) { line ->
        Row(Modifier.padding(horizontal = Theme.gutter).padding(bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            for (place in line * 2..line * 2 + 1) {
                Box(Modifier.weight(1f)) { if (place < places) Place(place, albums.getOrNull(place)) }
            }
        }
    }
    if (seats.size > albums.size) {
        item(key = "all-releases") { MoreButton(stringResource(R.string.common_show_all)) { choice.whole = true } }
    } else if (list != null && !whole && seats.size > FEW) {
        // The list asks for more once its end comes in sight.
        item(key = "more-releases") {
            Waiting()
            LaunchedEffect(list.kind, seats.size) { readOn(list.kind) }
        }
    }
}

/** One place of the grid, in which the album fades in over the ghost. */
@Composable
private fun Place(index: Int, album: Album?) {
    if (index >= FEW && album != null) return Release(album)
    Filling(album == null, ghosts = { GhostCard(index) }) { if (album != null) key(album.id) { Release(album) } }
}

@Composable
private fun Release(album: Album) = PageLink(album.route) { Card(album.name, album.released, album.cover) }

/** The heading with the lists to pick from. While nobody knows which there are, ghosts keep their place. */
@Composable
private fun Heading(page: ReleasePage?, choice: ReleaseChoice) {
    val kinds = page?.lists.orEmpty().map(DiscographyList::kind)
    val several = page == null || kinds.size > 2
    Column(Modifier.padding(top = PartGap)) {
        SectionHead(stringResource(R.string.artist_releases), Modifier.padding(bottom = if (several) 4.dp else 14.dp))
        if (several) {
            Filling(page == null, Modifier.padding(bottom = 8.dp), ghosts = { GhostChips() }) {
                Segments(kinds.map { stringResource(it.title) }, maxOf(0, kinds.indexOf(choice.kind))) { choice.pick(kinds[it]) }
            }
        }
    }
}

@get:StringRes
private val DiscographyKind.title: Int
    get() = when (this) {
        DiscographyKind.ALL -> R.string.artist_filter_all
        DiscographyKind.SINGLES -> R.string.artist_filter_singles
        DiscographyKind.ALBUMS -> R.string.nav_albums
        DiscographyKind.EPS -> R.string.artist_filter_eps
    }

@Composable
private fun GhostChips() {
    Row(Modifier.height(48.dp).padding(horizontal = Theme.gutter), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        for (width in listOf(68.dp, 78.dp, 80.dp, 56.dp)) Box(Modifier.size(width, 32.dp).background(Theme.mist, CircleShape))
    }
}

/**
 * What stands in for an artist's page: the popular songs with their button, then the releases. [marked] is set where the
 * heading of the songs has something to tap beside it, which makes it higher.
 */
@Composable
fun GhostArtist(marked: Boolean) {
    Column {
        GhostDeck(detailed = false, leads = marked)
        Box(Modifier.padding(top = 14.dp).height(48.dp).align(Alignment.CenterHorizontally), contentAlignment = Alignment.Center) {
            Box(Modifier.size(96.dp, 40.dp).background(Theme.mist, CircleShape))
        }
        Spacer(Modifier.height(14.dp + PartGap))
        GhostHead()
        Box(Modifier.padding(top = 4.dp, bottom = 8.dp)) { GhostChips() }
        GhostGrid(lines = FEW / 2)
    }
}
