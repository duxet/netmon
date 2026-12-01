package io.github.duxet.netmon.data

import java.time.Instant
import java.util.Collections
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class NetmonApiTest {
    private val server = MockWebServer()
    private lateinit var api: NetmonApi

    @Before
    fun start() {
        server.start()
        api = NetmonApi(server.url("/"), OkHttpClient())
    }

    @After
    fun stop() {
        server.close()
    }

    private fun json(body: String, code: Int = 200, headers: Map<String, String> = emptyMap()) {
        server.enqueue(
            MockResponse.Builder()
                .code(code)
                .headers(Headers.Builder().add("Content-Type", "application/json").apply { headers.forEach { (k, v) -> add(k, v) } }.build())
                .body(body)
                .build(),
        )
    }

    @Test
    fun `clients are read with Go's field names and nulls`() = runTest {
        json(
            """
            [{"Name": null, "Icon": "laptop", "Hostname": "mac.lan.", "Vendor": "Apple, Inc.", "NetworkID": 2, "UniFi": null,
              "Endpoint": {"MACAddress": "aa:bb:cc:dd:ee:ff", "IPAddress": "192.168.1.20", "Country": null},
              "Traffic": {"InBytes": 1000, "InPackets": 10, "OutBytes": 200, "OutPackets": 5}, "Extra": true}]
            """,
        )
        val clients = api.clients(Filter(from = Instant.parse("2026-11-24T08:00:00.123Z")))
        val client = clients.single()
        assertNull(client.name)
        assertEquals("laptop", client.icon)
        assertEquals(2L, client.networkId)
        assertEquals("aa:bb:cc:dd:ee:ff", client.endpoint.macAddress)
        assertEquals(1000L, client.traffic.inBytes)

        val request = server.takeRequest()
        assertEquals("/api/clients", request.url.encodedPath)
        // Whole seconds, as RFC 3339.
        assertEquals("2026-11-24T08:00:00Z", request.url.queryParameter("from"))
        assertNull(request.headers["Authorization"])
    }

    @Test
    fun `an empty list is null in Go`() = runTest {
        json("null")
        assertEquals(emptyList<Client>(), api.clients())
    }

    @Test
    fun `null slices inside objects become empty lists`() = runTest {
        json("""{"Download": 5, "Upload": 1, "TopPeers": {"Items": null, "Rest": {"Key": "", "Download": 0}}, "Services": {"Items": null}}""")
        val summary = api.flowSummary(Filter(mac = "aa:bb:cc:dd:ee:ff"), top = 7)
        assertEquals(5L, summary.download)
        assertTrue(summary.topPeers.items.isEmpty())
        assertTrue(summary.countries.items.isEmpty())
        val request = server.takeRequest()
        assertEquals("aa:bb:cc:dd:ee:ff", request.url.queryParameter("mac"))
        assertEquals("7", request.url.queryParameter("top"))
    }

    @Test
    fun `times with the server's offset are read`() = runTest {
        json("""[{"InBytes": 1, "OutBytes": 2, "Date": "2026-11-24T09:00:00+01:00", "Hours": 1}]""")
        val measurement = api.traffic(perMinute = true).single()
        assertEquals(Instant.parse("2026-11-24T08:00:00Z"), measurement.date)
        assertEquals("minute", server.takeRequest().url.queryParameter("interval"))
    }

    @Test
    fun `flow pages tell the total from X-Total-Count`() = runTest {
        json(
            """[{"Source": {"MACAddress": "aa:bb:cc:dd:ee:ff", "IPAddress": "192.168.1.20"},
                 "Destination": {"MACAddress": "", "IPAddress": "1.1.1.1", "Country": "AU", "ASN": {"Number": 13335, "Organization": "CLOUDFLARENET"}, "Domain": "one.one.one.one"},
                 "IPProto": 6, "Port": 443, "Traffic": {"InBytes": 10, "OutBytes": 5}}]""",
            headers = mapOf("X-Total-Count" to "42"),
        )
        val page = api.flows(Filter(network = 3), query = " 443 ", limit = 25, offset = 50)
        assertEquals(42, page.total)
        assertEquals(13335L, page.items.single().destination.asn?.number)
        val url = server.takeRequest().url
        assertEquals("3", url.queryParameter("network"))
        assertEquals("443", url.queryParameter("q"))
        assertEquals("total", url.queryParameter("sort"))
        assertEquals("desc", url.queryParameter("order"))
        assertEquals("25", url.queryParameter("limit"))
        assertEquals("50", url.queryParameter("offset"))
    }

    @Test
    fun `live samples keep their time as written`() = runTest {
        json("""[{"Time": "2026-11-24T08:00:01.250Z", "Devices": null}, {"Time": "2026-11-24T08:00:02.250Z", "Devices": [{"MACAddress": "aa:bb:cc:dd:ee:ff", "Download": 100, "Upload": 4}]}]""")
        val samples = api.live(since = "2026-11-24T08:00:00.250Z")
        assertEquals("2026-11-24T08:00:02.250Z", samples.last().time)
        assertTrue(samples.first().devices.isEmpty())
        assertEquals("2026-11-24T08:00:00.250Z", server.takeRequest().url.queryParameter("since"))
    }

    @Test
    fun `a token is sent as a bearer token`() = runTest {
        api = NetmonApi(server.url("/"), OkHttpClient(), token = "netmon_secret")
        json("""{"AuthEnabled": true, "User": {"Name": "Grafana", "Email": null}}""")
        val session = api.session()
        assertTrue(session.authEnabled)
        assertEquals("Grafana", session.user?.name)
        assertEquals("Bearer netmon_secret", server.takeRequest().headers["Authorization"])
    }

    @Test
    fun `errors carry the API's reason`() = runTest {
        json("""{"error": "API tokens can only read traffic"}""", code = 403)
        try {
            api.renameDevice("aa:bb:cc:dd:ee:ff", "Laptop")
            fail("expected an ApiException")
        } catch (e: ApiException) {
            assertEquals(403, e.status)
            assertTrue(e.forbidden)
            assertFalse(e.unauthorized)
            assertEquals("API tokens can only read traffic", e.reason)
        }
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        // netmon doesn't unescape %3A in paths.
        assertEquals("/api/devices/aa:bb:cc:dd:ee:ff/name", request.url.encodedPath)
        assertEquals("""{"name":"Laptop"}""", request.body?.utf8())
        assertEquals("application/json; charset=utf-8", request.headers["Content-Type"])
    }

    @Test
    fun `errors from a proxy without JSON still tell the status`() = runTest {
        server.enqueue(MockResponse.Builder().code(502).body("Bad Gateway").build())
        try {
            api.status()
            fail("expected an ApiException")
        } catch (e: ApiException) {
            assertEquals(502, e.status)
            assertNull(e.reason)
        }
    }

    @Test
    fun `alerts are paged with their total`() = runTest {
        json(
            """[{"ID": 7, "RuleID": 2, "RuleName": "New device", "State": "firing", "Severity": "critical", "Title": "New device", "Body": "…",
                 "Labels": {"mac": "aa:bb:cc:dd:ee:ff"}, "StartedAt": "2026-11-24T08:00:00Z", "AcknowledgedAt": null, "Deliveries": null}]""",
            headers = mapOf("X-Total-Count" to "1"),
        )
        val page = api.alerts(state = "firing", limit = 50)
        val alert = page.items.single()
        assertTrue(alert.firing)
        assertEquals("aa:bb:cc:dd:ee:ff", alert.labels["mac"])
        assertTrue(alert.deliveries.isEmpty())
        assertEquals("firing", server.takeRequest().url.queryParameter("state"))
    }

    /**
     * Android throws NetworkOnMainThreadException when the main thread reads
     * a socket, and ViewModels call the API from the main thread: bodies,
     * which arrive after OkHttp's callback, have to be read elsewhere.
     */
    @Test
    fun `responses are read off the thread that asked`() {
        val readers = Collections.synchronizedSet(mutableSetOf<Thread>())
        val client = OkHttpClient.Builder()
            .addNetworkInterceptor { chain ->
                val response = chain.proceed(chain.request())
                val body = response.body
                val recording = object : ForwardingSource(body.source()) {
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        readers += Thread.currentThread()
                        return super.read(sink, byteCount)
                    }
                }.buffer()
                response.newBuilder().body(recording.asResponseBody(body.contentType(), body.contentLength())).build()
            }
            .build()
        api = NetmonApi(server.url("/"), client)
        json("""{"Version": "1.2.3"}""")
        json("""{"error": "nope"}""", code = 500)

        val executor = Executors.newSingleThreadExecutor { Thread(it, "main") }
        try {
            val main = executor.asCoroutineDispatcher()
            val mainThread = runBlocking(main) { Thread.currentThread() }
            runBlocking(main) {
                assertEquals("1.2.3", api.status().version)
                assertEquals("nope", runCatching { api.status() }.exceptionOrNull()?.let { (it as ApiException).reason })
            }
            assertTrue(readers.isNotEmpty())
            assertFalse("read on the thread that asked", mainThread in readers)
        } finally {
            executor.shutdown()
        }
    }

    @Test
    fun `a base URL with a path keeps it`() = runTest {
        api = NetmonApi(server.url("/netmon/"), OkHttpClient())
        json("""{"Version": "1.2.3"}""")
        assertEquals("1.2.3", api.status().version)
        assertEquals("/netmon/api/status", server.takeRequest().url.encodedPath)
    }
}
