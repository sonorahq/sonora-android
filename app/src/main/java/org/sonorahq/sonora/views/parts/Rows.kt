package org.sonorahq.sonora.views.parts

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Album
import org.sonorahq.sonora.core.DownloadState
import org.sonorahq.sonora.core.Genre
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.Playlist
import org.sonorahq.sonora.core.Station
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.ExplicitBadge
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.PlayingMark
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Touchable
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.answers
import org.sonorahq.sonora.look.clock
import org.sonorahq.sonora.look.rowPressable
import org.sonorahq.sonora.look.seconds
import org.sonorahq.sonora.look.tabular
import org.sonorahq.sonora.look.translated
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.detail
import org.sonorahq.sonora.model.face
import org.sonorahq.sonora.model.origin
import org.sonorahq.sonora.model.released
import org.sonorahq.sonora.model.route
import org.sonorahq.sonora.model.song
import org.sonorahq.sonora.model.songRoute
import org.sonorahq.sonora.shell.CardSource
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalSource

/** One line of text that fades out where it does not fit. */
@Composable
fun Line(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) =
    Text(text, modifier.fadesOut(text), color = color, style = style.oneLine, maxLines = 1, softWrap = false)

/** The title of a song whose [end], such as the version in brackets, is fainter than the rest. The end keeps its colour on the playing song too. */
@Composable
fun faintly(title: String, end: String): AnnotatedString {
    val faint = Theme.muted
    return remember(title, end, faint) {
        buildAnnotatedString {
            append(title)
            if (end.isNotEmpty() && title.endsWith(end)) addStyle(SpanStyle(color = faint), title.length - end.length, title.length)
        }
    }
}

/** Whose a playlist is, in the listener's words. */
@Composable
fun maker(playlist: Playlist): String = if (playlist.owned) stringResource(R.string.devices_jam_you) else playlist.owner

/** What an item is and who made it, for the line under its name. */
@Composable
fun Item.line(): String {
    val who = if (this is Item.Playlist) maker(playlist) else face.who
    return stringResource(face.kind) + if (who.isEmpty()) "" else " · $who"
}

/**
 * A link that opens a page from a cover, as a card or, with [row], as a row. Holding it opens the page's
 * menu.
 */
@Composable
fun PageLink(route: Route, modifier: Modifier = Modifier, row: Boolean = false, content: @Composable () -> Unit) {
    val app = LocalApp.current
    val source = remember { CardSource() }
    source.route = route
    var menu by remember { mutableStateOf(false) }
    val page = route.page
    val open = { app.shell.go(route, source) }
    val hold = if (page != null) ({ menu = true }) else null
    val body = @Composable { CompositionLocalProvider(LocalSource provides source) { content() } }
    if (row) Box(modifier.rowPressable(onLongClick = hold, onClick = open)) { body() } else Touchable(modifier, onLongClick = hold, onClick = open) { body() }
    if (page != null) PageSheet(page, menu, { menu = false })
}

/** The one shape every row with a cover has: the cover, two lines and whatever stands at the end. */
@Composable
fun RowBody(
    title: String,
    cover: String?,
    modifier: Modifier = Modifier,
    /** The end of [title] that is drawn fainter, as `Track.subtitle` names it. */
    subtitle: String = "",
    detail: String = "",
    @DrawableRes icon: Int = R.drawable.ic_music,
    round: Boolean = false,
    explicit: Boolean = false,
    liked: Boolean = false,
    downloaded: Boolean = false,
    /** Whether this is the playing song, whose cover dims under the mark of a playing one. */
    current: Boolean = false,
    gutter: Dp = Theme.gutter,
    end: @Composable () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = Theme.pitch).padding(horizontal = gutter),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayingVeil(current, round) {
            Cover(cover, Modifier.size(Theme.art).zoomSource(Radius.THUMB, round), shape = if (round) CircleShape else Radius.thumb, icon = icon)
        }
        Column(Modifier.weight(1f)) {
            TitleLine(title, subtitle, explicit, liked, downloaded, current)
            if (detail.isNotEmpty()) Line(detail, Type.bodyMedium, Theme.muted)
        }
        end()
    }
}

/**
 * The accent of the cover that all songs of a page share, which an album page sets. The playing song takes it until the
 * colours of its own cover are known, since numbered rows never load that one.
 */
val LocalPageAccent = compositionLocalOf<Color?> { null }

/** What the playing song is marked with. */
@Composable
private fun marked(): Color = LocalApp.current.player.marked?.on(Theme.dark)?.accent ?: LocalPageAccent.current ?: Theme.title

/** The first line of a song's row, with the marks that stand beside its name. */
@Composable
private fun TitleLine(title: String, subtitle: String, explicit: Boolean, liked: Boolean, downloaded: Boolean, current: Boolean) {
    val accent = marked()
    val name = faintly(title, subtitle)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            name, Modifier.weight(1f, fill = false).fadesOut(name),
            color = if (current) accent else Theme.title, style = Type.bodyLarge.oneLine, maxLines = 1, softWrap = false,
        )
        if (explicit) ExplicitBadge()
        if (liked) Mark(R.drawable.ic_heart_filled, stringResource(R.string.liked))
        if (downloaded) Mark(R.drawable.ic_circle_arrow_down, stringResource(R.string.filter_downloaded))
    }
}

@Composable
private fun Mark(@DrawableRes icon: Int, words: String) =
    Icon(icon, 11.dp, Theme.tone.copy(alpha = 0.42f), Modifier.clearAndSetSemantics { contentDescription = words })

/**
 * One song in a list. A tap plays it inside [queue], so the rest of the list follows. Without one the song goes on with
 * songs like it.
 * A swipe to the right puts it next in the queue, and one to the left likes it or takes the like away.
 */
@Composable
fun TrackRow(
    track: Track,
    queue: List<Track>?,
    index: Int,
    modifier: Modifier = Modifier,
    origin: Origin? = null,
    /** Its place on the album, for a row without a cover. */
    number: Int? = null,
    /** Hides the artist line on a page that is all one artist's. */
    showsArtist: Boolean = true,
    /** Off inside a deck, where a swipe turns the page. */
    swipes: Boolean = true,
    /** Draws the line over a numbered row, which the first row of a disc goes without. */
    ruled: Boolean = true,
    /** Takes this one play out of the listening history, for a row of it. */
    forget: (() -> Unit)? = null,
    /** Whether to show the liked mark beside the title. */
    showsLiked: Boolean = true,
    /** What stands behind the artists, as the service a song of another account is from. */
    aside: String? = null,
) {
    val app = LocalApp.current
    val player = app.player
    val current by remember(track) { derivedStateOf { player.plays(track) } }
    var menu by remember { mutableStateOf(false) }
    // The song's page grows out of the cover when the menu opens it.
    val source = remember { CardSource() }
    source.route = track.songRoute
    val downloaded = app.downloads.state(track) == DownloadState.DONE
    val liked = showsLiked && app.library.isLiked(track)
    RowSwipe(track, swipes, modifier.alpha(if (track.playable) 1f else 0.4f)) {
        Box(
            // A play that cannot be played from here can still leave the history.
            Modifier.rowPressable(enabled = track.playable || forget != null, onLongClick = { menu = true }) {
                when {
                    !track.playable -> menu = true
                    queue == null -> player.tap(track)
                    else -> player.tap(track, queue, index, origin)
                }
            },
        ) {
            if (number == null) {
                CompositionLocalProvider(LocalSource provides source) {
                    RowBody(
                        title = track.name, subtitle = track.subtitle, cover = track.cover,
                        detail = listOfNotNull(track.artists.takeIf { showsArtist && it.isNotEmpty() }, aside).joinToString(" · "),
                        explicit = track.explicit, liked = liked, downloaded = downloaded, current = current,
                    )
                }
            } else {
                NumberedBody(track, number, current, showsArtist, ruled, downloaded, liked)
            }
            TrackSheet(track, menu, { menu = false }) { TrackActions(track, origin, forget, source = source.takeIf { number == null }) }
        }
    }
}

/** A song that stands alone among other things, so it goes on with songs like it and not with the rows after it. */
@Composable
fun LooseRow(track: Track, swipes: Boolean = true) = TrackRow(track, queue = null, index = 0, swipes = swipes)

@Composable
private fun NumberedBody(track: Track, number: Int, current: Boolean, showsArtist: Boolean, ruled: Boolean, downloaded: Boolean, liked: Boolean) {
    val app = LocalApp.current
    val rule = Theme.hairline
    Row(
        Modifier.fillMaxWidth().height(if (showsArtist) Theme.pitch else 54.dp).padding(horizontal = Theme.gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(32.dp)) {
            if (current) {
                PlayingMark(app.player.isPlaying, 18.dp, marked())
            } else {
                Text("$number", style = Type.bodyMedium.tabular(), color = Theme.muted)
            }
        }
        Row(
            Modifier.weight(1f).fillMaxHeight().drawBehind {
                if (ruled) drawRect(rule, size = Size(size.width, 0.5.dp.toPx()))
            },
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                TitleLine(track.name, track.subtitle, track.explicit, liked, downloaded, current)
                if (showsArtist) Line(track.artists, Type.bodyMedium, Theme.muted)
            }
            if (track.durationMs > 0u) Text(clock(track.durationMs.seconds), style = Type.bodyMedium.tabular(), color = Theme.muted)
        }
    }
}

/** The heading of a part of a page, with something small at its end where there is any. */
@Composable
fun SectionHead(title: String, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(horizontal = Theme.gutter), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = Type.titleLarge, color = Theme.title, maxLines = 2)
        end()
    }
}

/** The heading of a shelf, which opens the page with the rest of it where there is one. */
@Composable
fun ShelfHead(title: String, more: Route?) {
    if (more == null) return SectionHead(title)
    val app = LocalApp.current
    Row(
        Modifier.fillMaxWidth().rowPressable { app.shell.go(more) }.heightIn(min = 48.dp).padding(horizontal = Theme.gutter),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = Type.titleLarge, color = Theme.title, maxLines = 2)
        Icon(R.drawable.ic_arrow_right, 24.dp, Theme.muted)
    }
}

/** A cover with two lines under it, for a shelf or a grid. */
@Composable
fun Card(title: String, detail: String, cover: String?, round: Boolean = false, current: Boolean = false, explicit: Boolean = false) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Cover(
            cover, Modifier.fillMaxWidth().zoomSource(Radius.CARD, round).answers(if (round) CircleShape else Radius.card),
            shape = if (round) CircleShape else Radius.card,
            icon = if (round) R.drawable.ic_user_round else R.drawable.ic_music,
        )
        if (round) {
            Text(title, style = Type.bodyMedium, color = Theme.body, textAlign = TextAlign.Center, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis)
        } else {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Line(title, Type.titleSmall, if (current) marked() else Theme.title, Modifier.weight(1f, fill = false))
                    if (explicit) ExplicitBadge()
                }
                if (detail.isNotEmpty()) Line(detail, Type.bodyMedium, Theme.muted)
            }
        }
    }
}

/**
 * One card of a shelf, whatever it holds. A song plays and goes on with songs like it, and anything else opens its page.
 * With [versions] an album is a version of another, which its year and the explicit mark tell apart.
 */
@Composable
fun ItemCard(item: Item, modifier: Modifier = Modifier, credits: Boolean = true, versions: Boolean = false) {
    when (item) {
        is Item.Album -> PageLink(item.album.route, modifier) {
            val album = item.album
            Card(album.name, if (versions) album.released else if (credits) album.detail else "", album.cover, explicit = versions && album.explicit)
        }
        is Item.Playlist -> PageLink(item.playlist.route, modifier) { Card(item.playlist.name, maker(item.playlist), item.playlist.cover) }
        is Item.Artist -> PageLink(item.artist.route, modifier) { Card(item.artist.name, "", item.artist.cover, round = true) }
        is Item.Track -> SongCard(item.track, modifier)
        is Item.Station -> StationButton(item.station, modifier, row = false) {
            Card(item.station.name, stringResource(R.string.kind_provider_station), item.station.cover)
        }
        is Item.Genre -> GenreTile(item.genre, modifier)
        is Item.Account -> PageLink(item.account.route, modifier) { Card(item.account.name, "", item.account.cover, round = true) }
    }
}

@Composable
private fun SongCard(track: Track, modifier: Modifier) {
    val player = LocalApp.current.player
    var menu by remember { mutableStateOf(false) }
    Touchable(modifier, onLongClick = { menu = true }, onClick = { player.tap(track) }) {
        Card(track.name, track.artists, track.cover, current = player.plays(track))
    }
    TrackSheet(track, menu, { menu = false })
}

/**
 * Starts a station, or holds it and goes on while it is what plays. It stays dimmed like under a finger
 * while its songs are read.
 */
@Composable
private fun StationButton(station: Station, modifier: Modifier, row: Boolean, content: @Composable () -> Unit) {
    val player = LocalApp.current.player
    val origin = station.origin
    val tap = { if (player.plays(origin)) player.toggle() else player.radio(origin, station.provider) }
    val dimmed = modifier.alpha(if (player.opening == origin) 0.6f else 1f)
    if (row) Box(dimmed.rowPressable(onClick = tap)) { content() } else Touchable(dimmed, onClick = tap) { content() }
}

/** One row of a list that mixes songs with pages, as Quick picks does. */
@Composable
fun ItemRow(item: Item) {
    val body = @Composable {
        val face = item.face
        RowBody(face.title, face.cover, detail = item.line(), icon = if (face.round) R.drawable.ic_user_round else R.drawable.ic_music, round = face.round)
    }
    when (item) {
        is Item.Track -> LooseRow(item.track, swipes = false)
        is Item.Album, is Item.Playlist, is Item.Artist, is Item.Account -> item.route?.let { PageLink(it, row = true, content = body) }
        is Item.Station -> StationButton(item.station, Modifier, row = true, content = body)
        is Item.Genre -> GenreTile(item.genre, Modifier.padding(horizontal = Theme.gutter))
    }
}

/** How many rows stand in one column of a [Deck], and how much of the next column shows with the gutter before it. */
private const val DECK_ROWS = 5
private val DeckPeek = 60.dp

/** Rows in columns of five that turn sideways a column at a time, with the edge of the next one in sight. */
@Composable
fun <T> Deck(items: List<T>, row: @Composable (Int, T) -> Unit) {
    val columns = remember(items) { items.withIndex().chunked(DECK_ROWS) }
    val several = columns.size > 1
    val peek = if (several) DeckPeek else 0.dp
    val width = LocalConfiguration.current.screenWidthDp.dp - peek
    val state = rememberLazyListState()
    LazyRow(
        state = state,
        flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Start),
        // Lets the last column come to the same edge as the others.
        contentPadding = PaddingValues(end = peek),
        modifier = Modifier.height(Theme.pitch * min(items.size, DECK_ROWS)),
    ) {
        items(columns) { column ->
            // A row brings a gutter for both of its ends and only the first one counts here.
            Column(Modifier.width(width)) { for ((index, item) in column) row(index, item) }
        }
    }
}

/** A titled row of cards that scrolls sideways. [faces] draws the artists as small round pictures, and [versions] tells the albums apart that are one. */
@Composable
fun ShelfView(title: String, items: List<Item>, faces: Boolean = false, credits: Boolean = true, versions: Boolean = false, more: Route? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(if (more == null) 12.dp else 4.dp)) {
        ShelfHead(title, more)
        LazyRow(
            contentPadding = PaddingValues(horizontal = Theme.gutter),
            horizontalArrangement = Arrangement.spacedBy(if (faces) 20.dp else 14.dp),
        ) {
            items(items) { ItemCard(it, Modifier.width(if (faces) Theme.face else Theme.cardWidth), credits, versions) }
        }
    }
}

/** One line of a grid of cards two to a line. */
@Composable
fun <T> PairRow(pair: List<T>, gap: Dp = 14.dp, below: Dp = 18.dp, card: @Composable (T, Modifier) -> Unit) {
    Row(Modifier.padding(horizontal = Theme.gutter).padding(bottom = below), horizontalArrangement = Arrangement.spacedBy(gap)) {
        for (one in pair) card(one, Modifier.weight(1f))
        if (pair.size == 1) Spacer(Modifier.weight(1f))
    }
}

/** Two albums side by side, as a line of a grid. */
@Composable
fun AlbumPair(pair: List<Album>, detail: @Composable (Album) -> String = { it.detail }) =
    PairRow(pair) { album, modifier -> PageLink(album.route, modifier) { Card(album.name, detail(album), album.cover) } }

/** A row like that of a song, with an icon where the cover would be. */
@Composable
fun TileRow(
    @DrawableRes icon: Int,
    title: String,
    modifier: Modifier = Modifier,
    detail: String = "",
    gutter: Dp = Theme.gutter,
    tile: Color = Theme.surface,
    tint: Color = Theme.body,
    end: @Composable () -> Unit = {},
    onClick: () -> Unit,
) {
    Row(
        modifier.fillMaxWidth().rowPressable(onClick = onClick).height(Theme.pitch).padding(horizontal = gutter),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(Theme.art).background(tile, Radius.thumb), contentAlignment = Alignment.Center) { Icon(icon, 21.dp, tint) }
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.bodyLarge, color = Theme.title)
            if (detail.isNotEmpty()) Text(detail, style = Type.bodyMedium, color = Theme.muted)
        }
        end()
    }
}

/** The rows of a list that stand together under one heading. [title] is null in a list without headings. */
class HeadedRows<T>(val title: String?, val rows: List<IndexedValue<T>>)

/**
 * Splits rows wherever the heading changes. [headings] names one for every row, or is empty for a list that
 * has none and stays in one piece. Every row keeps its place in the whole list.
 */
fun <T> List<T>.headed(headings: List<String>): List<HeadedRows<T>> {
    val all = withIndex().toList()
    if (isEmpty() || headings.size != size) return listOf(HeadedRows(null, all))
    val starts = indices.filter { it == 0 || headings[it] != headings[it - 1] }
    return starts.mapIndexed { index, start -> HeadedRows(headings[start], all.subList(start, starts.getOrElse(index + 1) { size })) }
}

/** The heading of a group of rows, of which the [first] has the title of the page over it. */
fun LazyListScope.groupHead(title: String?, first: Boolean) {
    if (title != null) item { SectionHead(translated(title), Modifier.padding(top = if (first) 0.dp else 24.dp, bottom = 7.dp)) }
}

/** Albums two to a line, under the headings they have. */
fun LazyListScope.albumGrid(albums: List<Album>, headings: List<String> = emptyList()) =
    albums.headed(headings).forEachIndexed { index, group ->
        groupHead(group.title, first = index == 0)
        items(group.rows.map { it.value }.chunked(2)) { AlbumPair(it) }
    }

/** Songs under the headings they have. A tap on one plays it among all of [tracks]. */
fun LazyListScope.songRows(tracks: List<Track>, headings: List<String>, origin: Origin, showsLiked: Boolean = true) =
    tracks.placed(Track::id).headed(headings).forEachIndexed { part, group ->
        groupHead(group.title, first = part == 0)
        items(group.rows, key = { it.value.id }) { (index, placed) ->
            TrackRow(placed.row, tracks, index, Modifier.animateItem(), origin = origin, showsLiked = showsLiked)
        }
    }

/** A row and what tells it from every other row of its list, also from another copy of itself. */
data class ListRow<T>(val id: String, val row: T)

/**
 * Gives every row an id that stays its own while the list around it changes. The number in front keeps a
 * server's id from being taken for that of a copy or for a part of the page such as "more".
 */
fun <T> List<T>.placed(id: (T) -> String): List<ListRow<T>> {
    val seen = HashMap<String, Int>()
    return map { row ->
        val own = id(row)
        val copy = seen[own] ?: 0
        seen[own] = copy + 1
        ListRow("$copy/$own", row)
    }
}
