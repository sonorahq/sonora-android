package org.sonorahq.sonora.shell

import android.os.Build
import android.view.RoundedCorner
import android.view.View
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import kotlin.math.abs
import kotlin.math.ceil
import kotlinx.coroutines.CancellationException
import org.sonorahq.sonora.look.LocalRest
import org.sonorahq.sonora.look.LocalUnseen
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.Theme

/** Holds where a page lies, so a view on it can tell its place there whatever the page does on the screen. */
class PageSpace {
    var place: LayoutCoordinates? = null

    /** Where [view] lies on the page, or null while either is not laid out. */
    fun frame(view: LayoutCoordinates): Rect? {
        val page = place?.takeIf(LayoutCoordinates::isAttached) ?: return null
        if (!view.isAttached) return null
        return Rect(page.localPositionOf(view, Offset.Zero), view.size.toSize())
    }
}

val LocalPageSpace = compositionLocalOf<PageSpace?> { null }

/**
 * The first page of a tab with the open pages in a pile over it, and the closed ones that are kept out of sight.
 * [shown] tells whether the tab is on screen. The system's gesture for going back moves the top page and closes it.
 */
@Composable
fun CardPile(stack: CardStack, shown: Boolean, root: @Composable () -> Unit, page: @Composable (PageCard) -> Unit) {
    val app = LocalApp.current
    val density = LocalDensity.current.density
    val unseen = LocalUnseen.current || !shown
    val dim = if (Theme.dark) DIM_DARK else DIM_LIGHT
    val view = LocalView.current
    var size by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(size, density, dim) { stack.screen = CardScreen(size.toSize(), density, corner(view), dim) }

    PredictiveBackHandler(enabled = shown && stack.top != null && !app.shell.covering) { progress ->
        val card = stack.top
        try {
            var from: Float? = null
            // A press on the system's own button comes without a way and closes the page like the one on the page does.
            progress.collect { event ->
                val start = from ?: event.touchY.also {
                    from = it
                    card?.grip()
                }
                card?.preview(event.progress, event.swipeEdge == BackEventCompat.EDGE_LEFT, event.touchY - start)
            }
            card?.close()
        } catch (gone: CancellationException) {
            card?.stay()
            throw gone
        }
    }

    CompositionLocalProvider(LocalStack provides stack) {
        Box(Modifier.fillMaxSize().onSizeChanged { size = it }) {
            val covered = stack.covered
            CompositionLocalProvider(LocalUnseen provides (unseen || stack.cards.isNotEmpty())) {
                Box(Modifier.fillMaxSize().under(stack, 0, covered > 0).onGloballyPositioned { stack.floor = it }) { root() }
            }
            // A page stays what it is as it goes from the pile to the closed ones and back, so both are drawn here.
            for (card in stack.kept + stack.cards) {
                key(card) {
                    val index = stack.cards.indexOf(card)
                    CompositionLocalProvider(LocalUnseen provides (unseen || index < stack.cards.lastIndex)) {
                        PageLayer(card, if (index < 0) Modifier.away() else Modifier.under(stack, index + 1, index + 1 < covered)) { page(card) }
                    }
                }
            }
        }
    }
}

/** How dark the system's gesture for going back makes the page beneath, on a dark phone and on a light one. */
internal const val DIM_DARK = 0.8f
internal const val DIM_LIGHT = 0.2f

/** How round the corners of the phone's glass are in pixels, or 0 where the phone does not say or has none. */
internal fun corner(view: View): Float {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return 0f
    val glass = view.rootWindowInsets ?: return 0f
    val places = listOf(RoundedCorner.POSITION_TOP_LEFT, RoundedCorner.POSITION_TOP_RIGHT, RoundedCorner.POSITION_BOTTOM_LEFT, RoundedCorner.POSITION_BOTTOM_RIGHT)
    return places.minOf { glass.getRoundedCorner(it)?.radius ?: 0 }.toFloat()
}

/** Puts the page at [index] of the pile where the one over it wants it, and hides it once it is covered. */
private fun Modifier.under(stack: CardStack, index: Int, hidden: Boolean): Modifier = graphicsLayer {
    alpha = if (hidden) 0f else 1f
    if (!hidden) stack.cards.getOrNull(index)?.takeIf(PageCard::moving)?.passage?.let { moveUnder(it, stack.screen.corner) }
}

/** Moves the page beneath a [passage]. */
internal fun GraphicsLayerScope.moveUnder(passage: Passage, corner: Float) {
    val now = passage.now
    scaleX = now.underScale
    scaleY = now.underScale
    translationX = now.underX
    translationY = now.underY
    clip = passage.loose
    shape = if (passage.loose) RoundedCornerShape(corner) else RectangleShape
}

/** Keeps a closed page laid out and takes it off the screen, where nothing draws it, touches it or reads it out. */
private fun Modifier.away(): Modifier = layout { page, room ->
    val whole = page.measure(room)
    layout(whole.width, whole.height) {}
}

/** How far aside a page is placed that no finger means any more, in pixels. */
private const val FAR = 100_000

/**
 * Lets every touch through to what lies under a page while it [passes]. A finger looks for a page where it is placed and not
 * where it is drawn, so the page is placed far aside and drawn back where it was.
 */
internal fun Modifier.passing(passes: () -> Boolean): Modifier = drawWithContent {
    if (passes()) translate(left = -FAR.toFloat()) { this@drawWithContent.drawContent() } else drawContent()
}.layout { page, room ->
    val whole = page.measure(room)
    layout(whole.width, whole.height) { whole.place(if (passes()) FAR else 0, 0) }
}

/** The [part] of a layer that shows, with corners of [radius], in pixels. */
internal class Slab(val part: Rect, val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(part, CornerRadius(radius)))
}

/** One page of the pile, cut and placed the way its card stands, with the dark over the pages beneath and the cover it turns into. */
@Composable
private fun PageLayer(card: PageCard, modifier: Modifier, content: @Composable () -> Unit) {
    val images = LocalApp.current.images
    val space = remember { PageSpace() }
    LaunchedEffect(card.runs) { card.run() }
    val rest = remember(card) { suspend { card.rests() } }

    /** The picture of the cover it came from. A long page can push it out of memory, and the card needs it the moment it goes back. */
    val sleeve = remember(card.route.cover) { images.ready(card.route.cover) }

    /** The part of the page that shows. It closes in around its cover before it lands and opens only after it has left. */
    fun part(size: Size) = mix(Rect(Offset.Zero, size), card.core, segment(card.pose.shrunk, 0f, 0.88f))

    val outline = Theme.outline

    /** What the list hides of the place the page comes from and goes back to, which hides as much of the page there. */
    fun cut(size: Size) = card.source?.takeIf { card.moving && card.pose.shrunk > 0 }?.run { cut?.moved(stand, size.height / 2) }

    /** How much of the round corners of a card shows. Any gap between it and the edges of the screen does that. */
    fun loose(size: Size, density: Float): Float {
        val away = (card.pose.centre - Offset(size.width / 2, size.height / 2)).getDistance()
        return (away / density / 30 + abs(1 - card.pose.scale) * 14).coerceAtMost(1f)
    }
    val ground = Theme.background
    Box(modifier.fillMaxSize().onGloballyPositioned { card.floor = it }) {
        Box(
            Modifier.fillMaxSize().drawBehind {
                val dark = if (card.moving) card.dim.coerceIn(0f, 1f) else 0f
                if (dark > 0) drawRect(Color.Black.copy(alpha = dark))
            },
        )
        Box(
            Modifier
                .fillMaxSize()
                .passing { card.passes }
                // What is cut off the page must not be cut out of the pages beneath.
                .graphicsLayer { compositingStrategy = if (cut(size) != null) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
                .drawWithContent {
                    // A page that comes from the side brings its ground along, so the one beneath never shows on its left.
                    val fill = if (card.slides) card.passage.now.fill else 0f
                    if (fill > 0) {
                        val start = card.pose.centre.x - size.width * card.pose.scale / 2
                        drawRect(ground, Offset(start - fill, 0f), Size(fill, size.height), card.pose.opacity)
                    }
                    drawContent()
                    val cut = cut(size) ?: return@drawWithContent
                    val pose = card.pose
                    // The edge comes down over the page as that gets to its place, from where the page begins.
                    val top = pose.centre.y - part(size).height * pose.scale / 2
                    cut.draw(this, (cut.end - top).coerceAtLeast(0f) * (1 - segment(pose.shrunk, 0.4f, 0.97f)))
                }
                .graphicsLayer {
                    val pose = card.pose
                    val part = part(size)
                    transformOrigin = TransformOrigin(part.center.x / size.width, part.center.y / size.height)
                    scaleX = pose.scale
                    scaleY = pose.scale
                    translationX = pose.centre.x - part.center.x
                    translationY = pose.centre.y - part.center.y
                    alpha = pose.opacity
                    if (card.slides) {
                        clip = card.passage.loose
                        shape = Slab(part, if (clip) card.corner else 0f)
                    } else if (card.moving) {
                        val near = segment(pose.shrunk, 0f, 0.88f)
                        val source = card.source
                        val landed = source?.let { if (it.round) card.core.width * pose.scale / 2 else it.radius } ?: 0f
                        clip = true
                        shape = Slab(part, mix(Radius.HERO * density * loose(size, density), landed, near) / pose.scale.coerceAtLeast(0.01f))
                    }
                }
                .background(ground)
                .onGloballyPositioned { space.place = it }
                // The pages beneath get no touch that is meant for this one.
                .pointerInput(Unit) {}
                .drawWithContent {
                    drawContent()
                    val source = card.source
                    val picture = (images.ready(card.route.cover) ?: sleeve)?.asImageBitmap()
                    val shrunk = card.pose.shrunk
                    if (!card.moving || source == null || picture == null || shrunk <= 0) return@drawWithContent
                    // The very cover of the list lies over the page's own one, outline and all, so the card and the list show the same picture.
                    val face = card.face
                    val wanted = if (card.keepsCover) face.width else part(size).let { maxOf(it.width, it.height) }
                    val light = if (card.keepsCover) segment(shrunk, 0.4f, 0.8f) else segment(shrunk, 0.02f, 0.4f)
                    val frame = Rect(face.center - Offset(wanted / 2, wanted / 2), Size(wanted, wanted))
                    val round = when {
                        !card.keepsCover -> 0f
                        source.round -> wanted / 2
                        else -> source.radius / card.pose.scale.coerceAtLeast(0.01f)
                    }
                    val shape = Path().apply { addRoundRect(RoundRect(frame, CornerRadius(round))) }
                    clipPath(shape) {
                        val side = minOf(picture.width, picture.height)
                        withTransform({
                            translate(frame.left, frame.top)
                            scale(wanted / side, wanted / side, Offset.Zero)
                        }) {
                            drawImage(
                                picture,
                                srcOffset = IntOffset((picture.width - side) / 2, (picture.height - side) / 2),
                                srcSize = IntSize(side, side),
                                alpha = light,
                                filterQuality = FilterQuality.Medium,
                            )
                        }
                        // The half of the line that lies outside is cut off. A border takes whole pixels, and so does this.
                        if (card.keepsCover) drawPath(shape, outline, light, Stroke(2 * ceil(Theme.rim.toPx()) / card.pose.scale.coerceAtLeast(0.01f)))
                    }
                },
        ) {
            CompositionLocalProvider(LocalCard provides card, LocalPageSpace provides space, LocalRest provides rest) { content() }
        }
    }
}
