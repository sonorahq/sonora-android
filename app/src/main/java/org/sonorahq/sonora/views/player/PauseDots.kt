package org.sonorahq.sonora.views.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The three dots of a silence that lasts [from] one place of a song [to] another. The first springs up and spits the other two
 * out, the sung light crosses them as it crosses a word, a slow breath runs along the row, and just before the next line they
 * breathe out to nothing. The motion and its figures are the desktop's. [moving] is off for a listener who wants less motion.
 */
class PauseDots(private val from: Double, private val to: Double, private val moving: Boolean) {
    /** Where a dot stands against its place in the row. */
    private class Pose(
        /** How far back toward the first dot, in steps from one dot to the next. */
        val back: Double = 0.0,
        /** How high above the row, in sizes of the text. */
        var up: Double = 0.0,
        var scale: Double = 1.0,
        /** In widths of a dot. */
        val blur: Double = 0.0,
        var opacity: Double = 1.0,
    )

    private class Link(var along: Double = 0.0, var up: Double = 0.0, var speed: Double = 0.0, var rising: Double = 0.0, var out: Double = 0.0) {
        fun copy() = Link(along, up, speed, rising, out)
    }

    private val leaving = max(0.0, to - GONE - LEAVE)

    /** When the light sets out across the dots, once they are in. */
    private val lighting = min(from + 0.5, leaving)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowing = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = Color.WHITE }
    private val place = Matrix()

    /** The blurred picture of a dot of [haloSize] pixels, made for that size when it is first drawn. */
    private var halo: Bitmap? = null
    private var haloSize = 0f

    /**
     * Draws the row at [size] pixels to a dp into a space [wide] and [tall] pixels large. [shown] is how long the dots have been on
     * screen, and [mirrored] turns the row round for a text that reads from the right.
     */
    fun draw(canvas: Canvas, wide: Float, tall: Float, size: Float, position: Double, shown: Double, mirrored: Boolean) {
        val front = (DOT * 4 + BETWEEN * 2) * through(lighting, leaving, position)
        val gone = position - leaving
        val poses = entering(min(shown, max(0.0, position - from)))
        for (index in 0..2) {
            val pose = poses[index]
            val lifted = lifted(index, front)
            if (moving && gone >= 0) {
                val left = exiting(index, gone, 0.1 * lifted)
                pose.up += left.up
                pose.scale *= left.scale
                pose.opacity *= left.opacity
            } else {
                pose.up += 0.1 * lifted
            }
            pose.scale *= breath(index, position)
            if (pose.opacity <= 0 || pose.scale <= 0.01) continue

            canvas.withSave {
                // Everything is counted from the edge the text starts at and turned round for a mirrored row.
                if (mirrored) scale(-1f, 1f, wide / 2, 0f)
                translate(0f, tall / 2)
                scale(size, size)
                translate((VERSE * 0.05 + PITCH * (index - pose.back)).toFloat(), (-pose.up * VERSE).toFloat())
                // The first grows from the text's edge, the others from their middle.
                scale(pose.scale.toFloat(), pose.scale.toFloat(), if (index == 0) 0f else (DOT / 2).toFloat(), 0f)
                dot(pose, (front - PITCH * index) / DOT, glow(index, (front - PITCH * index) / DOT, position) * pose.opacity, size)
            }
        }
    }

    private fun Canvas.dot(pose: Pose, reach: Double, glow: Double, size: Float) {
        val radius = (DOT / 2).toFloat()
        if (glow > 0.004) {
            val picture = halo(size)
            glowing.alpha = round(glow * 255).toInt()
            withTranslation(radius, 0f) {
                scale(HALO_STEP / size, HALO_STEP / size)
                drawBitmap(picture, -picture.width / 2f, -picture.height / 2f, glowing)
            }
        }
        val soft = pose.blur * DOT
        if (soft > 0.3) {
            // A dot that has just come out is a blur, and the light has not reached it by then.
            val dark = LyricsType.UNSUNG * pose.opacity
            val wide = (DOT / 2 + 2 * soft).toFloat()
            fill.shader = RadialGradient(
                radius, 0f, wide,
                IntArray(9) { white(dark * (1 - eased(through(DOT / 2 - 2 * soft, DOT / 2 + 2 * soft, wide * it / 8.0)))) },
                null, Shader.TileMode.CLAMP,
            )
            drawCircle(radius, 0f, wide, fill)
            return
        }
        val light = (1 - 0.12 * min(1.0, glow / 0.35)) * pose.opacity
        val sweep = LinearGradient(0f, 0f, 1f, 0f, white(light), white(LyricsType.UNSUNG * pose.opacity), Shader.TileMode.CLAMP)
        place.setTranslate((reach - 1).toFloat(), 0f)
        place.postScale(DOT.toFloat(), 1f)
        sweep.setLocalMatrix(place)
        fill.shader = sweep
        drawCircle(radius, 0f, radius, fill)
    }

    private fun white(light: Double) = Color.argb(round(light.coerceIn(0.0, 1.0) * 255).toInt(), 255, 255, 255)

    private fun halo(size: Float): Bitmap {
        halo?.let { if (haloSize == size) return it }
        val sigma = max(4.0, VERSE * 0.14).toFloat() * size / HALO_STEP
        val radius = (DOT / 2).toFloat() * size / HALO_STEP
        val side = 2 * ceil(radius + sigma * 3).toInt()
        val sharp = createBitmap(side, side, Bitmap.Config.ALPHA_8)
        Canvas(sharp).drawCircle(side / 2f, side / 2f, radius, Paint(Paint.ANTI_ALIAS_FLAG))
        haloSize = size
        return sharp.softened(sigma).also { halo = it }
    }

    private fun glow(index: Int, reach: Double, position: Double): Double {
        val along = DOT * 4 + BETWEEN * 2
        val near = PITCH * index
        val start = lighting + (leaving - lighting) * near / along
        val end = lighting + (leaving - lighting) * (near + DOT * 2) / along
        return Lettering.glowing(Span(start, end), end - start, position) * eased(reach / 2)
    }

    /** How far a dot is lifted, from 0 to 1. The lift is handed from dot to dot as the light crosses them. */
    private fun lifted(index: Int, front: Double): Double {
        if (!moving) return 0.0
        val here = PITCH * index + DOT
        val reach = if (front < here) (if (index == 0) here else PITCH) else if (index < 2) PITCH else DOT * 4 + BETWEEN * 2 - here
        return cos(((front - here) / reach).coerceIn(-1.0, 1.0) * PI / 2).pow(2)
    }

    /** The size a slow breath gives a dot. Whole breaths fill the silence. */
    private fun breath(index: Int, position: Double): Double {
        if (!moving || position >= leaving) return 1.0
        val lag = 0.22
        val body = leaving - lighting - lag * 2
        if (body <= 0) return 1.0
        val breaths = max(1.0, round(body / 2.6))
        val into = (position - lighting - lag * index).coerceIn(0.0, body)
        return 1 + 0.12 * (1 - cos(into / body * breaths * 2 * PI)) / 2
    }

    private fun entering(shown: Double): List<Pose> {
        if (!moving || shown >= ENTRANCE) return List(3) { Pose() }
        val links = fanned(shown - 0.13)
        val grown = shown - 0.08
        val poses = List(3) { index ->
            val link = links[index]
            when {
                index == 0 && grown > 0 -> Pose(
                    up = link.up, scale = sprung(0.38, 0.25, 5.0, grown), blur = 0.3 * (1 - quint(grown / 0.3)), opacity = min(1.0, grown / 0.04),
                )
                index > 0 && link.out > 0 -> Pose(
                    back = index - link.along, up = link.up, scale = 0.25 + 0.75 * quint(link.out / 0.35),
                    blur = 0.3 * (1 - quint(link.out / 0.44)), opacity = min(1.0, link.out / 0.04),
                )
                else -> Pose(scale = 0.0, opacity = 0.0)
            }
        }
        // Each comes out of the one before it. Two of them over each other would show brighter, so one stays hidden as far as it
        // still lies inside.
        fun across(index: Int) = (index - poses[index].back) * PITCH / DOT + if (index == 0) (poses[0].scale - 1) / 2 else 0.0
        for (index in 1..2) {
            val size = poses[index].scale
            val other = poses[index - 1].scale
            val inside = abs(size - other) / 2
            val apart = hypot(across(index - 1) - across(index), (poses[index - 1].up - poses[index].up) * VERSE / DOT)
            poses[index].opacity *= ((apart - inside) / max(1e-6, (size + other) / 2 - inside)).coerceIn(0.0, 1.0).pow(3)
        }
        return poses
    }

    /** Where the dots stand [spat] seconds after the first spat the second out. The third rides inside the second until that lets it go. */
    private fun fanned(spat: Double): List<Link> {
        if (spat <= 0) return List(3) { Link() }
        val links = mutableListOf(Link(rising = -0.7), Link(up = -0.14, speed = 8.0, rising = 2.0), Link())
        links[2] = links[1].copy()
        val next = round(0.025 / STEP).toInt()
        repeat(round(spat / STEP).toInt()) { tick ->
            if (tick == next) links[2] = links[1].copy().apply {
                up = -0.14
                speed += 8 * 0.15
                rising = 2 * 0.7
            }
            for (index in 0..2) {
                if (index == 2 && tick < next) {
                    links[2] = links[1].copy()
                    continue
                }
                val natural = 2 * PI / (0.44 * PULLS[index])
                fun pull(off: Double, speed: Double) = (-natural * natural * off - 2 * 0.88 * natural * speed) * STEP
                val link = links[index]
                if (index > 0) link.speed += pull(link.along - index, link.speed)
                link.rising += pull(link.up, link.rising)
                link.along += link.speed * STEP
                link.up += link.rising * STEP
            }
        }
        links[1].out = spat
        links[2].out = spat - 0.025
        return links
    }

    /** A dot takes one last breath and breathes out to nothing, the last dot first, rising a little. */
    private fun exiting(index: Int, gone: Double, raised: Double): Pose {
        val local = gone - 0.024 * (2 - index)
        if (local <= 0) return Pose(up = raised)
        val natural = 2 * PI / 0.22
        var scale = 1.0
        var speed = 0.0
        repeat(round(local / STEP).toInt()) { tick ->
            val target = if (tick * STEP < 0.1) 1.22 else 0.0
            speed += (-natural * natural * (scale - target) - 2 * natural * speed) * STEP
            scale += speed * STEP
        }
        if (scale <= 0.04) return Pose(scale = 0.0, opacity = 0.0)
        return Pose(up = raised + (0.06 - raised) * sprung(0.28, 0.0, 0.0, local), scale = scale, opacity = eased((scale - 0.04) / 0.46))
    }

    companion object {
        /** How long the dots take to come in. */
        const val ENTRANCE = 1.2

        /** How far a dot or its glow may reach past the row, in dp. */
        const val SPILL = 20f

        /** The size of the text around them and their own measures, in dp. */
        private const val VERSE = (LyricsType.SIZE * LyricsType.REST).toDouble()
        private const val DOT = VERSE * 0.36
        private const val BETWEEN = VERSE * 0.32
        private const val PITCH = DOT + BETWEEN
        private const val LEAVE = 0.33
        private const val GONE = 0.13

        /** The step the springs are worked out by, in seconds. */
        private const val STEP = 1.0 / 600
        private val PULLS = doubleArrayOf(0.8, 1.02, 1.04)

        /** How many pixels of the screen one of the blurred picture covers. */
        private const val HALO_STEP = 3f

        /** Where a spring that set out from 0 toward 1 stands. It settles over [span] seconds. */
        private fun sprung(span: Double, bounce: Double, speed: Double, time: Double): Double {
            val natural = 2 * PI / span
            val damping = 1 - bounce
            val fade = exp(-damping * natural * time)
            if (damping >= 1) return 1 + fade * (-1 + (speed - natural) * time)
            val turning = natural * sqrt(1 - damping * damping)
            return 1 + fade * (-cos(turning * time) + (speed - damping * natural) / turning * sin(turning * time))
        }

        private fun quint(progress: Double): Double = 1 - (1 - progress.coerceIn(0.0, 1.0)).pow(5)
    }
}
