package org.sonorahq.sonora.views.player

import android.icu.text.BreakIterator
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A text broken into rows the way the iPhone breaks it, each of them set by itself. The platform would part Korean words and the
 * letters of a word that is wide only because hyphens hold it together. Every script gets the height of a Latin row.
 */
internal class Rows(private val text: String, private val paint: TextPaint, private val width: Int, leading: Float, rtl: Boolean) {
    /** One row, with its [top] in pixels from the top of the text. */
    class Row(val layout: StaticLayout, val from: Int, val to: Int, val top: Int) {
        val base: Int get() = top + layout.getLineBaseline(0)
    }

    val rows: List<Row>
    val height: Int

    init {
        var top = 0
        rows = breaks().map { (from, to) ->
            // Spaces at the end of a row take no room.
            val end = from + text.substring(from, to).trimEnd().length
            val layout = StaticLayout.Builder.obtain(text, from, end, paint, ceil(wide(from, end)).toInt() + SPARE)
                .setIncludePad(false)
                .setTextDirection(if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.LTR)
                .build()
            Row(layout, from, end, top).also { top += layout.height + leading.roundToInt() }
        }
        height = top - leading.roundToInt()
    }

    private fun wide(from: Int, to: Int): Float = paint.measureText(text, from, from + text.substring(from, to).trimEnd().length)

    private fun fits(from: Int, to: Int): Boolean = wide(from, to) <= width

    /** The places a row may end at. */
    private fun turns(): List<Int> {
        val breaks = BreakIterator.getLineInstance().also { it.setText(text) }
        return generateSequence { breaks.next().takeIf { it != BreakIterator.DONE } }
            .filter { it == text.length || !(text[it - 1].isHangul && text[it].isHangul) }
            .toList()
    }

    private fun breaks(): List<Pair<Int, Int>> {
        val turns = turns()
        val rows = mutableListOf<Pair<Int, Int>>()
        var from = 0
        while (from < text.length) {
            val to = turns.lastOrNull { it > from && fits(from, it) }
                // Nothing else is left to a word wider than the row than to be parted between its letters.
                ?: (from + max(1, paint.breakText(text, from, text.length, true, width.toFloat(), null)))
            rows += from to to
            from = to
        }
        if (rows.size == 2) evened(turns, rows[1].first)?.let { return listOf(0 to it, it to text.length) }
        return rows.ifEmpty { listOf(0 to 0) }
    }

    /**
     * Where the first of two rows ends better than at [turn], or null. A single word left on the second row is given the one before
     * it as well, unless it is about as long as the first row or that one would come out much shorter. The iPhone's system does so,
     * and both figures are measured from it.
     */
    private fun evened(turns: List<Int>, turn: Int): Int? {
        if (turns.any { it > turn && it < text.length }) return null
        val before = turns.lastOrNull { it < turn } ?: return null
        val short = wide(turn, text.length) <= SHORT * wide(0, turn)
        return before.takeIf { short && fits(before, text.length) && wide(0, before) >= EVEN * wide(before, text.length) }
    }

    private companion object {
        const val SPARE = 2
        const val SHORT = 0.82f
        const val EVEN = 0.57f

        val Char.isHangul: Boolean get() = this in '\uAC00'..'\uD7A3' || this in '\u1100'..'\u11FF' || this in '\u3130'..'\u318F'
    }
}
