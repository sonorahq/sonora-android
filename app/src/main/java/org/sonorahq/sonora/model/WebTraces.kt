package org.sonorahq.sonora.model

import android.webkit.CookieManager
import android.webkit.WebStorage

/**
 * What pages leave on the phone besides their cookies: the storage every web view shares, where a site may keep a sign-in
 * too. It is emptied when the last page that needs it closes. Use it from the main thread.
 */
object WebTraces {
    private var pages = 0

    /** Whether the app may have ended with a page open the last time. */
    private var stale = true

    /** Has to be called before a page loads, and [leave] once it is closed. */
    fun enter() {
        if (stale && pages == 0) clear()
        stale = false
        pages += 1
    }

    fun leave() {
        pages -= 1
        if (pages == 0) clear()
    }

    /** Drops everything, cookies included, unless a page is open. For when an account signs out. */
    fun sweep() {
        if (pages > 0) return
        CookieManager.getInstance().removeAllCookies(null)
        clear()
    }

    private fun clear() = WebStorage.getInstance().deleteAllData()
}
