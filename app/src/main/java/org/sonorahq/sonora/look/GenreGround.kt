package org.sonorahq.sonora.look

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.withClip
import java.text.Normalizer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import org.sonorahq.sonora.core.Genre
import org.sonorahq.sonora.shell.segment

/**
 * The ground of a genre's tile. A picture melts into its own blurred light where the name lies. A genre without a
 * picture has a light of its own behind reeded glass. Each ground is drawn once as a picture, so a grid of them
 * scrolls for free.
 */
object GenreGround {
    /** The width of one rib in dp. */
    private const val RIB = 12.5f

    /** How many times wider a rib sees than it is. */
    private const val SIGHT = 7.4f

    private val made = object : LruCache<String, Bitmap>(32 shl 20) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private fun key(genre: Genre, size: Size) = "${genre.cover}#${genre.name}#$size"

    /** The ground of a genre in [size] pixels if it was drawn already. */
    fun ready(genre: Genre, size: Size): Bitmap? = made.get(key(genre, size))

    /** Lets go of every ground that is on no tile. */
    fun forget() = made.evictAll()

    /**
     * Draws the ground of a genre, which takes a few milliseconds and belongs off the main thread. One whose
     * [picture] did not load gets a light for now and is not kept.
     */
    fun draw(genre: Genre, picture: Bitmap?, size: Size, density: Float): Bitmap {
        val drawn = if (picture == null) lit(genre.name, size, density) else picture.reading { melted(it, size, density) }
        if (picture != null || genre.cover == null) made.put(key(genre, size), drawn)
        return drawn
    }

    private fun melted(picture: Bitmap, size: Size, density: Float): Bitmap {
        val area = RectF(0f, 0f, size.width.toFloat(), size.height.toFloat())
        val part = max(area.width() / picture.width, area.height() / picture.height)
        val (wide, high) = picture.width * part to picture.height * part
        val clear = createBitmap(size.width, size.height)
        Canvas(clear).drawBitmap(
            picture, null, RectF((area.width() - wide) / 2, (area.height() - high) / 2, (area.width() + wide) / 2, (area.height() + high) / 2), Smooth,
        )
        // Scaled down and up again, which blurs it a little.
        val hazy = clear.scale(max(1, (size.width / density / 4).roundToInt()), max(1, (size.height / density / 4).roundToInt()))
        val soft = clear.softened()?.asAndroidBitmap()
        val whole = clear.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(whole)
        canvas.layer(area, 0.36f, 0.58f) { drawBitmap(hazy, null, area, Smooth) }
        if (soft != null) canvas.layer(area, 0.46f, 0.74f) { drawBitmap(soft, null, area, Smooth) }
        // A black picture would vanish on a black page.
        canvas.drawColor(ink(1f, 0.055f))
        canvas.ramp(area, 0.38f, 0.74f, 0.42f)
        return whole
    }

    private fun lit(name: String, size: Size, density: Float): Bitmap {
        val area = RectF(0f, 0f, size.width.toFloat(), size.height.toFloat())
        val drawn = createBitmap(size.width, size.height)
        val canvas = Canvas(drawn)
        val light = GenreLight(name).picture()
        val count = max(1, (area.width() / (RIB * density)).roundToInt())
        val width = area.width() / count
        val glass = glass(width)
        for (index in 0 until count) {
            val slot = RectF(index * width, 0f, (index + 1) * width, area.height())
            // Each rib is a lens that turns what it sees round.
            canvas.withClip(slot) {
                save()
                translate(slot.centerX(), 0f)
                scale(-1 / SIGHT, 1f)
                translate(-slot.centerX(), 0f)
                // The outer ribs look past the picture, where its own edge goes on.
                drawBitmap(light, null, RectF(-width * SIGHT / 2, 0f, area.right + width * SIGHT / 2, area.bottom), Smooth)
                restore()
                translate(slot.left, 0f)
                drawRect(0f, 0f, width, area.height(), glass)
            }
        }
        canvas.ramp(area, 0.45f, 1f, 0.34f)
        return drawn
    }

    /** The light and the dark side of a rib. */
    private fun glass(width: Float) = Paint().apply {
        shader = LinearGradient(
            0f, 0f, width, 0f,
            intArrayOf(ink(0f, 0.08f), ink(1f, 0.07f), ink(1f, 0f), ink(0f, 0f), ink(0f, 0.13f), ink(0f, 0.2f)),
            floatArrayOf(0f, 0.08f, 0.5f, 0.5f, 0.92f, 1f), Shader.TileMode.CLAMP,
        )
    }

    /** Draws something that comes in from nothing between two heights, given as shares of the area. */
    private fun Canvas.layer(area: RectF, top: Float, bottom: Float, draw: Canvas.() -> Unit) {
        val layer = saveLayer(area, null)
        draw()
        ramp(area, top, bottom, 1f, PorterDuffXfermode(PorterDuff.Mode.DST_IN))
        restoreToCount(layer)
    }

    /** Lays black over the area that comes in between two heights and stays as [dark] below them. */
    private fun Canvas.ramp(area: RectF, top: Float, bottom: Float, dark: Float, mode: PorterDuffXfermode? = null) = drawRect(
        area,
        Paint().apply {
            val steps = FloatArray(9) { it / 8f }
            shader = LinearGradient(
                0f, area.height() * top, 0f, area.height() * bottom,
                IntArray(9) { ink(0f, segment(steps[it], 0f, 1f) * dark) }, steps, Shader.TileMode.CLAMP,
            )
            xfermode = mode
        },
    )

    private fun ink(grey: Float, alpha: Float) = android.graphics.Color.argb(alpha, grey, grey, grey)

    private val Smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
}

/**
 * The light behind the glass of a genre that has no picture. It comes from the name alone, so a genre looks the same
 * everywhere, and its hue from the name's place in the alphabet, so a sorted list runs through the colours in order.
 */
private class GenreLight(name: String) {
    /** In degrees. */
    private val hue: Float
    private val near: Pair<Float, Float>
    private val far: Pair<Float, Float>

    init {
        val sum = name.encodeToByteArray().fold(2_166_136_261u) { sum, byte -> (sum xor byte.toUByte().toUInt()) * 16_777_619u }
        val chance = (sum % 9973u).toFloat() / 9973
        val letters = Normalizer.normalize(name, Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }.lowercase().take(2).map { it.code - 'a'.code }
        val first = letters.firstOrNull()
        val place = if (first != null && first in 0..25) (first * 26 + (letters.getOrNull(1) ?: 0).coerceIn(0, 25)) / 676f else chance
        hue = 20 + place * 320
        val turn = chance * 2 * PI.toFloat()
        near = 0.5f + 0.42f * cos(turn) to 0.42f + 0.4f * sin(turn)
        far = 0.5f - 0.45f * cos(turn + 0.6f) to 0.5f - 0.4f * sin(turn + 0.6f)
    }

    /** Two soft lights on a dark ground, small enough to be drawn in no time. It is scaled up smoothly. */
    fun picture(): Bitmap {
        val pixels = IntArray(WIDTH * HEIGHT) { at ->
            val u = (at % WIDTH + 0.5f) / WIDTH
            val v = (at / WIDTH + 0.5f) / HEIGHT
            val p = exp(-((u - near.first).pow(2) * 3.4f + (v - near.second).pow(2) * 3))
            val q = exp(-((u - far.first).pow(2) * 4 + (v - far.second).pow(2) * 4))
            oklch(0.2f + 0.5f * p + 0.14f * q, 0.06f + 0.1f * p + 0.07f * q, hue + 34 * q - 22 * p)
        }
        return Bitmap.createBitmap(pixels, WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
    }

    /** A colour from OKLCH, where equal lightness looks equally light in every hue. */
    private fun oklch(light: Float, chroma: Float, degrees: Float): Int {
        val angle = degrees * PI.toFloat() / 180
        val (a, b) = chroma * cos(angle) to chroma * sin(angle)
        val l = (light + 0.39633778f * a + 0.21580376f * b).pow(3)
        val m = (light - 0.10556135f * a - 0.06385417f * b).pow(3)
        val s = (light - 0.08948418f * a - 1.2914855f * b).pow(3)
        fun curved(value: Float) = (if (value <= 0.0031308f) 12.92f * value else 1.055f * value.pow(1 / 2.4f) - 0.055f).coerceIn(0f, 1f)
        return android.graphics.Color.rgb(
            curved(4.0767417f * l - 3.3077116f * m + 0.23096994f * s),
            curved(-1.268438f * l + 2.6097574f * m - 0.3413194f * s),
            curved(-0.00419609f * l - 0.7034186f * m + 1.7076147f * s),
        )
    }

    private companion object {
        const val WIDTH = 44
        const val HEIGHT = 28
    }
}
