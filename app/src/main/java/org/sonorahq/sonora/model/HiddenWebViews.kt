package org.sonorahq.sonora.model

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.sonorahq.sonora.core.AppleOutput
import org.sonorahq.sonora.core.MintAnswer
import org.sonorahq.sonora.core.MintAsk
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.core.WebPlayer
import org.sonorahq.sonora.core.WebPlayerPage

/** The size of a page nobody sees, in pixels. */
private const val WIDTH = 1170
private const val HEIGHT = 900

/** A web view that is laid out and runs its scripts without being on any screen. */
@SuppressLint("SetJavaScriptEnabled")
private fun hiddenWebView(context: Context): WebView = WebView(context).apply {
    layoutParams = ViewGroup.LayoutParams(WIDTH, HEIGHT)
    measure(
        View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY),
    )
    layout(0, 0, WIDTH, HEIGHT)
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.allowContentAccess = false
    onResume()
    resumeTimers()
}

/** A script's answer as text, or nothing when it had none. */
private suspend fun WebView.ask(script: String): String = suspendCancellableCoroutine { waiting ->
    evaluateJavascript(script) { answer ->
        val text = runCatching { JSONArray("[$answer]").optString(0) }.getOrDefault("")
        if (waiting.isActive) waiting.resume(text)
    }
}

/**
 * Mints YouTube's proof-of-origin tokens in a hidden web view, the way the desktop app does in a hidden
 * window. YouTube refuses some streams without a token only a real browser engine can produce. The core
 * says when its YouTube client waits for one, a page on youtube.com mints it and leaves it in a cookie,
 * and the core files what this reads there. Everything here runs on the main thread.
 */
class TokenMinter(private val context: Context, private val core: Sonora) {
    private var page: WebView? = null
    private var warm = false
    private var asked: Pair<MintAsk, Long>? = null
    private var used = 0L
    private var opened = 0L

    /**
     * Runs for the life of the app. It sleeps in the core until a token is asked for, then steps ten times
     * a second while a page is open.
     */
    suspend fun run() {
        while (true) {
            if (page == null) core.mintAsked() else delay(100)
            step()
        }
    }

    private suspend fun step() {
        val page = page ?: return open()
        val (ask, since) = asked ?: return next(page)
        when (core.mintAnswer(ask.binding, page.ask("document.cookie"))) {
            MintAnswer.MINTED -> {
                warm = true
                asked = null
                used = now()
            }
            MintAnswer.NOT_READY -> {
                if (warm || now() - opened > WARMUP) return close(true, "the minting client never became ready")
                page.evaluateJavascript(ask.again, null)
                asked = ask to now()
            }
            MintAnswer.FAILED -> close(true, null)
            MintAnswer.WAITING -> {
                val limit = if (warm) ANSWER else PATIENCE
                if (now() - since > limit) close(true, "the minting page did not answer in ${limit / 1000} s")
            }
        }
    }

    /** Opens a page for whatever the client waits on. */
    private fun open() {
        val ask = core.mintWanted() ?: return
        val script = core.mintScript()
        val view = hiddenWebView(context)
        // The desktop app mints on the desktop page, so the phone asks for the same one.
        view.settings.userAgentString = DESKTOP
        view.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) = view.evaluateJavascript(script, null)
        }
        view.loadUrl(ask.url)
        page = view
        warm = false
        asked = ask to now()
        used = now()
        opened = now()
    }

    /** Hands an attested page the next ask, or closes it once nothing asked for a while. */
    private fun next(page: WebView) {
        if (now() - used > LINGER) return close(false, null)
        val ask = core.mintWanted() ?: return
        page.evaluateJavascript(ask.call, null)
        asked = ask to now()
    }

    private fun close(failed: Boolean, why: String?) {
        page?.destroy()
        page = null
        asked = null
        warm = false
        core.mintClosed(failed, why)
    }

    private fun now() = System.nanoTime() / 1_000_000

    private companion object {
        /** How long a fresh page gets to attest and mint, and how long an attested one gets per ask. */
        const val PATIENCE = 45_000L
        const val ANSWER = 10_000L

        /** How long a fresh page may keep answering that it is not ready. */
        const val WARMUP = 150_000L

        /** How long a page stays open after its last answer, for a skip or two that ask again. */
        const val LINGER = 20_000L
        const val DESKTOP = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"
    }
}

/**
 * Holds the hidden web view that plays Apple Music. Apple's own web player runs in it, signed in as the
 * listener, and the core drives that player with scripts. This only opens the page, runs what the core
 * sends and passes the page's reports back. The core calls it from its own threads, one call at a time.
 * What signs the page in is only there while the page is open.
 */
class WebPlayerHost(private val context: Context, private val core: Sonora) : WebPlayer {
    private val main = Handler(Looper.getMainLooper())
    private var view: WebView? = null

    /**
     * Whether Apple's page plays the music. Its web view requests the audio focus itself and pauses for calls and other
     * players, so Sonora must not hold or request the focus meanwhile.
     */
    var holdsOutput = false
        private set

    /** Called on the main thread once [holdsOutput] changed. */
    var onOutput: () -> Unit = {}

    override fun openPage(page: WebPlayerPage) {
        main.post { open(page) }
    }

    override fun run(script: String) {
        main.post { view?.evaluateJavascript(script, null) }
    }

    override fun closePage() {
        main.post(::close)
    }

    /** Clears what any page left when the app ended with it open, for when an account signs out. */
    fun forget() {
        main.post(WebTraces::sweep)
    }

    override fun output(needed: AppleOutput) {
        main.post {
            val holds = needed != AppleOutput.RELEASED
            if (holds == holdsOutput) return@post
            holdsOutput = holds
            onOutput()
        }
    }

    @SuppressLint("AddJavascriptInterface")
    private fun open(page: WebPlayerPage) {
        close()
        WebTraces.enter()
        val view = hiddenWebView(context)
        val word = UUID.randomUUID().toString()
        view.settings.mediaPlaybackRequiresUserGesture = false
        view.addJavascriptInterface(Relay(core, word), "sonoraRelay")
        view.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                val drm = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                if (drm.isEmpty()) request.deny() else request.grant(drm.toTypedArray())
            }
        }
        view.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                // The script speaks to iOS's message handler, which stands here for the relay.
                view.evaluateJavascript(bridge(word), null)
                view.evaluateJavascript(page.script, null)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) lose(error.description.toString())
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                lose("the system ended its process")
                return true
            }
        }
        this.view = view
        val cookie = "${page.cookie}=${page.token}; Domain=${page.cookieDomain}; Path=/; Secure"
        CookieManager.getInstance().setCookie(page.url, cookie) { view.loadUrl(page.url) }
    }

    private fun close() {
        val open = view ?: return
        open.destroy()
        view = null
        dropCookies()
        WebTraces.leave()
    }

    /** Drops the cookies of Apple's web player, one of which is the token. Other sites keep theirs. */
    private fun dropCookies() {
        val cookies = CookieManager.getInstance()
        val names = cookies.getCookie(SITE)?.split(';').orEmpty().map { it.substringBefore('=').trim() }
        // A cookie goes only when it is named with the domain it was set for, and nothing says which that was.
        for (name in names) for (domain in DOMAINS) cookies.setCookie(SITE, "$name=; ${domain}Path=/; Secure; Max-Age=0")
        cookies.flush()
    }

    private fun lose(why: String) {
        close()
        core.webPlayerLost(why)
    }

    /**
     * What the page's script calls, on a thread of the web view. Android shows it to every frame of the page, also to those of
     * other sites, so it listens only to who knows the [word].
     */
    private class Relay(private val core: Sonora, private val word: String) {
        @JavascriptInterface
        fun post(word: String, message: String) {
            if (word == this.word) core.webPlayerSaid(message)
        }
    }

    private companion object {
        const val SITE = "https://music.apple.com"
        val DOMAINS = listOf("", "Domain=.music.apple.com; ", "Domain=.apple.com; ")

        /** Lets the script of Apple's own page report with [word]. */
        fun bridge(word: String) = """
            if (window === window.top && location.origin === '$SITE')
              window.webkit = { messageHandlers: { sonora: { postMessage: m => sonoraRelay.post('$word', String(m)) } } };
        """
    }
}
