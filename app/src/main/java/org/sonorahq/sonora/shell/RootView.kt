package org.sonorahq.sonora.shell

import android.app.Activity
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import org.sonorahq.sonora.look.ColourSource
import org.sonorahq.sonora.look.Colours
import org.sonorahq.sonora.look.Dressed
import org.sonorahq.sonora.look.LocalUnseen
import org.sonorahq.sonora.look.Radius
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.ThemeChoice
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.model.AppModel
import org.sonorahq.sonora.model.Light
import org.sonorahq.sonora.model.words
import org.sonorahq.sonora.views.MenuSheets
import org.sonorahq.sonora.views.pages.HomePage
import org.sonorahq.sonora.views.pages.LibraryPage
import org.sonorahq.sonora.views.pages.NewPage
import org.sonorahq.sonora.views.pages.RoutePage
import org.sonorahq.sonora.views.pages.SearchPage
import org.sonorahq.sonora.views.signin.Threshold

/** Picks the first screen: the sign-in page, or the app itself with the accounts kept on the phone. */
@Composable
fun RootView(app: AppModel) {
    val looks = app.looks
    val dark = when (looks.theme) {
        ThemeChoice.System -> isSystemInDarkTheme()
        ThemeChoice.Light -> false
        ThemeChoice.Dark -> true
    }
    val tint = app.player.palette.tint
    val source = looks.source
    val wallpaper = looks.wallpaper.takeIf { source == ColourSource.System }
    val colours = remember(dark, looks.amoled, source, wallpaper, tint) {
        wallpaper?.colours(dark, looks.amoled) ?: Colours.of(dark, looks.amoled, adaptive = source == ColourSource.Song, tint)
    }
    val focus = LocalFocusManager.current
    SideEffect { app.shell.dropKeyboard = { focus.clearFocus() } }
    Dressed(colours, app.player.palette.on(colours.dark)) {
        CompositionLocalProvider(LocalApp provides app) {
            SystemMarks()
            // The pages step back under the player, and the clock over them is white then.
            Box(Modifier.fillMaxSize().background(if (app.shell.present) Color.Black else Theme.background)) {
                val haze = remember { HazeState() }
                if (app.accounts.isNotEmpty()) {
                    Box(Modifier.fillMaxSize().hushed(app.arrival != null)) {
                        Pages(haze)
                        Stage(haze)
                    }
                }
                // It stays over the app until it has faded by itself.
                if (app.accounts.isEmpty() || app.arrival != null) Threshold()
                MenuSheets(app.scope)
                ToastHost(Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

/** Keeps the clock and the phone's own buttons readable over the page, or over the player once it covers the page. */
@Composable
private fun SystemMarks() {
    val view = LocalView.current
    val light = !Theme.dark && !LocalApp.current.shell.covering
    SideEffect {
        val window = (view.context as Activity).window
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}

/**
 * The four tabs, each with a stack of its own that stays as it was left. A tab is built the first time it is
 * opened. The whole of them steps back as the player rises.
 */
@Composable
private fun Pages(haze: HazeState) {
    val shell = LocalApp.current.shell
    val scope = rememberCoroutineScope()
    var visited by remember { mutableStateOf(setOf(shell.tab)) }
    LaunchedEffect(shell.tab) { visited = visited + shell.tab }
    // Home is where the app starts, so every other tab goes back to it before the app is left, as a page over it would.
    LaunchedEffect(shell.homingFrom) { if (shell.homingFrom != null) eachFrame(shell::homeward) }
    PredictiveBackHandler(shell.tab != TabID.Home && shell.stack(shell.tab).top == null && !shell.covering) { progress ->
        try {
            var from: Float? = null
            progress.collect { event ->
                val start = from ?: event.touchY.also {
                    from = it
                    shell.grip()
                }
                shell.preview(event.progress, event.swipeEdge == BackEventCompat.EDGE_LEFT, event.touchY - start)
            }
            shell.goHome()
        } catch (gone: CancellationException) {
            shell.stay()
            throw gone
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                // The player lies over all of it, so none of it has to be drawn.
                alpha = if (shell.covered) 0f else 1f
                val depth = shell.motion.now(StageNumber.Open).coerceIn(0f, 1f)
                if (depth <= 0) return@graphicsLayer
                val scale = if (Calm.on) 1f else 1 - 0.05f * depth * (1 - NEARS * shell.motion.now(StageNumber.Dip))
                scaleX = scale
                scaleY = scale
                clip = true
                shape = RoundedCornerShape((40 * (depth * 12).coerceAtMost(1f)).dp)
            }
            .drawWithContent {
                drawContent()
                val depth = shell.motion.now(StageNumber.Open).coerceIn(0f, 1f)
                if (depth > 0) drawRect(Color.Black.copy(alpha = 0.55f * depth * (1 - NEARS * shell.motion.now(StageNumber.Dip).coerceIn(0f, 1f))))
            }
            .hazeSource(haze),
    ) {
        CompositionLocalProvider(LocalUnseen provides shell.covered) {
            for (tab in TabID.entries.filter { it == shell.tab || it in visited }) key(tab) { TabHost(tab, scope) }
        }
    }
}

/** How much of the way back to its place a page under the player goes while the gesture for going back has the player. */
private const val NEARS = 0.4f

/** One tab with its pages. It stays as it was left while another one is on screen. */
@Composable
private fun TabHost(tab: TabID, scope: CoroutineScope) {
    val shell = LocalApp.current.shell
    val shown = tab == shell.tab
    // The words of two tabs over each other read as neither, so one is gone before the other comes.
    val light by animateFloatAsState(if (shown) 1f else 0f, if (shown) tween(COMES, GOES) else tween(GOES), label = "tab")
    val level = if (tab == shell.homingFrom) 2f else if (shown) 1f else 0f
    Box(Modifier.fillMaxSize().zIndex(level).homes(tab, shell, Theme.background) { light }.passing { tab == shell.homingFrom && !shown }.hushed(!shown)) {
        CardPile(
            shell.stack(tab), shown,
            root = {
                when (tab) {
                    TabID.Home -> HomePage(scope)
                    TabID.Search -> SearchPage(scope)
                    TabID.New -> NewPage(scope)
                    TabID.Library -> LibraryPage()
                }
            },
        ) { card -> RoutePage(card.route) }
    }
}

/** Keeps a view that is there and not seen from a screen reader. */
private fun Modifier.hushed(hushed: Boolean): Modifier = if (hushed) clearAndSetSemantics {} else this

/** How long a tab takes to go and the next one to come after it, in milliseconds. */
private const val GOES = 90
private const val COMES = 210

/**
 * Shows a tab as strongly as [light] says. While the system's gesture for going back takes another one away from over
 * Home, both go the way of two pages.
 */
private fun Modifier.homes(tab: TabID, shell: Shell, ground: Color, light: () -> Float): Modifier = drawBehind {
    if (tab == shell.homingFrom) drawRect(Color.Black.copy(alpha = shell.homing.now.dim.coerceIn(0f, 1f)))
}.graphicsLayer {
    val from = shell.homingFrom
    val corner = shell.stack(tab).screen.corner
    when {
        from == null || tab != from && tab != TabID.Home -> alpha = light()
        tab != from -> moveUnder(shell.homing, corner)
        else -> {
            val now = shell.homing.now
            scaleX = now.scale
            scaleY = now.scale
            translationX = now.x
            translationY = now.y
            alpha = now.light
            clip = true
            shape = RoundedCornerShape(corner)
        }
    }
}.background(ground)

/** A short message that comes up over the bar and leaves by itself. */
@Composable
private fun ToastHost(modifier: Modifier) {
    val app = LocalApp.current
    val shell = app.shell
    val resources = LocalContext.current.resources
    val access = LocalAccessibilityManager.current
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().value
    val look = app.looks.bar
    // It stands on the bar, or on the lower edge of the open player.
    val over = Modifier.offset {
        val bar = BarGeometry(Size.Zero, shell.motion.now(StageNumber.Fold), shell.motion.now(StageNumber.Song), bottom, look)
        IntOffset(0, (bar.top.coerceAtMost(-bottom) * (1 - shell.motion.now(StageNumber.Open)) - bottom * shell.motion.now(StageNumber.Open)).dp.roundToPx())
    }
    AnimatedContent(
        app.toast, modifier.then(over),
        transitionSpec = { (slideInVertically { it / 2 } + fadeIn(tween(150))) togetherWith fadeOut(tween(75)) },
        contentAlignment = Alignment.BottomCenter,
        label = "toast",
    ) { toast ->
        if (toast == null) return@AnimatedContent Box(Modifier.fillMaxWidth())
        val words = toast.words.read(resources)
        LaunchedEffect(toast) {
            // One with a button takes longer to act on than to read, and some listeners asked the phone for more time.
            val most = if (toast.action == null) 4_000L else 6_500L
            delay(access?.calculateRecommendedTimeoutMillis(most, containsIcons = false, containsText = true, containsControls = toast.action != null) ?: most)
            app.hide(toast)
        }
        Snackbar(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            action = toast.action?.let { action ->
                {
                    TextButton({
                        action.run()
                        app.hide(toast)
                    }) { Text(stringResource(action.label), color = app.player.palette.accent) }
                }
            },
            shape = Radius.thumb,
        ) { Text(words, style = Type.bodyMedium) }
    }
}
