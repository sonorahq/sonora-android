package org.sonorahq.sonora.views.comments

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.CommentThread
import org.sonorahq.sonora.core.SongComment
import org.sonorahq.sonora.look.Ghosts
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.LocalUnseen
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.Waiting
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.model.Discussion
import org.sonorahq.sonora.model.Words
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.views.parts.FailureNotice
import org.sonorahq.sonora.views.parts.Question

/** How many comments from the end the next ones are asked for. */
private const val AHEAD = 12

/** How long a change of the list takes to fade, in milliseconds. */
private const val FADE = 250

/**
 * The comments on a song with their replies, for any list that scrolls. The list asks for more as its end comes near and
 * says so where there are none. [delete] gets a comment of the listener's own that is to go. What the list needs beside
 * its rows is in [CommentCare].
 */
fun LazyListScope.comments(talk: Discussion, delete: (SongComment) -> Unit, gutter: Dp = Theme.gutter) {
    val sheet = talk.sheet
    val failure = talk.failure
    when {
        !talk.ready && failure != null -> item(key = "failed") {
            val scope = rememberCoroutineScope()
            FailureNotice(failure, Modifier.padding(top = 40.dp), R.string.comments_failed) { scope.launch { talk.need() } }
        }
        !talk.ready -> item(key = "waiting") { Box(Modifier.animateItem(null, null, tween(FADE))) { Ghosts { GhostComments(7, gutter) } } }
        sheet.threads.isEmpty() -> item(key = "none") {
            Notice(
                R.drawable.ic_message_circle, stringResource(if (sheet.closed) R.string.comments_closed else R.string.comments_empty),
                Modifier.animateItem(tween(FADE), null, null).padding(top = 40.dp),
            )
        }
        else -> {
            itemsIndexed(sheet.threads, key = { _, thread -> thread.comment.id }) { index, thread ->
                if (index >= sheet.threads.size - AHEAD) LaunchedEffect(sheet.threads.size) { talk.more() }
                Thread(thread, talk, delete, Modifier.animateItem(tween(FADE), tween(FADE), tween(FADE)).padding(horizontal = gutter, vertical = RowGap / 2))
            }
            if (sheet.more) {
                item(key = "more") {
                    LaunchedEffect(sheet.threads.size) { talk.more() }
                    Waiting()
                }
            }
        }
    }
}

/** Where [comments] put the thread of a comment, with [before] items over them, or null while it is not there. */
private fun Discussion.place(id: String, before: Int): Int? = sheet.threads.indexOfFirst { it.comment.id == id }.takeIf { it >= 0 }?.let { it + before }

/**
 * What a list of comments does beside showing them: it reads the first ones, goes to a comment that is asked for, once, and
 * reads as far as that takes, and says what went wrong where no field is there to say it. [before] counts the items over
 * the comments in the list of [state]. A page out of sight leaves all of it to the one in sight.
 */
@Composable
fun CommentCare(talk: Discussion, state: LazyListState? = null, before: Int = 0) {
    if (LocalUnseen.current) return
    val app = LocalApp.current
    LaunchedEffect(talk) { talk.need() }
    val sought = talk.sought
    if (state != null) {
        LaunchedEffect(talk, sought) {
            if (sought == null) return@LaunchedEffect
            val row = talk.find(sought)
            // A list that only just opened, or only just got the row, cannot go to it yet.
            delay(50)
            row?.let { talk.place(it, before) }?.let { state.animateScrollToItem(it, -state.layoutInfo.viewportSize.height / 3) }
            talk.sought = null
        }
    }
    val trouble = talk.trouble
    LaunchedEffect(trouble) {
        if (trouble == null || talk.composing) return@LaunchedEffect
        app.say(Words(trouble))
        talk.trouble = null
    }
}

/** Asks once before a [comment] of the listener's own goes. */
@Composable
fun DeleteComment(comment: SongComment?, talk: Discussion, close: () -> Unit) {
    if (comment == null) return
    Question(stringResource(R.string.confirm_delete_comment_title), stringResource(R.string.confirm_delete_comment), stringResource(R.string.common_delete), close) { talk.delete(comment) }
}

/** A comment with its replies folded under it, one level deep. */
@Composable
private fun Thread(thread: CommentThread, talk: Discussion, delete: (SongComment) -> Unit, modifier: Modifier) {
    val open = talk.shows(thread)

    @Composable
    fun row(comment: SongComment, small: Boolean) =
        CommentRow(comment, talk, small = small, reply = if (talk.writable) ({ talk.answer(comment) }) else null, delete = { delete(comment) })
    Column(modifier) {
        row(thread.comment, small = false)
        if (thread.replyCount == 0u) return@Column
        val indent = Modifier.padding(start = FaceSize + FaceGap)
        Fold(thread, talk, open, indent)
        if (!open) return@Column
        Column(indent.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
            for (reply in thread.replies) row(reply, small = true)
            if (thread.moreReplies) {
                val loading = talk.unfolds(thread)
                Quiet(stringResource(if (loading) R.string.comments_loading_replies else R.string.comments_replies_more), enabled = !loading) { talk.moreReplies(thread) }
            }
        }
    }
}

/** The line that shows the replies to a comment or folds them again. */
@Composable
private fun Fold(thread: CommentThread, talk: Discussion, open: Boolean, modifier: Modifier) {
    val view = LocalView.current
    val loading = talk.unfolds(thread) && !open
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(FADE), label = "fold")
    val words = when {
        open -> stringResource(R.string.comments_replies_hide)
        loading -> stringResource(R.string.comments_loading_replies)
        else -> pluralStringResource(R.plurals.comments_replies, thread.replyCount.toInt(), thread.replyCount.toInt())
    }
    Quiet(words, modifier, end = { if (!loading) Icon(R.drawable.ic_chevron_down, 16.dp, quietInk, Modifier.graphicsLayer { rotationZ = turn }) }) {
        Haptic.tick(view)
        talk.fold(thread)
    }
}

/** A quiet line of words to tap. Its words begin where the comment's do, and its room for a finger a little before that. */
@Composable
private fun Quiet(words: String, modifier: Modifier = Modifier, enabled: Boolean = true, end: @Composable () -> Unit = {}, run: () -> Unit) {
    Row(
        modifier.offset(x = (-8).dp).pressable(0.98f, enabled = enabled, shape = CircleShape, onClick = run).heightIn(min = 32.dp).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(words, style = Type.labelMedium, color = quietInk)
        end()
    }
}
