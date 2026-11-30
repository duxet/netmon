package io.github.duxet.netmon.data.settings

import io.github.duxet.netmon.model.TimeRange
import okhttp3.HttpUrl

/** How the app proves to netmon who it is. */
enum class AuthMode {
    /** netmon has no sign-in: anyone who can reach it can use all of it. */
    None,

    /** A read-only API token, made under Settings → Configuration → API tokens. */
    Token,

    /** A session from signing in with single sign-on, kept as netmon's cookie. */
    Session,
}

data class ServerConfig(
    val url: HttpUrl,
    val auth: AuthMode,
    /** The API token, with [AuthMode.Token]. */
    val token: String? = null,
) {
    /** netmon refuses every change made with an API token. */
    val readOnly: Boolean get() = auth == AuthMode.Token
}

enum class ThemeMode { System, Light, Dark }

data class AppSettings(
    /** The server the app shows, or null before one was set up. */
    val server: ServerConfig? = null,
    val theme: ThemeMode = ThemeMode.System,
    /** Colors from the wallpaper, on Android 12 and later. */
    val dynamicColor: Boolean = false,
    /** Whether to check for firing alerts in the background and notify about new ones. */
    val alertNotifications: Boolean = false,
    /** The time range the pages show, kept from page to page as the web UI does. */
    val range: TimeRange = TimeRange.Day,
    /** The server last used, offered again after signing out. */
    val lastServerUrl: String? = null,
)
