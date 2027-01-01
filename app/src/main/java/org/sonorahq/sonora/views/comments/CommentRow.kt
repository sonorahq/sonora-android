package org.sonorahq.sonora.views.comments

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Person
import org.sonorahq.sonora.core.SongComment
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.LocalShrinks
import org.sonorahq.sonora.look.TapBox
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.age
import org.sonorahq.sonora.look.clock
import org.sonorahq.sonora.look.counted
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.seconds
import org.sonorahq.sonora.look.tabular
import org.sonorahq.sonora.model.Discussion
import org.sonorahq.sonora.model.Route
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.parts.Action
import org.sonorahq.sonora.views.parts.ActionMenu
import org.sonorahq.sonora.views.parts.Cover
import org.sonorahq.sonora.views.parts.FoldedText
import org.sonorahq.sonora.views.parts.Line

/** The face of whoever wrote a comment, the space after it and the space between two comments. Replies stand in by the first two. */
val FaceSize = 32.dp
val FaceGap = 12.dp
val RowGap = 20.dp
private val SmallFace = 24.dp

/** The ink of the quiet words of a comment, which are stronger over the cover that lies behind the player. */
internal val quietInk: Color @Composable get() = if (LocalShrinks.current) Theme.aside else Theme.muted

/** The page that opens for a person, where the service keeps one. */
fun Person.route(provider: String): Route? = profileId?.let { Route.ProfilePage(provider, it, name, avatar) }

/** The round picture of a listener, whose name stands beside it. */
@Composable
fun Face(person: Person, size: Dp, modifier: Modifier = Modifier) = Cover(person.avatar, modifier.size(size), shape = CircleShape, icon = R.drawable.ic_user_round)

/**
 * One comment or a [small] reply: the face and the name of whoever wrote it with the moment of the song, what it says, and
 * under that its age, its likes and the way to answer it. A tap on the moment plays the song from there, and holding the
 * comment offers what else can be done with it.
 */
@Composable
fun CommentRow(
    comment: SongComment,
    talk: Discussion,
    modifier: Modifier = Modifier,
    small: Boolean = false,
    /** How many lines of it show until the listener asks for the rest. */
    lines: Int = 4,
    /** Answers it. Null where nobody can write. */
    reply: (() -> Unit)? = null,
    /** Asks whether to delete it, for a comment of the listener's own. */
    delete: () -> Unit = {},
) {
    val touch = LocalHapticFeedback.current
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val hold = { menu = true }
    val copy = { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(comment.author.name, comment.body)) }
    val copies = stringResource(R.string.common_copy)
    val deletes = stringResource(R.string.common_delete)
    Box(
        modifier
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = {
                    touch.performHapticFeedback(HapticFeedbackType.LongPress)
                    hold()
                })
            }
            .semantics {
                customActions = listOfNotNull(
                    CustomAccessibilityAction(copies) { copy(); true },
                    if (comment.mine) CustomAccessibilityAction(deletes) { delete(); true } else null,
                )
            },
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(if (small) 10.dp else FaceGap)) {
            Author(comment, talk, hold, Modifier.clearAndSetSemantics {}) { Face(comment.author, if (small) SmallFace else FaceSize) }
            Column(Modifier.weight(1f)) {
                Heading(comment, talk, hold)
                FoldedText(AnnotatedString(comment.body), lines, Type.bodyMedium, Theme.body)
                Foot(comment, talk, reply)
            }
            if (talk.features.commentLikes) Heart(comment, talk, small)
        }
        ActionMenu(menu, { menu = false }) {
            Action(R.drawable.ic_copy, copies, run = copy)
            if (comment.mine) Action(R.drawable.ic_trash_2, deletes, danger = true, run = delete)
        }
    }
}

/** Makes [content] the way to whoever wrote the comment, where they have a page. Holding it is holding the comment. */
@Composable
private fun Author(comment: SongComment, talk: Discussion, hold: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shell = LocalApp.current.shell
    val route = comment.author.route(talk.track.provider)
    Box(if (route == null) modifier else modifier.pressable(0.97f, shape = CircleShape, onLongClick = hold) { shell.go(route) }) { content() }
}

@Composable
private fun Heading(comment: SongComment, talk: Discussion, hold: () -> Unit) {
    val player = LocalApp.current.player
    val view = LocalView.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Author(comment, talk, hold, Modifier.weight(1f, fill = false)) { Line(comment.author.name, Type.titleSmall, Theme.title) }
        if (comment.byArtist) {
            Text(
                stringResource(R.string.kind_artist),
                Modifier.background(Theme.fill, RoundedCornerShape(5.dp)).padding(horizontal = 5.dp),
                style = Type.labelSmall, color = Theme.body, maxLines = 1,
            )
        }
        comment.atMs?.seconds?.let { at ->
            val words = stringResource(R.string.comments_play_from, clock(at))
            Text(
                clock(at),
                Modifier
                    .pressable(0.94f, label = words, shape = CircleShape, onLongClick = hold) {
                        Haptic.tap(view)
                        player.play(talk.track, at)
                    }
                    .padding(horizontal = 4.dp),
                style = Type.titleSmall.tabular(), color = quietInk, maxLines = 1,
            )
        }
    }
}

@Composable
private fun Foot(comment: SongComment, talk: Discussion, reply: (() -> Unit)?) {
    val likes = talk.likes(comment)
    val style = Type.bodySmall.tabular()
    Row(Modifier.heightIn(min = 32.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        comment.posted?.let { Text(age(it), style = style, color = quietInk, maxLines = 1) }
        if (likes > 0u) Text(counted(R.plurals.comments_likes, likes), style = style, color = quietInk, maxLines = 1)
        if (reply != null) {
            Text(
                stringResource(R.string.comments_reply),
                // The room for a finger reaches over the space to the words before it.
                Modifier.offset(x = (-10).dp).pressable(0.96f, shape = CircleShape, onClick = reply).heightIn(min = 32.dp).padding(horizontal = 10.dp).wrapContentHeight(),
                style = Type.labelMedium, color = Theme.body, maxLines = 1,
            )
        }
    }
}

/** The heart, whose drawing ends at the margin while its room for a finger reaches over it. */
@Composable
private fun Heart(comment: SongComment, talk: Discussion, small: Boolean) {
    val view = LocalView.current
    val liked = talk.isLiked(comment)
    val size = if (small) 16.dp else 18.dp
    val ink by animateColorAsState(if (liked) playingPalette.accent else quietInk, label = "comment-heart")
    TapBox(
        stringResource(if (liked) R.string.comments_unlike else R.string.comments_like), DpSize(40.dp, 40.dp), Modifier.offset(x = (40.dp - size) / 2, y = if (small) (-8).dp else (-4).dp), scale = 0.8f,
        onClick = {
            Haptic.tap(view)
            talk.toggleLike(comment)
        },
    ) { Icon(if (liked) R.drawable.ic_heart_filled else R.drawable.ic_heart, size, ink) }
}
