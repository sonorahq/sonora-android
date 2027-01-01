package org.sonorahq.sonora.look

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.annotation.DrawableRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.sin
import kotlinx.coroutines.delay
import org.sonorahq.sonora.R
import org.sonorahq.sonora.model.face

/**
 * Whether a view is kept but lies under another tab, another page or the open player. Whatever moves
 * by itself rests meanwhile, since a hidden view would still draw every frame.
 */
val LocalUnseen = compositionLocalOf { false }

/** An icon of the desktop app's own set, Lucide with Sonora's additions. A screen reader passes over it. */
@Composable
fun Icon(@DrawableRes icon: Int, size: Dp = 20.dp, tint: Color = Theme.body, modifier: Modifier = Modifier) {
    Image(painterResource(icon), contentDescription = null, colorFilter = ColorFilter.tint(tint), modifier = modifier.size(size))
}

/** The small taps the phone answers a finger with. */
object Haptic {
    /** Something was done. */
    fun tap(view: View) = view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)

    /** One choice gave way to another. */
    fun tick(view: View) = view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
}

/**
 * Whether a tap is answered by shrinking and dimming under the finger, the way of the player and its bar. The
 * pages answer with the system's ripple.
 */
val LocalShrinks = staticCompositionLocalOf { false }

/** The finger on the link around a cover, for the cover to answer it in place of the whole link. */
val LocalTouch = compositionLocalOf<InteractionSource?> { null }

/**
 * Answers a tap with a ripple inside [shape], or by shrinking to [scale] and dimming where [LocalShrinks] says so.
 * [label] names the action for a screen reader where the content does not.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.pressable(
    scale: Float = 0.94f,
    dim: Float = 1f,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    label: String? = null,
    shape: Shape? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val shrinks = LocalShrinks.current
    val look = if (shrinks) {
        val pressed by source.collectIsPressedAsState()
        val down by animateFloatAsState(if (pressed) 1f else 0f, spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium), label = "press")
        Modifier.graphicsLayer {
            val size = 1 - (1 - scale) * down
            scaleX = size
            scaleY = size
            alpha = (1 - (1 - dim) * down).coerceIn(0f, 1f)
        }
    } else {
        if (shape == null) Modifier else Modifier.clip(shape)
    }
    look.combinedClickable(
        interactionSource = source,
        indication = if (shrinks) null else ripple(color = Theme.tone),
        enabled = enabled,
        role = role,
        onClickLabel = label,
        onLongClick = onLongClick,
        onClick = onClick,
    )
}

/**
 * A card to tap whose cover alone shows the ripple, since the words under it have no edge of their own to end one at.
 * The [content] holds a cover with [answers].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Touchable(modifier: Modifier = Modifier, enabled: Boolean = true, onLongClick: (() -> Unit)? = null, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(modifier.combinedClickable(source, indication = null, enabled = enabled, role = Role.Button, onLongClick = onLongClick, onClick = onClick)) {
        CompositionLocalProvider(LocalTouch provides source) { content() }
    }
}

/** Shows the ripple of the [Touchable] around it inside [shape]. */
fun Modifier.answers(shape: Shape): Modifier = composed {
    val touch = LocalTouch.current ?: return@composed Modifier
    clip(shape).indication(touch, ripple(color = Theme.tone))
}

/** What a touch lights up of a row: all of it but a narrow strip at both ends, with round corners. The words of a row start further in. */
object RowShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = with(density) {
        val strip = 8.dp.toPx()
        Outline.Rounded(RoundRect(strip, 0f, size.width - strip, size.height, CornerRadius(Radius.CARD.dp.toPx())))
    }
}

/** Answers a tap on a whole row with a ripple in a [RowShape]. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.rowPressable(enabled: Boolean = true, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    clip(RowShape).combinedClickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = ripple(color = Theme.tone),
        enabled = enabled,
        role = Role.Button,
        onLongClick = onLongClick,
        onClick = onClick,
    )
}

/** Material's icon button. [words] name it for a screen reader, and a [fill] puts it on a disc. */
@Composable
fun RoundButton(
    @DrawableRes icon: Int,
    words: String,
    modifier: Modifier = Modifier,
    fill: Color = Color.Transparent,
    tint: Color = Theme.title,
    glyph: Dp = 22.dp,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = IconButton(
    onClick, modifier.semantics { contentDescription = words }, enabled,
    IconButtonDefaults.iconButtonColors(containerColor = fill, disabledContainerColor = fill),
) { Icon(icon, glyph, if (enabled) tint else tint.copy(alpha = 0.38f)) }

/** Something small to tap or to hold, as large as [size] on a disc of [fill]. [words] name it for a screen reader. */
@Composable
fun TapBox(
    words: String,
    size: DpSize,
    modifier: Modifier = Modifier,
    fill: Color = Color.Transparent,
    scale: Float = 0.88f,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) = Box(
    modifier.pressable(scale, enabled = enabled, shape = CircleShape, onLongClick = onLongClick, onClick = onClick).size(size).background(fill, CircleShape).semantics { contentDescription = words },
    contentAlignment = Alignment.Center,
    content = content,
)

/** A heart that fills with a small beat. */
@Composable
fun HeartButton(on: Boolean, size: Dp = 19.dp, action: () -> Unit) {
    val view = LocalView.current
    val beat = remember { Animatable(1f) }
    var known by remember { mutableStateOf(on) }
    LaunchedEffect(on) {
        if (on == known) return@LaunchedEffect
        known = on
        beat.animateTo(1.22f, tween(140))
        beat.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 400f))
    }
    val words = stringResource(if (on) R.string.menu_remove_from_library else R.string.menu_add_to_library)
    TapBox(words, DpSize(48.dp, 48.dp), scale = 0.8f, onClick = {
        Haptic.tap(view)
        action()
    }) {
        Icon(
            if (on) R.drawable.ic_heart_filled else R.drawable.ic_heart, size, Theme.title,
            Modifier.graphicsLayer {
                scaleX = beat.value
                scaleY = beat.value
            },
        )
    }
}

/** Lets the content fade out where [brush] is clear. */
fun Modifier.fades(brush: DrawScope.() -> Brush): Modifier =
    // The mask must not reach what lies behind, so the content gets a layer of its own.
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        drawRect(brush(), blendMode = BlendMode.DstIn)
    }

/**
 * Draws soft light into a picture of its own, a pixel for [step] dp, which the screen stretches. It is drawn again only as
 * the light changes, while every frame of the page around draws the picture. That one goes on a little past the edges, where
 * it would run out into nothing. [whole] gets the size of the part of it in sight, and [layer] fades and moves it.
 */
fun Modifier.stretched(step: Int, whole: FloatArray, layer: GraphicsLayerScope.() -> Unit): Modifier = layout { content, room ->
    val pitch = step * density
    whole[0] = room.maxWidth / pitch
    whole[1] = room.maxHeight / pitch
    val placed = content.measure(Constraints.fixed(whole[0].toInt() + 2, whole[1].toInt() + 2))
    layout(room.maxWidth, room.maxHeight) {
        placed.placeWithLayer(0, 0) {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = pitch
            scaleY = pitch
            compositingStrategy = CompositingStrategy.Offscreen
            layer()
        }
    }
}

/** The small "E" the desktop app puts beside an explicit title. */
@Composable
fun ExplicitBadge(size: Dp = 13.dp) {
    val words = stringResource(R.string.song_explicit)
    Box(
        Modifier
            .size(size)
            .background(Theme.tone.copy(alpha = 0.13f), RoundedCornerShape(4.dp))
            .clearAndSetSemantics { contentDescription = words },
        contentAlignment = Alignment.Center,
    ) {
        Icon(R.drawable.ic_explicit, size * 0.7f, Theme.tone.copy(alpha = 0.58f))
    }
}

/** When something last took a step, for every length of steps. */
private val steps = HashMap<Long, Long>()

/**
 * Waits for the next step of something that takes one every [every] milliseconds. All that move at the same pace take theirs
 * together, since each frame draws the whole screen. Call it on the main thread.
 */
suspend fun nextStep(every: Long) {
    val now = SystemClock.uptimeMillis()
    val passed = now - (steps[every] ?: 0)
    if (passed >= every) steps[every] = now
    delay(if (passed >= every) every else every - passed)
}

/**
 * The time in seconds for something that moves by itself, a step every [every] milliseconds or with every
 * frame. It stands still while [running] is false.
 */
@Composable
fun rememberTime(running: Boolean, every: Long = 0): () -> Double {
    var time by remember { mutableLongStateOf(0L) }
    val moves = running && !LocalUnseen.current
    LaunchedEffect(moves) {
        while (moves) {
            withFrameMillis { time = it }
            if (every > 0) nextStep(every)
        }
    }
    return { time / 1000.0 }
}

/** How often a small mark moves. Nobody sees more of it, and the glass of the bar is drawn again with each step. */
const val CALM_STEP = 33L

/** Where each bar of the playing mark stands on a grid of 24, its middle and its half height at rest. */
private val Bars = listOf(
    Triple(2f, 11.5f, 1.5f), Triple(6f, 11.5f, 5.5f), Triple(10f, 12f, 9f),
    Triple(14f, 11.5f, 3.5f), Triple(18f, 11.5f, 6.5f), Triple(22f, 11.5f, 1.5f),
)

/** The mark of the playing song. Its bars breathe while the song plays and stand still while it is paused. */
@Composable
fun PlayingMark(playing: Boolean, size: Dp = 22.dp, tint: Color = Color.White) {
    val time = rememberTime(playing, CALM_STEP)
    val words = stringResource(if (playing) R.string.settings_group_playing else R.string.paused)
    Canvas(Modifier.size(size).clearAndSetSemantics { contentDescription = words }) {
        val unit = this.size.width / 24
        val now = time()
        Bars.forEachIndexed { index, (x, middle, half) ->
            val wave = if (playing) 0.72 + 0.28 * sin(now * (5.2 + index % 3) + index * 1.7) else 1.0
            val reach = half * wave.toFloat()
            drawLine(
                tint, Offset(x * unit, (middle - reach) * unit), Offset(x * unit, (middle + reach) * unit),
                strokeWidth = 2.2f * unit, cap = StrokeCap.Round,
            )
        }
    }
}

/** Play and pause in one place, the one shrinking away as the other grows in. */
@Composable
fun PlayGlyph(playing: Boolean, size: Dp) {
    val share by animateFloatAsState(if (playing) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "play-glyph")
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Icon(R.drawable.ic_pause_filled, size, Theme.tone, Modifier.graphicsLayer { grown(share) })
        Icon(R.drawable.ic_play_filled, size, Theme.tone, Modifier.graphicsLayer { grown(1 - share) })
    }
}

private fun GraphicsLayerScope.grown(share: Float) {
    scaleX = 0.5f + 0.5f * share
    scaleY = scaleX
    alpha = share.coerceIn(0f, 1f)
}

/** The ring that turns while a page waits for its data. A hidden one rests, since it would still draw every frame. */
@Composable
fun Waiting(modifier: Modifier = Modifier) {
    val words = stringResource(R.string.settings_typeface_loading)
    Box(modifier.fillMaxWidth().heightIn(min = 72.dp).clearAndSetSemantics { contentDescription = words }, contentAlignment = Alignment.Center) {
        if (!LocalUnseen.current) CircularProgressIndicator(Modifier.size(32.dp), if (LocalShrinks.current) Theme.tone else MaterialTheme.colorScheme.primary, 3.dp, strokeCap = StrokeCap.Round)
    }
}

/** A few words in the middle of an otherwise empty page, with something to do about it. */
@Composable
fun Notice(@DrawableRes icon: Int, title: String, modifier: Modifier = Modifier, action: Pair<String, () -> Unit>? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, 40.dp, Theme.muted, Modifier.padding(bottom = 16.dp))
        Text(title, style = Type.bodyLarge, color = Theme.muted, textAlign = TextAlign.Center)
        if (action != null) FilledTonalButton(action.second, Modifier.padding(top = 20.dp)) { Text(action.first) }
    }
}

/** How far under a page's title or buttons a notice stands. */
val NoticeDrop = 100.dp

/** Waits until the page around a view stands where it goes, so nothing begins to move by itself while the page still does. */
val LocalRest = staticCompositionLocalOf<suspend () -> Unit> { {} }

/**
 * Holds what stands in for a list or a shelf until it is here. The parts take the measures of what they stand for, so
 * nothing moves when it comes. They are there from the first frame and breathe slowly once their page is at rest.
 */
@Composable
fun Ghosts(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val breath = remember { Animatable(1f) }
    val unseen = LocalUnseen.current
    val rest = LocalRest.current
    LaunchedEffect(unseen) {
        breath.snapTo(1f)
        if (unseen) return@LaunchedEffect
        rest()
        breath.animateTo(0.68f, infiniteRepeatable(tween(1100), RepeatMode.Reverse))
    }
    val words = stringResource(R.string.settings_typeface_loading)
    Box(modifier.fillMaxWidth().graphicsLayer { alpha = breath.value }.clearAndSetSemantics { contentDescription = words }) { content() }
}

/** Shows [ghosts] while something [waits] and then the [content], which fades in where they stood. */
@Composable
fun Filling(waits: Boolean, modifier: Modifier = Modifier, ghosts: @Composable () -> Unit, content: @Composable () -> Unit) {
    Crossfade(waits, modifier, tween(FILL), label = "filling") { empty -> if (empty) Ghosts { ghosts() } else content() }
}

/** How long content takes to come in where ghosts stood, in milliseconds. */
const val FILL = 250

/** How much of its room the line at a place takes, so a list of them reads as text. */
private fun share(index: Int) = floatArrayOf(0.62f, 0.44f, 0.71f, 0.53f, 0.38f, 0.66f, 0.49f, 0.58f)[index % 8]

/** How high a line of text in this style is. */
val TextStyle.line: Dp @Composable get() = with(LocalDensity.current) { lineHeight.toDp() }

/** A line of text that is not here yet, as high as one in [style]. */
@Composable
fun GhostLine(style: TextStyle, width: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(width, style.line).padding(vertical = 5.dp).background(Theme.mist, CircleShape))
}

/**
 * Draws a line of text that is not here yet in the middle of the one [content] keeps the place of with a blank. The
 * text fades in as the ghost goes. A screen reader hears of the waiting from the list under it.
 */
@Composable
fun Ghosted(
    waits: Boolean,
    style: TextStyle,
    width: Dp,
    modifier: Modifier = Modifier,
    align: Alignment = Alignment.TopCenter,
    content: @Composable () -> Unit,
) {
    val light by animateFloatAsState(if (waits) 0f else 1f, tween(FILL), label = "ghosted")
    Box(modifier, contentAlignment = align) {
        Box(Modifier.graphicsLayer { alpha = light }) { content() }
        val leaves by remember { derivedStateOf { light < 1 } }
        if (leaves) Ghosts(Modifier.width(width).graphicsLayer { alpha = 1 - light }.clearAndSetSemantics {}) { GhostLine(style, width) }
    }
}

/** Rows with a cover, as a list lays them out. */
@Composable
fun GhostRows(count: Int = 9, round: Boolean = false, detailed: Boolean = true) {
    Column {
        repeat(count) { index ->
            Row(
                Modifier.height(Theme.pitch).padding(horizontal = Theme.gutter),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(Theme.art).background(Theme.mist, if (round) CircleShape else Radius.thumb))
                Column {
                    GhostLine(Type.bodyLarge, 240.dp * share(index))
                    if (detailed) GhostLine(Type.bodyMedium, 170.dp * share(index + 3))
                }
            }
        }
    }
}

/** The numbered songs of an album. */
@Composable
fun GhostNumbers() {
    Column {
        repeat(9) { index ->
            Row(Modifier.height(54.dp).padding(horizontal = Theme.gutter), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(32.dp)) { GhostLine(Type.bodyMedium, 12.dp) }
                GhostLine(Type.bodyLarge, 250.dp * share(index))
                Spacer(Modifier.weight(1f))
                GhostLine(Type.bodyMedium, 30.dp)
            }
        }
    }
}

/** Songs under the buttons that play them all. */
@Composable
fun GhostSongs() {
    Column {
        Row(Modifier.padding(horizontal = Theme.gutter).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(136.dp, 48.dp).background(Theme.mist, CircleShape))
            Box(Modifier.size(48.dp).background(Theme.mist, CircleShape))
        }
        GhostRows()
    }
}

/** The heading of a part of a page. One that [leads] somewhere is as high as something to tap. */
@Composable
fun GhostHead(width: Dp = 130.dp, leads: Boolean = false) = Box(
    Modifier.padding(horizontal = Theme.gutter).heightIn(min = if (leads) 48.dp else 0.dp), contentAlignment = Alignment.CenterStart,
) { GhostLine(Type.titleLarge, width) }

/** Five rows under a heading, as a carousel of rows stands on a page. */
@Composable
fun GhostDeck(detailed: Boolean = true, leads: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        GhostHead(leads = leads)
        GhostRows(count = 5, detailed = detailed)
    }
}

/** A cover with two lines under it, or with one where it is not [detailed]. A [round] one keeps the place of two. */
@Composable
fun GhostCard(index: Int, modifier: Modifier = Modifier, round: Boolean = false, detailed: Boolean = true) {
    Column(
        modifier, verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Theme.mist, if (round) CircleShape else Radius.card))
        Column {
            GhostLine(if (round) Type.bodyMedium else Type.titleSmall, (if (round) 90.dp else 150.dp) * share(index))
            if (round) Spacer(Modifier.height(Type.bodyMedium.line)) else if (detailed) GhostLine(Type.bodyMedium, 110.dp * share(index + 2))
        }
    }
}

/** A shelf with its heading. It ends at the edge of the page and does not scroll. */
@Composable
fun GhostShelf(faces: Boolean = false, head: Dp = 130.dp, leads: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(if (leads) 4.dp else 12.dp)) {
        GhostHead(head, leads)
        LazyRow(
            userScrollEnabled = false,
            contentPadding = PaddingValues(start = Theme.gutter),
            horizontalArrangement = Arrangement.spacedBy(if (faces) 20.dp else 14.dp),
        ) {
            items(if (faces) 5 else 3) { GhostCard(it, Modifier.width(if (faces) Theme.face else Theme.cardWidth), faces) }
        }
    }
}

/** Cards two to a line, as a grid of albums has them. */
@Composable
fun GhostGrid(lines: Int = 3, detailed: Boolean = true) {
    Column(Modifier.padding(horizontal = Theme.gutter), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        repeat(lines) { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { repeat(2) { GhostCard(line * 2 + it, Modifier.weight(1f), detailed = detailed) } }
        }
    }
}

/** Tiles two to a line, each as high as [height]. */
@Composable
fun GhostTiles(height: Dp) {
    Column(Modifier.padding(horizontal = Theme.gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(6) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(2) { Box(Modifier.weight(1f).height(height).background(Theme.mist, Radius.card)) }
            }
        }
    }
}
