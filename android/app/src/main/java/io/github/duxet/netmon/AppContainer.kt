package io.github.duxet.netmon

import android.content.Context
import io.github.duxet.netmon.data.KnownDevice
import io.github.duxet.netmon.data.NetmonApi
import io.github.duxet.netmon.data.Network
import io.github.duxet.netmon.data.WebViewCookieJar
import io.github.duxet.netmon.data.settings.AuthMode
import io.github.duxet.netmon.data.settings.ServerConfig
import io.github.duxet.netmon.data.settings.SettingsRepository
import io.github.duxet.netmon.model.normalizeMac
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/** What the app is made of, built once per process. */
class AppContainer(context: Context) {
    val settings = SettingsRepository(context)

    /** One client for every server, sharing its connections. */
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    /** The same, with the WebView's cookies, where signing in leaves netmon's session. */
    private val withSession: OkHttpClient by lazy { http.newBuilder().cookieJar(WebViewCookieJar()).build() }

    private val userAgent = "netmon-android/${BuildConfig.VERSION_NAME}"

    /** The API at [url], with a [token], or with the session cookie when [session] is set. */
    fun api(url: HttpUrl, token: String? = null, session: Boolean = false) =
        NetmonApi(url, if (session) withSession else http, token, userAgent)

    fun connect(server: ServerConfig) =
        Connection(server, api(server.url, server.token, session = server.auth == AuthMode.Session))
}

/** A server the app shows, and what it remembers about it while it does. */
class Connection(val server: ServerConfig, val api: NetmonApi) {
    val directory = Directory(api)
}

/**
 * The devices and networks netmon knows, which the pages need for names and
 * colors. They change rarely, so they are asked for at most once a minute
 * unless a change here makes them stale.
 */
class Directory(private val api: NetmonApi) {
    private val mutex = Mutex()
    private var devices: Cached<List<KnownDevice>>? = null
    private var networks: Cached<List<Network>>? = null

    private class Cached<T>(val value: T, val at: Instant)

    suspend fun devices(): List<KnownDevice> = mutex.withLock {
        devices?.takeIf { it.fresh() }?.value ?: api.devices().also { devices = Cached(it, Instant.now()) }
    }

    suspend fun networks(): List<Network> = mutex.withLock {
        networks?.takeIf { it.fresh() }?.value ?: api.networks().also { networks = Cached(it, Instant.now()) }
    }

    /** Known devices by MAC address, merged addresses included. */
    suspend fun devicesByMac(): Map<String, KnownDevice> = buildMap {
        for (device in devices()) {
            put(normalizeMac(device.macAddress), device)
            device.aliases.forEach { putIfAbsent(normalizeMac(it), device) }
        }
    }

    suspend fun invalidateDevices() = mutex.withLock { devices = null }

    private fun Cached<*>.fresh() = Duration.between(at, Instant.now()) < MAX_AGE

    private companion object {
        val MAX_AGE: Duration = Duration.ofMinutes(1)
    }
}
