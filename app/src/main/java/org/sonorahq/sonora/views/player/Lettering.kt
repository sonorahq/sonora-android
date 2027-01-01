package org.sonorahq.sonora.views.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.icu.text.BreakIterator
import android.text.TextPaint
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import org.sonorahq.sonora.R

/** The faces of the lyrics and how large they come out on this screen. */
class LyricsFaces(context: Context, private val density: Float, private val fontScale: Float) {
    private val display = ResourcesCompat.getFont(context, R.font.inter_display_bold)
    private val bold = ResourcesCompat.getFont(context, R.font.inter_bold)
    private val medium = ResourcesCompat.getFont(context, R.font.inter_medium)

    /** A face at [size] sp, with [tracking] dp between its letters and [leading] dp between its rows. */
    inner class Face(typeface: Typeface?, size: Float, tracking: Float, leading: Float) {
        val leading = leading * density
        val pixel = density
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.typeface = typeface
            textSize = size * fontScale * pixel
            letterSpacing = tracking / (size * fontScale)
            // Hinting would pull letters to whole pixels, and by another way at every size.
            hinting = Paint.HINTING_OFF
            color = Color.WHITE
        }
    }

    fun sung(size: Float) = Face(display, size, TRACKING, 1f)
    fun reading(size: Float) = Face(medium, size, 0f, 0f)
    fun plain(size: Float) = Face(bold, size, -0.4f, 0f)

    /** [size], or less for a [text] with a word that would not fit into [width] pixels and would be broken. */
    fun fitted(text: String, size: Float, width: Int): Float {
        val paint = sung(size).paint
        // The hyphen a word breaks after stays on its row.
        val widest = text.split(BREAKS).filter { word -> word.none { it.isWide } }.maxOfOrNull { paint.measureText("$it-") } ?: 0f
        return if (width <= 0 || widest <= width) size else size * width / widest
    }

    private companion object {
        const val TRACKING = -0.3f
        val BREAKS = Regex("[\\s\\-–—]+")
    }
}

/** How a text stands at one moment, which its line tells it. */
class Stance {
    /** The light of the letters still to come and of the sung ones. */
    var dim = 1f
    var bright = 0f

    /** Whether its last words still ring out after another line took the lead. */
    var rings = false

    /** How far its line is the sung one. */
    var lead = 0f

    /** The size it is drawn at, and what it grows from. */
    var scale = 1f
    var pivotX = 0f
    var pivotY = 0f
}

/**
 * A text set in rows [width] pixels wide, which draws itself letter by letter at any place of the song. A soft fill crosses the
 * letters as they are sung and each word rises a little with it. Only a word that is held glows, and one held longer still
 * swells. The figures are the desktop's. It is made on any thread and drawn on one.
 *
 * Letters are always drawn by the same calls, whether they move or not, so none of them changes its look as its line sets off
 * or comes to rest.
 */
class Lettering(
    private val song: SungText,
    face: LyricsFaces.Face,
    private val width: Int,
    private val trailing: Boolean,
    /** Whether its letters leave their place at all. The voices behind a line only fill. */
    private val moves: Boolean = false,
) {
    /** Letters that are drawn at once, in one direction. The context is what they are joined and kerned with. */
    private class Run(
        val from: Int, val to: Int, val contextFrom: Int, val contextTo: Int, val rtl: Boolean, val left: Float, val right: Float,
    ) {
        @Volatile var halo: Halo? = null
    }

    /** The blurred picture of some letters, drawn with its corner this far from where they start on their line. */
    private class Halo(val image: Bitmap, val x: Float, val y: Float, val scale: Float)

    /** The pieces written together, which rise, glow and swell as one over the whole time they are sung. */
    private class Word(
        val runs: List<Run>, val letters: List<Run>, val near: Float, val far: Float, val span: Span, val held: Double,
        /** Whether nothing follows it in its row, so that it swells into the free room there. */
        val last: Boolean,
    ) {
        val glows get() = held > 0.6
        val swells get() = held > 1.5
    }

    private class Row(val text: List<Run>, val words: List<Word>, val left: Float, val right: Float, val base: Float, val joined: Boolean, val fill: Fill)

    private val paint = face.paint

    /** What the glow is made with on another thread, while [paint] takes on the light of every drawing. */
    private val pen = TextPaint(paint)
    private val letters = song.text.toCharArray()
    private val pixel = face.pixel
    private val size = paint.textSize
    private val rest = if (moves) size * LyricsType.REST else size
    private val rows: List<Row>

    /** How tall the text is, in whole pixels. */
    val height: Int

    /** The stretches of the song in which any letter moves, one after the other. */
    private val stirs: List<Span>

    init {
        val set = Rows(song.text, paint, max(1, width), face.leading, song.rtl)
        height = set.height
        val shares = Shares(song.words.size)
        val cut = set.rows.map(::cut)
        for (row in cut) for (piece in row.pieces) shares.whole[piece.piece.word] += piece.far - piece.near
        rows = cut.map { row -> set(row, shares) }
        stirs = stirs()
    }

    /** How wide each timed word is over all of its rows, and how much of that was before the row at hand. */
    private class Shares(words: Int) {
        val whole = FloatArray(words)
        val before = FloatArray(words)
    }

    /** The part of a piece that is in a row, with its place counted from the edge the row is read from. */
    private class Part(val piece: Piece, val runs: List<Run>, val near: Float, val far: Float)

    private class Cut(val text: List<Run>, val pieces: List<Part>, val left: Float, val right: Float, val base: Float)

    /** Finds where the letters of a row are, which is told from the shaped row as a whole. */
    @Suppress("DEPRECATION")
    private fun cut(row: Rows.Row): Cut {
        val layout = row.layout
        val from = row.from
        val to = row.to
        val base = row.base.toFloat()
        if (from >= to) return Cut(emptyList(), emptyList(), 0f, 0f, base)
        val simple = (from until to).none(layout::isRtlCharAt)
        val reach = FloatArray(to - from + 1)
        if (simple) {
            val widths = FloatArray(to - from)
            paint.getTextWidths(letters, from, to - from, widths)
            for (at in widths.indices) reach[at + 1] = reach[at] + widths[at]
        }
        val path = Path()
        val box = RectF()

        /** The letters from [start] to [end] as runs that each go one way. */
        fun runs(start: Int, end: Int, shift: Float): List<Run> {
            if (simple) return listOf(Run(start, end, from, to, false, reach[start - from] + shift, reach[end - from] + shift))
            return buildList {
                var at = start
                while (at < end) {
                    val rtl = layout.isRtlCharAt(at)
                    var next = at + 1
                    while (next < end && layout.isRtlCharAt(next) == rtl) next++
                    var before = at
                    while (before > from && layout.isRtlCharAt(before - 1) == rtl) before--
                    var after = next
                    while (after < to && layout.isRtlCharAt(after) == rtl) after++
                    layout.getSelectionPath(at, next, path)
                    path.computeBounds(box, true)
                    if (box.width() > 0) add(Run(at, next, before, after, rtl, box.left + shift, box.right + shift))
                    at = next
                }
            }
        }
        val plain = runs(from, to, 0f)
        // Marks that only tell a direction have no width.
        if (plain.isEmpty()) return Cut(emptyList(), emptyList(), 0f, 0f, base)
        val least = plain.minOf { it.left }
        val most = plain.maxOf { it.right }
        val shift = if (trailing) width - most else -least
        val (left, right) = least + shift to most + shift
        val parts = song.pieces.mapNotNull { piece ->
            val start = max(piece.from, from)
            val end = min(piece.to, to)
            if (start >= end) return@mapNotNull null
            val own = runs(start, end, shift)
            if (own.isEmpty()) return@mapNotNull null
            val (low, high) = own.minOf { it.left } to own.maxOf { it.right }
            Part(piece, own, if (song.rtl) right - high else low - left, if (song.rtl) right - low else high - left)
        }
        return Cut(runs(from, to, shift), parts, left, right, base)
    }

    private fun set(row: Cut, shares: Shares): Row {
        val parts = row.pieces
        val words = buildList {
            var first = 0
            while (first < parts.size) {
                var next = first + 1
                while (next < parts.size && parts[next].piece.joined) next++
                add(word(parts.subList(first, next), last = next == parts.size))
                first = next
            }
        }
        return Row(row.text, words, row.left, row.right, row.base, song.rtl || parts.any { it.piece.whole }, fill(parts, shares))
    }

    private fun word(parts: List<Part>, last: Boolean): Word {
        val units = parts.first().piece.unit..parts.last().piece.unit
        val held = units.maxOf { song.units[it].length }
        val runs = parts.flatMap { it.runs }
        val whole = song.rtl || parts.any { it.piece.whole } || runs.any { it.rtl }
        // Pieces of one word are drawn as one, for they may be kerned.
        val joined = if (whole || runs.size == 1) {
            runs
        } else {
            listOf(Run(runs.first().from, runs.last().to, runs[0].contextFrom, runs[0].contextTo, false, runs.first().left, runs.last().right))
        }
        return Word(
            joined, if (whole || held <= 0.6) joined else split(joined[0]), parts.minOf { it.near }, parts.maxOf { it.far },
            Span(song.units[units.first].start, song.units[units.last].end), held, last,
        )
    }

    /** The single letters of a run. One without a width of its own stays with the letter before it. */
    private fun split(run: Run): List<Run> {
        val widths = FloatArray(run.contextTo - run.contextFrom)
        paint.getTextWidths(letters, run.contextFrom, widths.size, widths)
        val breaks = BreakIterator.getCharacterInstance().apply { setText(song.text) }
        return buildList {
            var at = run.from
            var x = run.left
            while (at < run.to) {
                var next = at
                var wide = 0f
                do {
                    val end = breaks.following(next).let { if (it == BreakIterator.DONE) run.to else min(it, run.to) }
                    for (index in next until end) wide += widths[index - run.contextFrom]
                    next = end
                } while (next < run.to && widths[next - run.contextFrom] == 0f)
                add(Run(at, next, run.contextFrom, run.contextTo, false, x, x + wide))
                x += wide
                at = next
            }
        }
    }

    /** The way of the fill along a row, on which a word that wraps spends only its share of its time on each row. */
    private fun fill(parts: List<Part>, shares: Shares): Fill {
        val fill = Fill()
        var first = 0
        while (first < parts.size) {
            val word = parts[first].piece.word
            var next = first + 1
            while (next < parts.size && parts[next].piece.word == word) next++
            val own = parts.subList(first, next)
            val span = song.words[word]
            val whole = max(0.0001f, shares.whole[word])
            fill.add(span.start + span.length * (shares.before[word] / whole), own.minOf { it.near })
            for (part in own) shares.before[word] += part.far - part.near
            fill.add(span.start + span.length * min(1f, shares.before[word] / whole), own.maxOf { it.far })
            first = next
        }
        return fill
    }

    private fun stirs(): List<Span> {
        if (!song.timed) return emptyList()
        val all = song.words.map { it } + if (!moves) {
            emptyList()
        } else {
            rows.flatMap { it.words }.map { word ->
                val risen = word.span.start + max(RISE_TIME, word.span.length)
                val dark = word.span.end + if (word.swells) SETTLE + WAVE else if (word.glows) GLOW_FADE else 0.0
                Span(word.span.start, max(risen, dark))
            }
        } + Span(song.end, song.end + RING)
        val merged = mutableListOf<Span>()
        for (span in all.sortedBy { it.start }) {
            val last = merged.lastOrNull()
            if (last != null && span.start <= last.end) merged[merged.lastIndex] = Span(last.start, max(last.end, span.end)) else merged += span
        }
        return merged
    }

    /** The seconds from [at] until a letter moves again, 0 while one does, or null once all of them have come to rest. */
    fun rests(at: Double): Double? = stirs.firstOrNull { at < it.end }?.let { max(0.0, it.start - at) }

    /** Whether any of its words glows, which takes pictures that [ready] has to make first. */
    val glows: Boolean = moves && rows.any { row -> row.words.any { it.glows } }

    /** Makes the pictures of the glow, on any thread. Letters without one are drawn without a glow. */
    fun ready() {
        if (!glows) return
        val sigma = max(4f * pixel, rest * 0.14f) * GLOW_SIGMA
        // Something this soft needs no more than a few pixels to its blur.
        val step = max(1f, sigma / 6)
        for (row in rows) for (word in row.words) if (word.glows) for (run in word.letters) {
            if (run.halo == null) run.halo = halo(run, sigma, step)
        }
    }

    /** Lets go of those pictures. */
    fun rest() {
        if (glows) for (row in rows) for (word in row.words) for (run in word.letters) run.halo = null
    }

    private fun halo(run: Run, sigma: Float, step: Float): Halo {
        val spare = ceil(sigma * 3 + size * 0.2f)
        val metrics = pen.fontMetrics
        val wide = ceil((run.right - run.left + 2 * spare) / step).toInt()
        val tall = ceil((metrics.descent - metrics.ascent + 2 * spare) / step).toInt()
        val sharp = createBitmap(wide, tall, Bitmap.Config.ALPHA_8)
        Canvas(sharp).apply {
            scale(1 / step, 1 / step)
            translate(spare - run.left, spare - metrics.ascent)
            write(run, pen)
        }
        val soft = sharp.softened(sigma / step)
        return Halo(soft, -spare, metrics.ascent - spare, step)
    }

    private fun Canvas.write(run: Run, pen: Paint) =
        drawTextRun(letters, run.from, run.to - run.from, run.contextFrom, run.contextTo - run.contextFrom, run.left, 0f, run.rtl, pen)

    private val sweep = LinearGradient(0f, 0f, 1f, 0f, Color.WHITE, Color.TRANSPARENT or 0xFFFFFF, Shader.TileMode.CLAMP)
    private val sweeps = Matrix()
    private val glowing = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = Color.WHITE }

    /**
     * Draws the text with its top at [top], as it stands [now] seconds into the song.
     */
    fun draw(canvas: Canvas, top: Float, now: Double, stance: Stance) {
        val begun = song.timed && now > song.words[0].start && (stance.rings || stance.lead > 0)
        // The sung letters lie over the line's own ones and fade once its last word has rung out.
        val left = if (stance.rings) 1 - through(song.end, song.end + RING, now).toFloat() else 0f
        val lit = max(stance.lead, left)
        val rise = if (moves) max(1f, round(rest * 0.07f)) * max(stance.lead, left * left * left) else 0f
        for (row in rows) {
            // A row stands on a whole pixel in either size, where its letters are sharp.
            val full = top + row.base
            val small = round(stance.pivotY + (full - stance.pivotY) * LyricsType.REST)
            val base = if (stance.scale == 1f) full else small + (full - small) * ((stance.scale - LyricsType.REST) / (1 - LyricsType.REST))
            canvas.withTranslation(stance.pivotX, base) {
                scale(stance.scale, stance.scale)
                translate(-stance.pivotX, 0f)
                if (begun) sing(row, now, stance, lit, rise) else for (run in row.text) put(run, stance.dim)
            }
        }
    }

    private fun Canvas.sing(row: Row, now: Double, stance: Stance, lit: Float, rise: Float) {
        val width = row.right - row.left
        val edge = rest * 1.2f
        val front = row.fill.at(now)
        // The fill is stretched so its soft edge starts before the first letter and ends past the last.
        val reach = if (width > 0) front * (width + edge) / width else 0f
        val filled = reach - edge >= width
        val bright = stance.bright * lit

        fun place(d: Float) = if (song.rtl) row.right - d else row.left + d
        val base = place(reach - edge)
        for (word in row.words) {
            val lift = if (rise > 0) risen(word.span, now) * rise else 0f
            val glow = if (moves) glowing(word.span, word.held, now) * WORD_GLOW_GAIN else 0f
            val swells = moves && word.swells && now > word.span.start && now < word.span.end + SETTLE + WAVE
            val runs = if (glow > 0 || swells) word.letters else word.runs
            // A word that ends its row grows into the free room after it, any other one both ways and only as far as leaves
            // the spaces around it open.
            val room = if (word.last) 1f else min(1f, 2 * size / max(1f, word.far - word.near))
            val anchor = place(if (word.last) word.near else (word.near + word.far) / 2)
            for ((at, run) in runs.withIndex()) {
                val near = if (song.rtl) row.right - run.right else run.left - row.left
                val far = near + run.right - run.left
                val grown = if (!swells) 0f else swollen(word, now, at, runs.size) * room
                if (lift != 0f || grown > 0) {
                    save()
                    translate(anchor, -lift)
                    scale(1 + grown, 1 + grown)
                    translate(-anchor, 0f)
                }
                val shine = glow * eased(((front - near) / max(0.01f, far - near)).toDouble()).toFloat()
                if (shine > 0.004f && bright > 0) run.halo?.let { drawHalo(it, run, shine * bright) }
                if (!filled || bright < 1 || shine > 0) put(run, stance.dim)
                // A glowing letter lets some of its glow through.
                val light = bright * (1 - 0.12f * min(1f, shine / 0.35f))
                // Ink may reach out of its letter, and joined scripts have no letters of their own to tell apart.
                val slack = size * 0.5f + width * grown
                if (reach > 0 && light > 0) {
                    if (filled || !row.joined && far + slack <= reach - edge) {
                        put(run, light)
                    } else if (row.joined || near - slack < reach) {
                        sweeps.setScale(if (song.rtl) -edge else edge, 1f)
                        sweeps.postTranslate(base, 0f)
                        // The edge goes straight through letters that swell.
                        if (grown > 0) sweeps.postScale(1 / (1 + grown), 1f, anchor, 0f)
                        sweep.setLocalMatrix(sweeps)
                        paint.shader = sweep
                        put(run, light)
                        paint.shader = null
                    }
                }
                if (lift != 0f || grown > 0) restore()
            }
        }
    }

    /**
     * Draws letters at exactly their place. Skia stands upright text on whole pixels, which a slowly rising letter would climb in
     * steps, and leaves text alone that leans. A lean this small moves nothing by as much as it could show.
     */
    private fun Canvas.put(run: Run, light: Float) {
        paint.alpha = round(light * 255).toInt()
        val middle = (run.left + run.right) / 2
        withTranslation(middle, 0f) {
            skew(0f, LEAN)
            translate(-middle, 0f)
            write(run, paint)
        }
    }

    private fun Canvas.drawHalo(halo: Halo, run: Run, light: Float) {
        glowing.alpha = round(light * 255).toInt()
        withTranslation(run.left + halo.x, halo.y) {
            scale(halo.scale, halo.scale)
            drawBitmap(halo.image, 0f, 0f, glowing)
        }
    }

    /** A joined word swells only as far as all of its letters do. */
    private fun swollen(word: Word, now: Double, at: Int, of: Int): Float =
        if (word.letters === word.runs) {
            val count = word.runs.sumOf { it.to - it.from }
            min(swollen(word.span, word.held, now, 0, count), swollen(word.span, word.held, now, count - 1, count))
        } else {
            swollen(word.span, word.held, now, at, of)
        }

    companion object {
        private const val LEAN = 0.0006f

        /** How much of the radius of a shadow on the iPhone is the deviation of its blur. */
        private const val GLOW_SIGMA = 1f
        private const val WORD_GLOW_GAIN = 1.15f

        /** The least time a word takes to rise. */
        private const val RISE_TIME = 1.1
        private const val SETTLE = 0.7
        private const val WAVE = 0.15
        private const val GLOW_FADE = 0.4

        /** How long the light of a line lasts after its last word when another line leads by then. */
        private const val RING = 0.11

        /** How far a word has risen, from when the fill reaches it. */
        private fun risen(span: Span, at: Double): Float {
            val left = 1 - through(span.start, span.start + max(RISE_TIME, span.length), at)
            return (1 - left * left).toFloat()
        }

        /** The light of a word whose longest syllable is [held] past 0.6 seconds. It goes once the word ends. */
        internal fun glowing(span: Span, held: Double, at: Double): Float {
            val weight = ((held - 0.6) / 0.6).coerceIn(0.0, 1.0)
            if (weight <= 0 || at < span.start) return 0f
            val gone = eased(through(span.end, span.end + min(span.length / 3, GLOW_FADE), at))
            val longer = eased(held - 1.2)
            val growing = eased(through(span.start, span.start + span.length / 2, at))
            return ((0.25 * weight + 0.1 * longer * growing) * (1 - gone)).toFloat()
        }

        /** How much larger a letter is drawn in a word held past 1.5 seconds. The letters grow one after another and settle the same way. */
        private fun swollen(span: Span, held: Double, at: Double, letter: Int, of: Int): Float {
            val weight = eased(held - 1.5)
            if (weight <= 0) return 0f
            val along = letter.toDouble() / max(1, of)
            val from = span.start + span.length * 0.35 * along
            val grow = eased(through(from, from + span.length * 0.5, at))
            val settles = span.end + WAVE * along
            return (0.1 * weight * grow * (1 - eased(through(settles, settles + SETTLE, at)))).toFloat()
        }
    }
}

/**
 * How far the fill has come along a row, on one smooth curve through the start and the end of every word, so it never surges
 * where a word begins.
 */
private class Fill {
    private val times = mutableListOf<Double>()
    private val places = mutableListOf<Float>()

    fun add(time: Double, place: Float) {
        val last = places.lastOrNull()
        if (last != null && time <= times.last()) {
            places[places.lastIndex] = max(last, place)
        } else {
            times += time
            places += max(last ?: place, place)
        }
    }

    private fun span(index: Int) = times[index + 1] - times[index]
    private fun slope(index: Int) = (places[index + 1] - places[index]) / max(0.0001, span(index))

    /** The weighted harmonic mean of the slopes on either side, which never overshoots a key. */
    private fun tangent(index: Int): Double {
        if (index == 0 || index + 1 >= times.size) return 0.0
        val before = slope(index - 1)
        val after = slope(index)
        if (before <= 0 || after <= 0) return 0.0
        val one = 2 * span(index) + span(index - 1)
        val two = span(index) + 2 * span(index - 1)
        return (one + two) / (one / before + two / after)
    }

    fun at(now: Double): Float {
        if (times.isEmpty() || now <= times[0]) return 0f
        if (now >= times.last()) return places.last()
        val part = times.indexOfFirst { now < it } - 1
        val h = max(0.0001, span(part))
        val s = ((now - times[part]) / h).coerceIn(0.0, 1.0)
        val s2 = s * s
        val s3 = s2 * s
        return (
            (2 * s3 - 3 * s2 + 1) * places[part] + (s3 - 2 * s2 + s) * h * tangent(part) +
                (3 * s2 - 2 * s3) * places[part + 1] + (s3 - s2) * h * tangent(part + 1)
            ).toFloat()
    }
}

/** What a blur of the platform calls its radius for a deviation of [sigma] pixels. */
internal fun blurRadius(sigma: Float): Float = max(0f, (sigma - 0.5f) / 0.57735f)

/** A blurred copy of a picture that leaves the blur its room already. */
internal fun Bitmap.softened(sigma: Float): Bitmap {
    val soft = createBitmap(width, height, Bitmap.Config.ALPHA_8)
    val pen = Paint().apply { maskFilter = BlurMaskFilter(max(0.1f, blurRadius(sigma)), BlurMaskFilter.Blur.NORMAL) }
    val offset = IntArray(2)
    val spread = extractAlpha(pen, offset)
    Canvas(soft).drawBitmap(spread, offset[0].toFloat(), offset[1].toFloat(), null)
    spread.recycle()
    recycle()
    return soft
}
