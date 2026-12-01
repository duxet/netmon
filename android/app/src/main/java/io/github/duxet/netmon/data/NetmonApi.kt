package io.github.duxet.netmon.data

import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.serializer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** How the API is read: as the web UI does, with the response's field names. */
val NetmonJson = Json {
    ignoreUnknownKeys = true
    // Go writes empty slices as null; those become the empty lists the models default to.
    coerceInputValues = true
    explicitNulls = false
}

/** Restricts results to a device, a remote host or a network, and to a time range. */
data class Filter(
    val mac: String? = null,
    val ip: String? = null,
    /** A network's ID: traffic with either side in it, counted from its side. */
    val network: Long? = null,
    /** Inclusive. */
    val from: Instant? = null,
    /** Exclusive. */
    val to: Instant? = null,
)

enum class FlowSort(val key: String) { Total("total"), Download("download"), Upload("upload"), Packets("packets") }

/**
 * netmon's JSON API at [baseUrl]. With a [token], requests carry it as a
 * bearer token, which netmon only lets read; without one, they carry the
 * session cookie [client]'s cookie jar has for the server, if any.
 *
 * It can be called from any thread, the main one included: responses are
 * read and decoded on [io].
 */
class NetmonApi(
    val baseUrl: HttpUrl,
    private val client: OkHttpClient,
    private val token: String? = null,
    private val userAgent: String = "netmon-android",
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    suspend fun session(): Session = get("api/session")

    suspend fun status(): Status = get("api/status")

    suspend fun stats(filter: Filter = Filter()): Stats = get("api/stats", filter.params())

    suspend fun clients(filter: Filter = Filter()): List<Client> = getList("api/clients", filter.params())

    suspend fun apps(filter: Filter = Filter()): List<AppTraffic> = getList("api/apps", filter.params())

    /** Traffic over time, per hour, or per minute with [perMinute] (only kept for the last hour or two). */
    suspend fun traffic(filter: Filter = Filter(), app: String? = null, perMinute: Boolean = false): List<TrafficMeasurement> =
        getList(
            "api/traffic-measurements",
            filter.params() + listOf("app" to app, "interval" to if (perMinute) "minute" else null),
        )

    suspend fun flows(
        filter: Filter,
        query: String? = null,
        sort: FlowSort = FlowSort.Total,
        descending: Boolean = true,
        limit: Int,
        offset: Int,
    ): Page<Flow> {
        val url = url(
            "api/flows",
            filter.params() + listOf(
                "q" to query?.takeIf { it.isNotBlank() }?.trim(),
                "sort" to sort.key,
                "order" to if (descending) "desc" else "asc",
                "limit" to limit.toString(),
                "offset" to offset.toString(),
            ),
        )
        return execute(request(url)) { response ->
            val flows = decode(response, ListSerializer(Flow.serializer()).nullable).orEmpty()
            Page(flows, response.header("X-Total-Count")?.toIntOrNull() ?: flows.size)
        }
    }

    suspend fun flowSummary(filter: Filter, top: Int = 8): FlowSummary =
        get("api/flows/summary", filter.params() + listOf("top" to top.toString()))

    /**
     * The live samples of the last two minutes or, with [since] (the Time of the
     * newest sample known, exactly as it was returned), only newer ones. Asking
     * is what makes netmon measure on Linux, so only ask while someone looks.
     */
    suspend fun live(since: String? = null): List<LiveSample> = getList("api/live", listOf("since" to since))

    /** Reverse DNS names and looked-up names of up to 256 addresses. Not allowed with API tokens. */
    suspend fun hostnames(ipAddresses: List<String>): List<HostnameEntry> {
        val body = buildJsonObject {
            put("ip_addresses", buildJsonArray { ipAddresses.take(256).forEach { add(it) } })
        }
        return send("POST", url("api/hostnames"), body, ListSerializer(HostnameEntry.serializer()).nullable).orEmpty()
    }

    suspend fun devices(): List<KnownDevice> = getList("api/devices")

    suspend fun renameDevice(mac: String, name: String) {
        send("PUT", url("api/devices", mac, "name"), buildJsonObject { put("name", name) })
    }

    suspend fun resetDeviceName(mac: String) {
        send("DELETE", url("api/devices", mac, "name"))
    }

    suspend fun setDeviceIcon(mac: String, icon: String) {
        send("PUT", url("api/devices", mac, "icon"), buildJsonObject { put("icon", icon) })
    }

    suspend fun resetDeviceIcon(mac: String) {
        send("DELETE", url("api/devices", mac, "icon"))
    }

    suspend fun networks(): List<Network> = getList("api/networks")

    suspend fun networkSummary(from: Instant?, to: Instant?): NetworkSummary =
        get("api/networks/summary", Filter(from = from, to = to).params())

    /** Alerts, newest first; [state] is firing or resolved, or null for both. */
    suspend fun alerts(state: String? = null, limit: Int = 50, offset: Int = 0): Page<Alert> {
        val url = url(
            "api/alerts",
            listOf("state" to state, "limit" to limit.toString(), "offset" to offset.toString()),
        )
        return execute(request(url)) { response ->
            val alerts = decode(response, ListSerializer(Alert.serializer()).nullable).orEmpty()
            Page(alerts, response.header("X-Total-Count")?.toIntOrNull() ?: alerts.size)
        }
    }

    suspend fun alert(id: Long): Alert = get("api/alerts/$id")

    suspend fun acknowledge(id: Long) {
        send("POST", url("api/alerts", id.toString(), "acknowledge"))
    }

    suspend fun unacknowledge(id: Long) {
        send("DELETE", url("api/alerts", id.toString(), "acknowledge"))
    }

    suspend fun alertRule(id: Long): AlertRule = get("api/alert-rules/$id")

    /** Holds back a rule's notifications for [seconds], at most 30 days. */
    suspend fun snoozeRule(id: Long, seconds: Long) {
        send("POST", url("api/alert-rules", id.toString(), "snooze"), buildJsonObject { put("for_s", seconds) })
    }

    suspend fun unsnoozeRule(id: Long) {
        send("DELETE", url("api/alert-rules", id.toString(), "snooze"))
    }

    suspend fun notificationChannels(): List<NotificationChannel> = getList("api/notification-channels")

    /** Ends the session the cookie jar holds for this server. */
    suspend fun signOut() {
        send("POST", url("auth/logout"))
    }

    // -- Plumbing -----------------------------------------------------------

    private suspend inline fun <reified T> get(path: String, params: List<Pair<String, String?>> = emptyList()): T =
        execute(request(url(path, params))) { decode(it, serializer<T>()) }

    private suspend inline fun <reified T> getList(path: String, params: List<Pair<String, String?>> = emptyList()): List<T> =
        execute(request(url(path, params))) { decode(it, ListSerializer(serializer<T>()).nullable) }.orEmpty()

    private suspend fun send(method: String, url: HttpUrl, body: JsonObject? = null) {
        send<Unit>(method, url, body, null)
    }

    private suspend fun <T> send(
        method: String,
        url: HttpUrl,
        body: JsonObject?,
        deserializer: DeserializationStrategy<T>?,
    ): T? {
        val requestBody: RequestBody? = body?.toString()?.toRequestBody(JSON)
            ?: if (method == "POST" || method == "PUT") ByteArray(0).toRequestBody(null) else null
        return execute(request(url).method(method, requestBody)) { response ->
            deserializer?.let { decode(response, it) }
        }
    }

    private fun request(url: HttpUrl): Request.Builder = Request.Builder()
        .url(url)
        .header("Accept", "application/json")
        .header("User-Agent", userAgent)
        .apply { token?.let { header("Authorization", "Bearer $it") } }

    /** [path] under the base URL (which may have a path of its own), with [segments] after it. */
    internal fun url(path: String, vararg segments: String): HttpUrl = baseUrl.newBuilder()
        .addPathSegments(path)
        .apply { segments.forEach { addPathSegment(it) } }
        .build()

    internal fun url(path: String, params: List<Pair<String, String?>>): HttpUrl = url(path).newBuilder()
        .apply { params.forEach { (key, value) -> if (!value.isNullOrEmpty()) addQueryParameter(key, value) } }
        .build()

    private fun <T> decode(response: Response, deserializer: DeserializationStrategy<T>): T =
        NetmonJson.decodeFromString(deserializer, response.body.string())

    // OkHttp calls back once the headers are in; the body is still to be read
    // from the socket, which Android doesn't allow on the main thread.
    private suspend fun <T> execute(builder: Request.Builder, read: (Response) -> T): T = withContext(io) {
        val request = builder.build()
        client.newCall(request).await().use { response ->
            if (!response.isSuccessful) throw errorOf(request, response)
            read(response)
        }
    }

    private fun errorOf(request: Request, response: Response): ApiException {
        // The API answers errors with {"error": "..."}; proxies in front of it may not.
        val reason = runCatching {
            NetmonJson.parseToJsonElement(response.body.string()).jsonObject["error"]?.jsonPrimitive?.contentOrNull
        }.getOrNull()
        val path = request.url.encodedPath
        return ApiException(
            response.code,
            reason,
            "${request.method} $path failed with ${response.code}" + (reason?.let { ": $it" } ?: ""),
        )
    }

    companion object {
        private val JSON = "application/json".toMediaType()
    }
}

private fun Filter.params(): List<Pair<String, String?>> = listOf(
    "mac" to mac,
    "ip" to ip,
    "network" to network?.toString(),
    "from" to from?.truncatedTo(ChronoUnit.SECONDS)?.toString(),
    "to" to to?.truncatedTo(ChronoUnit.SECONDS)?.toString(),
)

/** Runs the call without blocking, and cancels it when the coroutine is. */
suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            continuation.resume(response) { _, value, _ -> value.close() }
        }

        override fun onFailure(call: Call, e: IOException) {
            continuation.resumeWithException(e)
        }
    })
}
