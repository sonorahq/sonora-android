package org.sonorahq.sonora.views.parts

import android.text.TextDirectionHeuristics
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlinx.coroutines.delay
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.LocalUnseen
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.fades
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.shell.Calm

/**
 * A text of a few [lines] with "Read more" under it when it goes on. Whether it does is known as it is laid out, so
 * nothing moves in the frame after.
 */
@Composable
fun FoldedText(text: AnnotatedString, lines: Int, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    var whole by remember(text) { mutableStateOf(false) }
    SubcomposeLayout(modifier) { room ->
        var cut = false
        val loose = room.copy(minHeight = 0)
        val words = subcompose("words") {
            Text(text, style = style, color = color, maxLines = if (whole) Int.MAX_VALUE else lines, overflow = TextOverflow.Ellipsis, onTextLayout = { cut = it.hasVisualOverflow })
        }.map { it.measure(loose) }
        val more = if (!cut && !whole) emptyList() else subcompose("more") {
            Text(
                stringResource(if (whole) R.string.common_show_less else R.string.comments_read_more),
                Modifier.pressable(0.97f) { whole = !whole }.heightIn(min = 32.dp).padding(vertical = 6.dp), style = Type.titleSmall, color = Theme.muted,
            )
        }.map { it.measure(loose.copy(minWidth = 0)) }
        val all = words + more
        layout(all.maxOfOrNull { it.width } ?: 0, all.sumOf { it.height }) {
            var y = 0
            for (part in all) {
                part.placeRelative(0, y)
                y += part.height
            }
        }
    }
}

/** The first of some lines that has room, or the last one fading out. */
@Composable
fun FittingLine(lines: List<String>, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val fits = lines.firstOrNull { measurer.measure(it, style.oneLine, softWrap = false, maxLines = 1).size.width <= constraints.maxWidth }
        Line(fits ?: lines.lastOrNull().orEmpty(), style, color)
    }
}

/**
 * Keeps one line of [text] at its full length and lets it fade out where there is no room for its end, in place of dots. The
 * text has to be laid out with `softWrap = false` and a style of [oneLine]. One that reads from the right shows its beginning too and fades on the left.
 */
fun Modifier.fadesOut(text: CharSequence): Modifier =
    this then FadeOut(readsFromRight(text))

/**
 * The style for a text that [fadesOut]. Its first letter tells where the line begins, as in the other apps, and not the
 * app, which is laid out from the left in every language.
 */
val TextStyle.oneLine: TextStyle
    get() = copy(textDirection = TextDirection.ContentOrLtr, textAlign = if (textAlign == TextAlign.Unspecified) TextAlign.Left else textAlign)

/** Whether [text] reads from right to left, which its first letter tells. */
fun readsFromRight(text: CharSequence) = TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(text, 0, text.length)

private data class FadeOut(val fromRight: Boolean) : ModifierNodeElement<FadeOutNode>() {
    override fun create() = FadeOutNode(fromRight)

    override fun update(node: FadeOutNode) {
        node.fromRight = fromRight
    }
}

private class FadeOutNode(var fromRight: Boolean) : Modifier.Node(), LayoutModifierNode, DrawModifierNode {
    /** How many pixels of the text show. */
    private var room = 0
    private val paint = Paint()

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val words = measurable.measure(constraints.copy(maxWidth = Constraints.Infinity))
        val width = constraints.constrainWidth(words.width)
        return layout(width, words.height) {
            // A parent that only asks for sizes measures too, and never gets here.
            if (room != width) {
                room = width
                invalidateDraw()
            }
            words.place(if (fromRight) width - words.width else 0, 0)
        }
    }

    /** Draws in the place of the whole text, since a node draws inside of what it lays out. One that fits needs no layer. */
    override fun ContentDrawScope.draw() {
        if (size.width <= room) return drawContent()
        val soft = min(RUN_SOFT.dp.toPx(), room / 2f)
        val left = if (fromRight) size.width - room else 0f
        val right = left + room
        val canvas = drawContext.canvas
        canvas.saveLayer(Rect(left, 0f, right, size.height), paint)
        clipRect(left, 0f, right, size.height) {
            this@draw.drawContent()
            drawRect(
                if (fromRight) Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), left, left + soft) else Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), right - soft, right),
                blendMode = BlendMode.DstIn,
            )
        }
        canvas.restore()
    }
}

/** Between the end of a text that runs past and its own beginning behind it, in dp. */
private const val RUN_GAP = 44f

/** How much of a text without room fades at either end, in dp. */
private const val RUN_SOFT = 20f

/** How fast it goes, in dp a second, and how many milliseconds it rests before that. */
private const val RUN_PACE = 30f
private const val RUN_REST = 3_000L

/**
 * One line of text that fades out where it has no room. While it [runs] it waits, goes past once with its own beginning
 * behind it and waits again. One that reads from the right begins there and goes past to the right. It is for a name that
 * stands alone, and the rows of a list take a [Line] instead.
 */
@Composable
fun RunningLine(text: String, style: TextStyle, color: Color, runs: Boolean, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val line = style.oneLine
    BoxWithConstraints(modifier) {
        val whole = remember(text, line) { measurer.measure(text, line, softWrap = false, maxLines = 1).size.width }
        if (whole <= constraints.maxWidth) return@BoxWithConstraints Text(text, color = color, style = line, maxLines = 1, softWrap = false)
        val density = LocalDensity.current.density
        val span = whole + RUN_GAP * density

        val fromRight = remember(text) { readsFromRight(text) }

        /** How much of the way to the next beginning is done, from 0 to 1. */
        val way = remember(text) { Animatable(0f) }
        val goes = runs && !Calm.on && !LocalUnseen.current
        LaunchedEffect(text, goes, span) {
            way.snapTo(0f)
            while (goes) {
                delay(RUN_REST)
                way.animateTo(1f, tween((span / density / RUN_PACE * 1000).toInt(), easing = LinearEasing))
                way.snapTo(0f)
            }
        }
        Box(
            Modifier.fades {
                val soft = (RUN_SOFT * density / size.width.coerceAtLeast(1f)).coerceAtMost(0.49f)
                val gone = (min(way.value, 1 - way.value) * span / (RUN_SOFT * density)).coerceAtMost(1f)
                val start = Color.Black.copy(alpha = 1 - gone)
                val (left, right) = if (fromRight) Color.Transparent to start else start to Color.Transparent
                Brush.horizontalGradient(0f to left, soft to Color.Black, 1 - soft to Color.Black, 1f to right)
            },
        ) {
            val copy = @Composable { Text(text, Modifier.clearAndSetSemantics {}, color = color, style = line, maxLines = 1, softWrap = false) }
            val side = if (fromRight) Alignment.End else Alignment.Start
            Row(Modifier.wrapContentWidth(side, unbounded = true).graphicsLayer { translationX = if (fromRight) span * way.value else -span * way.value }, Arrangement.spacedBy(RUN_GAP.dp)) {
                if (goes && fromRight) copy()
                Text(text, color = color, style = line, maxLines = 1, softWrap = false)
                if (goes && !fromRight) copy()
            }
        }
    }
}
