package org.sonorahq.sonora.views.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.TapBox
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.model.AppSheet
import org.sonorahq.sonora.shell.Calm
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.PREVIEW
import org.sonorahq.sonora.shell.PlayerMode
import org.sonorahq.sonora.shell.StageNumber
import org.sonorahq.sonora.shell.playingPalette

/** The width of one button, how far each is from the next, and the room at the ends, in dp. */
private const val BUTTON = 44f
private const val STEP = 48f
private const val END = 4f

/** A finger that rests this long on the button already on show does not mean to turn it off, in milliseconds. */
private const val TAP = 350L

/** A finger on the capsule, [at] so many dp from the left of the first button. */
private class Hold(val at: Float)

/**
 * The cover, the lyrics and the queue in one capsule, as on the desktop. The one on show carries a pill, which goes to a
 * finger that touches the capsule and stays under it until it lifts. The comments join them for a song whose service keeps
 * some, and the session while the listener is in one.
 */
@Composable
internal fun ModeCapsule(modifier: Modifier) {
    val app = LocalApp.current
    val shell = app.shell
    val view = LocalView.current
    val track = app.player.track
    // The comments stay while they are on show, for a song whose service keeps none between two that have some.
    val talks = shell.mode == PlayerMode.Comments || track != null && app.features(track).comments
    val modes = listOfNotNull(PlayerMode.Cover, PlayerMode.Lyrics.takeIf { app.player.look.on }, PlayerMode.Queue, PlayerMode.Comments.takeIf { talks })
    val known by rememberUpdatedState(modes)
    var hold by remember { mutableStateOf<Hold?>(null) }

    fun index(at: Float) = ((at + (STEP - BUTTON) / 2) / STEP).toInt().coerceIn(0, known.lastIndex)

    val place = modes.indexOf(shell.mode).coerceAtLeast(0)
    val near = hold?.let { index(it.at) } ?: place
    val centre = hold?.at?.coerceIn(BUTTON / 2, BUTTON / 2 + STEP * modes.lastIndex) ?: (BUTTON / 2 + STEP * place)
    val pill by animateFloatAsState(
        centre,
        when {
            Calm.on -> tween(200)
            hold == null -> spring(dampingRatio = 0.78f, stiffness = 224f)
            else -> spring(dampingRatio = 0.9f, stiffness = 815f)
        },
        label = "mode-pill",
    )
    Box(modifier.background(Theme.fill, CircleShape).padding(horizontal = END.dp)) {
        Box(
            Modifier.offset {
                // The gesture for going back draws it towards the cover, which is where that leads.
                val drawn = pill - (pill - BUTTON / 2) * (1 - PREVIEW) * shell.motion.now(StageNumber.Lean)
                IntOffset(((drawn - BUTTON / 2) * density).roundToInt(), 4.dp.roundToPx())
            }
                .size(BUTTON.dp, 38.dp).background(Color.White.copy(alpha = 0.22f), CircleShape),
        )
        Row {
            Row(
                Modifier.selectableGroup().pointerInput(shell) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val first = index(down.position.x / density)
                        var strayed = false
                        hold = Hold(down.position.x / density)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            // A finger that sets off downwards takes the whole player along.
                            if (change == null || change.isConsumed) break
                            if (!change.pressed) {
                                change.consume()
                                val target = known[index(change.position.x / density)]
                                val tapped = !strayed && change.uptimeMillis - down.uptimeMillis < TAP
                                if (tapped) Haptic.tick(view)
                                if (tapped || target != shell.mode) shell.show(target)
                                break
                            }
                            val at = index(change.position.x / density)
                            if (at != hold?.let { index(it.at) }) Haptic.tick(view)
                            if (at != first) strayed = true
                            // From here on the finger is the pill's, wherever it goes.
                            if (strayed || abs(change.position.x - down.position.x) > viewConfiguration.touchSlop) change.consume()
                            hold = Hold(change.position.x / density)
                        }
                        hold = null
                    }
                },
            ) {
                for (mode in PlayerMode.entries) AnimatedVisibility(
                    mode in modes, enter = fadeIn(tween(300)) + expandHorizontally(tween(300)), exit = fadeOut(tween(300)) + shrinkHorizontally(tween(300)),
                ) { Face(mode, modes.getOrNull(near) == mode, first = mode == modes.first()) { shell.show(mode) } }
            }
            if (app.listening.current != null) {
                TapBox(stringResource(R.string.session), DpSize(BUTTON.dp, 46.dp), Modifier.padding(start = (STEP - BUTTON).dp), onClick = { app.sheet = AppSheet.Session }) {
                    Icon(R.drawable.ic_users_round_collaboration, 18.dp, playingPalette.accent)
                }
            } else if (app.jam.state.jam != null) {
                TapBox(stringResource(R.string.devices_spotify_jams), DpSize(BUTTON.dp, 46.dp), Modifier.padding(start = (STEP - BUTTON).dp), onClick = app::showDevices) {
                    Icon(R.drawable.ic_users_round_collaboration, 18.dp, playingPalette.accent)
                }
            }
        }
    }
}

/** One button of the capsule. The capsule takes the fingers, and a screen reader calls [show]. */
@Composable
private fun Face(mode: PlayerMode, on: Boolean, first: Boolean, show: () -> Unit) {
    val (icon, title) = when (mode) {
        PlayerMode.Cover -> R.drawable.ic_disc_3 to R.string.column_cover
        PlayerMode.Lyrics -> R.drawable.ic_mic_vocal to R.string.lyrics_title
        PlayerMode.Queue -> R.drawable.ic_list_music to R.string.queue_title
        PlayerMode.Comments -> R.drawable.ic_message_circle to R.string.comments_title
    }
    val words = stringResource(title)
    val chosen = LocalApp.current.shell.mode == mode
    val light by animateFloatAsState(if (on) 1f else 0.74f, tween(150), label = "mode-light")
    Box(
        Modifier.padding(start = if (first) 0.dp else (STEP - BUTTON).dp).size(BUTTON.dp, 46.dp).semantics {
            contentDescription = words
            role = Role.Tab
            selected = chosen
            onClick {
                show()
                true
            }
        },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, 18.dp, Color.White, Modifier.graphicsLayer { alpha = light }) }
}
