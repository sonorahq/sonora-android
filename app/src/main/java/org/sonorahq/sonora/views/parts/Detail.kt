package org.sonorahq.sonora.views.parts

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.Choices
import org.sonorahq.sonora.core.ItemKind
import org.sonorahq.sonora.core.Origin
import org.sonorahq.sonora.core.Track
import org.sonorahq.sonora.look.Ghosted
import org.sonorahq.sonora.look.Haptic
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Palette
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.pressable
import org.sonorahq.sonora.look.stretched
import org.sonorahq.sonora.model.Arranging
import org.sonorahq.sonora.model.Light
import org.sonorahq.sonora.model.PageRef
import org.sonorahq.sonora.model.PlaylistChange
import org.sonorahq.sonora.model.origin
import org.sonorahq.sonora.shell.Eaves
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.shell.LocalEaves
import org.sonorahq.sonora.shell.LocalPageSpace
import org.sonorahq.sonora.shell.PageCard
import org.sonorahq.sonora.shell.segment

/** Returns once the page is as good as at rest. Whatever is heavy to build waits for this. */
suspend fun PageCard?.rests() {
    if (this != null) rests()
}

/**
 * Holds back what was read for a page that a finger has or that is on its way out. While the page still opens there is
 * nothing to wait for, since only its head changes then and its list keeps its ghosts until it has [rememberArrived].
 */
suspend fun PageCard?.settles() {
    if (this != null && (near || leaving)) rests()
}

/** Whether the page around has opened, after which its list may take the place of the ghosts. */
@Composable
fun rememberArrived(): Boolean {
    val card = LocalCard.current
    var arrived by remember { mutableStateOf(card == null) }
    LaunchedEffect(card) {
        card.rests()
        arrived = true
    }
    return arrived
}

/** How far the light of a page's picture reaches down from the top of the screen. */
private val WashHeight = 486.dp

/**
 * The frame that an album, a playlist and an artist share: the picture with its light behind it, what the
 * page is and the round-ended buttons, and a header that folds out of them once they scroll away. The title
 * and the picture come from the link that opened the page, so they are there before anything has loaded.
 */
@Composable
fun DetailPage(
    page: PageRef,
    title: String,
    cover: String?,
    /** The cover the page was opened with, which stands in while a larger one loads. */
    opened: String?,
    tracks: List<Track>,
    origin: Origin,
    /** Whether the songs follow as numbered lines, which stand closer to the buttons than rows with covers do. */
    numbered: Boolean = false,
    /** The line under the title in the folded header. */
    under: String = "",
    /** Whether the page has a heart, which a playlist of one's own goes without. A download or the radio has its place there. */
    hearts: Boolean = true,
    /** The orders and filters of the page's songs, which its menu offers. */
    arrange: Pair<Arranging, Choices>? = null,
    /** Whether everything is in and there is nothing to play, which dims the buttons. */
    hollow: Boolean = false,
    /** Whether the page is still on its way, so a name nobody knows yet is drawn as a ghost. */
    waits: Boolean = false,
    /** The song the page is about, which its buttons play alone. */
    song: Track? = null,
    /** The wide picture at the top of an account's page. */
    banner: String? = null,
    /** What stands in the place of the buttons that play the page, for one that is no list of songs. */
    buttons: (@Composable (Palette) -> Unit)? = null,
    /** Whether Play comes into the bar as the large one leaves. */
    plays: Boolean = true,
    /** What its dots open. */
    menu: PageMenu = PageMenu.Usual,
    byline: @Composable () -> Unit,
    /** It gets the colours of the page's picture. */
    content: LazyListScope.(Palette) -> Unit,
) {
    val app = LocalApp.current
    val card = LocalCard.current
    val state = rememberPageState()
    val large = remember(cover) { cover?.let { app.core.coverLarge(page.provider, it) } }
    var light by remember { mutableStateOf(app.images.lit(opened)) }

    /** Whether the page has come to rest once, after which it takes its large cover and its light. */
    var rested by remember { mutableStateOf(card == null) }
    LaunchedEffect(cover) {
        if (light == null) light = app.images.light(opened)
        card.rests()
        rested = true
        // The large cover is the same picture as a rule, and then the page keeps its light.
        if (light == null || opened == null) app.images.light(large)?.let { light = it }
    }
    val change = app.library.change
    LaunchedEffect(change) {
        if (change?.kind == PlaylistChange.Kind.Deleted && page.kind == ItemKind.PLAYLIST && change.id == page.id && change.provider == page.provider) card?.close()
    }
    val palette = app.looks.worn(light?.palette ?: Palette.Neutral).on(Theme.dark)
    val eaves = remember { Eaves() }
    // The songs of an album share its cover.
    val shared = palette.accent.takeIf { light != null && page.kind == ItemKind.ALBUM }
    val side = if (page.kind == ItemKind.ARTIST) 176.dp else 244.dp
    val top = pageTop()
    Box(Modifier.fillMaxSize().background(Theme.background)) {
        Wash(light) { state.offset }
        if (banner != null) Banner(banner) { state.offset }
        CompositionLocalProvider(LocalPageAccent provides shared, LocalEaves provides eaves) {
            LazyColumn(
                Modifier.fillMaxSize().foldsBar(state),
                state = state,
                contentPadding = PaddingValues(top = top, bottom = pageEnd()),
            ) {
                item(key = "hero") {
                    Hero(
                        page, title, if (rested) large else opened, opened ?: cover, side, numbered, palette, tracks, origin,
                        hearts, hollow, waits, song, buttons, byline,
                    )
                }
                content(palette)
            }
        }
        val density = LocalDensity.current.density
        val folds = side.value + 12
        val folded = remember(density, folds) { { segment(state.offset / density, folds - 34, folds + 22) } }
        // Play comes into the bar only once the large one has gone under it.
        val passed = remember(density) {
            {
                val head = state.layoutInfo.visibleItemsInfo.firstOrNull()?.takeIf { it.index == 0 }?.size
                if (head == null) (if (state.firstVisibleItemIndex > 0) 1f else 0f) else segment((state.offset - head) / density, -76f, -44f)
            }
        }
        CompositionLocalProvider(LocalEaves provides eaves) {
            Header(title, under, page, tracks, origin, palette, arrange, song, plays, menu, folded, passed)
        }
    }
}

/** The light of a page's picture, spilled over its top and gone where the list begins. */
@Composable
private fun Wash(light: Light?, offset: () -> Float) {
    // Light that is there from the first frame just stands there.
    val shows = remember { Animatable(if (light == null) 0f else 1f) }
    LaunchedEffect(light != null) { if (light != null) shows.animateTo(1f, tween(300)) }
    val glow = light?.glow ?: return
    val ground = Theme.background
    // The light is dim enough for white words, so a light page lets less of it through.
    val strength = if (Theme.dark) 0.78f else 0.5f
    val height = with(LocalDensity.current) { WashHeight.toPx() }
    val whole = remember { FloatArray(2) }
    Canvas(
        Modifier.fillMaxWidth().height(WashHeight).stretched(1, whole) {
            translationY = -offset()
            alpha = if (offset() < height) shows.value else 0f
        },
    ) {
        val (width, tall) = whole
        val full = max(width + 4, tall)
        // The picture ends a little before the shade over it, or its edge shows as a line while the page is drawn smaller.
        clipRect(bottom = tall - 2) {
            translate((width - full) / 2, (tall - full) / 2) {
                scale(full / glow.width, Offset.Zero) { drawImage(glow, filterQuality = FilterQuality.High) }
            }
        }
        drawRect(
            Brush.verticalGradient(
                *Array(13) { step ->
                    val at = step / 12f
                    at to ground.copy(alpha = 1 - strength * (1 - segment(at, 0.08f, 1f)))
                },
                endY = tall,
            ),
        )
    }
}

/** How far apart the parts of a page's head stand: over its title, over its buttons and under them. */
private class Gaps(val title: Dp, val buttons: Dp, val end: Dp)

/** The head of a page: its picture, its name, whose it is and the buttons that play it. [stand] shows until [cover] is here. */
@Composable
private fun Hero(
    page: PageRef,
    title: String,
    cover: String?,
    stand: String?,
    side: Dp,
    numbered: Boolean,
    palette: Palette,
    tracks: List<Track>,
    origin: Origin,
    hearts: Boolean,
    hollow: Boolean,
    waits: Boolean,
    song: Track?,
    buttons: (@Composable (Palette) -> Unit)?,
    byline: @Composable () -> Unit,
) {
    val app = LocalApp.current
    val card = LocalCard.current
    val space = LocalPageSpace.current
    val artist = page.kind == ItemKind.ARTIST
    val gaps = when {
        artist -> Gaps(16.dp, 16.dp, 32.dp)
        numbered -> Gaps(18.dp, 17.dp, 10.dp)
        else -> Gaps(22.dp, 22.dp, 25.dp)
    }
    val shape = if (artist) CircleShape else Radius.hero
    val icon = when (page.kind) {
        ItemKind.ARTIST -> R.drawable.ic_user_round
        ItemKind.PLAYLIST -> R.drawable.ic_list_music
        else -> R.drawable.ic_music
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Cover(
            cover ?: stand,
            Modifier.size(side).onGloballyPositioned { card?.hero = space?.frame(it) }.shadow(24.dp, shape, ambientColor = Color.Black, spotColor = Color.Black),
            stand = stand, shape = shape, icon = icon,
        )
        val style = if (artist) Type.headlineMedium else Type.headlineSmall
        Ghosted(waits && title.isEmpty(), style, 190.dp, Modifier.padding(top = gaps.title).padding(horizontal = 24.dp)) {
            Text(title.ifEmpty { " " }, Modifier.semantics { heading() }, style = style, color = Theme.title, textAlign = TextAlign.Center)
        }
        byline()
        Row(
            Modifier.padding(top = gaps.buttons, bottom = gaps.end),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (buttons != null) return@Row buttons(palette)
            val dim = Modifier.alpha(if (hollow) 0.4f else 1f)
            ShuffleButton(tracks, origin, dim)
            PlayCapsule(tracks, origin, palette, dim)
            if (hearts && app.library.likes && page.provider == app.library.slug) SaveButton(page, palette) else OtherButton(page, palette, hollow)
        }
    }
}

/** The height of the buttons that play a page. */
internal val Tall = 48.dp

/** The heart of a page, which fills in the page's accent. */
@Composable
private fun SaveButton(page: PageRef, palette: Palette) {
    val library = LocalApp.current.library
    val view = LocalView.current
    val on = library.isSaved(page.kind, page.id, page.provider)
    val words = stringResource(if (on) R.string.menu_remove_from_library else R.string.menu_add_to_library)
    FilledTonalIconButton(
        {
            Haptic.tap(view)
            library.toggleSaved(page)
        },
        Modifier.size(Tall).semantics { contentDescription = words }, colors = quietButton(),
    ) { Icon(if (on) R.drawable.ic_heart_filled else R.drawable.ic_heart, 20.dp, if (on) palette.accent else Theme.title) }
}

@Composable
internal fun quietButton() = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Theme.fill, disabledContainerColor = Theme.fill)

/** The tonal button beside the filled one, which plays the songs in any order. */
@Composable
fun ShuffleButton(tracks: List<Track>, origin: Origin, modifier: Modifier = Modifier, listed: Boolean = false) {
    val player = LocalApp.current.player
    val view = LocalView.current
    val words = stringResource(R.string.player_shuffle)
    FilledTonalIconButton(
        {
            Haptic.tap(view)
            player.playAll(tracks, origin, shuffled = true, listed = listed)
        },
        modifier.size(Tall).semantics { contentDescription = words }, enabled = tracks.any(Track::playable), colors = quietButton(),
    ) { Icon(R.drawable.ic_shuffle, 20.dp, Theme.title) }
}

/** The one filled button of a page. With [song] it plays that one alone. */
@Composable
fun PlayCapsule(
    tracks: List<Track>,
    origin: Origin,
    palette: Palette,
    modifier: Modifier = Modifier,
    listed: Boolean = false,
    song: Track? = null,
) {
    val player = LocalApp.current.player
    val view = LocalView.current
    val pauses = (if (song == null) player.plays(tracks, origin, listed) else player.plays(song)) && player.wantsPlay
    val accent by animateColorAsState(palette.accent, tween(300), label = "play-accent")
    val ink by animateColorAsState(palette.ink, tween(300), label = "play-ink")
    Button(
        {
            Haptic.tap(view)
            if (song == null) player.tap(tracks, origin, listed) else player.tap(song, listOf(song))
        },
        modifier.height(Tall).widthIn(min = 136.dp), enabled = tracks.any(Track::playable),
        colors = ButtonDefaults.buttonColors(accent, ink, accent, ink),
    ) {
        PlayMark(origin, pauses, 20.dp, ink)
        Text(stringResource(if (pauses) R.string.play_pause else R.string.common_play), Modifier.padding(start = 8.dp), style = Type.titleMedium)
    }
}

/** Play or pause, or a ring that turns while the songs of [origin] are read. */
@Composable
private fun PlayMark(origin: Origin, pauses: Boolean, size: Dp, ink: Color) {
    if (LocalApp.current.player.opening == origin) {
        CircularProgressIndicator(Modifier.size(size), color = ink, strokeWidth = 2.dp)
    } else {
        Icon(if (pauses) R.drawable.ic_pause_filled else R.drawable.ic_play_filled, size, ink)
    }
}

/**
 * The app bar over a page, clear while the page's head is in sight. As that scrolls away the title and Play come in
 * and the page sinks into its own colour behind them. [folded] tells how far the title is and [passed] how far Play.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Header(
    title: String,
    under: String,
    page: PageRef,
    tracks: List<Track>,
    origin: Origin,
    palette: Palette,
    arrange: Pair<Arranging, Choices>?,
    song: Track?,
    plays: Boolean,
    menus: PageMenu,
    folded: () -> Float,
    passed: () -> Float,
) {
    val app = LocalApp.current
    val card = LocalCard.current
    val view = LocalView.current
    var menu by remember { mutableStateOf(false) }
    val solid by remember(folded) { derivedStateOf { folded() > 0.5f } }
    Scrim(WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 80.dp, 0.8f, folded)
    TopAppBar(
        title = {
            Column(
                Modifier.graphicsLayer {
                    alpha = folded()
                    translationY = (1 - folded()) * 12.dp.toPx()
                }.then(if (solid) Modifier else Modifier.clearAndSetSemantics {}),
            ) {
                Line(title, if (under.isEmpty()) Type.titleLarge else Type.titleMedium, Theme.title)
                if (under.isNotEmpty()) Line(under, Type.bodySmall, Theme.muted)
            }
        },
        navigationIcon = { BackButton { card?.close() } },
        actions = {
            val shows by remember(passed) { derivedStateOf { passed() > 0f } }
            if (plays && shows) {
                val pauses = (if (song == null) app.player.plays(origin) else app.player.plays(song)) && app.player.wantsPlay
                val words = stringResource(if (pauses) R.string.play_pause else R.string.common_play)
                FilledIconButton(
                    {
                        Haptic.tap(view)
                        if (song == null) app.player.tap(tracks, origin) else app.player.tap(song, listOf(song))
                    },
                    Modifier.graphicsLayer {
                        alpha = passed()
                        scaleX = 0.6f + 0.4f * passed()
                        scaleY = scaleX
                    }.semantics { contentDescription = words },
                    enabled = tracks.any(Track::playable),
                    colors = IconButtonDefaults.filledIconButtonColors(palette.accent, palette.ink, palette.accent, palette.ink),
                ) { PlayMark(origin, pauses, 20.dp, palette.ink) }
            }
            val filtered = arrange?.first?.filters == true
            if (menus != PageMenu.None) RoundButton(
                R.drawable.ic_ellipsis_vertical, stringResource(R.string.common_more),
                fill = if (filtered) palette.accent else Color.Transparent, tint = if (filtered) palette.ink else Theme.title,
            ) { menu = true }
        },
        colors = barColours(Color.Transparent),
    )
    if (menus is PageMenu.Own) menus.sheet(menu) { menu = false } else PageMenu(menu, { menu = false }, page, title, arrange)
}

/** What the dots of a page open. */
sealed interface PageMenu {
    /** The actions of an album, a playlist or an artist. */
    data object Usual : PageMenu

    /** Nothing, so there are no dots. */
    data object None : PageMenu

    /** A [sheet] of the page's own. It is told whether it is open and what closes it. */
    class Own(val sheet: @Composable (Boolean, () -> Unit) -> Unit) : PageMenu
}

/** The actions of a page, with the orders and filters of its songs behind one entry. */
@Composable
private fun PageMenu(open: Boolean, onClose: () -> Unit, page: PageRef, title: String, arrange: Pair<Arranging, Choices>?) {
    var sorts by remember { mutableStateOf(false) }
    PageSheet(page.copy(name = title), open, onClose) {
        if (arrange != null) {
            Action(R.drawable.ic_arrow_up_down, stringResource(R.string.sort_and_filter)) { sorts = true }
            ActionLine()
        }
        PageActions(page)
    }
    if (sorts && arrange != null) ArrangeSheet(arrange.first, arrange.second) { sorts = false }
}

/** A quiet button in the middle of the page, under a list with more behind it. */
@Composable
fun MoreButton(title: String, modifier: Modifier = Modifier, action: () -> Unit) =
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { FilledTonalButton(action) { Text(title) } }

/** Says at the end of a list that the rest of it did not come, with a way to ask again. */
@Composable
fun Broken(retry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Text(stringResource(R.string.trouble_not_loaded), style = Type.bodyMedium, color = Theme.muted)
        MoreButton(stringResource(R.string.trouble_retry), action = retry)
    }
}

/** A few words of which one is chosen, as chips in a row that scrolls where it is too long. */
@Composable
fun Segments(items: List<String>, selected: Int, modifier: Modifier = Modifier, pick: (Int) -> Unit) {
    val view = LocalView.current
    Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Theme.gutter), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEachIndexed { index, item ->
            Chip(item, index == selected) {
                if (index == selected) return@Chip
                Haptic.tick(view)
                pick(index)
            }
        }
    }
}

/** A few lines of text until it is tapped, and then all of it. */
@Composable
fun Unfolding(text: String, modifier: Modifier = Modifier) {
    var whole by remember { mutableStateOf(false) }
    Text(
        text, modifier.pressable(1f) { whole = !whole },
        style = Type.bodyMedium, color = Theme.muted, maxLines = if (whole) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
    )
}
