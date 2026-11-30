package io.github.duxet.netmon.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The port netmon listens on unless `listen` says otherwise. */
const val DEFAULT_PORT = 2137

/**
 * The base URL of a netmon server typed in by hand: `192.168.1.1`,
 * `router.lan:8080` or `https://netmon.example.com`. Without a scheme it is
 * plain HTTP on netmon's own port, as netmon is usually reached directly;
 * with one, the port is the scheme's unless given, as behind a reverse proxy.
 * Queries and fragments are dropped, and the path always ends with a slash.
 */
fun parseServerAddress(input: String): HttpUrl? {
    val text = input.trim()
    if (text.isEmpty() || text.any { it.isWhitespace() }) return null

    val hasScheme = text.contains("://")
    val parsed = (if (hasScheme) text else "http://$text").toHttpUrlOrNull() ?: return null
    if (parsed.host.isEmpty()) return null

    val explicitPort = if (hasScheme) true else hasPort(text)
    val path = parsed.encodedPath.let { if (it.endsWith("/")) it else "$it/" }
    return parsed.newBuilder()
        .apply { if (!explicitPort) port(DEFAULT_PORT) }
        .encodedPath(path)
        .query(null)
        .fragment(null)
        .build()
}

/** Whether an address without a scheme names a port: `host:80`, `[fd00::1]:80`. */
private fun hasPort(text: String): Boolean {
    val authority = text.substringBefore('/')
    return if (authority.startsWith("[")) authority.substringAfter(']', "").startsWith(":") else authority.contains(':')
}

/** How the address is shown: without the trailing slash of the root path. */
fun HttpUrl.display(): String = toString().removeSuffix("/")
