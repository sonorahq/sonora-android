package org.sonorahq.sonora.views.parts

import androidx.annotation.StringRes
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.sonorahq.sonora.R
import org.sonorahq.sonora.look.FILL
import org.sonorahq.sonora.look.Ghosts
import org.sonorahq.sonora.look.Icon
import org.sonorahq.sonora.look.Notice
import org.sonorahq.sonora.look.NoticeDrop
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.TapBox
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.model.AppSheet
import org.sonorahq.sonora.model.Load
import org.sonorahq.sonora.shell.BarGeometry
import org.sonorahq.sonora.shell.Eaves
import org.sonorahq.sonora.shell.LocalApp
import org.sonorahq.sonora.shell.LocalCard
import org.sonorahq.sonora.shell.LocalEaves
import org.sonorahq.sonora.shell.LocalStack
import org.sonorahq.sonora.shell.Shell
import org.sonorahq.sonora.shell.TabID
import org.sonorahq.sonora.shell.playingPalette
import org.sonorahq.sonora.shell.segment

/** The room at the end of every page for the bar that lies over it, and for what the system's navigation takes under that. */
@Composable
fun pageEnd(): Dp {
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().value
    return 16.dp - BarGeometry(Size.Zero, 0f, 1f, bottom, LocalApp.current.looks.bar).top.dp
}

/** The space between the status bar and a page's title or buttons. */
val Headroom = 8.dp

/** What the status bar takes off the top of a page, with the space under it. */
@Composable
fun pageTop(): Dp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + Headroom

/** How far a list is scrolled from its top, in pixels, or a number past any header once its first item is gone. */
val LazyListState.offset: Float get() = if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset.toFloat() else 100_000f

/** Where the list of the page around is. A page that is closed goes back to its top, since every page begins there. */
@Composable
fun rememberPageState(): LazyListState {
    val state = rememberLazyListState()
    val shut = LocalCard.current?.shut == true
    LaunchedEffect(shut) { if (shut) state.scrollToItem(0) }
    return state
}

/** Says whether the page around is worth keeping once it is closed, which one that did not load is not. */
@Composable
fun Keeps(fine: Boolean) {
    val card = LocalCard.current ?: return
    SideEffect { card.keeps = fine }
}

/** Folds the bar as the page scrolls, and scrolls the first page of a tab to its top when the tab is tapped again. */
fun Modifier.foldsBar(state: LazyListState, root: Boolean = false): Modifier = composed {
    val shell = LocalApp.current.shell
    val density = LocalDensity.current.density
    val tab = LocalStack.current?.tab
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { if (!it) shell.rested() }
    }
    if (root) {
        val ascents = shell.ascents[tab] ?: 0
        var seen by remember { mutableStateOf(ascents) }
        LaunchedEffect(ascents) {
            if (ascents != seen) state.animateScrollToItem(0)
            seen = ascents
        }
    }
    val follow = remember(state) { BarFollower(shell, state, density) }
    nestedScroll(follow)
}

/** Tells the bar how far a list has moved under a finger or by itself. */
private class BarFollower(private val shell: Shell, private val state: LazyListState, private val density: Float) : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f) shell.scrolled(state.offset / density, -consumed.y / density, source == NestedScrollSource.UserInput)
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        shell.lifted()
        return Velocity.Zero
    }
}

/** The first page of a tab: its name in an app bar that stays, with the account at its end, over whatever the tab has. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabPage(
    title: String,
    refresh: (suspend () -> Unit)? = null,
    /** A button beside the account. */
    tool: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) = TabFrame(
    refresh,
    bar = {
        TopAppBar(
            title = { Text(title, Modifier.semantics { heading() }.fadesOut(title), style = Type.headlineMedium.oneLine, maxLines = 1, softWrap = false) },
            actions = {
                tool()
                AccountButton(Modifier.padding(end = 4.dp))
            },
            colors = barColours(),
        )
    },
    content = content,
)

/** A list under a [bar] that stays, as the first page of every tab is built. */
@Composable
fun TabFrame(refresh: (suspend () -> Unit)? = null, way: BackWay? = null, bar: @Composable () -> Unit, content: LazyListScope.() -> Unit) {
    val state = rememberLazyListState()
    Column(Modifier.fillMaxSize().background(Theme.background)) {
        bar()
        Refreshing(refresh) {
            CompositionLocalProvider(LocalEaves provides remember { Eaves() }) {
                LazyColumn(
                    Modifier.fillMaxSize().graphicsLayer { way?.pale(this) }.imePadding().foldsBar(state, root = true),
                    state = state,
                    contentPadding = PaddingValues(top = 8.dp, bottom = pageEnd()),
                    content = content,
                )
                UnderBar(state)
            }
        }
    }
}

/** The picture of the account on show. A tap opens the accounts and a long one the quick ways between them. */
@Composable
fun AccountButton(modifier: Modifier = Modifier) {
    val app = LocalApp.current
    var menu by remember { mutableStateOf(false) }
    TapBox(stringResource(R.string.settings_provider_accounts), DpSize(48.dp, 48.dp), modifier, onLongClick = { menu = true }, onClick = { app.sheet = AppSheet.Accounts }) {
        Badge(app.active?.name.orEmpty(), app.active?.avatar, 32.dp)
        ActionMenu(menu, { menu = false }) { AccountActions() }
    }
}

/** An app bar in the page's own colour, scrolled or not. [UnderBar] parts it from the list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun barColours(container: Color = Theme.background): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = container, scrolledContainerColor = container, navigationIconContentColor = Theme.title,
    titleContentColor = Theme.title, actionIconContentColor = Theme.title,
)

/** Lets a list fade out under the app bar over it once it has scrolled. */
@Composable
private fun UnderBar(state: LazyListState) {
    val density = LocalDensity.current.density
    Scrim(16.dp, 0f) { segment(state.offset / density, 0f, 16f) }
}

/** Lets a page be pulled down to be read again, where there is something to [run] for that. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Refreshing(run: (suspend () -> Unit)?, content: @Composable () -> Unit) {
    if (run == null) return Box { content() }
    val scope = rememberCoroutineScope()
    val state = rememberPullToRefreshState()
    var busy by remember { mutableStateOf(false) }
    PullToRefreshBox(
        isRefreshing = busy,
        onRefresh = {
            busy = true
            scope.launch {
                try {
                    run()
                } finally {
                    busy = false
                }
            }
        },
        state = state,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state, busy, Modifier.align(Alignment.TopCenter), containerColor = Theme.slab, color = playingPalette.accent,
            )
        },
    ) { content() }
}

/**
 * The page's own colour over its top, which fades out at its lower end, from [solid] of its height on. The covers of the
 * page learn of it by [LocalEaves].
 */
@Composable
fun Scrim(height: Dp, solid: Float, light: () -> Float) {
    val ground = Theme.background
    val eaves = LocalEaves.current
    SideEffect {
        eaves?.solid = solid
        eaves?.light = light
    }
    Box(
        Modifier.fillMaxWidth().height(height).onPlaced { eaves?.place = it }.graphicsLayer { alpha = light() }.drawBehind {
            drawRect(Brush.verticalGradient(solid to ground, 1f to ground.copy(alpha = 0f)))
        },
    )
}

/** The way to the search, for a notice on a page that is still empty. */
@Composable
fun searchAction(): Pair<String, () -> Unit> {
    val shell = LocalApp.current.shell
    val search: () -> Unit = { shell.show(TabID.Search) }
    return stringResource(R.string.common_search) to search
}

/** The way back at the start of an app bar. */
@Composable
fun BackButton(back: () -> Unit) = RoundButton(R.drawable.ic_arrow_left, stringResource(R.string.nav_back), onClick = back)

/**
 * A plain page inside a tab: the way back and the tools in an app bar that stays, over a list that begins with the
 * page's large title. Once that has scrolled away the bar shows it in small. With [finding] the page can be searched,
 * and the field takes the place of the title.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubPage(
    title: String,
    under: String = "",
    finding: Finding? = null,
    tool: @Composable () -> Unit = {},
    /** A step back on the page itself, which comes before the page is left. */
    back: (() -> Unit)? = null,
    state: LazyListState = rememberPageState(),
    content: LazyListScope.() -> Unit,
) {
    val card = LocalCard.current
    val density = LocalDensity.current.density
    val shut = card?.shut == true
    LaunchedEffect(shut) { if (shut) finding?.stop() }
    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + TopAppBarDefaults.TopAppBarExpandedHeight
    val finds = finding?.open == true

    /** How far the large title has gone under the bar, from 0 to 1. */
    val passed = remember(density, state) {
        {
            val head = state.layoutInfo.visibleItemsInfo.firstOrNull()?.takeIf { it.key == "title" }?.size
            if (head == null) (if (state.firstVisibleItemIndex > 0) 1f else 0f) else segment((state.offset - head) / density, -24f, -8f)
        }
    }
    val small by remember(passed) { derivedStateOf { passed() > 0.5f } }
    val way = remember { BackWay() }

    // The search fades in where the title fades out. The gesture for going back has them trade places as far as the finger is.
    var named by remember { mutableFloatStateOf(if (finds) 0f else 1f) }
    var sought by remember { mutableFloatStateOf(1 - named) }
    PageBack(finds || back != null, way) {
        if (!finds) return@PageBack back?.invoke() ?: Unit
        named = maxOf(named, way.far)
        sought = minOf(sought, 1 - way.far)
        finding?.stop()
    }
    LaunchedEffect(finds) {
        launch { animate(named, if (finds) 0f else 1f, animationSpec = if (finds) tween(90) else tween(210, 90)) { value, _ -> named = value } }
        animate(sought, if (finds) 1f else 0f, animationSpec = if (finds) tween(210, 90) else tween(90)) { value, _ -> sought = value }
    }
    val searched by remember { derivedStateOf { sought > 0f } }
    Box(Modifier.fillMaxSize().background(Theme.background)) {
        CompositionLocalProvider(LocalEaves provides remember { Eaves() }) {
            LazyColumn(
                Modifier.fillMaxSize().graphicsLayer { way.pale(this) }.imePadding().foldsBar(state),
                state = state,
                contentPadding = PaddingValues(top = bar, bottom = pageEnd()),
            ) {
                if (!finds) {
                    item(key = "title") {
                        Column(Modifier.padding(horizontal = Theme.gutter).padding(top = 4.dp, bottom = 16.dp)) {
                            Text(title, Modifier.semantics { heading() }, style = Type.headlineMedium, color = Theme.title)
                            if (under.isNotEmpty()) Text(under, style = Type.bodyMedium, color = Theme.muted)
                        }
                    }
                }
                content()
            }
            Scrim(bar + 16.dp, bar / (bar + 16.dp)) { segment(state.offset / density, 0f, 16f) }
        }
        val gone by remember(finds) { derivedStateOf { finds && named == 0f && way.far == 0f } }
        if (!gone) Box((if (finds) Modifier.clearAndSetSemantics {} else Modifier).graphicsLayer { alpha = if (finds) maxOf(named, way.far) else named }) {
            TopAppBar(
                title = {
                    Line(
                        title, Type.titleLarge, Theme.title,
                        // A screen reader hears it once, from whichever of the two is in sight.
                        (if (small) Modifier.semantics { heading() } else Modifier.clearAndSetSemantics {}).graphicsLayer {
                            alpha = passed()
                            translationY = (1 - alpha) * 8.dp.toPx()
                        },
                    )
                },
                navigationIcon = { BackButton { if (back != null) back() else card?.close() } },
                actions = {
                    if (finding != null) RoundButton(R.drawable.ic_search, stringResource(R.string.common_search)) { finding.start() }
                    tool()
                },
                colors = barColours(Color.Transparent),
            )
        }
        if (finding != null && (finds || searched)) {
            Box((if (finds) Modifier else Modifier.clearAndSetSemantics {}).graphicsLayer { alpha = if (finds) minOf(sought, 1 - way.far) else sought }) { FindBar(finding, tool) }
        }
    }
}

/** The picture of an account, or the first letters of its name. */
@Composable
fun Badge(name: String, avatar: String? = null, size: Dp = 40.dp) {
    val letters = name.split(" ").filter(String::isNotEmpty).take(2).joinToString("") { it.take(1) }.uppercase()
    Box(Modifier.size(size).background(Theme.fill, CircleShape), contentAlignment = Alignment.Center) {
        when {
            avatar != null -> Cover(avatar, shape = CircleShape, icon = R.drawable.ic_user_round)
            letters.isNotEmpty() -> Text(letters, style = Type.titleSmall, color = Theme.body)
            else -> Icon(R.drawable.ic_user_round, 16.dp, Theme.muted)
        }
    }
}

/** Says why something did not load, in the words of [failed] or in those of [fallback] when it has none. */
@Composable
fun FailureNotice(failed: Load.Failed?, modifier: Modifier = Modifier, @StringRes fallback: Int = R.string.trouble_not_loaded, retry: (() -> Unit)?) = Notice(
    if (failed?.offline == true) R.drawable.ic_wifi_off else R.drawable.ic_circle_alert,
    stringResource(failed?.reason ?: fallback),
    modifier,
    action = retry?.let { stringResource(R.string.trouble_retry) to it },
)

/**
 * Lets the parts of a list come and go with a fade as another list takes its place, so what was read fades in where
 * its ghosts fade out. What is there from the first frame just stands there.
 */
private class Fading(private val list: LazyListScope) : LazyListScope by list {
    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) =
        list.item(key, contentType) { Fades(key != null) { content() } }

    override fun items(count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?, itemContent: @Composable LazyItemScope.(index: Int) -> Unit) =
        list.items(count, key, contentType) { index -> Fades(key != null) { itemContent(index) } }
}

/** One part of such a list. Only one with a key of its own, which then [moves], is known to be the same one in another place. */
@Composable
private fun LazyItemScope.Fades(moves: Boolean, content: @Composable () -> Unit) {
    val move = if (moves) spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset.VisibilityThreshold) else null
    Box(Modifier.animateItem(tween(FILL), move, tween(FILL))) { content() }
}

/** What a page shows while it waits, and when its data did not come. */
fun <T> LazyListScope.load(
    load: Load<T>,
    retry: (() -> Unit)? = null,
    waiting: @Composable () -> Unit,
    content: LazyListScope.(T) -> Unit,
) {
    val list = Fading(this)
    when (load) {
        Load.Loading -> list.item(key = "waiting") { Ghosts { waiting() } }
        is Load.Failed -> list.item(key = "failed") { FailureNotice(load, Modifier.padding(top = NoticeDrop), retry = retry) }
        is Load.Loaded -> list.content(load.value)
    }
}

/** Runs [retry] once the phone has a network again, for a page that failed without one. Such a page is not kept either. */
@Composable
fun OnReturn(load: Load<*>?, retry: () -> Unit) {
    val app = LocalApp.current
    if (load != null) Keeps(load is Load.Loaded)
    val returns = app.downloads.returns
    LaunchedEffect(returns) {
        if ((load as? Load.Failed)?.offline == true && app.active?.away != true) retry()
    }
}
