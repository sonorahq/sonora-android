package org.sonorahq.sonora.views.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.max
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.SongComment
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.fades
import org.sonorahq.sonora.model.Discussion
import org.sonorahq.sonora.model.key
import org.sonorahq.sonora.model.same
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.PlayerLayout
import org.sonorahq.sonora.shell.PlayerMode
import org.sonorahq.sonora.shell.mix
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.comments.CommentCare
import org.sonorahq.sonora.views.comments.Composer
import org.sonorahq.sonora.views.comments.DeleteComment
import org.sonorahq.sonora.views.comments.PassingComment
import org.sonorahq.sonora.views.comments.PassingHeight
import org.sonorahq.sonora.views.comments.comments
import org.sonorahq.sonora.views.comments.passingComment
import org.sonorahq.sonora.views.parts.Line
import org.sonorahq.sonora.views.song.SongWave

/** Between the field and the controls under it, and between the field and the keyboard. */
private val RestGap = 14.dp
private val TypingGap = 10.dp

/** The height of the waveform that stands in for the seek bar, and how far over the middle of that it begins. */
private const val WAVE = 40f
private const val WAVE_RISE = 34f

/**
 * The comments on the playing song in the middle of the player: the list, the comment that is passing over its foot, and
 * the field for a new one, which rides on the keyboard. It goes on to the next song with the player, unless something is
 * written for the one before. The pane reaches down to the end of the screen, and [waved] tells whether the waveform
 * stands over its end.
 */
@Composable
fun CommentsPane(layout: PlayerLayout, waved: Boolean) {
    val app = LocalApp.current
    val shell = app.shell
    val player = app.player
    val shown = shell.present && shell.mode == PlayerMode.Comments

    /** The song whose comments show. */
    var track by remember { mutableStateOf(player.track) }
    val talk = track?.let(app.discussions::of)
    // Whoever writes stays with the song they write about, and goes on once they are done.
    val held = shell.writing || talk?.drafted == true
    val playing = player.track
    LaunchedEffect(playing?.key, held) { if (playing != null && !held) track = playing }
    val foot by animateDpAsState((layout.page.bottom - layout.pane.bottom + if (waved) WAVE_RISE - 18 else 0f).dp + RestGap, tween(300), label = "foot")
    Crossfade(track, Modifier.fillMaxSize().overKeyboard { foot.toPx() }, tween(250), "comments") { song ->
        val own = song?.let(app.discussions::of)
        if (own == null) return@Crossfade if (song != null) Notice(R.drawable.ic_message_circle, stringResource(R.string.comments_unsupported), Modifier.padding(top = 40.dp)) else Unit
        Column {
            Reel(own, shown, Modifier.weight(1f))
            if (own.footed) {
                Column(Modifier.padding(horizontal = PlayerLayout.COVER_MARGIN.dp).padding(top = 4.dp)) {
                    if (held && playing != null && !same(playing, own.track)) Bygone(own.track) {
                        shell.dropKeyboard()
                        track = playing
                    }
                    Composer(own, active = shown, typing = shell::write)
                }
            }
        }
    }
}

/**
 * Ends the content over the keyboard, or [rest] pixels from the end where there is none. On its way between the two it goes
 * along with the keyboard, which may take it up or down.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Modifier.overKeyboard(rest: Density.() -> Float): Modifier {
    val (now, from, to) = Triple(WindowInsets.ime, WindowInsets.imeAnimationSource, WindowInsets.imeAnimationTarget)
    return layout { content, room ->
        val whole = max(from.getBottom(this), to.getBottom(this))
        val up = if (whole > 0) (now.getBottom(this).toFloat() / whole).coerceIn(0f, 1f) else 0f
        val under = mix(rest(), whole + TypingGap.toPx(), up).toInt()
        val placed = content.measure(room.copy(minHeight = 0, maxHeight = (room.maxHeight - under).coerceAtLeast(0)))
        layout(room.maxWidth, room.maxHeight) { placed.place(0, 0) }
    }
}

/** Says that the field is still for a song that is over, with the way on to the playing one. What is written stays with its song. */
@Composable
private fun Bygone(track: Track, leave: () -> Unit) {
    val view = LocalView.current
    Row(Modifier.fillMaxWidth().padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Line(stringResource(R.string.comments_on, track.name), Type.bodyMedium, Theme.aside, Modifier.weight(1f))
        RoundButton(R.drawable.ic_x, stringResource(R.string.comments_playing), tint = Theme.aside, glyph = 18.dp) {
            Haptic.tap(view)
            leave()
        }
    }
}

/** The list with its soft ends and the comment that is up over its foot, which only comes while the pane is [shown]. */
@Composable
private fun Reel(talk: Discussion, shown: Boolean, modifier: Modifier) {
    val state = rememberLazyListState()
    var deleting by remember { mutableStateOf<SongComment?>(null) }
    val up = if (shown) passingComment(talk)() else null

    /** How much of the end of the list makes room for a comment that is up. */
    val room by animateDpAsState(if (up == null) 0.dp else PassingHeight, tween(280), label = "passing-room")
    CommentCare(talk, state)
    DeleteComment(deleting, talk) { deleting = null }
    Box(modifier) {
        LazyColumn(
            Modifier.fillMaxSize().fades {
                val top = 28.dp.toPx() / size.height
                val end = 1 - room.toPx() / size.height
                val soft = (end - 36.dp.toPx() / size.height).coerceAtLeast(top)
                Brush.verticalGradient(0f to if (state.canScrollBackward) Color.Transparent else Color.Black, top to Color.Black, soft to Color.Black, end to Color.Transparent)
            },
            state,
            // The last comment can be read while another one is up.
            contentPadding = PaddingValues(bottom = PassingHeight + 12.dp),
        ) { comments(talk, { deleting = it }, PlayerLayout.MARGIN.dp) }
        PassingComment(up, Modifier.align(Alignment.BottomStart).padding(horizontal = PlayerLayout.COVER_MARGIN.dp).padding(bottom = 4.dp)) { talk.sought = it.parent ?: it.id }
    }
}

/** The waveform of the playing song in the place of the seek bar, while the player shows comments. The times stay the seek bar's own. */
@Composable
fun PlayerWave(layout: PlayerLayout, modifier: Modifier, absent: (Track) -> Unit) {
    val player = LocalApp.current.player
    Crossfade(
        player.track, Modifier.offset(PlayerLayout.MARGIN.dp, (layout.bar - WAVE_RISE).dp).then(modifier).width((layout.size.width - PlayerLayout.MARGIN * 2).dp).height(WAVE.dp),
        tween(250), "wave",
    ) { track -> if (track != null) SongWave(track, playingPalette.accent, height = WAVE.dp, taps = false, absent = { absent(track) }) }
}
