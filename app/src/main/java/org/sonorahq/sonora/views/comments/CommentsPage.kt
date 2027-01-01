package org.sonorahq.sonora.views.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.max
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.SongComment
import org.sonorahq.sonora.look.Ghosts
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.model.Discussion
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.model.SongModel
import org.sonorahq.sonora.shell.BarGeometry
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.shell.StageNumber
import org.sonorahq.sonora.views.parts.FailureNotice
import org.sonorahq.sonora.views.parts.Keeps
import org.sonorahq.sonora.views.parts.OnReturn
import org.sonorahq.sonora.views.parts.SubPage
import org.sonorahq.sonora.views.parts.rememberPageState
import org.sonorahq.sonora.views.parts.rests

/** All comments on a song that is not playing, on a page of their own, with the field over the bar of the app. */
@Composable
fun CommentsPage(route: Route.Comments) {
    val app = LocalApp.current
    val card = LocalCard.current
    val song = remember(app.session) { SongModel(route.provider, route.id, app.core) }
    var attempt by remember { mutableIntStateOf(0) }
    val talk = song.track?.let(app.discussions::of)
    LaunchedEffect(song, attempt) { if (song.track == null) song.read { card.rests() } else talk?.need() }
    OnReturn(song.failure ?: talk?.failure) { attempt += 1 }
    Keeps(talk?.ready == true && talk.failure == null)
    val state = rememberPageState()
    var deleting by remember { mutableStateOf<SongComment?>(null) }
    val footed = talk?.footed == true
    Box {
        SubPage(stringResource(R.string.comments_title), route.name.ifEmpty { song.track?.name.orEmpty() }, state = state) {
            val failure = song.failure
            when {
                talk != null -> comments(talk, { deleting = it })
                failure != null -> item(key = "failed") { FailureNotice(failure, Modifier.padding(top = 40.dp), R.string.comments_failed) { attempt += 1 } }
                else -> item(key = "waiting") { Ghosts { GhostComments(7) } }
            }
            // The last comment ends above the field.
            if (footed) item(key = "end") { Spacer(Modifier.height(80.dp)) }
        }
        if (talk != null && footed) Foot(talk)
    }
    if (talk != null) {
        // The title of the page is the first item of its list.
        CommentCare(talk, state, before = 1)
        DeleteComment(deleting, talk) { deleting = null }
    }
}

/** The field over the end of the list, which sinks into the ground under it. It stands on the bar of the app or on the keyboard. */
@Composable
private fun BoxScope.Foot(talk: Discussion) {
    val shell = LocalApp.current.shell
    val look = LocalApp.current.looks.bar
    val ground = Theme.background
    val keyboard = WindowInsets.ime
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().value
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
        Spacer(Modifier.fillMaxWidth().height(28.dp).background(Brush.verticalGradient(listOf(ground.copy(alpha = 0f), ground))))
        Composer(
            talk,
            Modifier
                .background(ground)
                .layout { field, room ->
                    val bar = -BarGeometry(Size.Zero, shell.motion.now(StageNumber.Fold), shell.motion.now(StageNumber.Song), bottom, look).top
                    val under = max(bar * density, keyboard.getBottom(this).toFloat()).toInt() + 12.dp.roundToPx()
                    val placed = field.measure(room)
                    layout(placed.width, placed.height + under) { placed.place(0, 0) }
                }
                .padding(horizontal = Theme.gutter),
        )
    }
}
