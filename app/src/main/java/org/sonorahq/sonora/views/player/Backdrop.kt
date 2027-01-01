package org.sonorahq.sonora.views.player

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.look.CALM_STEP
import org.sonorahq.sonora.look.nextStep
import org.sonorahq.sonora.look.sampled
import org.sonorahq.sonora.look.stretched
import org.sonorahq.sonora.shell.Calm
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.PlayerMode
import org.sonorahq.sonora.shell.segment

private const val SIDE = 96

/**
 * The colours of one cover made ready for the backdrop. Their brightness is brought into a narrow dark
 * range here, so white text reads over any cover without a veil on top.
 */
class CoverTones private constructor(
    /** The softened cover, which the waves are cut from. */
    val soft: Bitmap,
    /** The blur for the player without lyrics, darker toward the bottom like the waves are. */
    val still: Bitmap,
) {
    companion object {
        /** Takes a few milliseconds, so call it off the main thread. */
        fun of(image: Bitmap): CoverTones? {
            val pixels = image.sampled(SIDE) ?: return null
            val colours = FloatArray(SIDE * SIDE * 3) { at -> (pixels[at / 3] shr (16 - at % 3 * 8) and 0xFF) / 255f }
            val toned = toned(merged(colours))
            return CoverTones(bitmap(enriched(blurred(toned, 7))), still(enriched(blurred(toned, 18))))
        }

        /**
         * Runs neighbouring colours together as light does, on squared values. The bright parts of a cover win
         * over the black between them, so dark areas take the hue of what is near them.
         */
        private fun merged(colours: FloatArray): FloatArray {
            val squared = FloatArray(colours.size) { colours[it] * colours[it] }
            return blurred(squared, 5).also { for (at in it.indices) it[at] = sqrt(max(0f, it[at])) }
        }

        private fun light(colours: FloatArray, at: Int) = 0.2126f * colours[at] + 0.7152f * colours[at + 1] + 0.0722f * colours[at + 2]

        private inline fun average(colours: FloatArray, value: (Int) -> Float): Float {
            var sum = 0f
            for (at in colours.indices step 3) sum += value(at)
            return sum / (colours.size / 3)
        }

        /**
         * Moves the cover's average brightness into the dark range and flattens its contrast around that
         * average. The curve has no floor or ceiling to run into, so no area turns flat.
         */
        private fun toned(colours: FloatArray): FloatArray {
            val mean = average(colours) { light(colours, it) }
            val middle = 0.105f + 0.15f * (1 - exp(-mean / 0.22f))
            val out = colours.copyOf()
            for (at in colours.indices step 3) {
                val old = light(colours, at)
                val new = middle * (1 + 0.55f * tanh((old - mean) * 0.34f / middle))
                for (channel in 0 until 3) out[at + channel] = new * (1 + (colours[at + channel] - old) / (old + 0.05f))
            }
            return out
        }

        /**
         * Gives back the colour a wide blur averages away. Every place leans toward the cover's overall hue,
         * which keeps grey patches out of a colourful cover, and loud colours level off.
         */
        private fun enriched(colours: FloatArray): FloatArray {
            val mean = average(colours) { light(colours, it) }
            val cast = FloatArray(3) { channel -> average(colours) { colours[it + channel] - light(colours, it) } / max(mean, 0.001f) }
            val out = colours.copyOf()
            for (at in colours.indices step 3) {
                val level = light(colours, at)
                val chroma = FloatArray(3) { (colours[at + it] - level) * 0.6f + cast[it] * level * 0.4f }
                val reach = chroma.maxOf(::abs)
                val limit = 0.59f * level
                val gain = if (reach > 0.00001f) limit * tanh(reach * 2.5f / limit) / reach else 0f
                for (channel in 0 until 3) out[at + channel] = (level + chroma[channel] * gain).coerceIn(0f, 1f)
            }
            return out
        }

        /** Three passes of a box blur each way, which come close to a Gaussian. Edges are mirrored. */
        private fun blurred(source: FloatArray, reach: Int): FloatArray {
            var from = source
            var into = FloatArray(source.size)
            val share = 1f / (reach * 2 + 1)
            fun mirrored(index: Int) = if (index < 0) -index - 1 else if (index >= SIDE) 2 * SIDE - 1 - index else index
            repeat(3) {
                for ((step, across) in listOf(3 to SIDE * 3, SIDE * 3 to 3)) {
                    for (line in 0 until SIDE) for (channel in 0 until 3) {
                        val start = line * across + channel
                        var sum = 0f
                        for (index in -reach..reach) sum += from[start + mirrored(index) * step]
                        for (index in 0 until SIDE) {
                            into[start + index * step] = sum * share
                            sum += from[start + mirrored(index + reach + 1) * step] - from[start + mirrored(index - reach) * step]
                        }
                    }
                    val old = from
                    from = into
                    into = if (old === source) FloatArray(source.size) else old
                }
            }
            return from
        }

        private fun colour(r: Float, g: Float, b: Float): Int {
            fun byte(value: Float) = (value * 255).roundToInt().coerceIn(0, 255)
            return (0xFF shl 24) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
        }

        private fun bitmap(colours: FloatArray): Bitmap {
            val pixels = IntArray(SIDE * SIDE) { colour(colours[it * 3], colours[it * 3 + 1], colours[it * 3 + 2]) }
            return Bitmap.createBitmap(pixels, SIDE, SIDE, Bitmap.Config.ARGB_8888)
        }

        /** The middle of the blur, stretched to the shape of a phone, with a grain that keeps it from showing bands. */
        private fun still(colours: FloatArray): Bitmap {
            val (width, height) = 201 to 437
            val pixels = IntArray(width * height)
            fun place(index: Int, count: Int) = (0.12f + 0.76f * (index + 0.5f) / count) * SIDE - 0.5f
            for (y in 0 until height) {
                val down = place(y, height)
                val row = down.toInt()
                val shade = 1.05f - 0.5f * segment((y + 0.5f) / height, 0.1f, 1.05f)
                for (x in 0 until width) {
                    val along = place(x, width)
                    val near = (row * SIDE + along.toInt()) * 3
                    val grain = (Math.random() + Math.random() - 1).toFloat() / 255
                    fun value(channel: Int): Float {
                        val (at, dx, dy) = Triple(near + channel, along - along.toInt(), down - row)
                        val top = colours[at] + (colours[at + 3] - colours[at]) * dx
                        val low = colours[at + SIDE * 3] + (colours[at + SIDE * 3 + 3] - colours[at + SIDE * 3]) * dx
                        return (top + (low - top) * dy) * shade + grain
                    }
                    pixels[y * width + x] = colour(value(0), value(1), value(2))
                }
            }
            return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }
    }
}

/**
 * The colours of the playing cover, or null for a song without one. They are made as the song starts and not as the player
 * opens, so whoever calls this has to stay while the player is closed.
 */
@Composable
fun rememberTones(): State<CoverTones?> {
    val app = LocalApp.current
    val address = app.player.track?.let(app.player::large)
    val tones = remember { mutableStateOf<CoverTones?>(null) }
    LaunchedEffect(address) {
        val image = if (address == null) null else app.images.image(address) ?: return@LaunchedEffect
        tones.value = image?.let { withContext(Dispatchers.Default) { CoverTones.of(it) } }
    }
    return tones
}

/**
 * The playing cover's colours behind the full player, from [rememberTones]. It is a plain blur under the cover and the
 * queue, and slow waves of the same cover fade in over it while the lyrics show, where the phone can run their shader.
 */
@Composable
fun Backdrop(tones: State<CoverTones?>, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val player = app.player
    val waving = app.shell.mode == PlayerMode.Lyrics && app.shell.present
    val waves = animateFloatAsState(if (waving) 1f else 0f, tween(1000), label = "waves")
    val waved by remember { derivedStateOf { waves.value > 0 } }
    Box(modifier.background(Color(0xFF1A1A1A))) {
        Crossfade(tones.value, animationSpec = tween(800), label = "backdrop") { shown ->
            if (shown == null) return@Crossfade
            val still = remember(shown) { shown.still.asImageBitmap() }
            Canvas(Modifier.fillMaxSize()) {
                // The waves are over all of it by then.
                if (waves.value == 1f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return@Canvas
                val size = IntSize(size.width.roundToInt(), size.height.roundToInt())
                drawImage(still, dstOffset = IntOffset.Zero, dstSize = size, filterQuality = FilterQuality.High)
            }
            if (waved && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Waves(shown, drifting = player.wantsPlay && !Calm.on) { waves.value }
        }
    }
}

/** How many dp of the screen one pixel of the waves covers. They are too soft to need more, and each step of them is drawn whole. */
private const val COARSE = 2

/** The waves. They ease to a halt with the song and go on from the same place. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun Waves(tones: CoverTones, drifting: Boolean, light: () -> Float) {
    val shader = remember(tones) {
        RuntimeShader(WAVES).apply {
            val cover = BitmapShader(tones.soft, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
            cover.filterMode = BitmapShader.FILTER_MODE_LINEAR
            setInputBuffer("cover", cover)
        }
    }
    var drift by remember { mutableDoubleStateOf(10.0) }
    var pace by remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(drifting) {
        val goal = if (drifting) 1.0 else 0.0
        var last = 0L
        while (drifting || pace > 0.01) {
            // The waves are slow, and each step of them fills the whole screen anew.
            nextStep(CALM_STEP)
            val now = withFrameNanos { it }
            val step = if (last == 0L) 0.0 else min(0.1, (now - last) / 1e9)
            last = now
            pace += (goal - pace) * (1 - exp(-step * 4))
            drift += step * pace * 1.6
        }
    }
    val whole = remember { FloatArray(2) }
    Canvas(Modifier.fillMaxSize().stretched(COARSE, whole) { alpha = light() }) {
        shader.setFloatUniform("size", whole)
        shader.setFloatUniform("t", drift.toFloat())
        drawRect(ShaderBrush(shader))
    }
}

/**
 * Three turned copies of the softened cover on a plane that slow sines bend. They melt into each other over
 * most of the screen's width. The bends stay too weak to fold the plane and the mirrored edges of the
 * blurred cover are level, so nothing leaves a crease.
 */
private const val WAVES = """
uniform shader cover;
uniform float2 size;
uniform float t;

float3 turned(float2 p, float2 centre, float turn, float twist, float scale) {
    float2 d = p - centre;
    float angle = turn + twist * exp(-dot(d, d) * 1.1);
    float c = cos(angle);
    float s = sin(angle);
    float2 uv = 0.5 + float2(c * d.x - s * d.y, s * d.x + c * d.y) * scale;
    return cover.eval(uv * 96.0).rgb;
}

float swell(float2 p, float angle, float offset) {
    float f = clamp((cos(angle) * p.x + sin(angle) * p.y - offset + 0.34) / 0.68, 0.0, 1.0);
    return f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
}

float grain(float2 p) {
    float3 q = fract(float3(p.x, p.y, p.x) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

half4 main(float2 at) {
    float2 uv = at / size;
    float2 p = (uv - 0.5) * float2(1.0, size.y / size.x);
    p += 0.20 * sin(float2(1.30, 1.469) * p.yx + float2(0.23, -0.184) * t + float2(0.4, 1.78));
    p += 0.09 * sin(float2(2.10, 2.373) * p.yx + float2(-0.19, 0.152) * t + float2(2.6, 5.52));

    float3 c = 1.03 * turned(p, float2(0.1 * sin(t * 0.11), -0.45), t * 0.05, 1.2, 0.5);
    c = mix(c, 0.93 * turned(p, float2(0.3, 0.1 + 0.1 * cos(t * 0.1)), 2.2 - t * 0.06, -1.3, 0.55),
            swell(p, 0.6 + 0.25 * sin(t * 0.09), 0.05 + 0.15 * sin(t * 0.13)));
    c = mix(c, 1.07 * turned(p, float2(-0.25, 0.75), 4.1 + t * 0.07, 1.3, 0.5),
            swell(p, 1.9 + 0.25 * sin(t * 0.08 + 2.0), 0.35 + 0.15 * sin(t * 0.11 + 1.0)));

    float down = clamp((uv.y - 0.1) / 0.95, 0.0, 1.0);
    c *= 1.05 - 0.5 * down * down * (3.0 - 2.0 * down);
    float noise = grain(at) + grain(at + 71.7) - 1.0;
    return half4(half3(c + noise / 255.0), 1.0);
}
"""
