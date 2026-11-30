package io.github.duxet.netmon.data

import android.webkit.CookieManager
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * Shares the WebView's cookies with OkHttp. Signing in with single sign-on
 * happens in a WebView, which ends with netmon setting its session cookie
 * there; the API requests then carry that cookie, as the web UI's do.
 */
class WebViewCookieJar(private val manager: () -> CookieManager = { CookieManager.getInstance() }) : CookieJar {
    // A device without a working WebView has no cookies to share: requests then
    // go without, and netmon asks to sign in again.

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        runCatching {
            val manager = manager()
            cookies.forEach { manager.setCookie(url.toString(), it.toString()) }
            manager.flush()
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val header = runCatching { manager().getCookie(url.toString()) }.getOrNull() ?: return emptyList()
        return header.split(';').mapNotNull { Cookie.parse(url, it.trim()) }
    }
}

/** netmon's session cookie, as auth/auth.go names it. */
const val SESSION_COOKIE = "netmon_session"

/** Whether the WebView has a netmon session for [url]. */
fun hasSessionCookie(url: HttpUrl, manager: CookieManager = CookieManager.getInstance()): Boolean =
    manager.getCookie(url.toString())?.split(';')?.any { it.trim().startsWith("$SESSION_COOKIE=") } == true

/** Forgets every cookie, which ends the app's side of any session. */
fun clearCookies(manager: CookieManager = CookieManager.getInstance()) {
    manager.removeAllCookies(null)
    manager.flush()
}
