package org.sonorahq.sonora.views.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Lyrics
import org.sonorahq.sonora.core.LyricsAnswer
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.Waiting
import org.sonorahq.sonora.look.fades
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.model.key
import org.sonorahq.sonora.model.share
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.PlayerLayout
import org.sonorahq.sonora.shell.PlayerMode
import org.sonorahq.sonora.shell.Shell
import org.sonorahq.sonora.shell.StagePose
import org.sonorahq.sonora.shell.mix
import org.sonorahq.sonora.views.parts.Action
import org.sonorahq.sonora.views.parts.ActionMenu
import org.sonorahq.sonora.views.parts.FailureNotice
import org.sonorahq.sonora.views.parts.Pick

/** What the lyrics pane has to show. */
sealed interface LyricsPage {
    /** Whether there is a text to read. */
    val reads: Boolean get() = false

    data object Waiting : LyricsPage
    data class Failed(val load: Load.Failed) : LyricsPage
    data object Missing : LyricsPage
    data object Instrumental : LyricsPage

    data class Timed(val model: SheetModel) : LyricsPage {
        override val reads get() = true
    }

    data class Plain(val model: PlainModel) : LyricsPage {
        override val reads get() = true
    }
}

/** Tells one sheet from the next, whether the song or the source changed. */
private data class Sheet(val track: String?, val lyrics: Lyrics)

/**
 * Looks up the lyrics of the playing song and has them set in rows, so that they are finished before anyone opens them. What the
 * pane shows stays as it is while the player moves.
 */
@Composable
fun rememberLyrics(layout: PlayerLayout): State<LyricsPage> {
    val app = LocalApp.current
    val player = app.player
    val shell = app.shell
    val context = LocalContext.current
    val density = LocalDensity.current
    val shown = remember { mutableStateOf<LyricsPage>(LyricsPage.Waiting) }
    val travels by remember(shell) { derivedStateOf { shell.present && !shell.covered } }

    val wanted = shell.mode == PlayerMode.Lyrics || shell.present && !travels
    LaunchedEffect(player.track?.key, player.lyrics == null, wanted) { if (wanted) player.needLyrics() }

    val sheet = player.sheet?.let { Sheet(player.track?.key, it) }
    val room = layout.page.width - 2 * PlayerLayout.MARGIN
    val fit = LyricsFit((room * density.density).toInt(), player.look.share, density.density, density.fontScale)
    var made by remember { mutableStateOf<Pair<Sheet, LyricsPage>?>(null) }
    val stand by rememberUpdatedState(layout.pane.height.toDouble())
    LaunchedEffect(sheet, fit) {
        if (sheet == null) return@LaunchedEffect
        val old = made?.takeIf { it.first == sheet }?.second
        // Cutting a song into its timed letters and setting them takes too long for the main thread.
        withContext(Dispatchers.Default) {
            val faces = LyricsFaces(context, fit.density, fit.fontScale)
            if (sheet.lyrics.synced) {
                val verses = (old as? LyricsPage.Timed)?.model?.verses ?: Verses(sheet.lyrics)
                verses to SheetText(verses, faces, fit)
            } else {
                null to PlainText(sheet.lyrics, faces, fit)
            }
        }.let { (verses, text) ->
            when {
                old is LyricsPage.Timed && text is SheetText -> old.model.fit(stand, text)
                old is LyricsPage.Plain && text is PlainText -> old.model.text = text
                verses != null && text is SheetText -> made = sheet to LyricsPage.Timed(SheetModel(verses, sheet.track, text))
                text is PlainText -> made = sheet to LyricsPage.Plain(PlainModel(sheet.lyrics, sheet.track, text))
            }
        }
    }

    val page = when (val load = player.lyrics) {
        null, Load.Loading -> LyricsPage.Waiting
        is Load.Failed -> LyricsPage.Failed(load)
        is Load.Loaded -> when (load.value) {
            LyricsAnswer.Missing -> LyricsPage.Missing
            LyricsAnswer.Instrumental -> LyricsPage.Instrumental
            // Another source for the same song takes over once it is ready.
            is LyricsAnswer.Found -> made?.let { (one, page) -> if (one == sheet) page else if (one.track == sheet?.track) null else LyricsPage.Waiting } ?: shown.value.takeIf { made?.first?.track == sheet?.track } ?: LyricsPage.Waiting
        }
    }
    LaunchedEffect(page, travels) { if (!travels) shown.value = page }

    LaunchedEffect(player.wantsPlay) { if (!player.wantsPlay) shell.step(aside = false) }
    // A song without lyrics brings the controls back, since nothing is left to read in their place. The next song's lyrics are on
    // their way for a moment, which is no reason to come back.
    val empty = page != LyricsPage.Waiting && !page.reads
    LaunchedEffect(empty) { if (empty) shell.step(aside = false) }
    return shown
}

/**
 * The lyrics of the playing song from [rememberLyrics]. Timed lines follow the music, the sung one sharp and large and the rest
 * out of focus, and a tap on a line jumps there. Plain lyrics just scroll. The pane goes on behind the controls to the end of the
 * page.
 */
@Composable
fun LyricsPane(page: LyricsPage, layout: PlayerLayout, pose: () -> StagePose) {
    val app = LocalApp.current
    val player = app.player
    val shell = app.shell
    val waits = page.reads && shell.reading && shell.covered && !shell.pressed && !shell.aside && player.wantsPlay
    // The controls go once nobody has touched the screen for a while and the song plays on.
    LaunchedEffect(waits, shell.touches) {
        if (!waits) return@LaunchedEffect
        do delay(4_500) while (app.sheet != null)
        shell.step(aside = true)
    }
    val stand = layout.pane.height
    Box(
        Modifier
            .fillMaxSize()
            .fades {
                val whole = layout.page.height * density
                val fade = pose().fade.map { (it * whole / size.height).coerceIn(0f, 1f) }
                Brush.verticalGradient(fade[0] to Color.Transparent, fade[1] to Color.Black, max(fade[1], fade[2]) to Color.Black, max(fade[1], fade[3]) to Color.Transparent)
            },
    ) {
        Crossfade(page, animationSpec = tween(250, easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)), label = "lyrics") { shown ->
            val centred = Modifier.fillMaxWidth().height(stand.dp)
            when (shown) {
                LyricsPage.Waiting -> {
                    // Lyrics that are kept come a moment later, with no need to show a wait.
                    var late by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        delay(200)
                        late = true
                    }
                    val light by animateFloatAsState(if (late) 1f else 0f, tween(250), label = "lyrics-wait")
                    Box(centred.graphicsLayer { alpha = light }, Alignment.Center) { Waiting() }
                }
                is LyricsPage.Failed -> Box(centred, Alignment.Center) { FailureNotice(shown.load, fallback = R.string.lyrics_failed, retry = player::needLyrics) }
                LyricsPage.Missing -> Box(centred, Alignment.Center) { Notice(R.drawable.ic_mic_vocal, stringResource(R.string.lyrics_missing)) }
                LyricsPage.Instrumental -> Box(centred, Alignment.Center) { Notice(R.drawable.ic_music, stringResource(R.string.lyrics_instrumental)) }
                is LyricsPage.Timed -> TimedLyrics(shown.model, layout)
                is LyricsPage.Plain -> PlainLyrics(shown.model, layout)
            }
        }
    }
}

/** Tells from the way lyrics are scrolled whether the controls should be there. Places are in dp. */
private class LyricsReader(private val shell: Shell) {
    /** The furthest place since the controls last came or went. */
    private var far = 0.0

    /** A finger takes hold of the text, which may have coasted on since it was let go. */
    fun begins(at: Double) {
        far = at
    }

    /** A little on through the text sends the controls away and a clear pull back brings them again. */
    fun reaches(place: Double, playing: Boolean) {
        if (shell.aside) {
            far = max(far, place)
            if (place >= far - 50) return
            shell.step(aside = false)
        } else {
            far = min(far, place)
            if (!playing || place <= far + 10) return
            shell.step(aside = true)
        }
        far = place
    }
}

/**
 * The part of the pane that answers a finger, which ends where the controls begin. [content] may be drawn past it. [place] and
 * [span] tell in dp how far the text is scrolled and how far it can be, [scrolled] takes it on and answers how far it went, and
 * [rested] is called once nobody holds it and it does not coast any more.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Readable(
    layout: PlayerLayout, place: () -> Double, span: () -> Double, scrolled: (Double) -> Double, rested: () -> Unit, content: @Composable BoxScope.() -> Unit,
) {
    val app = LocalApp.current
    val shell = app.shell
    val density = LocalDensity.current.density
    val reader = remember(shell) { LyricsReader(shell) }
    val state = rememberScrollableState { delta ->
        val gone = scrolled(-delta / density.toDouble())
        reader.reaches(place(), app.player.wantsPlay)
        (-gone * density).toFloat()
    }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collectLatest { moves -> if (moves) reader.begins(place()) else rested() }
    }
    val give = rememberOverscrollEffect()
    Box(
        Modifier
            .fillMaxWidth()
            .height((if (shell.aside) layout.page.height else layout.pane.height).dp)
            .semantics {
                verticalScrollAxisRange = ScrollAxisRange({ place().toFloat() }, { span().toFloat() })
                scrollBy { _, y ->
                    val gone = scrolled(y / density.toDouble())
                    rested()
                    gone != 0.0
                }
            }
            .overscroll(give)
            .scrollable(state, Orientation.Vertical, give)
            .pointerInput(shell) { detectTapGestures { shell.step(aside = false) } },
    ) {
        content()
        // The end of the screen, where the controls are looked for once they are gone. A tap brings them back.
        if (shell.aside) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(FOOT.dp).pointerInput(shell) { detectTapGestures { shell.step(aside = false) } })
    }
}

private const val FOOT = 72f

/** The sheet of timed lines. Under a finger it is a list like any other, and with the song [SheetModel] decides where everything is. */
@Composable
private fun BoxScope.TimedLyrics(model: SheetModel, layout: PlayerLayout) {
    val app = LocalApp.current
    val player = app.player
    val shell = app.shell
    val stand = layout.pane.height.toDouble()
    val owner = LocalLifecycleOwner.current
    DisposableEffect(model, stand, model.text) {
        model.fit(stand, model.text)
        model.wake(player)
        onDispose { }
    }
    LaunchedEffect(model, owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.follow(player) } }
    LaunchedEffect(model, shell.aside, layout) {
        model.reaches((if (shell.aside) layout.page.height else layout.pane.height).toDouble())
        delay(400)
        model.closes()
    }
    Readable(layout, { model.scroll }, { model.span }, model::scrolled, model::release) {
        for (index in model.near) key(index) { SheetLine(model, index) }
        Crossfade(model.rest, animationSpec = tween(150, easing = EaseOut), label = "rest") { rest ->
            Box(Modifier.fillMaxSize()) { if (rest != null) RestDots(model, rest) }
        }
        if (model.ends) {
            val spot = model.credits
            Box(
                Modifier
                    .graphicsLayer {
                        translationY = spot.y * density
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .then(if (spot.inside) Modifier else Modifier.clearAndSetSemantics { }),
            ) { Credits(model.verses.lyrics, model.verses.mirrored) }
        }
    }
    LyricsBar(model.extent, model.browsing, layout)
}

/** Lyrics without times. They scroll with the song by themselves where the listener wants that and does not explore the screen by touch. */
@Composable
private fun BoxScope.PlainLyrics(model: PlainModel, layout: PlayerLayout) {
    val app = LocalApp.current
    val player = app.player
    val density = LocalDensity.current.density.toDouble()
    val owner = LocalLifecycleOwner.current
    val wanted = player.look.scrollPlain && !app.shell.steady
    DisposableEffect(model, model.span > 0) {
        model.wake(player, wanted)
        onDispose { }
    }
    if (wanted) LaunchedEffect(model, owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { model.follow(player) } }
    var scrolling by remember { mutableStateOf(false) }
    Readable(
        layout, { model.offset / density }, { model.span / density },
        scrolled = {
            scrolling = true
            model.scrolled(it * density) / density
        },
        rested = {
            scrolling = false
            model.release()
        },
    ) {
        PlainSheet(model, layout.pane.height.toDouble()) { Box(Modifier.padding(top = 16.dp)) { Credits(model.lyrics, model.text.mirrored) } }
    }
    LyricsBar(model.extent, scrolling, layout)
}

/** The small scroll bar of the lyrics, which shows while the listener scrolls them and not while the song does. */
@Composable
private fun BoxScope.LyricsBar(extent: LyricsExtent, shown: Boolean, layout: PlayerLayout) {
    val shell = LocalApp.current.shell
    val light by animateFloatAsState(if (shown) 1f else 0f, if (shown) tween(150) else tween(350, 500), label = "lyrics-bar")
    val open by animateFloatAsState(if (shell.aside) 1f else 0f, tween(300), label = "lyrics-bar-room")
    // It keeps to where the page does not fade out.
    val top = layout.pane.height * 0.06f

    fun room() = mix(layout.pane.height * 0.84f, layout.page.height - layout.pane.height * 0.3f, open) - top
    fun tall() = min(room(), max(24f, room() * extent.seen))
    val seen by remember { derivedStateOf { light > 0f && extent.seen < 1f } }
    if (seen) Box(
        Modifier
            .align(Alignment.TopEnd)
            .graphicsLayer {
                alpha = light
                translationY = (top + (room() - tall()) * extent.along) * density
            }
            .padding(end = 4.dp)
            .width(2.dp)
            .height(tall().dp)
            .background(Color.White.copy(alpha = 0.4f), CircleShape),
    )
}

/** How far above and below the name of the source a finger still finds it, in dp. */
private const val TOUCH = 8f

/** Where the lyrics come from, under the last line. A tap offers the other sources and the pages this one asks to be credited with. */
@Composable
private fun Credits(lyrics: Lyrics, trailing: Boolean) {
    val app = LocalApp.current
    val player = app.player
    val all = player.sheets
    var menu by remember { mutableStateOf(false) }
    val tint = Color.White.copy(alpha = 0.5f)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = PlayerLayout.MARGIN.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = if (trailing) Alignment.End else Alignment.Start,
    ) {
        if (lyrics.writers.isNotEmpty()) Text(stringResource(R.string.lyrics_writers, lyrics.writers.joinToString(", ")), style = Type.bodySmall, color = tint)
        val opens = all.size > 1 || lyrics.link != null
        Box(
            // The room for a finger around the text takes none from the page.
            Modifier.layout { row, room ->
                val placed = row.measure(room)
                val spare = TOUCH.dp.roundToPx()
                layout(placed.width, placed.height - 2 * spare) { placed.place(0, -spare) }
            },
        ) {
            Row(Modifier.pressable(0.98f, enabled = opens) { menu = true }.padding(vertical = TOUCH.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.lyrics_source, lyrics.source), style = Type.bodySmall, color = tint)
                if (opens) Icon(R.drawable.ic_chevrons_up_down, 11.dp, tint, Modifier.padding(start = 4.dp))
            }
            ActionMenu(menu, { menu = false }) {
                if (all.size > 1) for (one in all) Pick(one.source, one.source == lyrics.source) { player.pickLyrics(one.source) }
                lyrics.link?.let { link -> Action(R.drawable.ic_square_arrow_out_up_right, stringResource(R.string.common_open_named, lyrics.source)) { app.visit(link) } }
                lyrics.submitter?.let { by -> Action(R.drawable.ic_user_round, stringResource(R.string.lyrics_submitter, by.name)) { app.visit(by.page) } }
            }
        }
    }
}
