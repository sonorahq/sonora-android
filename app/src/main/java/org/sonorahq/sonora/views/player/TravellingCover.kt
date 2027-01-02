package org.sonorahq.sonora.views.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.model.key
import org.sonorahq.sonora.shell.Drag
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.PlayerLayout
import org.sonorahq.sonora.shell.PlayerMode
import org.sonorahq.sonora.shell.StageNumber
import org.sonorahq.sonora.shell.StagePose
import org.sonorahq.sonora.shell.drags
import org.sonorahq.sonora.views.parts.Cover

/**
 * The playing cover on its way between the bar, the middle of the player and its corner. In the middle it
 * turns like a page: a swipe brings the next or the last song's cover in beside it. The picture always has
 * the size of the large cover and is scaled from there. [lift] takes the player along with the finger. While the song in
 * the bar turns by [bar], that draws covers of its own and this one is not there.
 */
@Composable
fun TravellingCover(layout: PlayerLayout, pose: () -> StagePose, bar: SongTurn, lift: () -> Drag) {
    val app = LocalApp.current
    val shell = app.shell
    val player = app.player
    val view = LocalView.current
    val side = layout.cover.width
    val turn = remember {
        val motion = shell.motion
        SongTurn(StageNumber.Slide, motion, player) {
            motion.now(StageNumber.Open) > 0.98f && motion.goal(StageNumber.Open) == 1f && motion.now(StageNumber.Corner) < 0.02f && motion.goal(StageNumber.Corner) == 0f
        }
    }
    turn.fit(layout.size.width)
    val light = turn.follow(app.shownTrack) { !bar.turns }
    val outline = Theme.outline

    /** Whether a finger finds the covers in the middle of the open player. */
    fun ready() = shell.motion.now(StageNumber.Open) > 0.98f && shell.motion.now(StageNumber.Corner) < 0.02f

    Box(
        Modifier
            .requiredSize(side.dp)
            .graphicsLayer {
                val now = pose()
                val scale = now.cover.width / side
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = now.cover.left * density
                translationY = now.cover.top * density
                scaleX = scale
                scaleY = scale
                alpha = if (bar.turns && now.open <= 0f) 0f else now.coverLight
            }
            .then(
                // In the bar a finger means the row of the song, which lies under the cover.
                if (!shell.present) {
                    Modifier
                } else {
                    Modifier
                        .pointerInput(turn) {
                            drags { way ->
                                when {
                                    abs(way.x) > abs(way.y) -> if (ready()) turn.take { Haptic.tap(view) } else null
                                    way.y > 0 -> lift()
                                    else -> null
                                }
                            }
                        }
                        .pointerInput(shell) { detectTapGestures { if (shell.mode != PlayerMode.Cover) shell.show(shell.mode) } }
                },
            ),
    ) {
        for (place in turn.places) key(place.track.key) {
            val track = place.track
            Box(
                Modifier
                    .fillMaxSize()
                    .offset(x = (place.at * turn.width).dp)
                    .graphicsLayer {
                        val now = pose()
                        translationX = now.slide * density
                        val clear = if (place.at == 0 && !place.leaves) light() else 1f
                        alpha = clear
                        val round = now.coverRadius * side / now.cover.width.coerceAtLeast(1f)
                        shape = RoundedCornerShape(round * density)
                        // The cover beneath has the shadow until this one is whole.
                        shadowElevation = if (clear < 1f) 0f else 60 * now.coverShadow * density
                        ambientShadowColor = Color.Black
                        spotShadowColor = Color.Black
                        clip = true
                    }
                    .background(Theme.surface)
                    .drawWithContent {
                        drawContent()
                        // The line stays as thick as elsewhere while the cover is drawn smaller. Its outer half is cut off.
                        val scale = side / pose().cover.width.coerceAtLeast(1f)
                        val round = CornerRadius(pose().coverRadius * scale * density)
                        drawRoundRect(outline, cornerRadius = round, style = Stroke(2 * ceil(Theme.rim.toPx()) * scale))
                    },
            ) {
                Cover(player.large(track), Modifier.fillMaxSize(), stand = track.cover, shape = RectangleShape, whole = true, outlined = false)
            }
        }
    }
}
