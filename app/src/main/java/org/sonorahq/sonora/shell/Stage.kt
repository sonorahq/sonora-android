package org.sonorahq.sonora.shell

import android.view.accessibility.AccessibilityManager
import android.view.animation.AnimationUtils
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker1D
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.Colours
import org.sonorahq.sonora.look.Dressed
import org.sonorahq.sonora.look.ExplicitBadge
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.HeartButton
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.LocalShrinks
import org.sonorahq.sonora.look.Palette
import org.sonorahq.sonora.look.PlayGlyph
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.TapBox
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.fades
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.model.key
import org.sonorahq.sonora.views.parts.Cover
import org.sonorahq.sonora.views.parts.DevicesButton
import org.sonorahq.sonora.views.parts.Line
import org.sonorahq.sonora.views.parts.readsFromRight
import org.sonorahq.sonora.views.player.Backdrop
import org.sonorahq.sonora.views.player.CoverTones
import org.sonorahq.sonora.views.player.PlayerContent
import org.sonorahq.sonora.views.player.SongTurn
import org.sonorahq.sonora.views.player.TravellingCover
import org.sonorahq.sonora.views.player.rememberLyrics
import org.sonorahq.sonora.views.player.rememberTones

/** Follows one drag. Both numbers are in dp, and the speed is in dp a second. */
class Drag(val move: (Offset) -> Unit, val end: (Offset, Offset) -> Unit)

/**
 * Waits for drags that nothing under the finger wants. [begin] gets the way a drag sets off to and answers
 * what follows it, or null to leave it alone.
 */
suspend fun PointerInputScope.drags(begin: (Offset) -> Drag?) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val finger = Finger().apply { at(down.uptimeMillis, Offset.Zero) }
    var drag: Drag? = null
    var place = Offset.Zero
    // What the finger went before the drag began would show as a jump, so it counts only once the finger lets go.
    var early = Offset.Zero
    val taken = awaitTouchSlopOrCancellation(down.id) { change, over ->
        val far = over.getDistance()
        if (far > 0f) place += over * (1f + viewConfiguration.touchSlop / far)
        drag = begin(over)
        if (drag != null) {
            finger.at(change, place)
            early = over
            change.consume()
        }
    }
    val follows = drag ?: return@awaitEachGesture
    if (taken == null) return@awaitEachGesture
    var way = Offset.Zero
    drag(taken.id) { change ->
        way += change.positionChange()
        finger.at(change, place + way)
        change.consume()
        follows.move(way / density)
    }
    follows.end((early + way) / density, finger.speed() / density)
}

/** Whether a way goes more to the side than up or down. */
private val Offset.sideways: Boolean get() = abs(x) > abs(y)

/** The bar's glass as one outline, in a region that begins [top] pixels down the screen. It is that of the [beads] beside the song or of the rest. */
private class Glass(val pose: StagePose, val top: Float, val beads: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = if (beads) pose.beads(density.density) else pose.glass(density.density)
        path.translate(Offset(0f, -top))
        return Outline.Generic(path)
    }
}

/**
 * The bar and the player as one thing: the slab of the bar grows into the player's background and the small
 * cover into the large one. [haze] records the pages for the glass of the bar.
 */
@Composable
fun Stage(haze: HazeState) {
    val app = LocalApp.current
    val shell = app.shell
    val player = app.player
    val motion = shell.motion
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding().value
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().value

    LaunchedEffect(motion.isMoving) { if (motion.isMoving) motion.run() }
    val track = app.shownTrack
    val song = track != null
    val away = player.away != null || app.connect.remoteDevice != null
    var seated by remember { mutableStateOf(false) }
    SideEffect {
        shell.floats = app.looks.bar != BarLook.Docked
        shell.seat(song, still = !seated)
        shell.lend(away, still = !seated)
        seated = true
        if (!song && shell.present) shell.settle(open = false)
    }
    // A closed player does not open again on comments that the song in it cannot have.
    LaunchedEffect(shell.present, track?.key) {
        if (!shell.present && shell.mode == PlayerMode.Comments && track != null && !app.features(track).comments) shell.show(PlayerMode.Cover)
    }
    val context = LocalContext.current
    LifecycleResumeEffect(shell) {
        val senses: AccessibilityManager? = context.getSystemService(AccessibilityManager::class.java)
        val told = AccessibilityManager.TouchExplorationStateChangeListener { shell.steady = it }
        shell.steady = senses?.isTouchExplorationEnabled == true
        senses?.addTouchExplorationStateChangeListener(told)
        onPauseOrDispose { senses?.removeTouchExplorationStateChangeListener(told) }
    }
    val view = LocalView.current
    val awake = shell.reading && player.isPlaying
    LaunchedEffect(awake) { view.keepScreenOn = awake }

    val look = app.looks.bar
    val resident = shell.resident
    LaunchedEffect(resident) {
        val place = resident.ordinal.toFloat()
        // A pill that nobody sees is there at once.
        if (look != BarLook.Separate || !seated) motion.set(StageNumber.Lens, place)
        else motion.spring(StageNumber.Lens to place, curve = StageCurve.Lens.calm)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The corners keep their places for the devices and the menu whatever else there is, so the menu never moves.
        val layout = PlayerLayout(Size(maxWidth.value, maxHeight.value), top, bottom, look, paired = false)
        val density = LocalDensity.current.density
        val known by rememberUpdatedState(layout)
        val pose by remember { derivedStateOf { StagePose(motion.numbers(), known, shell.tab, shell.resident) } }

        /** How far the player's top edge goes between its poses. */
        val travel = layout.bottomBar.main.top

        PredictiveBackHandler(shell.covering) { progress ->
            val finger = VelocityTracker1D(isDataDifferential = false)
            var held = false
            var last = 0L
            try {
                progress.collect { event ->
                    if (!held) shell.dip()
                    held = true
                    last = AnimationUtils.currentAnimationTimeMillis()
                    finger.addDataPoint(last, if (event.swipeEdge == BackEventCompat.EDGE_LEFT) event.touchX else -event.touchX)
                    shell.sink(event.progress)
                }
                // A finger that stood still before it lifted throws nothing.
                val speed = if (AnimationUtils.currentAnimationTimeMillis() - last < 50) finger.calculateVelocity() else 0f
                shell.sunk(speed / density / travel)
            } catch (gone: CancellationException) {
                shell.risen()
                throw gone
            }
        }

        /** Takes the player along with a finger. */
        fun lift(): Drag {
            shell.grab()
            return Drag({ shell.drag(it.y, travel) }, { _, speed -> shell.release(speed.y, travel) })
        }

        if (!shell.covered) {
            BarGlass(haze, playingPalette) { pose }
            Shield { if (pose.bar.ground > 0f) pose.slab else Rect.Zero }
            if (look != BarLook.Docked) Shield { pose.drop }
            if (look == BarLook.Separate) Shield { pose.search ?: Rect.Zero }
        }
        if (song) {
            val tones = rememberTones()
            val lyrics = rememberLyrics(layout)
            CompositionLocalProvider(LocalShrinks provides true) {
                Dressed(Colours.Dark, player.sleeve) {
                    CompositionLocalProvider(LocalSleeve provides true) { Deck({ pose }, shell, tones, ::lift) { PlayerContent(layout, lyrics) { pose } } }
                }
                val turn = remember {
                    SongTurn(StageNumber.Turn, motion, player) {
                        motion.now(StageNumber.Open) <= 0f && motion.goal(StageNumber.Open) == 0f && motion.now(StageNumber.Song) > 0.5f
                    }
                }
                Held { SongRow({ pose }, layout, turn, ::lift) }
                TravellingCover(layout, { pose }, turn, ::lift)
            }
        }
        Held { Tabs(layout) { pose } }
    }
}

/**
 * Takes every touch on a piece of the bar, so none reaches the page under it. It is no larger than the piece, since a touch
 * it lets by would not reach the page either.
 */
@Composable
private fun Shield(place: () -> Rect) = Box(
    Modifier
        .layout { shield, room ->
            val now = place()
            val wide = now.width.dp.roundToPx().coerceIn(0, room.maxWidth)
            val tall = min(now.height, room.maxHeight / density - now.top).dp.roundToPx().coerceIn(0, room.maxHeight)
            val placed = shield.measure(Constraints.fixed(wide, tall))
            layout(wide, tall) { placed.place(now.left.dp.roundToPx(), now.top.dp.roundToPx()) }
        }
        .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } },
)

/** How far the words of the bar and of the player's head grow with the listener's text, since both keep their height. */
private const val LARGEST = 1.3f

/** Holds the text of [content] back to that size. */
@Composable
internal fun Held(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(LARGEST)), content = content)
}

/** The glass of the bar, on which the song and the tabs lie. Under a floating one the page sinks into its own colour. */
@Composable
private fun BarGlass(haze: HazeState, palette: Palette, pose: () -> StagePose) {
    // The paint is the page's own colour with a little of the playing cover's accent, and enough of the other end to keep the bar's edge in sight.
    val accent = palette.accent
    val base = if (Theme.dark) 0.05f else 0.86f
    val paint = Color(accent.red * 0.08f + base, accent.green * 0.08f + base, accent.blue * 0.08f + base, 0.74f)
    val ground = Theme.background
    val tint by animateColorAsState(paint, tween(600), label = "glass")
    val look = LocalApp.current.looks.bar
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        val density = LocalDensity.current.density
        // The glass is gone before the player has risen any further than this.
        val region = 190.dp + maxHeight * StagePose.SOLID
        val from = (maxHeight - region).value * density
        if (look != BarLook.Docked) {
            Box(
                Modifier.fillMaxWidth().height(200.dp).graphicsLayer { alpha = 1 - pose().open }
                    .background(Brush.verticalGradient(0f to ground.copy(alpha = 0f), 0.7f to ground.copy(alpha = 0.5f))),
            )
        }
        for (beads in if (look == BarLook.Separate) listOf(true, false) else listOf(false)) Box(
            Modifier
                .fillMaxWidth()
                .height(region)
                .graphicsLayer {
                    val now = pose()
                    alpha = if (beads) now.beadLight else now.glassLight
                    if (alpha > 0) {
                        clip = true
                        shape = Glass(now, from, beads)
                    }
                }
                .hazeEffect(haze) {
                    style = HazeStyle(backgroundColor = ground, tint = HazeTint(ground.copy(alpha = 0.2f)), blurRadius = 24.dp, noiseFactor = 0f)
                    inputScale = HazeInputScale.Auto
                }
                .background(tint),
        )
    }
}

/** The part of the stage that is the player, for a pull down anywhere on it. */
@Composable
private fun Deck(pose: () -> StagePose, shell: Shell, tones: State<CoverTones?>, lift: () -> Drag, content: @Composable () -> Unit) {
    if (!shell.present) return
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val now = pose()
                translationX = now.slab.left * density
                translationY = now.slab.top * density
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = now.shrink
                scaleY = now.shrink
                if (now.open < 1f || now.dip > 0f) {
                    clip = true
                    // It goes on under the screen, where its lower corners stay out of sight.
                    val round = min(now.radius, now.slab.height / 2)
                    val whole = Size(now.slab.width, now.slab.height + round - min(round, now.foot)) * density / now.shrink
                    shape = Slab(Rect(Offset.Zero, whole), round * density / now.shrink)
                }
            }
            .pointerInput(shell) {
                awaitPointerEventScope {
                    try {
                        while (true) shell.touch(awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed })
                    } finally {
                        shell.touch(false)
                    }
                }
            }
            .pointerInput(Unit) {
                drags { way -> if (!way.sideways && (way.y > 0 || shell.motion.now(StageNumber.Open) < 0.98f)) lift() else null }
            },
    ) {
        Backdrop(tones, Modifier.fillMaxSize().graphicsLayer { alpha = pose().backdrop })
        content()
    }
}

/** How far the song in the bar goes on to the left of its cover while it turns, where it fades out. */
private const val LEAD = 14f

/** The length of the soft end before the buttons that a turning song goes under. */
private const val SOFT = 22f

/** The side of a button beside the song. */
private const val BUTTON = 48f

/** The side of the icon for the devices there. */
private const val BAR_GLYPH = 20f

/** How much of the soft end of the names shows at rest, where a fold that [folds] them or the button for the devices takes some of their room. */
private fun BarGeometry.taken(folds: Boolean): Float = max(if (folds) segment(fold, 0f, 0.3f) else 0f, segment(away, 0f, 0.3f))

/**
 * The song in the bar beside its cover. A tap or a pull up opens the player, and a swipe turns to the next song or the last
 * one like a page. At rest the cover is the player's own, which the stage draws, and while the song turns the bar has its own.
 */
@Composable
private fun SongRow(pose: () -> StagePose, layout: PlayerLayout, turn: SongTurn, lift: () -> Drag) {
    val app = LocalApp.current
    val shell = app.shell
    val player = app.player
    val view = LocalView.current
    val light = turn.follow(app.shownTrack) { !shell.covered }
    if (shell.covered) return
    val track = app.shownTrack ?: return
    val likes = app.library.canLike(track)
    // The row is laid out for the open bar and moves with the folding one.
    val open = layout.bottomBar
    val start = open.row.left
    val nameInset = open.art + open.artGap
    val rowInset = (BarGeometry.ROW - open.art) / 2
    // The names keep the room they have without the button for the devices, which takes its own from their end as it does on a fold.
    val nameWidth = (open.tail(likes) - start).coerceAtLeast(nameInset)
    val folds = layout.look != BarLook.Docked
    val hearted by remember { derivedStateOf { pose().bar.heartLight > 0f } }
    val lent by remember { derivedStateOf { pose().bar.away > 0f } }
    val reachable by remember { derivedStateOf { pose().bar.devicesLight > 0f } }
    val (name, artists) = if (folds) Type.titleSmall to Type.bodySmall else Type.bodyLarge to Type.bodyMedium
    turn.fit(nameWidth + LEAD)

    Box(
        Modifier
            .fillMaxWidth()
            .height(BarGeometry.ROW.dp)
            .graphicsLayer {
                val now = pose()
                translationY = (now.rowTop - rowInset) * density
                alpha = now.rowLight
            },
    ) {
        val opens = stringResource(R.string.open_player)
        Box(
            Modifier
                .padding(start = start.dp)
                .graphicsLayer { translationX = (pose().bar.row.left - start) * density }
                .height(BarGeometry.ROW.dp)
                .width(nameWidth.dp)
                .pointerInput(turn) {
                    drags { way ->
                        when {
                            way.sideways -> if (shell.motion.now(StageNumber.Open) <= 0f) turn.take { Haptic.tap(view) } else null
                            way.y < 0 -> lift()
                            else -> null
                        }
                    }
                }
                .pressable(1f, label = opens) { shell.settle(open = true) },
        )
        Box(
            Modifier
                .padding(start = (start - LEAD).dp)
                .graphicsLayer { translationX = (pose().bar.row.left - start) * density }
                .height(BarGeometry.ROW.dp)
                .width((LEAD + nameWidth).dp)
                .then(
                    if (!turn.turns && !folds && !lent) {
                        Modifier
                    } else {
                        Modifier.fades {
                            // A name at rest may reach the buttons, so its end only gets soft as it sets off or as something takes its room.
                            val now = pose()
                            val end = Color.Black.copy(alpha = 1 - max(min(1f, abs(now.turn) / SOFT), now.bar.taken(folds)))
                            val width = size.width / density
                            val tail = (now.bar.tail(likes) - now.bar.row.left + LEAD).coerceIn(LEAD + SOFT, width) / width
                            Brush.horizontalGradient(0f to Color.Transparent, LEAD / width to Color.Black, tail - SOFT / width to Color.Black, tail to end)
                        }
                    },
                )
                .padding(start = LEAD.dp),
        ) {
            for (place in turn.places) key(place.track.key) {
                val song = place.track
                Box(
                    Modifier
                        .offset(x = (place.at * turn.width).dp)
                        .graphicsLayer {
                            translationX = pose().turn * density
                            alpha = if (place.at != 0) 1f else if (place.leaves) 1 - light() else light()
                        }
                        .fillMaxSize()
                        .then(if (place.at == 0 && !place.leaves) Modifier else Modifier.clearAndSetSemantics {}),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (turn.turns) {
                        Cover(
                            player.large(song), Modifier.size(open.art.dp).graphicsLayer { alpha = if (pose().open > 0f) 0f else 1f },
                            stand = song.cover, shape = Radius.thumb,
                        )
                    }
                    Column(Modifier.padding(start = nameInset.dp)) {
                        val room = {
                            // The soft end takes its share too.
                            val now = pose().bar
                            now.tail(likes) - now.row.left - nameInset - SOFT * now.taken(folds)
                        }
                        SongName(song, name, room)
                        Line(song.artists, artists, Theme.muted, Modifier.startsWithin(song.artists, room))
                    }
                }
            }
        }
        if (reachable) {
            DevicesButton(
                DpSize(BUTTON.dp, BUTTON.dp), BAR_GLYPH.dp,
                Modifier.align(Alignment.CenterStart).graphicsLayer {
                    val now = pose().bar
                    translationX = (now.devices(likes) - BUTTON / 2) * density
                    alpha = now.devicesLight
                },
                lit = true,
            )
        }
        if (likes && hearted) {
            Box(
                Modifier.align(Alignment.CenterStart).graphicsLayer {
                    val now = pose().bar
                    translationX = (now.heart - BUTTON / 2) * density
                    alpha = now.heartLight
                },
            ) { HeartButton(app.library.isLiked(track)) { app.library.toggleLike(track) } }
        }
        val wantsPlay = if (app.remoteConnectOnly) app.connect.state.remotePlaying else player.wantsPlay
        Box(Modifier.align(Alignment.CenterStart).graphicsLayer { translationX = (pose().bar.play - BUTTON / 2) * density }) {
            TapBox(
                stringResource(if (wantsPlay) R.string.play_pause else R.string.common_play),
                DpSize(BUTTON.dp, BUTTON.dp), Modifier.alpha(if (app.holds) 0.35f else 1f),
                scale = 0.8f, enabled = !app.holds,
                onClick = { if (app.remoteConnectOnly) app.connect.togglePlay() else player.toggle() },
            ) { PlayGlyph(wantsPlay, BarGeometry.ICON.dp) }
        }
    }
}

/** The space between a name in the bar and its badge, and the length over which the name fades out in front of it. */
private const val BADGE_GAP = 6f
private const val BADGE_SOFT = 20f

/**
 * Lays a [text] of the bar that reads from the right out anew in every frame in the [room] that is left, in dp, since it
 * begins where that ends. Any other begins on the left and only loses its end.
 */
private fun Modifier.startsWithin(text: String, room: () -> Float) = if (!readsFromRight(text)) this else layout { line, constraints ->
    val width = min(constraints.maxWidth, (room() * density).roundToInt().coerceAtLeast(0))
    val placed = line.measure(constraints.copy(minWidth = min(constraints.minWidth, width), maxWidth = width))
    layout(placed.width, placed.height) { placed.place(0, 0) }
}

/**
 * The name of a song in the bar with the badge of an explicit one behind it. Both are laid out for the open bar. While that
 * folds, [room] says how many dp it has left for them, and the badge stays at the end of those with the name fading out before it.
 */
@Composable
private fun SongName(song: Track, style: TextStyle, room: () -> Float) {
    if (!song.explicit) return Line(song.name, style, Theme.title, Modifier.startsWithin(song.name, room))
    if (readsFromRight(song.name)) {
        return Row(
            Modifier.startsWithin(song.name, room),
            horizontalArrangement = Arrangement.spacedBy(BADGE_GAP.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Line(song.name, style, Theme.title, Modifier.weight(1f, fill = false))
            ExplicitBadge()
        }
    }
    var whole by remember { mutableIntStateOf(0) }

    /** How many pixels of the two have no room. */
    fun Density.lost() = max(0f, whole - room() * density)
    Row(
        Modifier.onSizeChanged { whole = it.width },
        horizontalArrangement = Arrangement.spacedBy(BADGE_GAP.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Line(
            song.name, style, Theme.title,
            Modifier.weight(1f, fill = false).fades {
                val width = size.width.coerceAtLeast(1f)
                val lost = lost()
                val end = (width - lost).coerceAtLeast(0f)
                val soft = min(BADGE_SOFT * density, min(lost, end))
                Brush.horizontalGradient((end - soft) / width to Color.Black, end / width to if (lost > 0f) Color.Transparent else Color.Black)
            },
        )
        Box(Modifier.graphicsLayer { translationX = -lost() }) { ExplicitBadge() }
    }
}

/** How much black is in the pill behind the current tab. In the light theme it is a quarter of that. */
private const val PRESSED = 0.42f

/** Darkens a [place] in the glass, given in dp, whose ends are round. */
private fun DrawScope.dent(place: Rect, dark: Boolean, strength: Float) = drawRoundRect(
    Color.Black.copy(alpha = if (dark) strength else strength / 4), place.topLeft * density, place.size * density, CornerRadius(place.height / 2 * density),
)

/**
 * The four places of the app, of which the open one is in the accent. A folded bar has taken them off the screen, and where
 * it floats the current one stays. A finger that slides along the row of a floating bar changes the tab.
 */
@Composable
private fun Tabs(layout: PlayerLayout, pose: () -> StagePose) {
    val shell = LocalApp.current.shell
    val view = LocalView.current
    if (shell.covered) return
    val dark = Theme.dark
    val floats = layout.look != BarLook.Docked
    val folded by remember { derivedStateOf { pose().bar.fold > 0.5f } }
    // A screen reader finds nothing under a group, so that one is no larger than the tabs and is gone once the song lies among them.
    val top = layout.bottomBar.icon(TabID.Home, selected = true).centre.y - BarGeometry.TABS / 2
    Box(
        Modifier.offset(y = top.dp).fillMaxWidth().height((layout.size.height - top).dp).drawBehind {
            val now = pose()
            if (now.pillLight > 0f) dent(now.pill.translate(0f, -top), dark, PRESSED * now.pillLight)
        }.then(if (folded) Modifier else Modifier.selectableGroup()),
    ) {
        for (tab in TabID.entries) key(tab) {
            // A tab that is gone must not take the touches of the song that has its place then.
            val there by remember { derivedStateOf { pose().tabs[tab.ordinal].light > 0f } }
            if (there) {
                val apart = layout.look == BarLook.Separate && tab == TabID.Search
                val slides = if (!floats || apart) Modifier else Modifier.pointerInput(layout) {
                    drags { way ->
                        if (!way.sideways || shell.motion.now(StageNumber.Fold) > 0.1f) return@drags null
                        val from = pose().tabs[tab.ordinal].centre.x
                        Drag({
                            val target = layout.bottomBar.tab(from + it.x)
                            if (target != shell.tab) {
                                Haptic.tick(view)
                                shell.tapped(target)
                            }
                        }, { _, _ -> })
                    }
                }
                TabMark(tab, shell.tab == tab, layout, top, slides, pose) { shell.tapped(tab, whole = apart) }
            }
        }
    }
}

/** One place in the bar, in a box that begins [top] down the screen: its icon, whose name a screen reader says and which stands under it where the tabs have a piece of their own. */
@Composable
private fun TabMark(tab: TabID, on: Boolean, layout: PlayerLayout, top: Float, modifier: Modifier, pose: () -> StagePose, tap: () -> Unit) {
    val view = LocalView.current
    val accent = playingPalette.accent
    val tint by animateColorAsState(if (on) accent else Theme.muted, tween(250), label = "tab-tint")
    val words = stringResource(tab.title)
    val captioned = layout.look == BarLook.Separate && tab != TabID.Search
    val open = layout.bottomBar
    val wide = open.search?.width?.takeIf { tab == TabID.Search } ?: open.step
    Box(
        Modifier
            .size(wide.dp, BarGeometry.TABS.dp)
            .graphicsLayer {
                val place = pose().tabs[tab.ordinal]
                translationX = place.centre.x * density - size.width / 2
                translationY = (place.centre.y - top) * density - size.height / 2
                scaleX = place.scale
                scaleY = place.scale
                alpha = place.light
            }
            .then(modifier)
            .selectable(on, remember { MutableInteractionSource() }, ripple(bounded = false, radius = 32.dp, color = Theme.tone).takeIf { !captioned }, role = Role.Tab) {
                Haptic.tick(view)
                tap()
            }
            .semantics { contentDescription = words },
        contentAlignment = Alignment.Center,
    ) {
        Icon(tab.icon, 24.dp, tint)
        if (captioned) {
            Text(
                words,
                Modifier.offset(y = BarGeometry.CAPTION.dp).graphicsLayer { alpha = pose().bar.captionLight }.clearAndSetSemantics {},
                color = tint, style = Type.labelSmall, maxLines = 1,
            )
        }
    }
}
