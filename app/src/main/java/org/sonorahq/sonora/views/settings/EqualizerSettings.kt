package org.sonorahq.sonora.views.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.EqualizerPreset
import org.sonorahq.sonora.core.EqualizerSound
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.tabular
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.views.parts.Panel
import org.sonorahq.sonora.views.parts.PickRow
import org.sonorahq.sonora.views.parts.ToggleRow
import org.sonorahq.sonora.views.parts.sliderColours

private val EqualizerPreset.title: Int
    @StringRes get() = when (this) {
        EqualizerPreset.FLAT -> R.string.settings_equalizer_flat
        EqualizerPreset.BASS_BOOST -> R.string.settings_equalizer_bass_boost
        EqualizerPreset.BASS_REDUCER -> R.string.settings_equalizer_bass_reducer
        EqualizerPreset.TREBLE_BOOST -> R.string.settings_equalizer_treble_boost
        EqualizerPreset.VOCAL -> R.string.settings_equalizer_vocal
        EqualizerPreset.ROCK -> R.string.settings_equalizer_rock
        EqualizerPreset.POP -> R.string.settings_equalizer_pop
        EqualizerPreset.JAZZ -> R.string.settings_equalizer_jazz
        EqualizerPreset.CLASSICAL -> R.string.settings_equalizer_classical
        EqualizerPreset.ELECTRONIC -> R.string.settings_equalizer_electronic
        EqualizerPreset.ACOUSTIC -> R.string.settings_equalizer_acoustic
        EqualizerPreset.LOUDNESS -> R.string.settings_equalizer_loudness
    }

@Composable
private fun decibels(gain: Double): String = stringResource(R.string.unit_db, String.format(LocalConfiguration.current.locales[0], "%+.1f", gain))

/** A preset or a curve drawn with a finger, bass and treble over it, and the limiter that keeps a boost from clipping. */
@Composable
internal fun EqualizerSettings() {
    val model = LocalSettings.current
    val sound = model.preferences.equalizer ?: return
    SettingsPage(stringResource(R.string.settings_equalizer)) {
        Panel {
            ToggleRow(stringResource(R.string.settings_equalizer), sound.on) { on -> model.change { it.setEqualizer(on) } }
            val presets: List<EqualizerPreset?> = EqualizerPreset.entries + if (sound.drawn || sound.preset == null) listOf(null) else emptyList()
            PickRow(stringResource(R.string.preset), presets.map { stringResource(it?.title ?: R.string.settings_equalizer_custom) }, presets.indexOf(sound.preset)) { at ->
                model.change { core -> presets[at]?.let(core::playPreset) ?: core.playDrawnCurve() }
            }
        }
        Panel(Modifier.padding(top = 16.dp)) { CurveEditor(sound) { gains, settled -> model.change { it.drawCurve(gains, settled) } } }
        Panel(Modifier.padding(top = 16.dp)) {
            Tone(stringResource(R.string.equalizer_bass), sound.bass) { value, settled -> model.change { it.setTone(value, sound.treble, settled) } }
            Tone(stringResource(R.string.equalizer_treble), sound.treble) { value, settled -> model.change { it.setTone(sound.bass, value, settled) } }
        }
        Panel(Modifier.padding(top = 16.dp)) { ToggleRow(stringResource(R.string.equalizer_limiter), sound.limiter) { on -> model.change { it.setLimiter(on) } } }
    }
}

/** A line for bass or treble that settles when the finger lifts. */
@Composable
private fun Tone(title: String, value: Double, set: (Double, Boolean) -> Unit) {
    val reach = LocalSettings.current.core.toneReach().toFloat()
    val now by rememberUpdatedState(value)
    Column(Modifier.padding(horizontal = Theme.inset, vertical = 12.dp)) {
        Row {
            Text(title, Modifier.weight(1f), style = Type.bodyLarge, color = Theme.title)
            Text(decibels(value), style = Type.bodyLarge.tabular(), color = Theme.muted)
        }
        Slider(
            value.toFloat(), { set((it * 2).roundToInt() / 2.0, false) }, valueRange = -reach..reach, onValueChangeFinished = { set(now, true) },
            colors = sliderColours(),
        )
    }
}

private val Bands = listOf("31", "63", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

/** What the curve goes over in hertz, from one end to the other, with each octave as wide as the next. */
private const val LOWEST = 20.0
private const val HIGHEST = 20_000.0

/** How far from the left a band stands, in shares of the width. The first one is at 31.25 Hz. */
private fun place(band: Int): Float = (ln(31.25 / LOWEST * (1 shl band)) / ln(HIGHEST / LOWEST)).toFloat()

/**
 * The curve over ten bands an octave apart. A finger that goes up or down anywhere on the panel takes the
 * nearest band along, by as much as it moves itself. The point of a band lies on the curve, which its neighbours and the
 * tone lift too.
 */
@Composable
private fun CurveEditor(sound: EqualizerSound, draw: (List<Double>, Boolean) -> Unit) {
    val tone = Theme.tone
    val ground = Theme.background
    val line = if (sound.on) playingPalette.accent else Theme.faint
    val now by rememberUpdatedState(sound)
    val send by rememberUpdatedState(draw)
    var held by remember { mutableIntStateOf(-1) }
    Column(Modifier.padding(horizontal = Theme.inset, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            Text(decibels(12.0), Modifier.weight(1f), style = Type.labelSmall, color = Theme.muted)
            if (held >= 0) Text("${stringResource(R.string.unit_hz, Bands[held])}  ${decibels(sound.gains[held])}", style = Type.labelSmall.tabular(), color = Theme.title)
        }
        Canvas(
            Modifier.fillMaxWidth().height(200.dp).pointerInput(Unit) {
                var gain = 0.0
                detectVerticalDragGestures(
                    onDragStart = { at ->
                        held = Bands.indices.minBy { abs(place(it) - at.x / size.width) }
                        gain = now.gains[held]
                    },
                    onDragEnd = {
                        send(now.gains, true)
                        held = -1
                    },
                    onDragCancel = { held = -1 },
                ) { change, step ->
                    change.consume()
                    gain = (gain - step / size.height * 24).coerceIn(-12.0, 12.0)
                    val next = (gain * 2).roundToInt() / 2.0
                    if (held >= 0 && next != now.gains[held]) send(now.gains.toMutableList().apply { this[held] = next }, false)
                }
            },
        ) {
            fun x(band: Int) = size.width * place(band)
            fun y(gain: Double) = (size.height * (0.5 - gain / 24)).toFloat()
            for (gain in listOf(-12.0, -6.0, 0.0, 6.0, 12.0)) {
                drawLine(tone.copy(alpha = if (gain == 0.0) 0.18f else 0.06f), Offset(0f, y(gain)), Offset(size.width, y(gain)), 1f)
            }
            val curve = Path()
            sound.response.forEachIndexed { index, gain ->
                val at = Offset(size.width * index / (sound.response.size - 1).coerceAtLeast(1), y(gain.coerceIn(-12.0, 12.0)))
                if (index == 0) curve.moveTo(at.x, at.y) else curve.lineTo(at.x, at.y)
            }
            val area = Path().apply {
                addPath(curve)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(area, Brush.verticalGradient(listOf(line.copy(alpha = 0.28f), line.copy(alpha = 0.02f))))
            drawPath(curve, line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            for (band in sound.gains.indices) {
                val at = place(band) * sound.response.lastIndex
                val before = sound.response.getOrElse(at.toInt()) { 0.0 }
                val after = sound.response.getOrElse(at.toInt() + 1) { before }
                val gain = (before + (after - before) * (at - at.toInt())).coerceIn(-12.0, 12.0)
                val size = if (band == held) 11.dp.toPx() else 7.dp.toPx()
                drawCircle(ground, size + 1.dp.toPx(), Offset(x(band), y(gain)))
                drawCircle(line, size - 1.dp.toPx(), Offset(x(band), y(gain)))
            }
        }
        Layout(content = {
            Bands.forEachIndexed { band, name -> Text(name, style = Type.labelSmall, color = if (band == held) Theme.title else Theme.muted) }
        }) { names, room ->
            val placed = names.map { it.measure(Constraints()) }
            layout(room.maxWidth, placed.maxOf { it.height }) {
                placed.forEachIndexed { band, name -> name.place((room.maxWidth * place(band) - name.width / 2).roundToInt(), 0) }
            }
        }
    }
}
