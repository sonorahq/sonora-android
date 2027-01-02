package org.sonorahq.sonora.views.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlinx.coroutines.isActive
import org.sonorahq.sonora.core.SpectrumFrame
import org.sonorahq.sonora.model.trying
import org.sonorahq.sonora.shell.Calm
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.PlayerLayout
import org.sonorahq.sonora.shell.StagePose
import org.sonorahq.sonora.shell.playingPalette

private const val SETTLE_NS = 40_000_000f
private const val EDGE_CROP = 0.25f
/** The blur over the spectrum under the controls in desktop Artwork. */
private val SpectrumBlur = 12.dp

/** Draws the spectrum up from the bottom of the player behind the words, or down from the top while another device plays. */
@Composable
internal fun PlayerSpectrum(layout: PlayerLayout, pose: () -> StagePose, modifier: Modifier, inverted: Boolean = false) {
    val app = LocalApp.current
    val player = app.player
    val style = app.spectrum.style
    val accent = playingPalette.accent
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val playing = if (inverted) (player.isPlaying || app.connect.state.remotePlaying) else player.isPlaying
    val lift by animateFloatAsState(if (playing) 1f else 0f, tween(320), label = "spectrum height")
    var levels by remember { mutableStateOf<SpectrumFrame?>(null) }

    LaunchedEffect(player, playing, inverted, lifecycle) {
        if (!playing) return@LaunchedEffect
        if (inverted) {
            // There is no local audio to analyze while another device plays, so a calm wave stands in for it.
            if (Calm.on) {
                levels = ambientSpectrum(0f)
                return@LaunchedEffect
            }
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val start = withFrameNanos { it }
                var previous = start
                while (isActive) {
                    val now = withFrameNanos { it }
                    val target = ambientSpectrum((now - start) / 1_000_000_000f)
                    val step = 1f - exp(-(now - previous) / SETTLE_NS)
                    levels = SpectrumFrame(
                        eased(levels?.left, target.left, step),
                        eased(levels?.right, target.right, step),
                    )
                    previous = now
                }
            }
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val feed = player.openSpectrum() ?: return@repeatOnLifecycle
            try {
                var previous = withFrameNanos { it }
                while (isActive) {
                    val now = withFrameNanos { it }
                    val target = trying(feed::frame) { return@repeatOnLifecycle }
                    val step = 1f - exp(-(now - previous) / SETTLE_NS)
                    levels = SpectrumFrame(
                        eased(levels?.left, target.left, step),
                        eased(levels?.right, target.right, step),
                    )
                    previous = now
                }
            } finally {
                feed.destroy()
            }
        }
    }

    val bottom = layout.safeBottom.coerceAtLeast(10f)
    val room = (layout.size.height - bottom - layout.safeTop).coerceAtLeast(0f)

    // Inverted, the whole drawing is mirrored about its top edge, so it hangs down from it instead.
    key(inverted) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(room.dp)
                .offset(y = if (inverted) 0.dp else -bottom.dp)
                .graphicsLayer { if (inverted) scaleY = -1f }
                .blur(SpectrumBlur, BlurredEdgeTreatment.Unbounded)
                .drawWithCache {
                    val wave = Path()
                    val body = Path()
                    val barTint = accent.copy(alpha = if (style.wave) 0.32f * 0.55f else 0.32f)
                    onDrawBehind {
                        val motion = lift
                        if (style.wave && motion < 1f) {
                            drawLine(
                                accent.copy(alpha = 0.13f * (1f - motion)),
                                Offset(0f, size.height),
                                Offset(size.width, size.height),
                                2.dp.toPx(),
                            )
                        }
                        val frame = levels
                        if (motion <= 0f || frame == null || frame.left.size < 2 || frame.left.size != frame.right.size) return@onDrawBehind
                        val left = frame.left
                        val right = frame.right
                        val stage = pose()
                        val reach = if (inverted) {
                            ((stage.cover.top + stage.cover.height * 0.25f).coerceAtLeast(layout.safeTop + 120f)).dp.toPx().coerceIn(0f, size.height)
                        } else {
                            ((layout.size.height - bottom - stage.spectrumTop).dp.toPx()).coerceIn(0f, size.height)
                        }
                        val height = reach * stage.open * motion
                        if (style.bars) {
                            val step = size.width / left.size
                            val width = (step - 4.dp.toPx()).coerceAtLeast(step / 2f)
                            for (i in left.indices) {
                                val level = maxOf(left[i], right[i])
                                val bar = height * visibleLevel(level)
                                drawRect(
                                    barTint,
                                    Offset((i + 0.5f) * step - width / 2f, size.height - bar),
                                    Size(width, bar),
                                )
                            }
                        }
                        if (style.wave) {
                            drawLane(wave, body, left, height, accent, 0.62f * motion)
                            drawLane(wave, body, right, height, accent, motion)
                        }
                    }
                },
        )
    }
}

/** Generates a subtle ambient stereo spectrum for remote playback where no local PCM audio is available. */
internal fun ambientSpectrum(seconds: Float, bands: Int = 24): SpectrumFrame {
    val left = List(bands) { i -> ambientBand(i, bands, seconds, phase = 0f) }
    val right = List(bands) { i -> ambientBand(i, bands, seconds, phase = 0.7f) }
    return SpectrumFrame(left, right)
}

/** One band of the ambient wave, loudest in the middle of the lanes and swaying as [seconds] pass. */
private fun ambientBand(index: Int, total: Int, seconds: Float, phase: Float): Float {
    val pos = if (total <= 1) 0.5f else index.toFloat() / (total - 1)
    val envelope = sin(pos * PI.toFloat()).coerceAtLeast(0f)
    val wave = 0.5f +
        0.26f * sin(pos * 5.2f + seconds * 1.1f + phase) +
        0.16f * sin(pos * 9.7f - seconds * 0.75f + phase * 1.6f) +
        0.08f * sin(pos * 15f + seconds * 1.6f - phase * 0.5f)
    return (envelope * wave * 0.42f).coerceIn(0f, 1f)
}

/** Brings up the quieter bands while keeping the tallest ones within the drawing area. */
private fun visibleLevel(level: Float): Float = 1.6f * level / (1f + 0.6f * level)

/** Eases the enlarged middle bands. The cropped bands still contribute their peaks at each edge. */
private fun eased(previous: List<Float>?, target: List<Float>, step: Float): List<Float> {
    val crop = (target.size * EDGE_CROP).toInt()
    val end = target.size - crop
    val first = target.subList(0, crop).maxOrNull() ?: 0f
    val last = target.subList(end, target.size).maxOrNull() ?: 0f
    return List(end - crop) { i ->
        val before = previous?.getOrNull(i) ?: 0f
        val band = i + crop
        val level = when (band) {
            crop -> maxOf(target[band], first)
            end - 1 -> maxOf(target[band], last)
            else -> target[band]
        }
        before + (level.coerceIn(0f, 1f) - before) * step
    }
}

/** Passes the wave through each band's center, aligned with its bar when both are shown. */
private fun DrawScope.drawLane(path: Path, body: Path, bands: List<Float>, height: Float, color: Color, weight: Float) {
    val step = size.width / bands.size
    fun crest(index: Int) = size.height - height * visibleLevel(bands[index.coerceIn(bands.indices)])
    path.rewind()
    path.moveTo(0f, crest(0))
    path.lineTo(step / 2f, crest(0))
    for (i in 0 until bands.lastIndex) {
        val x = (i + 0.5f) * step
        val from = crest(i)
        val to = crest(i + 1)
        path.cubicTo(
            x + step / 3f, (from + (to - crest(i - 1)) / 6f).coerceIn(size.height - height, size.height),
            x + step * 2f / 3f, (to - (crest(i + 2) - from) / 6f).coerceIn(size.height - height, size.height),
            x + step, to,
        )
    }
    path.lineTo(size.width, crest(bands.lastIndex))
    val top = path.getBounds().top
    if (top < size.height) {
        body.rewind()
        body.addPath(path)
        body.lineTo(size.width, size.height)
        body.lineTo(0f, size.height)
        body.close()
        val fill = Brush.verticalGradient(
            colors = listOf(color.copy(alpha = 0.22f * weight), color.copy(alpha = 0.011f * weight)),
            startY = top,
            endY = size.height,
        )
        drawPath(body, fill)
    }
    val stroke = color.copy(alpha = 0.64f * weight)
    drawPath(path, stroke.copy(alpha = stroke.alpha * 0.9f), style = Stroke(width = 5.dp.toPx()))
    drawPath(path, stroke, style = Stroke(width = 2.dp.toPx()))
}
