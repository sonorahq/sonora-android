package org.sonorahq.sonora.views.song

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Album
import org.sonorahq.sonora.core.CreditGroup
import org.sonorahq.sonora.core.CreditedPerson
import org.sonorahq.sonora.core.DescriptionPart
import org.sonorahq.sonora.core.DownloadState
import org.sonorahq.sonora.core.Item
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.SongComment
import org.sonorahq.sonora.core.SongDetail
import org.sonorahq.sonora.core.SongListening
import org.sonorahq.sonora.core.SongPlace
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.GhostDeck
import org.sonorahq.sonora.look.GhostHead
import org.sonorahq.sonora.look.GhostNumbers
import org.sonorahq.sonora.look.GhostRows
import org.sonorahq.sonora.look.Ghosts
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.RowShape
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.age
import org.sonorahq.sonora.look.counted
import org.sonorahq.sonora.look.seconds
import org.sonorahq.sonora.look.short
import org.sonorahq.sonora.look.tabular
import org.sonorahq.sonora.look.translated
import org.sonorahq.sonora.model.Discussion
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.SongModel
import org.sonorahq.sonora.model.route
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.comments.CommentRow
import org.sonorahq.sonora.views.comments.GhostComments
import org.sonorahq.sonora.views.comments.GhostText
import org.sonorahq.sonora.views.comments.RowGap
import org.sonorahq.sonora.views.parts.Cover
import org.sonorahq.sonora.views.parts.Deck
import org.sonorahq.sonora.views.parts.FoldedText
import org.sonorahq.sonora.views.parts.ItemRow
import org.sonorahq.sonora.views.parts.Line
import org.sonorahq.sonora.views.parts.MoreButton
import org.sonorahq.sonora.views.parts.PageLink
import org.sonorahq.sonora.views.parts.SectionHead
import org.sonorahq.sonora.views.parts.ShelfHead
import org.sonorahq.sonora.views.parts.TrackRow
import org.sonorahq.sonora.views.parts.zoomSource

/** The space over every part but the first. */
private val PartGap = 30.dp

/** How many comments and how many credited people show before all of them are asked for. */
private const val COMMENTS = 3
private const val PEOPLE = 5

/** What fades in where a skeleton was, and the skeleton that fades out under it. Nothing slides. */
@Composable
private fun LazyItemScope.Fading(gap: Dp = 0.dp, content: @Composable () -> Unit) = Box(Modifier.animateItem(tween(250), null, tween(250)).padding(top = gap)) { content() }

/** One part of the page, which keeps the space over it. */
private fun LazyListScope.part(key: String, gap: Dp = PartGap, content: @Composable () -> Unit) = item(key = key) { Fading(gap, content) }

private fun LazyListScope.ghost(key: String, gap: Dp = PartGap, content: @Composable () -> Unit) = part(key, gap) { Ghosts { content() } }

/**
 * The parts of a song under its buttons, one after another. None shows before all above it have answered, so what is read
 * never moves, and all of them wait until the page has [arrived]. The bars of the wave are in the [accent] of the page and
 * not there without one. With [credits] everybody who made the song shows. [delete] gets a comment that is to go.
 */
internal fun LazyListScope.songParts(
    song: SongModel,
    talk: Discussion?,
    arrived: Boolean,
    accent: Color?,
    waveless: () -> Unit,
    credits: Boolean,
    showCredits: () -> Unit,
    delete: (SongComment) -> Unit,
) {
    val track = song.track
    val waved = song.features.waveform && track != null && accent != null
    if (waved) item(key = "wave") { Box(Modifier.animateItem(null, null, tween(250)).padding(horizontal = Theme.gutter)) { Wave(track!!, talk, accent!!, waveless) } }
    // What stands first is as close to the buttons as the wave would be.
    val first = if (waved) PartGap else 0.dp
    val begins = arrived && song.stands(SongModel.Part.Notes)
    if (!begins) {
        // The services with comments are the ones whose uploaders write something.
        if (song.features.comments) {
            ghost("waiting", first) {
                Column(verticalArrangement = Arrangement.spacedBy(PartGap)) {
                    GhostText()
                    Column {
                        GhostHead()
                        GhostComments(COMMENTS)
                    }
                }
            }
        } else if (track?.albumId != null) {
            ghost("place-waiting", first) { PlaceGhost() }
        }
        return
    }
    val words = song.notes?.description.orEmpty()
    if (words.isNotEmpty() && track != null) part("words", first) { Description(words, track) }
    val above = if (words.isEmpty()) first else PartGap
    val talks = talk != null && talk.failure == null && (!talk.ready || talk.sheet.threads.isNotEmpty())
    if (talks) part("comments", above) { Comments(talk!!, delete) }
    if (talk != null && !talk.ready && talk.failure == null) return
    val next = if (talks) PartGap else above
    if (!song.stands(SongModel.Part.Detail)) {
        if (track?.albumId != null) ghost("place-waiting", next) { PlaceGhost() }
        return
    }
    val detail = song.detail
    val album = detail?.album
    if (album != null) part("place", next) { detail.place?.let { Place(it, album) } ?: ItemRow(Item.Album(album)) }
    if (!song.stands(SongModel.Part.People)) return ghost("people-waiting") { PeopleGhost() }
    val people = song.people?.credits.orEmpty()
    if (people.isNotEmpty()) part("people") { Credits(people, song.provider, credits, showCredits) }
    if (!song.stands(SongModel.Part.Similar)) {
        if (song.features.similar) ghost("similar-waiting") { GhostDeck() }
        return
    }
    val similar = song.similar.orEmpty()
    if (similar.isNotEmpty() && track != null) part("similar") { Similar(similar, track) }
    if (!song.stands(SongModel.Part.Listening)) return
    if (track != null) item(key = "yours") { Fading { Yours(track, song.listening) } }
    if (detail != null) item(key = "print") { Fading { Print(detail, song.notes?.label) } }
}

@Composable
private fun PlaceGhost() = Column {
    GhostHead(180.dp, leads = true)
    GhostNumbers()
}

@Composable
private fun PeopleGhost() = Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
    GhostHead(90.dp)
    GhostRows(2, round = true, detailed = false)
}

/** The waveform with the comments along it. A tap on the one that is up goes to it among all the others. */
@Composable
private fun Wave(track: Track, talk: Discussion?, accent: Color, absent: () -> Unit) {
    val app = LocalApp.current
    SongWave(track, accent, talk = talk, open = {
        talk?.sought = it.parent ?: it.id
        app.showComments(track)
    }, absent = absent)
}

/** What the uploader wrote about a song. A time in it plays the song from there and an address opens. */
@Composable
private fun Description(parts: List<DescriptionPart>, track: Track) {
    val app = LocalApp.current
    val view = LocalView.current
    val style = TextLinkStyles(SpanStyle(Theme.title, fontWeight = FontWeight.Medium))
    val words = remember(parts, track, style.style?.color) {
        buildAnnotatedString {
            for (part in parts) when (part) {
                is DescriptionPart.Text -> append(part.text)
                is DescriptionPart.Link -> withLink(LinkAnnotation.Url(part.url, style) { app.visit(part.url) }) { append(part.text) }
                is DescriptionPart.Moment -> withLink(
                    LinkAnnotation.Clickable("moment", style) {
                        Haptic.tap(view)
                        app.player.play(track, part.atMs.seconds)
                    },
                ) { append(part.text) }
            }
        }
    }
    FoldedText(words, 6, Type.bodyMedium, Theme.body, Modifier.fillMaxWidth().padding(horizontal = Theme.gutter))
}

/** The first comments on a song with the way to all of them. */
@Composable
private fun Comments(talk: Discussion, delete: (SongComment) -> Unit) {
    val app = LocalApp.current
    Column {
        SectionHead(stringResource(R.string.comments_title)) {
            talk.sheet.count?.let { count ->
                val words = counted(R.plurals.comments_count, count)
                Text(short(count), Modifier.semantics { contentDescription = words }, style = Type.titleSmall.tabular(), color = Theme.muted)
            }
        }
        if (!talk.ready) return@Column Ghosts { GhostComments(COMMENTS) }
        for (thread in talk.sheet.threads.take(COMMENTS)) {
            CommentRow(
                thread.comment, talk, Modifier.padding(horizontal = Theme.gutter, vertical = RowGap / 2), lines = 3,
                reply = if (talk.writable) ({
                    talk.answer(thread.comment)
                    app.showComments(talk.track)
                }) else null,
                delete = { delete(thread.comment) },
            )
        }
        MoreButton(stringResource(R.string.common_show_all), Modifier.padding(top = 4.dp)) { app.showComments(talk.track) }
    }
}

/** The songs around this one on its album. */
@Composable
private fun Place(place: SongPlace, album: Album) {
    Column {
        ShelfHead(stringResource(R.string.song_on_album, album.name), album.route)
        for (index in place.shownFrom.toInt() until place.shownTo.toInt()) {
            val track = place.tracks[index]
            val here = index == place.at.toInt()
            TrackRow(
                track, place.tracks, index,
                if (here) Modifier.background(Theme.fill, RowShape).semantics { selected = true } else Modifier,
                origin = Origin(OriginKind.ALBUM, album.id, album.name), number = if (track.trackNumber > 0u) track.trackNumber.toInt() else index + 1,
                showsArtist = track.artists.isNotEmpty() && track.artists != album.artists,
                // No line runs into the ground of the open song.
                ruled = index > place.shownFrom.toInt() && !here && index != place.at.toInt() + 1,
            )
        }
    }
}

/** Who made a song, under what they did. A tap opens the page of whoever has one. */
@Composable
private fun Credits(groups: List<CreditGroup>, provider: String, whole: Boolean, showAll: () -> Unit) {
    var left = if (whole) Int.MAX_VALUE else PEOPLE
    Column {
        SectionHead(stringResource(R.string.song_credits), Modifier.padding(bottom = 4.dp))
        for (group in groups) {
            val people = group.people.take(left)
            left -= people.size
            if (people.isEmpty()) continue
            if (group.roles.isNotEmpty()) Text(group.roles.map { translated(it) }.joinToString(", "), Modifier.padding(horizontal = Theme.gutter).padding(top = 8.dp), style = Type.bodyMedium, color = Theme.muted)
            for (person in people) Credited(person, provider)
        }
        if (!whole && groups.sumOf { it.people.size } > PEOPLE) MoreButton(stringResource(R.string.common_show_all), Modifier.padding(top = 8.dp), showAll)
    }
}

@Composable
private fun Credited(person: CreditedPerson, provider: String) {
    val row = @Composable {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = Theme.gutter), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Cover(person.cover, Modifier.size(40.dp).zoomSource(20f, round = true), shape = CircleShape, icon = R.drawable.ic_user_round)
            Line(person.name, Type.bodyLarge, Theme.title, Modifier.weight(1f))
        }
    }
    val id = person.artistId?.takeIf(String::isNotEmpty) ?: return row()
    PageLink(Route.ArtistPage(provider, id, person.name, person.cover), row = true, content = row)
}

/** The songs the radio of this one begins with, which play as that radio does. */
@Composable
private fun Similar(songs: List<Track>, track: Track) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        SectionHead(stringResource(R.string.song_similar))
        val origin = Origin(OriginKind.RADIO, track.id, track.name)
        Deck(songs) { index, song -> TrackRow(song, songs, index, origin = origin, swipes = false) }
    }
}

/** What the listener has to do with a song. It is not there for one they neither played nor kept. */
@Composable
private fun Yours(track: Track, listening: SongListening?) {
    val app = LocalApp.current
    val locale = LocalConfiguration.current.locales[0]
    val plays = listening?.plays?.toInt() ?: 0
    val liked = listening?.likedAt?.takeIf { app.library.isLiked(track) }
    val downloaded = app.downloads.state(track) == DownloadState.DONE
    if (plays == 0 && liked == null && !downloaded) return
    Column(Modifier.padding(top = PartGap)) {
        SectionHead(stringResource(R.string.song_yours), Modifier.padding(bottom = 4.dp))
        if (plays > 0) Fact(R.drawable.ic_play, pluralStringResource(R.plurals.song_yours_plays, plays, plays), listening?.lastPlayed?.let { age(it) }.orEmpty())
        if (liked != null) {
            val day = Instant.ofEpochSecond(liked).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))
            Fact(R.drawable.ic_heart, stringResource(R.string.song_yours_liked, day))
        }
        if (downloaded) Fact(R.drawable.ic_download, stringResource(R.string.filter_downloaded))
    }
}

@Composable
private fun Fact(icon: Int, words: String, detail: String = "") {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = Theme.inset).semantics(mergeDescendants = true) {},
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, 24.dp, Theme.muted)
        Column {
            Text(words, style = Type.bodyLarge, color = Theme.body)
            if (detail.isNotEmpty()) Text(detail, style = Type.bodyMedium, color = Theme.muted)
        }
    }
}

/** The name of the language [code] stands for, or the code of one Sonora has no word for. */
@Composable
private fun language(code: String): String = translated("language-$code").removePrefix("language-")

/** The facts few listeners look for, at the foot of the page. [label] is the one the song itself names, for one whose album has none. */
@Composable
private fun Print(detail: SongDetail, label: String?) {
    val facts = listOf(
        stringResource(R.string.column_genre) to detail.kinds.joinToString(", "),
        stringResource(R.string.song_label) to (detail.label ?: label).orEmpty(),
        stringResource(R.string.song_album_artist) to detail.albumArtist.orEmpty(),
        stringResource(R.string.song_tempo) to detail.tempo?.let { stringResource(R.string.unit_bpm, it.toInt()) }.orEmpty(),
        stringResource(R.string.song_language) to detail.languages.map { language(it) }.joinToString(", "),
        "ISRC" to detail.isrc.orEmpty(),
    ).filter { it.second.isNotEmpty() }
    val rights = detail.copyright
    if (facts.isEmpty() && rights == null) return
    Column(Modifier.padding(horizontal = Theme.gutter).padding(top = PartGap), Arrangement.spacedBy(6.dp)) {
        for ((name, value) in facts) {
            Row(Modifier.semantics(mergeDescendants = true) {}) {
                Text(name, Modifier.width(112.dp), style = Type.bodyMedium, color = Theme.muted)
                SelectionContainer(Modifier.weight(1f)) { Text(value, style = Type.bodyMedium, color = Theme.body) }
            }
        }
        if (rights != null) Text(rights, Modifier.padding(top = 4.dp), style = Type.bodyMedium, color = Theme.muted)
    }
}
