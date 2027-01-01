package org.sonorahq.sonora.views.song

import androidx.annotation.PluralsRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.ItemKind
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.OriginKind
import org.sonorahq.sonora.core.SongComment
import org.sonorahq.sonora.look.Ghosted
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Palette
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.clock
import org.sonorahq.sonora.look.counted
import org.sonorahq.sonora.look.seconds
import org.sonorahq.sonora.look.short
import org.sonorahq.sonora.look.tabular
import org.sonorahq.sonora.model.PageRef
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.SongModel
import org.sonorahq.sonora.model.routes
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.views.comments.CommentCare
import org.sonorahq.sonora.views.comments.DeleteComment
import org.sonorahq.sonora.views.parts.ArtistLink
import org.sonorahq.sonora.views.parts.DetailPage
import org.sonorahq.sonora.views.parts.FailureNotice
import org.sonorahq.sonora.views.parts.FittingLine
import org.sonorahq.sonora.views.parts.Keeps
import org.sonorahq.sonora.views.parts.OnReturn
import org.sonorahq.sonora.views.parts.PageMenu
import org.sonorahq.sonora.views.parts.PlayCapsule
import org.sonorahq.sonora.views.parts.Tall
import org.sonorahq.sonora.views.parts.TrackActions
import org.sonorahq.sonora.views.parts.TrackSheet
import org.sonorahq.sonora.views.parts.rememberArrived
import org.sonorahq.sonora.views.parts.settles

/**
 * A song's own page: its cover and what it is, its waveform, what its uploader wrote and listeners say, where it stands on
 * its album, who made it, what goes with it and what the listener has to do with it. A part the service has nothing for is
 * left out, and the page only ever grows at its end.
 */
@Composable
fun SongPage(route: Route.SongPage) {
    val app = LocalApp.current
    val card = LocalCard.current
    val song = remember(app.session) { SongModel(route.provider, route.id, app.core) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(song, attempt, card?.visits) { song.read { card.settles() } }
    OnReturn(song.failure) { attempt += 1 }
    Keeps(song.known && song.failure == null)

    val track = song.track
    val talk = track?.let(app.discussions::of)
    val arrived = rememberArrived()
    var deleting by remember { mutableStateOf<SongComment?>(null) }

    /** Whether the service turned out to have drawn no waveform for this one song. */
    var waveless by remember { mutableStateOf(false) }
    var credits by remember { mutableStateOf(false) }
    val name = route.name.ifEmpty { track?.name.orEmpty() }
    DetailPage(
        PageRef(ItemKind.TRACK, route.provider, route.id, name, route.cover), name, song.detail?.cover ?: route.cover ?: track?.cover, route.cover ?: track?.cover,
        listOfNotNull(track), Origin(OriginKind.SEARCH, route.id, name), under = track?.artists.orEmpty(), song = track,
        buttons = { palette -> SongButtons(song, palette) },
        menu = if (track == null) PageMenu.None else PageMenu.Own { open, close -> TrackSheet(track, open, close) { TrackActions(track, paged = true) } },
        byline = { Byline(song) },
    ) { palette ->
        val failure = song.failure
        if (failure != null) {
            item(key = "failed") { FailureNotice(failure, Modifier.padding(top = 40.dp)) { attempt += 1 } }
            return@DetailPage
        }
        songParts(song, talk, arrived, if (waveless) null else palette.accent, { waveless = true }, credits, { credits = true }) { deleting = it }
    }
    if (talk != null && arrived) {
        CommentCare(talk)
        DeleteComment(deleting, talk) { deleting = null }
    }
}

/** Who made the song and what it is. Each line has a bar in its place until all of it is known, since a part that came later would push the others aside. */
@Composable
private fun Byline(song: SongModel) {
    val track = song.track
    val album = song.detail?.album?.name ?: track?.album.orEmpty()
    val streams = song.detail?.plays?.let { counted(R.plurals.song_streams_count, it) }
    val brief = listOfNotNull(song.detail?.released?.year?.toString(), track?.durationMs?.takeIf { it > 0u }?.let { clock(it.seconds) }, streams).joinToString(" · ")
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp).padding(top = 2.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (track == null || track.artists.isNotEmpty()) {
            Ghosted(track == null && !song.known, Type.bodyLarge, 128.dp) { ArtistLink(track?.artists ?: " ", track?.artistRefs?.routes(song.provider).orEmpty(), Type.bodyLarge, Theme.body) }
        }
        Ghosted(!song.known, Type.bodyMedium, 186.dp) {
            // The album has a place of its own further down.
            FittingLine(if (song.known) listOf(listOf(album, brief).filter(String::isNotEmpty).joinToString(" · "), brief) else listOf(" "), Type.bodyMedium.tabular(), Theme.muted)
        }
    }
}

/** How wide a button with a count is. */
private val Counted = 92.dp

/** The heart, Play and the repost of a song. A service that counts likes and reposts has room for both numbers from the start. */
@Composable
private fun SongButtons(song: SongModel, palette: Palette) {
    val app = LocalApp.current
    val view = LocalView.current
    val track = song.track

    // The services with reposts are the ones that count both.
    val counts = song.features.reposts
    if (track != null && app.library.canLike(track)) {
        val liked = app.library.isLiked(track)
        val likes = song.notes?.counts?.likes?.takeIf { counts }?.let { it + if (liked) 1u else 0u }
        Counting(stringResource(if (liked) R.string.menu_remove_from_library else R.string.menu_add_to_library), likes, R.plurals.comments_likes, counts, onClick = {
            Haptic.tap(view)
            app.library.toggleLike(track)
        }) { Icon(if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart, 20.dp, if (liked) palette.accent else Theme.title) }
    }
    PlayCapsule(listOfNotNull(track), Origin(OriginKind.SEARCH, song.id, track?.name.orEmpty()), palette, Modifier.alpha(if (track?.playable == false) 0.4f else 1f), song = track)
    if (counts) {
        val on = song.reposted == true
        val reposts = song.notes?.counts?.reposts?.let { it + if (on) 1u else 0u }
        Counting(stringResource(if (on) R.string.menu_unrepost else R.string.menu_repost), reposts, R.plurals.comments_reposts, wide = true, enabled = song.reposted != null, onClick = {
            Haptic.tap(view)
            song.toggleRepost(app.scope, app::say)
        }) { Icon(R.drawable.ic_repost, 20.dp, if (on) palette.accent else Theme.title) }
    }
}

/** A tonal button whose icon stands in its middle, together with how many pressed it once that is known. A [wide] one has room for the number from the start. */
@Composable
private fun Counting(words: String, count: ULong?, @PluralsRes counts: Int, wide: Boolean, enabled: Boolean = true, onClick: () -> Unit, icon: @Composable RowScope.() -> Unit) {
    val pressed = count?.takeIf { it > 0u }?.let { counted(counts, it) }
    FilledTonalButton(
        onClick, Modifier.height(Tall).width(if (wide) Counted else Tall).semantics { contentDescription = listOfNotNull(words, pressed).joinToString() }, enabled,
        colors = ButtonDefaults.filledTonalButtonColors(Theme.fill, Theme.title, Theme.fill, Theme.title), contentPadding = PaddingValues(0.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            icon()
            // The number has the room it has, however large the listener's text is.
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1f))) {
                if (count != null && count > 0u) Text(short(count), Modifier.clearAndSetSemantics {}, style = Type.titleSmall.tabular(), color = Theme.title, maxLines = 1)
            }
        }
    }
}
