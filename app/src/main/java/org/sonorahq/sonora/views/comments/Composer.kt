package org.sonorahq.sonora.views.comments

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.SongComment
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.clock
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.tabular
import org.sonorahq.sonora.model.Discussion
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.parts.Line

/** The height of the field with one line in it, and how round it is. */
private val FieldHeight = 52.dp
private val FieldShape = RoundedCornerShape(26.dp)

/**
 * The field for a comment on a song, with the moment it goes to. The moment is the one that plays as the field takes the
 * keyboard, since typing on a phone takes longer than a drop lasts, and a tap on it moves it to now. An answer has the
 * moment of the comment it answers. What is written stays with the song. [typing] is told when the field takes the
 * keyboard and when it gives it back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Composer(
    talk: Discussion,
    modifier: Modifier = Modifier,
    /** Off while its place is out of sight, where it takes no keyboard and says nothing. */
    active: Boolean = true,
    typing: (Boolean) -> Unit = {},
) {
    val player = LocalApp.current.player
    val manager = LocalFocusManager.current
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val told by rememberUpdatedState(typing)

    /** Where the song is, or its start while another one plays. */
    fun now() = if (player.plays(talk.track)) floor(player.position()) else 0.0

    DisposableEffect(talk, active) {
        talk.composing = active
        onDispose { talk.composing = false }
    }
    DisposableEffect(Unit) { onDispose { told(false) } }
    // Going back puts the keyboard away and leaves the field as it is, which then has nothing more to do.
    val keyboard = WindowInsets.isImeVisible
    var raised by remember { mutableStateOf(false) }
    LaunchedEffect(keyboard, focused) {
        if (keyboard && focused) raised = true
        if (!keyboard && raised) {
            raised = false
            manager.clearFocus()
        }
    }
    LaunchedEffect(active) { if (!active && focused) manager.clearFocus() }
    LaunchedEffect(active, talk.asksForKeyboard) {
        if (!active || !talk.asksForKeyboard) return@LaunchedEffect
        talk.asksForKeyboard = false
        focus.requestFocus()
    }
    Column(modifier) {
        val trouble = talk.trouble
        AnimatedVisibility(trouble != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            var words by remember { mutableStateOf(trouble) }
            if (trouble != null) words = trouble
            words?.let { Text(stringResource(it), Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp), style = Type.bodyMedium, color = Theme.danger) }
        }
        if (talk.sheet.closed) {
            Text(stringResource(R.string.comments_closed), Modifier.fillMaxWidth().padding(vertical = 16.dp), style = Type.bodyMedium, color = quietInk, textAlign = TextAlign.Center)
            return@Column
        }
        Answering(talk.draft.answers) { talk.dropAnswer(now()) }
        Row(Modifier.fillMaxWidth().alpha(if (talk.posting) 0.6f else 1f).background(Theme.fill, FieldShape).padding(end = 6.dp), verticalAlignment = Alignment.Bottom) {
            TextField(
                talk.draft.text, { talk.draft = talk.draft.copy(text = it) },
                Modifier.weight(1f).focusRequester(focus).onFocusChanged { state ->
                    if (state.isFocused == focused) return@onFocusChanged
                    focused = state.isFocused
                    told(focused)
                    if (focused) {
                        talk.trouble = null
                        if (talk.draft.moment == null) talk.draft = talk.draft.copy(moment = now())
                    } else if (!talk.drafted && !talk.posting) {
                        talk.draft = Discussion.Draft()
                    }
                },
                enabled = !talk.posting,
                placeholder = { Text(stringResource(if (talk.draft.answers == null) R.string.comments_write_hint else R.string.comments_reply_hint), maxLines = 1) },
                maxLines = 5,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                shape = FieldShape,
                colors = clearField(),
            )
            Moment(talk, ::now)
            Send(talk) {
                manager.clearFocus()
                talk.send()
            }
        }
    }
}

/** The colours of a field that lies on a ground of its own. */
@Composable
private fun clearField() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, disabledContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent,
    disabledTextColor = Theme.title,
    focusedPlaceholderColor = quietInk, unfocusedPlaceholderColor = quietInk, disabledPlaceholderColor = quietInk,
    cursorColor = playingPalette.accent,
)

/** Whom the next thing written answers, with the way back to a comment of its own. */
@Composable
private fun Answering(answered: SongComment?, drop: () -> Unit) {
    AnimatedVisibility(answered != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        // The line keeps its words while it goes.
        var name by remember { mutableStateOf("") }
        if (answered != null) name = answered.author.name
        Row(Modifier.fillMaxWidth().padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Line(stringResource(R.string.comments_replying, name), Type.bodyMedium, quietInk, Modifier.weight(1f))
            RoundButton(R.drawable.ic_x, stringResource(R.string.comments_reply_cancel), tint = quietInk, glyph = 18.dp, onClick = drop)
        }
    }
}

/** The moment of the song the comment goes to, which a tap moves to now. */
@Composable
private fun Moment(talk: Discussion, now: () -> Double) {
    val player = LocalApp.current.player
    val view = LocalView.current
    val moment = talk.draft.moment
    // An answer goes where the comment is, and a song that does not play has no now.
    val moves = !talk.posting && talk.draft.answers == null && player.plays(talk.track)
    AnimatedVisibility(moment != null, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
        var last by remember { mutableDoubleStateOf(0.0) }
        if (moment != null) last = moment
        val words = stringResource(R.string.comment_at, clock(last))
        val hint = stringResource(R.string.comment_at_now)
        Box(
            Modifier
                .height(FieldHeight)
                .pressable(0.94f, enabled = moves, label = hint, shape = CircleShape) {
                    Haptic.tick(view)
                    talk.draft = talk.draft.copy(moment = now())
                }
                .semantics { contentDescription = words },
            contentAlignment = Alignment.Center,
        ) {
            Text(clock(last), Modifier.background(Theme.fill, CircleShape).heightIn(min = 32.dp).padding(horizontal = 12.dp, vertical = 6.dp), style = Type.titleSmall.tabular(), color = Theme.body)
        }
    }
}

@Composable
private fun Send(talk: Discussion, run: () -> Unit) {
    val view = LocalView.current
    val words = stringResource(R.string.comments_send)
    AnimatedVisibility(talk.drafted, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
        Box(Modifier.size(46.dp, FieldHeight), contentAlignment = Alignment.CenterEnd) {
            FilledIconButton(
                {
                    Haptic.tap(view)
                    run()
                },
                Modifier.size(40.dp).semantics { contentDescription = words },
                enabled = !talk.posting,
                colors = IconButtonDefaults.filledIconButtonColors(playingPalette.accent, playingPalette.ink, playingPalette.accent, playingPalette.ink),
            ) { Icon(R.drawable.ic_send, 18.dp, playingPalette.ink) }
        }
    }
}
