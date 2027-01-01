package org.sonorahq.sonora.views.comments

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.core.SongComment
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.rememberTime
import org.sonorahq.sonora.model.Discussion
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.parts.fadesOut
import org.sonorahq.sonora.views.parts.oneLine

/** The height of a comment on one line, and the size of the face in it. */
val PassingHeight = 40.dp
private val PassingFaceSize = 28.dp

/** The comment the playing song passes at the moment, or the one nearest to a finger on the seek bar. Null for another song and between two comments. */
@Composable
fun passingComment(talk: Discussion): () -> SongComment? {
    val player = LocalApp.current.player
    LaunchedEffect(talk) { talk.needTimed() }
    val tick = rememberTime(player.isPlaying && player.plays(talk.track), 250)
    val up by remember(talk) {
        derivedStateOf {
            tick()
            val finger = player.scrubbed
            when {
                !player.plays(talk.track) -> null
                finger != null -> talk.nearest(finger)
                player.isPlaying -> talk.passing(player.position())
                else -> null
            }
        }
    }
    return { up }
}

/** Shows [comment] in a place whose room never changes. A tap on it goes to [open]. */
@Composable
fun PassingComment(comment: SongComment?, modifier: Modifier = Modifier, open: (SongComment) -> Unit) {
    AnimatedContent(
        comment, modifier.fillMaxWidth().height(PassingHeight), contentKey = { it?.id }, contentAlignment = Alignment.BottomStart, label = "passing",
        transitionSpec = { (fadeIn(tween(280)) + slideInVertically(tween(280)) { it / 4 }) togetherWith (fadeOut(tween(200)) + slideOutVertically(tween(200)) { it / 4 }) },
    ) { up ->
        Box(Modifier.fillMaxWidth().height(PassingHeight), contentAlignment = Alignment.CenterStart) {
            if (up != null) PassingFace(up, Theme.fill, Modifier.pressable(0.98f, shape = CircleShape) { open(up) })
        }
    }
}

/** A comment on one line on a [ground], as it comes up while its moment plays. */
@Composable
fun PassingFace(comment: SongComment, ground: Color, modifier: Modifier = Modifier) {
    val name = SpanStyle(Theme.title, fontWeight = FontWeight.Medium)
    Row(
        modifier.background(ground, CircleShape).height(PassingHeight).padding(start = (PassingHeight - PassingFaceSize) / 2, end = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Face(comment.author, PassingFaceSize)
        val words = buildAnnotatedString {
            withStyle(name) { append(comment.author.name) }
            append("  ")
            append(comment.body.replace('\n', ' '))
        }
        Text(words, Modifier.fadesOut(words), style = Type.bodyMedium.oneLine, color = quietInk, maxLines = 1, softWrap = false)
    }
}
