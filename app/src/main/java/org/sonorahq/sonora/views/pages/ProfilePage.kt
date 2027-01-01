package org.sonorahq.sonora.views.pages

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.AccountCard
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.ItemKind
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.PeoplePage
import org.sonorahq.sonora.core.ProfileCircle
import org.sonorahq.sonora.core.ProfileDetail
import org.sonorahq.sonora.core.Shelf
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.GhostGrid
import org.sonorahq.sonora.look.GhostRows
import org.sonorahq.sonora.look.GhostShelf
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Ghosted
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.NoticeDrop
import org.sonorahq.sonora.look.Palette
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.Waiting
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.quantity
import org.sonorahq.sonora.look.tabular
import org.sonorahq.sonora.look.translated
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.model.PageRef
import org.sonorahq.sonora.model.ProfileModel
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.attempt
import org.sonorahq.sonora.model.face
import org.sonorahq.sonora.model.key
import org.sonorahq.sonora.model.loading
import org.sonorahq.sonora.model.route
import org.sonorahq.sonora.model.song
import org.sonorahq.sonora.model.title
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.views.parts.Action
import org.sonorahq.sonora.views.parts.ActionHead
import org.sonorahq.sonora.views.parts.ActionSheet
import org.sonorahq.sonora.views.parts.Deck
import org.sonorahq.sonora.views.parts.DetailPage
import org.sonorahq.sonora.views.parts.OnReturn
import org.sonorahq.sonora.views.parts.PageLink
import org.sonorahq.sonora.views.parts.PageMenu
import org.sonorahq.sonora.views.parts.RowBody
import org.sonorahq.sonora.views.parts.Segments
import org.sonorahq.sonora.views.parts.SectionHead
import org.sonorahq.sonora.views.parts.ShelfHead
import org.sonorahq.sonora.views.parts.ShelfView
import org.sonorahq.sonora.views.parts.SubPage
import org.sonorahq.sonora.views.parts.Tall
import org.sonorahq.sonora.views.parts.TrackRow
import org.sonorahq.sonora.views.parts.Unfolding
import org.sonorahq.sonora.views.parts.load
import org.sonorahq.sonora.views.parts.placed
import org.sonorahq.sonora.views.parts.quietButton
import org.sonorahq.sonora.views.parts.rememberArrived
import org.sonorahq.sonora.views.parts.rests
import org.sonorahq.sonora.views.parts.settles

/** The most shelves that show all they hold at once, as the desktop does with a sparse page. */
private const val SPARSE = 2

/** How many cards a shelf holds before its heading opens a page of them. */
private const val LONG = 8

/** Its songs, or null for a shelf that holds anything else. */
private val Shelf.tracks: List<Track>? get() = items.mapNotNull(Item::song).takeIf { it.size == items.size }

/** Whether its card is a face. */
private val Item.isFace: Boolean get() = this is Item.Artist || this is Item.Account

/** Reads a profile when its page opens, when a network is back and when the listener followed somebody elsewhere. The answer asks for it again. */
@Composable
private fun rememberProfile(provider: String, id: String): Pair<ProfileModel, () -> Unit> {
    val app = LocalApp.current
    val card = LocalCard.current
    val profile = remember(app.session) { ProfileModel(provider, id, app) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(profile, attempt, card?.visits) { profile.read { card.settles() } }
    val follows = app.catalogue.revisions[provider]
    LaunchedEffect(follows) { profile.follow() }
    OnReturn(profile.load) { attempt += 1 }
    return profile to { attempt += 1 }
}

/** The page of an account, the listener's own or anyone else's: who it is, what it wrote about itself and what it shows to everyone. */
@Composable
fun ProfilePage(route: Route.ProfilePage) {
    val app = LocalApp.current
    val (profile, retry) = rememberProfile(route.provider, route.id)
    val account = profile.detail?.account
    val name = account?.name ?: route.name
    val cover = account?.cover ?: route.cover
    val arrived = rememberArrived()
    val url = profile.detail?.url
    val acts = profile.followed != null || profile.artist != null || url != null
    DetailPage(
        // The same frame an artist has: a round picture and the larger title.
        PageRef(ItemKind.ARTIST, route.provider, route.id, name, cover), name, cover, route.cover, emptyList(), Origin(OriginKind.ARTIST, route.id, name),
        banner = profile.detail?.banner, buttons = { palette -> ProfileButtons(profile, palette) }, plays = false,
        menu = if (!acts) PageMenu.None else PageMenu.Own { open, close ->
            ActionSheet(open, close, { ActionHead(name, stringResource(R.string.user_eyebrow), cover, round = true, icon = R.drawable.ic_user_round) }) {
                profile.followed?.let { on ->
                    Action(if (on) R.drawable.ic_x else R.drawable.ic_plus, stringResource(if (on) R.string.unfollow else R.string.user_follow)) { profile.toggleFollow() }
                }
                profile.artist?.let { artist -> Action(R.drawable.ic_guitar, stringResource(R.string.menu_go_to_artist)) { app.shell.go(artist) } }
                if (url != null) Action(R.drawable.ic_share_2, stringResource(R.string.share)) { app.send(url) }
            }
        },
        byline = { ProfileFacts(profile) },
    ) {
        val load = if (arrived) profile.load else if (profile.load is Load.Failed) profile.load else Load.Loading
        load(load, retry, waiting = { ProfileGhosts() }) { detail -> profile(detail) }
    }
}

@Composable
private fun ProfileGhosts() = Column(verticalArrangement = Arrangement.spacedBy(30.dp)) {
    GhostShelf()
    GhostShelf(head = 170.dp)
}

/** What stands under the head of an account's page. */
private fun LazyListScope.profile(detail: ProfileDetail) {
    val about = detail.about?.takeIf(String::isNotEmpty)
    if (about != null) item(key = "about") { Unfolding(about, Modifier.padding(horizontal = Theme.gutter).padding(bottom = 30.dp)) }
    if (detail.shelves.isEmpty()) {
        item(key = "empty") { Notice(R.drawable.ic_user_round, stringResource(if (detail.own) R.string.user_empty_own else R.string.user_empty), Modifier.padding(top = 40.dp)) }
    }
    detail.shelves.forEachIndexed { index, shelf -> shelf(index, shelf, detail.account, whole = detail.shelves.size <= SPARSE) }
}

/** One shelf of an account: songs as rows, anything else as cards. All of it is there where the page has room for the [whole]. */
private fun LazyListScope.shelf(index: Int, shelf: Shelf, account: AccountCard, whole: Boolean) {
    val more = if (shelf.items.size > LONG) Route.ProfileShelf(account.provider, account.id, shelf.title, account.name) else null
    val tracks = shelf.tracks
    val key = "shelf-$index"
    when {
        tracks != null -> item(key = key) {
            Column(Modifier.padding(bottom = 30.dp), Arrangement.spacedBy(if (more == null) 7.dp else 0.dp)) {
                ShelfHead(translated(shelf.title), more)
                Deck(tracks) { index, track -> TrackRow(track, tracks, index, swipes = false) }
            }
        }
        whole -> {
            item(key = key) { SectionHead(translated(shelf.title), Modifier.padding(bottom = 12.dp)) }
            itemGrid(shelf.items)
            item { Box(Modifier.height(12.dp)) }
        }
        else -> item(key = key) { Box(Modifier.padding(bottom = 30.dp)) { ShelfView(translated(shelf.title), shelf.items, faces = shelf.items.all { it.isFace }, more = more) } }
    }
}

/**
 * The line under an account's name: how many follow it and how many it follows, which open the lists of them, and its
 * handle. The handle goes first where the line is short.
 */
@Composable
private fun ProfileFacts(profile: ProfileModel) {
    val detail = profile.detail
    Ghosted(detail == null && profile.load !is Load.Failed, Type.bodyMedium, 170.dp, Modifier.padding(top = 2.dp), Alignment.Center) {
        val counts = ProfileCircle.entries.mapNotNull { circle ->
            val count = if (circle == ProfileCircle.FOLLOWERS) detail?.followers else detail?.following
            count?.let { circle to it }
        }
        Layout(content = {
            counts.forEachIndexed { index, (circle, count) ->
                if (index > 0) Quiet("·")
                PeopleCount(profile, circle, count)
            }
            detail?.handle?.let { Quiet(if (counts.isEmpty()) "@$it" else "·  @$it") }
        }) { parts, room ->
            val placed = parts.map { it.measure(Constraints()) }.toMutableList()
            if (counts.isNotEmpty() && placed.size > counts.size * 2 - 1 && placed.sumOf { it.width } > room.maxWidth) placed.removeAt(placed.lastIndex)
            val height = FactsHeight.roundToPx().coerceAtLeast(placed.maxOfOrNull { it.height } ?: 0)
            layout(placed.sumOf { it.width }.coerceAtMost(room.maxWidth), height) {
                var x = 0
                for (part in placed) {
                    part.placeRelative(x, (height - part.height) / 2)
                    x += part.width
                }
            }
        }
    }
}

/** The height of that line, which is there before anybody knows what it says. */
private val FactsHeight = 32.dp

@Composable
private fun Quiet(words: String) = Text(words, style = Type.bodyMedium, color = Theme.muted, maxLines = 1)

/** How many people stand on one side of an account, as a link to the list of them where there is one. */
@Composable
private fun PeopleCount(profile: ProfileModel, circle: ProfileCircle, count: ULong) {
    val shell = LocalApp.current.shell
    val whole = NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0]).format(count.toLong())
    val words = pluralStringResource(if (circle == ProfileCircle.FOLLOWERS) R.plurals.user_followers else R.plurals.user_following, count.quantity, whole)
    val detail = profile.detail
    val room = Modifier.heightIn(min = 32.dp).padding(horizontal = 8.dp).wrapContentHeight()
    // A list of nobody is no page worth opening.
    if (detail?.listed == true && count > 0u) {
        val route = Route.People(profile.provider, profile.id, circle, detail.account.name)
        Text(words, Modifier.pressable(0.97f, shape = CircleShape) { shell.go(route) }.then(room), style = Type.titleSmall.tabular(), color = Theme.body)
    } else {
        Text(words, room, style = Type.bodyMedium.tabular(), color = Theme.muted)
    }
}

/** What the page of an account has in the place of Play: the way to follow it, and to the artist it also is. */
@Composable
private fun ProfileButtons(profile: ProfileModel, palette: Palette) {
    val shell = LocalApp.current.shell
    val view = LocalView.current
    val followed = profile.followed
    val size = Modifier.height(Tall).widthIn(min = 152.dp)
    if (followed != null) {
        val colours = if (followed) ButtonDefaults.buttonColors(Theme.fill, Theme.title) else ButtonDefaults.buttonColors(palette.accent, palette.ink)
        Button(
            {
                Haptic.tap(view)
                profile.toggleFollow()
            },
            size.semantics { selected = followed }, colors = colours,
        ) {
            Icon(if (followed) R.drawable.ic_check else R.drawable.ic_plus, 20.dp, if (followed) Theme.title else palette.ink)
            Text(stringResource(if (followed) R.string.user_followed else R.string.user_follow), Modifier.padding(start = 8.dp), style = Type.titleMedium)
        }
    } else if (profile.mayFollow) {
        Box(size.background(Theme.mist, CircleShape))
    }
    profile.artist?.let { artist ->
        val words = stringResource(R.string.menu_go_to_artist)
        FilledTonalIconButton(
            { shell.go(artist) }, Modifier.size(Tall).semantics { contentDescription = words }, colors = quietButton(),
        ) { Icon(R.drawable.ic_guitar, 20.dp, Theme.title) }
    }
}

/** A shelf of an account in full. */
@Composable
fun ProfileShelfPage(route: Route.ProfileShelf) {
    val (profile, retry) = rememberProfile(route.provider, route.id)
    val arrived = rememberArrived()
    SubPage(translated(route.shelf), route.name) {
        load(if (arrived || profile.load is Load.Failed) profile.load else Load.Loading, retry, waiting = { GhostGrid() }) { detail ->
            val shelf = detail.shelves.firstOrNull { it.title == route.shelf }
            val tracks = shelf?.tracks
            when {
                shelf == null -> item(key = "gone") { Notice(R.drawable.ic_user_round, stringResource(R.string.genre_empty), Modifier.padding(top = NoticeDrop)) }
                tracks != null -> itemsIndexed(tracks.placed(Track::id), key = { _, placed -> placed.id }) { index, placed -> TrackRow(placed.row, tracks, index) }
                else -> itemGrid(shelf.items)
            }
        }
    }
}

/** The people on one side of an account as far as they are read. [known] counts how many the core has handed over, which it goes on after. */
private class People(val rows: List<Item>, val known: Int, val more: Boolean) {
    constructor(page: PeoplePage) : this(page.people, page.people.size, page.more)

    /** Somebody may come again after the core had to start the list over. */
    operator fun plus(page: PeoplePage?): People {
        if (page == null) return People(rows, known, more = false)
        val there = rows.mapTo(HashSet(), Item::key)
        return People(rows + page.people.filter { it.key !in there }, known + page.people.size, page.more)
    }
}

/** Somebody around an account, who opens as an artist where that page stands for them. */
@Composable
private fun Person(person: Item) {
    val face = person.face
    val route = person.route ?: return
    PageLink(route, row = true) { RowBody(face.title, face.cover, detail = if (person is Item.Artist) stringResource(face.kind) else "", icon = R.drawable.ic_user_round, round = true) }
}

@get:StringRes
private val ProfileCircle.vacancy: Int get() = if (this == ProfileCircle.FOLLOWERS) R.string.people_followers_empty else R.string.people_following_empty

/** Who follows an account and whom it follows, with a switch between the two. The lists come a page at a time as their end comes in sight. */
@Composable
fun PeoplePage(route: Route.People) {
    val app = LocalApp.current
    val card = LocalCard.current
    val (provider, id) = route.provider to route.id
    var circle by remember { mutableStateOf(route.circle) }
    val lists = remember {
        mutableStateMapOf<ProfileCircle, Load<People>>().apply { app.core.keptProfilePeople(provider, id, route.circle)?.let { put(route.circle, Load.Loaded(People(it))) } }
    }
    var attempt by remember { mutableIntStateOf(0) }
    val now = lists[circle] ?: Load.Loading
    LaunchedEffect(circle, attempt) {
        if (lists[circle] is Load.Loaded) return@LaunchedEffect
        lists[circle] = Load.Loading
        val answer = loading { app.core.profilePeople(provider, id, circle, 0u) }
        card.rests()
        lists[circle] = when (answer) {
            is Load.Loaded -> Load.Loaded(People(answer.value))
            is Load.Failed -> answer
            Load.Loading -> Load.Loading
        }
    }
    OnReturn(now) { attempt += 1 }
    SubPage(route.name) {
        item(key = "sides") {
            Segments(ProfileCircle.entries.map { stringResource(it.title) }, circle.ordinal, Modifier.padding(bottom = 8.dp)) { circle = ProfileCircle.entries[it] }
        }
        load(now, { attempt += 1 }, waiting = { GhostRows(round = true, detailed = false) }) { people ->
            if (people.rows.isEmpty() && !people.more) {
                item(key = "nobody") { Notice(R.drawable.ic_user_round, stringResource(circle.vacancy), Modifier.padding(top = NoticeDrop)) }
            }
            items(people.rows, key = { "$circle-${it.key}" }) { Person(it) }
            if (people.more) {
                item(key = "more") {
                    val asked = circle
                    LaunchedEffect(asked, people.known) {
                        val page = attempt { app.core.profilePeople(provider, id, asked, people.known.toUInt()) }
                        card.rests()
                        val last = lists[asked]?.loaded
                        if (last?.known == people.known) lists[asked] = Load.Loaded(last + page)
                    }
                    Waiting()
                }
            }
        }
    }
}
