package org.sonorahq.sonora.views.signin

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.sonorahq.sonora.R
import org.sonorahq.sonora.core.WebSignIn
import org.sonorahq.sonora.look.RoundButton
import org.sonorahq.sonora.look.Theme
import org.sonorahq.sonora.look.Type
import org.sonorahq.sonora.look.Waiting
import org.sonorahq.sonora.model.WebTraces
import org.sonorahq.sonora.shell.Calm
import org.sonorahq.sonora.shell.CardScreen
import org.sonorahq.sonora.shell.DIM_DARK
import org.sonorahq.sonora.shell.DIM_LIGHT
import org.sonorahq.sonora.shell.Passage
import org.sonorahq.sonora.shell.corner
import org.sonorahq.sonora.shell.eachFrame
import org.sonorahq.sonora.views.parts.FailureNotice
import org.sonorahq.sonora.views.parts.Line
import org.sonorahq.sonora.views.parts.barColours

/** How far a web page is. */
private enum class Phase { Loading, Shown, Failed }

/**
 * A service's page over the whole screen, with a word where it could not load. The web view forgets
 * everything when it closes. Given a cookie sign-in, [done] gets the `Cookie` header the provider signs in
 * with, once the cookies for the service's domain carry one of the proof names. [paste] is the way to
 * pasting them by hand.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebDialog(
    title: String,
    address: String,
    web: WebSignIn?,
    close: () -> Unit,
    paste: (() -> Unit)? = null,
    /** What runs on every page it loads, as early as a web view lets it. */
    script: String? = null,
    done: (String) -> Unit = {},
) {
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val ground = Theme.surface
        val density = LocalDensity.current.density
        val window = LocalView.current
        var phase by remember { mutableStateOf(Phase.Loading) }
        var view by remember { mutableStateOf<WebView?>(null) }
        val start = webAddress(address)
        val dim = if (Theme.dark) DIM_DARK else DIM_LIGHT
        val flight = remember { Flight(density) }
        LaunchedEffect(flight.runs) { eachFrame(flight::step) }
        StillWindow()
        PredictiveBackHandler { progress ->
            val top = (view?.parent as? ViewGroup)?.run { getChildAt(childCount - 1) as? WebView } ?: view
            // A page with one before it goes there, which the system's own arrow says. Only the way out moves the window.
            val stays = top != null && (top !== view || top.canGoBack())
            try {
                var from: Float? = null
                progress.collect { event ->
                    val start = from ?: event.touchY.also {
                        from = it
                        if (!stays) flight.grab()
                    }
                    if (!stays) flight.follow(event.progress, event.swipeEdge == BackEventCompat.EDGE_LEFT, event.touchY - start)
                }
                when {
                    !stays -> flight.go(close)
                    top?.canGoBack() == true -> top.goBack()
                    top !== view -> {
                        (top?.parent as? ViewGroup)?.removeView(top)
                        top?.destroy()
                    }
                }
            } catch (gone: CancellationException) {
                flight.stay()
                throw gone
            }
        }
        if (web != null) {
            LaunchedEffect(view) {
                val cookies = CookieManager.getInstance()
                while (view != null) {
                    delay(400)
                    val header = proven(cookies, web) ?: continue
                    view?.stopLoading()
                    flight.go { done(header) }
                    return@LaunchedEffect
                }
            }
        }
        LaunchedEffect(phase) {
            // A page may keep loading for long after it can be read.
            if (phase == Phase.Loading) {
                delay(4_000)
                if (phase == Phase.Loading) phase = Phase.Shown
            }
        }
        Column(
            Modifier.fillMaxSize().onSizeChanged { flight.screen = CardScreen(it.toSize(), density, corner(window), dim) }.graphicsLayer {
                val now = flight.passage.now
                scaleX = now.scale
                scaleY = now.scale
                translationX = now.x
                translationY = now.y
                alpha = now.light
                clip = flight.passage.loose
                shape = if (clip) RoundedCornerShape(flight.screen.corner) else RectangleShape
            }.drawBehind {
                val fill = flight.passage.now.fill
                drawRect(ground, Offset(-fill, 0f), Size(size.width + fill, size.height))
            }.navigationBarsPadding().imePadding(),
        ) {
            TopAppBar(
                title = { Line(title, Type.titleLarge, Theme.title) },
                navigationIcon = { RoundButton(R.drawable.ic_x, stringResource(R.string.devices_jam_code_close), onClick = { flight.go(close) }) },
                actions = { if (paste != null) RoundButton(R.drawable.ic_clipboard_paste, stringResource(R.string.common_paste)) { flight.go(paste) } },
                colors = barColours(Theme.surface),
            )
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize().alpha(if (phase == Phase.Shown) 1f else 0f),
                    factory = { context ->
                        FrameLayout(context).also { frame ->
                            WebTraces.enter()
                            CookieManager.getInstance().removeAllCookies(null)
                            view = webView(frame, web, script) { phase = it }.apply { loadUrl(start) }
                        }
                    },
                    onRelease = { frame ->
                        // The files of the pages are shared too, and any of the views can drop them.
                        view?.clearCache(true)
                        view = null
                        for (at in 0 until frame.childCount) (frame.getChildAt(at) as? WebView)?.destroy()
                        CookieManager.getInstance().removeAllCookies(null)
                        WebTraces.leave()
                    },
                )
                when (phase) {
                    Phase.Loading -> Waiting(Modifier.align(Alignment.Center))
                    Phase.Failed -> FailureNotice(null, Modifier.align(Alignment.Center), R.string.page_failed) {
                        phase = Phase.Loading
                        view?.loadUrl(start)
                    }
                    Phase.Shown -> {}
                }
            }
        }
    }
}

/**
 * The way a web page comes over what opened it and goes again, which is that of any page. What lies beneath is a window
 * of its own and stays where it is.
 */
private class Flight(density: Float) {
    var screen = CardScreen(density = density)
    val passage = Passage()

    /** Goes up when something sets off, for the loop that calls [step]. */
    var runs by mutableIntStateOf(0)
        private set
    private var held = false
    private var gone: (() -> Unit)? = null

    init {
        passage.enter(screen)
        passage.open(screen)
    }

    /** Hands the page to the gesture. Without animations it stays where it is, as a page of the app does. */
    fun grab() {
        if (Calm.on) return
        held = true
        passage.grab(screen, passage.whole)
        runs += 1
    }

    fun follow(progress: Float, left: Boolean, drop: Float) {
        if (held) passage.follow(progress, left, drop)
    }

    /** Lets the page go that the gesture does not take away after all. */
    fun stay() {
        if (!held) return
        held = false
        passage.open(screen)
        runs += 1
    }

    /** Takes the page away and calls [then] once nothing of it is left to see. */
    fun go(then: () -> Unit) {
        if (gone != null) return
        gone = then
        if (held) passage.commit() else passage.close(screen, passage.whole)
        held = false
        runs += 1
    }

    /** Moves the page on by [time] seconds and tells whether it has further to go. */
    fun step(time: Float): Boolean {
        passage.step(time)
        if (gone != null && passage.now.light == 0f) {
            gone?.invoke()
            return false
        }
        return held || !passage.done
    }
}

/** Leaves the window around it without an animation of its own, since that of a dialog is not the one of a page. */
@Composable
private fun StillWindow() {
    val view = LocalView.current
    SideEffect { (view.parent as? DialogWindowProvider)?.window?.setWindowAnimations(0) }
}

/** An address a service names, which may come without its scheme. */
fun webAddress(address: String): String = if ("://" in address) address else "https://$address"

/** The cookies a browser would send to the service, or null until one of the proof cookies has a value. */
private fun proven(cookies: CookieManager, web: WebSignIn): String? {
    val header = cookies.getCookie("https://${web.landing}") ?: cookies.getCookie("https://${web.domain.removePrefix(".")}") ?: return null
    val held = header.split(';').map(String::trim).any { it.substringBefore('=') in web.proof && it.substringAfter('=', "").isNotBlank() }
    return header.takeIf { held }
}

/** A web view inside [frame]. A window it asks for, such as another company's sign-in, opens over the page that asked. */
@SuppressLint("SetJavaScriptEnabled")
private fun webView(frame: FrameLayout, web: WebSignIn?, script: String?, told: (Phase) -> Unit): WebView {
    val view = WebView(frame.context)
    frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
    view.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowContentAccess = false
        setSupportMultipleWindows(true)
        web?.agent?.let { userAgentString = it }
    }
    view.webViewClient = object : WebViewClient() {
        private var retried = false

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            script?.let { view.evaluateJavascript(it, null) }
            val style = web?.style ?: return
            view.evaluateJavascript(styling(style, web.domain.removePrefix(".")), null)
        }

        override fun onPageFinished(view: WebView, url: String) {
            told(Phase.Shown)
            // It may have come too early for the page that began to load. Running it twice changes nothing.
            script?.let { view.evaluateJavascript(it, null) }
            // A security check may skip the hand-off page and land on the site still signed out.
            if (web == null || retried || script != null || Uri.parse(url).host != web.landing) return
            if (proven(CookieManager.getInstance(), web) != null) return
            retried = true
            view.loadUrl(web.url)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) told(Phase.Failed)
        }
    }
    view.webChromeClient = object : WebChromeClient() {
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, message: Message): Boolean {
            val window = webView(frame, web, script, told)
            (message.obj as WebView.WebViewTransport).webView = window
            message.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            frame.removeView(window)
            window.destroy()
        }
    }
    return view
}

/** The script that lays the provider's sign-in style over pages of its own domain only. */
private fun styling(style: String, host: String) = """
    (() => {
      const host = ${JSONObject.quote(host)};
      if (location.hostname !== host && !location.hostname.endsWith('.' + host)) return;
      const style = document.createElement('style');
      style.textContent = ${JSONObject.quote(style)};
      const place = () => (document.head ?? document.documentElement).append(style);
      if (document.documentElement) place(); else document.addEventListener('readystatechange', place, { once: true });
    })();
"""
