package org.sonorahq.sonora.look

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The hue that leads in a cover, in degrees, with its saturation there from 0 to 1. */
@Immutable
data class Tint(val hue: Float, val saturation: Float)

/** The colours one cover, or the wallpaper of the phone, gives the app. */
@Immutable
data class Palette(
    /** What Play, the selected tab and the playing title are drawn in. */
    val accent: Color,
    /** The text on top of the accent. */
    val ink: Color,
    /** What they come from, or null for the neutral ones. */
    val tint: Tint? = null,
    /** What a light page gets in its place, or null to work that out from the accent. */
    private val light: Palette? = null,
) {
    /** The same hue deep enough to be read on white, with white on top of it. */
    private val deep by lazy {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(accent.toArgb(), hsl)
        // Without a hue it is near black, since a grey would look switched off.
        if (hsl[1] == 0f) return@lazy Palette(accent = Color(0xFF1C1C1F), ink = Color.White)
        val tones = generateSequence(0.42f) { it - 0.02f }.map { ColorUtils.HSLToColor(floatArrayOf(hsl[0], hsl[1], it)) }
        Palette(accent = Color(tones.first { ColorUtils.calculateContrast(android.graphics.Color.WHITE, it) >= READABLE }), ink = Color.White)
    }

    /** The palette for a page that is [dark] or light. A cover is read for a dark one. */
    fun on(dark: Boolean): Palette = if (dark) this else light ?: deep

    companion object {
        /** What a cover with no hue of its own gives, and what shows before any cover loaded. */
        val Neutral = Palette(accent = Color(0xFFF2F2F2), ink = Color(0xFF0A0A0A))

        /**
         * Reads the leading hue of a cover the way the desktop app does: pixels vote for one of 24 hue
         * bins, weighted by saturation and lifted by lightness, so the little light colour on a dark
         * cover wins over the black around it. Takes a few milliseconds, so call it off the main thread.
         */
        fun of(image: Bitmap): Palette {
            val pixels = image.sampled(SAMPLE) ?: return Neutral
            val weight = DoubleArray(BINS)
            val x = DoubleArray(BINS)
            val y = DoubleArray(BINS)
            val saturation = DoubleArray(BINS)
            var seen = 0
            val hsl = FloatArray(3)
            for (pixel in pixels) {
                if (pixel ushr 24 < 128) continue
                seen += 1
                ColorUtils.colorToHSL(pixel, hsl)
                val hue = hsl[0] / 360.0
                val vivid = hsl[1].toDouble()
                val light = hsl[2]
                if (vivid < 0.14 || light < 0.10f || light > 0.94f) continue
                val bin = min(BINS - 1, (hue * BINS).toInt())
                val vote = vivid * (0.3 + 0.7 * light)
                weight[bin] += vote
                x[bin] += cos(hue * 2 * PI) * vote
                y[bin] += sin(hue * 2 * PI) * vote
                saturation[bin] += vivid * vote
            }
            fun score(bin: Int) = weight[bin] + (weight[(bin + BINS - 1) % BINS] + weight[(bin + 1) % BINS]) * 0.5
            val peak = (0 until BINS).maxBy(::score)
            if (score(peak) < max(seen * 0.01, 25.0)) return Neutral
            val cluster = listOf(peak, (peak + BINS - 1) % BINS, (peak + 1) % BINS)
            val total = cluster.sumOf { weight[it] }
            val angle = atan2(cluster.sumOf { y[it] }, cluster.sumOf { x[it] })
            val hue = (((if (angle < 0) angle + 2 * PI else angle) / (2 * PI)) * 360).toFloat()
            return of(Tint(hue, (cluster.sumOf { saturation[it] } / total).toFloat()))
        }

        /** The palette of a cover whose hue is known already. */
        fun of(tint: Tint) = Palette(
            accent = Color(ColorUtils.HSLToColor(floatArrayOf(tint.hue, tint.saturation.coerceIn(0.6f, 0.86f), 0.72f))),
            ink = Color(ColorUtils.HSLToColor(floatArrayOf(tint.hue, 0.42f, 0.055f))),
            tint = tint,
        )

        private const val BINS = 24
        private const val SAMPLE = 80

        /** The contrast that small text needs against its page. */
        private const val READABLE = 4.5
    }
}

/** The picture with pixels the app can read, which one that lies on the graphics chip has not. */
fun Bitmap.readable(): Bitmap = if (config == Bitmap.Config.HARDWARE) copy(Bitmap.Config.ARGB_8888, false) else this

/** The picture with pixels the app can read, scaled down so that neither side is longer than [side]. */
fun Bitmap.within(side: Int): Bitmap {
    val share = side / max(width, height).toFloat()
    if (share >= 1) return readable()
    return reading { it.scale(max(1, (width * share).roundToInt()), max(1, (height * share).roundToInt())) }
}

/**
 * Hands a picture whose pixels the app can read to [use], which must not keep it. A copy made for that takes 6 MB for a
 * large cover, and it goes at once rather than when garbage is collected.
 */
inline fun <T> Bitmap.reading(use: (Bitmap) -> T): T {
    val copy = readable()
    return try {
        use(copy)
    } finally {
        if (copy !== this) copy.recycle()
    }
}

/** The picture drawn small, as [side] by [side] colours, or null for one that cannot be read. */
fun Bitmap.sampled(side: Int): IntArray? = runCatching {
    reading { whole ->
        val small = whole.scale(side, side)
        IntArray(side * side).also { small.getPixels(it, 0, side, 0, 0, side, side) }
    }
}.getOrNull()

/** How much the colours of a cover are lifted in its light. */
private const val VIVID = 1.5f

/**
 * The picture blurred until only its light is left, with its colours lifted. It is small, and the
 * screen's own smooth scaling does the rest of the blur. Bright light is held back, so white words read
 * over a white cover's too.
 */
fun Bitmap.softened(): ImageBitmap? {
    val side = 40
    val source = sampled(side) ?: return null
    var plane = FloatArray(side * side * 3)
    source.forEachIndexed { at, pixel ->
        plane[at * 3] = (pixel shr 16 and 0xFF).toFloat()
        plane[at * 3 + 1] = (pixel shr 8 and 0xFF).toFloat()
        plane[at * 3 + 2] = (pixel and 0xFF).toFloat()
    }
    repeat(3) {
        plane = blurred(plane, side, step = 1, across = side)
        plane = blurred(plane, side, step = side, across = 1)
    }
    val pixels = IntArray(side * side) { at ->
        val (r, g, b) = Triple(plane[at * 3], plane[at * 3 + 1], plane[at * 3 + 2])
        val grey = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val held = if (grey > 100) (100 + (grey - 100) * 0.34f) / grey else 1f
        fun lifted(value: Float) = ((grey + (value - grey) * VIVID) * held).toInt().coerceIn(0, 255)
        (0xFF shl 24) or (lifted(r) shl 16) or (lifted(g) shl 8) or lifted(b)
    }
    return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** One pass of a box blur along the lines of [from], with the ends held. */
private fun blurred(from: FloatArray, side: Int, step: Int, across: Int): FloatArray {
    val reach = 5
    val into = FloatArray(from.size)
    for (line in 0 until side) for (at in 0 until side) for (channel in 0 until 3) {
        var sum = 0f
        for (shift in -reach..reach) sum += from[(line * across + (at + shift).coerceIn(0, side - 1) * step) * 3 + channel]
        into[(line * across + at * step) * 3 + channel] = sum / (reach * 2 + 1)
    }
    return into
}
