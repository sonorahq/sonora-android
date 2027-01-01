package org.sonorahq.sonora.views.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withTranslation
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
import org.sonorahq.sonora.core.Lyrics
import org.sonorahq.sonora.model.Player
import org.sonorahq.sonora.model.key
import org.sonorahq.sonora.shell.Calm
import org.sonorahq.sonora.shell.PlayerLayout

/** Lyrics without times, set in rows for one [fit]. */
class PlainText(lyrics: Lyrics, faces: LyricsFaces, val fit: LyricsFit) {
    class Line(val spoken: String, val main: Lettering, val under: Lettering?)

    val mirrored = lyrics.lines.readRightToLeft
    val lines = lyrics.lines.map { line ->
        fun set(text: String, face: LyricsFaces.Face) = Lettering(SungText(text, 0.0, emptyList(), emptyList(), emptyList()), face, fit.width, mirrored)
        Line(
            line.text, set(line.text.ifEmpty { " " }, faces.plain(LyricsType.PLAIN * fit.share)),
            line.under?.let { set(it.text, faces.reading(LyricsType.READING * fit.share)) },
        )
    }
}

/**
 * Lyrics without times, which scroll over the length of their song. A finger that scrolls them stops that until the lyrics are
 * opened again. [track] is the song they belong to. Lengths are in pixels. Use it from the main thread.
 */
class PlainModel(val lyrics: Lyrics, private val track: String?, text: PlainText) {
    var text by mutableStateOf(text)

    /** How far the text is scrolled. */
    var offset by mutableDoubleStateOf(0.0)
        private set

    /** How far it can be, once it is measured. */
    var span by mutableDoubleStateOf(0.0)
        private set

    /** Whether a finger has taken the text from the song. */
    var held by mutableStateOf(false)
        private set
    val extent = LyricsExtent()
    private var tall = 0.0
    private var stand = 0.0
    private var last = 0L

    /** Where the text belonged in the last frame, and whether it went on with the song then. */
    private var before = Double.NaN
    private var flowed = false

    /** Whether the text is after a finger on the seek bar, which it follows however far that goes. */
    private var chases = false

    /** Takes in how tall the text is and how much of it shows over the controls. */
    fun fit(tall: Double = this.tall, stand: Double) {
        this.tall = tall
        this.stand = stand
        span = max(0.0, tall - stand)
        offset = min(offset, span)
    }

    /** Whether the text moves with the song, which neither a pause nor a finger on the seek bar holds. */
    private fun flows(player: Player) = player.isPlaying && !player.parked && player.scrubbed == null

    /** How far the text is scrolled at this point of the song, or null for one that has nowhere to go. */
    private fun goal(player: Player): Double? {
        if (span <= 0 || player.duration <= 0) return null
        val length = player.duration - TAIL
        val goal = span * if (length > 0) (player.place() / length).coerceIn(0.0, 1.0) else 1.0
        // A text that stands still is sharp only on whole pixels.
        return if (flows(player) && goal < span) goal else round(goal)
    }

    /** Puts the text where the song is before it comes on screen, and has the song take it up again. */
    fun wake(player: Player, wanted: Boolean) {
        held = false
        if (wanted) goal(player)?.let { offset = it }
    }

    /** Scrolls the text with the song until it is cancelled, and asks for frames only while it moves. */
    suspend fun follow(player: Player): Nothing {
        // It starts anew with every place the count did not come to by itself.
        snapshotFlow { listOf(player.track?.key, player.isPlaying, player.parked, player.sought, player.scrubbed, player.place(), held, span) }.collectLatest {
            if (player.track?.key != track) return@collectLatest
            last = 0
            while (!held && goal(player) != null) {
                withFrameNanos { step(it, player) }
                val still = !flows(player) || player.place() >= player.duration - TAIL
                if (still && offset == goal(player)) break
            }
        }
        awaitCancellation()
    }

    private fun step(frame: Long, player: Player) {
        val goal = goal(player) ?: return
        val passed = if (last == 0L) 1.0 / 60 else (frame - last) / 1e9
        last = frame
        // The text goes along with the song. What it was off by before, or is after a seek, a pause or a move of a finger on the
        // seek bar, is made up for on the way.
        val flows = flows(player)
        val scrubs = player.scrubbed != null
        val known = !before.isNaN()
        val leapt = scrubs || known && (abs(goal - before) > 1 * text.fit.density || flows != flowed)
        val gap = (if (leapt || !known) goal else before) - offset
        before = goal
        flowed = flows
        if (scrubs) chases = true else if (abs(gap) <= text.fit.density) chases = false
        // A seek nearby glides there. A far one is put there.
        val glides = !Calm.on && abs(gap) >= 0.05 && (chases || abs(gap) <= stand)
        offset = goal - if (glides) gap * exp(-passed * if (chases) 10 else 6) else 0.0
    }

    /** Goes along with a finger that scrolls on by [distance], and answers how far the text went. */
    fun scrolled(distance: Double): Double {
        held = true
        val here = offset
        offset = (here + distance).coerceIn(0.0, span)
        extent.take(offset, span, stand)
        return offset - here
    }

    /** The text has come to rest under a finger and goes to the closest whole pixel. */
    fun release() {
        offset = round(offset)
    }

    private companion object {
        /** How long before the end of the song the end of its text is in view, in seconds. */
        const val TAIL = 10.0
    }
}

/** The text of a [model] over [stand] dp, with its credits. */
@Composable
internal fun PlainSheet(model: PlainModel, stand: Double, credits: @Composable () -> Unit) {
    val density = LocalDensity.current.density
    val gap = (LyricsType.PLAIN_GAP * density).roundToInt()
    DisposableEffect(model, stand) {
        model.fit(stand = stand * density)
        onDispose { }
    }
    Column(
        Modifier
            .layout { text, room ->
                val placed = text.measure(room.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                layout(placed.width, room.maxHeight) { placed.place(0, 0) }
            }
            .graphicsLayer { translationY = -model.offset.toFloat() }
            .onSizeChanged { model.fit(it.height.toDouble(), stand * density) }
            .fillMaxWidth()
            .padding(vertical = 24.dp),
    ) {
        for (line in model.text.lines) {
            val space = if (line.under == null) 0 else (2 * density).roundToInt()
            val tall = line.main.height + space + (line.under?.height ?: 0)
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(((tall + gap) / density).dp)
                    .semantics { contentDescription = line.spoken }
                    .drawBehind {
                        val stance = Stance()
                        drawContext.canvas.nativeCanvas.withTranslation(PlayerLayout.MARGIN * density, 0f) {
                            stance.dim = PLAIN_LIGHT
                            line.main.draw(this, 0f, 0.0, stance)
                            stance.dim = 0.66f
                            line.under?.draw(this, (line.main.height + space).toFloat(), 0.0, stance)
                        }
                    },
            )
        }
        credits()
    }
}

/** The light of the text, which is that of any title over a cover. */
private const val PLAIN_LIGHT = 0.96f
