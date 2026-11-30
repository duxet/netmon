package io.github.duxet.netmon.data

import java.io.IOException

/** netmon answered a request with an error. */
class ApiException(
    val status: Int,
    /** The API's own reason, from {"error": "..."}, when it gave one. */
    val reason: String?,
    message: String,
) : IOException(message) {
    /** No session or token, or one that is no longer valid. */
    val unauthorized: Boolean get() = status == 401

    /** A change made with a read-only API token. */
    val forbidden: Boolean get() = status == 403
}

/** What to tell people about a failed request. */
fun Throwable.describe(): String = when (this) {
    is ApiException -> when {
        unauthorized -> "Sign in again: netmon no longer accepts this session or token."
        forbidden && reason != null -> reason.replaceFirstChar { it.uppercase() } + "."
        reason != null -> reason.replaceFirstChar { it.uppercase() }
        else -> message ?: "netmon answered with $status."
    }
    is java.net.UnknownHostException -> "netmon's address could not be found. Are you on the same network?"
    is java.net.ConnectException -> "netmon can't be reached. Is it running, and are you on its network?"
    is java.net.SocketTimeoutException -> "netmon took too long to answer."
    is javax.net.ssl.SSLException -> "The secure connection failed: ${message ?: "certificate not trusted"}."
    is kotlinx.serialization.SerializationException -> "netmon's answer couldn't be read. Is this a netmon server?"
    is IOException -> message ?: "The connection to netmon failed."
    else -> message ?: toString()
}
