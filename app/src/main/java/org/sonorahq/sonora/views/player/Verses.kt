package org.sonorahq.sonora.views.player

import kotlin.math.max
import kotlin.math.min
import org.sonorahq.sonora.core.Lyrics
import org.sonorahq.sonora.core.LyricsLine
import org.sonorahq.sonora.core.LyricsText
import org.sonorahq.sonora.core.LyricsWord

/** A stretch of a song in seconds. */
class Span(val start: Double, val end: Double) {
    val length: Double get() = end - start
}

/**
 * The smallest part of a text that is timed or moves on its own, from one letter of it [to] another. That is a word with the
 * spaces after it, or a single character where a script is written without spaces.
 */
class Piece(
    val from: Int,
    val to: Int,
    /** The timed word it belongs to, which the fill follows. */
    val word: Int,
    /** The part of that word it is sung in, which the rise, the glow and the swell follow. */
    val unit: Int,
    /** Whether it is written together with the piece before it, as "On" and "ly" are. */
    val joined: Boolean,
    /** Whether its letters join each other, so it is only ever moved as one. */
    val whole: Boolean,
)

/** A text cut into its timed words, with the times its letters move by. It has no pieces where the source does not time it. */
class SungText(val text: String, val end: Double, val words: List<Span>, val units: List<Span>, val pieces: List<Piece>) {
    /** Whether the text reads from the right, where its fill then starts. */
    val rtl = text.readsRightToLeft
    val timed: Boolean get() = pieces.isNotEmpty()
}

/** A voice behind a line with its other text, which stands small beneath the main one. */
class Lane(val song: SungText, val under: SungText?)

/** One line of timed lyrics with the voices behind it. */
class Verse(val line: LyricsLine, val song: SungText, val under: SungText?, val lanes: List<Lane>, val trailing: Boolean) {
    val start: Double = line.startMs.toDouble() / 1000
}

/** Timed lyrics made ready to be set, worked out once for a song. */
class Verses(val lyrics: Lyrics) {
    /** Whether most lines read from the right, which puts the first singer on the right. */
    val mirrored = lyrics.lines.readRightToLeft
    val verses: List<Verse>

    /** When they are sung. */
    val cues: Cues

    init {
        val pace = pace(lyrics.lines) { it.words }
        val underPace = pace(lyrics.lines) { it.under?.words.orEmpty() }
        fun under(text: LyricsText?, startMs: ULong, end: Double): SungText? =
            text?.takeIf { it.text.isNotEmpty() }?.let { sung(it.text, startMs, it.words, end, underPace) }
        verses = lyrics.lines.map { line ->
            val end = end(line.words, line.endMs, line.startMs)
            Verse(
                line,
                sung(line.text.ifEmpty { "♪" }, line.startMs, line.words, end, pace),
                under(line.under, line.startMs, end),
                line.backing.map { lane ->
                    val ends = end(lane.words, lane.endMs, lane.startMs)
                    Lane(sung(lane.text, lane.startMs, lane.words, ends, pace), under(lane.under, lane.startMs, ends))
                },
                trailing = line.counter != mirrored,
            )
        }
        cues = Cues(
            verses.map { verse ->
                Cue(
                    verse.start,
                    verse.song.end,
                    sungEnd = max(verse.song.end, verse.lanes.maxOfOrNull { it.song.end } ?: 0.0),
                    worded = verse.song.timed || verse.lanes.any { it.song.timed },
                )
            },
        )
    }
}

/** Whether most lines read from the right. */
val List<LyricsLine>.readRightToLeft: Boolean
    get() = sumOf { line -> if (line.text.none(Char::isLetter)) 0 else if (line.text.readsRightToLeft) 1L else -1L } > 0

/** Whether the first letter that has a direction reads from the right. */
val String.readsRightToLeft: Boolean
    get() {
        var at = 0
        while (at < length) {
            val letter = codePointAt(at)
            if (Character.isLetter(letter)) return letter.readsRightToLeft
            at += Character.charCount(letter)
        }
        return false
    }

/** How far [at] is on the way from [from] to [to], from 0 to 1. */
internal fun through(from: Double, to: Double, at: Double): Double = if (at < from) 0.0 else if (at >= to) 1.0 else (at - from) / (to - from)

/** An even start and end of a way from 0 to 1. */
internal fun eased(t: Double): Double {
    val at = t.coerceIn(0.0, 1.0)
    return if (at < 0.5) 2 * at * at else 1 - (2 - 2 * at) * (2 - 2 * at) / 2
}

/** When a text ends, which its last word tells better than the line it is from. */
private fun end(words: List<LyricsWord>, given: ULong?, startMs: ULong): Double {
    val last = words.lastOrNull { it.text.isNotBlank() }
    return max(last?.let { max(it.endMs, it.startMs) } ?: given ?: startMs, startMs).toDouble() / 1000
}

private fun letters(word: LyricsWord): Double = word.text.trim().let { max(1, it.codePointCount(0, it.length)) }.toDouble()

/** When each word is sung as the source times it. A rest after a word ends its fill there rather than dragging it along. */
private fun windows(startMs: ULong, words: List<LyricsWord>): List<Span> = words.mapIndexed { index, word ->
    val begins = word.startMs.toDouble() / 1000
    val from = if (index == 0) min(startMs.toDouble() / 1000, begins) else begins
    val sung = max(word.endMs.toDouble() / 1000, from)
    val next = words.getOrNull(index + 1)?.let { max(it.startMs.toDouble() / 1000, from) }
    Span(from, if (next == null) sung else if (sung > from) min(next, sung) else next)
}

/**
 * The fastest the fill may run through a song, in letters a second: twice the pace of its median word and at
 * least ten. [words] picks the text of a line, since the main one and the one under it differ in script.
 */
private fun pace(lines: List<LyricsLine>, words: (LyricsLine) -> List<LyricsWord>): Double {
    val paces = lines.flatMap { line -> windows(line.startMs, words(line)).zip(words(line)) { span, word -> letters(word) / max(0.01, span.length) } }.sorted()
    return if (paces.isEmpty()) Double.MAX_VALUE else max(10.0, paces[paces.size / 2] * 2)
}

/** Spreads a word timed too fast to follow into the words after it. The fill never falls more than [LAG] behind the singing. */
private fun paced(spans: List<Span>, words: List<LyricsWord>, pace: Double): List<Span> {
    var free = 0.0
    return spans.zip(words) { span, word ->
        val begin = min(max(span.start, free), span.start + LAG)
        val finish = maxOf(min(begin + letters(word) / pace, span.end + LAG), span.end, begin)
        free = finish
        Span(begin, finish)
    }
}

private const val LAG = 0.4

/** Cuts a text into its timed words. One that does not hold its own words is put together from them. */
private fun sung(written: String, startMs: ULong, timed: List<LyricsWord>, end: Double, pace: Double): SungText {
    if (timed.isEmpty()) return SungText(written, end, emptyList(), emptyList(), emptyList())
    val words = paced(windows(startMs, timed), timed, pace)
    val parts = parts(written, timed)
    val text = parts.joinToString("")
    val units = mutableListOf<Span>()
    val pieces = mutableListOf<Piece>()
    var from = 0
    parts.forEachIndexed { word, part ->
        val cuts = fragments(part)
        // A word such as Japanese ones, timed as one syllable and written without spaces, is sung evenly over its characters.
        val shared = cuts.size > 1 && cuts.all { cut -> cut.all { it.isWide || it.isWhitespace() } }
        cuts.forEachIndexed { at, cut ->
            if (shared) {
                val step = words[word].length / cuts.size
                units += Span(words[word].start + step * at, words[word].start + step * (at + 1))
            } else if (at == 0) {
                units += words[word]
            }
            val joined = at > 0 && !shared || from > 0 && !separates(text[from - 1], cut[0])
            pieces += Piece(from, from + cut.length, word, units.size - 1, joined, cut.joins)
            from += cut.length
        }
    }
    return SungText(text, end, words, units, pieces)
}

/** The text of each timed word with the spaces after it, found in the line as it is written. */
private fun parts(text: String, words: List<LyricsWord>): List<String> {
    var cursor = 0
    val starts = words.map { word ->
        val own = word.text.trim()
        val at = text.indexOf(own, cursor)
        if (own.isEmpty() || at < 0) {
            return words.mapIndexed { index, one ->
                val next = words.getOrNull(index + 1)?.text
                if (next != null && needsSpace(one.text, next)) one.text + " " else one.text
            }
        }
        cursor = at + own.length
        at
    }
    return starts.indices.map { index -> text.substring(if (index == 0) 0 else starts[index], starts.getOrNull(index + 1) ?: text.length) }
}

/** The words of a text with the spaces after them, a wide character being one of its own. */
private fun fragments(text: String): List<String> {
    val cuts = mutableListOf<String>()
    var from = 0
    for (at in 1 until text.length) {
        if (text[at].isWhitespace() || !separates(text[at - 1], text[at])) continue
        cuts += text.substring(from, at)
        from = at
    }
    if (from < text.length) cuts += text.substring(from)
    return cuts
}

/** Whether a word may end between two letters, which punctuation and small kana forbid. */
private fun separates(before: Char, after: Char): Boolean = !after.isWhitespace() &&
    (before.isWhitespace() || before.isWide && after.isWide && before !in "「『（【〈《〔" && after !in "、。，．！？：；」』）】〉》〕・ー…々ゝゞっッ\u3099\u309A")

private fun needsSpace(before: String, after: String): Boolean {
    val last = before.lastOrNull() ?: return false
    val first = after.firstOrNull() ?: return false
    return !last.isWhitespace() && !first.isWhitespace() && !last.isWide && !first.isWide && last !in "([{'’-—" && first !in ")]},.!?;:%'’-—"
}

/** Whether the letter is written without spaces around it, as Chinese, Japanese and Korean are. */
internal val Char.isWide: Boolean
    get() = when (code) {
        in 0x2E80..0x303E, in 0x3041..0x4DBF, in 0x4E00..0x9FFF, in 0xA000..0xA4CF,
        in 0xAC00..0xD7AF, in 0xF900..0xFAFF, in 0xFF00..0xFF60,
        -> true
        else -> false
    }

private val Int.readsRightToLeft: Boolean
    get() = when (this) {
        in 0x0590..0x08FF, in 0xFB1D..0xFDFF, in 0xFE70..0xFEFC, in 0x10800..0x10FFF, in 0x1E800..0x1EFFF -> true
        else -> false
    }

/** Whether the script of a text joins its letters across a word, which moving them apart would break. */
private val String.joins: Boolean
    get() = codePoints().anyMatch { letter ->
        letter.readsRightToLeft || when (letter) {
            in 0x0900..0x0A7F, in 0x0F00..0x0FFF, in 0x1800..0x18AF, in 0x1CD0..0x1CFF,
            in 0xA840..0xA87F, in 0xA8E0..0xA8FF, in 0x11B00..0x11B5F,
            -> true
            else -> false
        }
    }
