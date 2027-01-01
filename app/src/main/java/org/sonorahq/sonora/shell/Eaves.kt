package org.sonorahq.sonora.shell

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.LayoutCoordinates

/**
 * The shade in which a list ends under the app bar of its page. The page draws it over the list, and a cover that comes
 * back to a place in that list goes under it too.
 */
class Eaves {
    /** Where the shade lies, or null while the page draws none. */
    var place: LayoutCoordinates? = null

    /** The part of its height it covers whole. The rest of it gets lighter down to nothing. */
    var solid = 0f

    /** How much of it shows, from 0 to 1. */
    var light: () -> Float = { 0f }

    /** The strip of [floor] the shade lies on, or null while there is none. */
    fun strip(floor: LayoutCoordinates): Rect? {
        val at = place?.takeIf(LayoutCoordinates::isAttached) ?: return null
        return floor.localBoundingBoxOf(at, clipBounds = false)
    }
}

/** The shade of the page around a list. */
val LocalEaves = compositionLocalOf<Eaves?> { null }

/** What a page hides of the place a cover lands on: everything over [edge] and as much of [strip] as its shade covers. */
class Cut(private val edge: Float, private val strip: Rect?, private val solid: Float, private val light: Float) {
    /** Where the place is in full sight from. */
    val end: Float get() = maxOf(edge, strip?.bottom ?: edge)

    /** The same of a page that has moved aside to [stand]. */
    internal fun moved(stand: Stand, middle: Float): Cut {
        fun at(y: Float) = middle + stand.underY + (y - middle) * stand.underScale
        // The edge of the screen stays one.
        return Cut(if (edge > 0) at(edge) else edge, strip?.let { it.copy(top = at(it.top), bottom = at(it.bottom)) }, solid, light)
    }

    /** Takes that off what is drawn already, with all of it [up] pixels higher. The colours are those of the page's own shade. */
    fun draw(scope: DrawScope, up: Float) = with(scope) {
        translate(top = -up) {
            drawRect(Color.Black, Offset(0f, -size.height), Size(size.width, size.height + edge), blendMode = BlendMode.DstOut)
            if (strip == null) return@translate
            val shade = Brush.verticalGradient(solid to Color.Black, 1f to Color.Black.copy(alpha = 0f), startY = strip.top, endY = strip.bottom)
            drawRect(shade, Offset(0f, strip.top), Size(size.width, strip.height), light, blendMode = BlendMode.DstOut)
        }
    }
}
