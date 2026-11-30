package io.github.duxet.netmon.model

import io.github.duxet.netmon.data.Client
import io.github.duxet.netmon.data.Endpoint
import io.github.duxet.netmon.data.Flow
import io.github.duxet.netmon.data.KnownDevice
import io.github.duxet.netmon.data.Traffic
import io.github.duxet.netmon.data.UniFiClient
import io.github.duxet.netmon.ui.components.niceTicks
import java.time.Instant
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {
    private val us = Locale.US

    @Test
    fun `bytes use decimal units with one decimal`() {
        assertEquals("0 B", formatBytes(0, locale = us))
        assertEquals("999 B", formatBytes(999, locale = us))
        assertEquals("1.5 kB", formatBytes(1500, locale = us))
        assertEquals("1 MB", formatBytes(1_000_000, locale = us))
        assertEquals("2.3 GB", formatBytes(2_345_678_901, locale = us))
        assertEquals("2 GB", formatBytes(2_345_678_901, digits = 0, locale = us))
        assertEquals("1.2 EB", formatBytes(1_234_567_890_123_456_789, locale = us))
        assertEquals("1,5 kB", formatBytes(1500, locale = Locale.GERMANY))
    }

    @Test
    fun `rates are in bits per second`() {
        assertEquals("8 kbit/s", formatRate(1000.0, us))
        assertEquals("12.4 Mbit/s", formatRate(1_550_000.0, us))
        assertEquals("0 b/s", formatRate(0.0, us))
        assertEquals("—", formatAverageRate(100, 0.0, us))
        assertEquals("8 b/s", formatAverageRate(10, 10.0, us))
    }

    @Test
    fun `deltas have a sign`() {
        assertEquals("+12%", formatDelta(0.12, us))
        assertEquals("−5%", formatDelta(-0.05, us))
        assertEquals("0%", formatDelta(0.0, us))
    }

    @Test
    fun `compact numbers`() {
        assertEquals("999", formatCompact(999, us))
        assertEquals("1.2K", formatCompact(1234, us))
        assertEquals("3.5M", formatCompact(3_456_789, us))
    }

    @Test
    fun `relative times and durations`() {
        val now = Instant.parse("2026-11-24T08:00:00Z")
        assertEquals("just now", formatRelative(now.minusSeconds(10), now))
        assertEquals("5 min ago", formatRelative(now.minusSeconds(300), now))
        assertEquals("3 h ago", formatRelative(now.minusSeconds(3 * 3600), now))
        assertEquals("1 day ago", formatRelative(now.minusSeconds(86_400), now))
        assertEquals("in 10 min", formatRelative(now.plusSeconds(600), now))
        assertEquals("15 minutes", formatDuration(900))
        assertEquals("1 hour", formatDuration(3600))
        assertEquals("8 hours", formatDuration(8 * 3600))
        assertEquals("7 days", formatDuration(7 * 86_400))
    }

    @Test
    fun `axis ticks are round`() {
        assertEquals(listOf(0.0, 250.0, 500.0, 750.0, 1000.0), niceTicks(900.0))
        assertEquals(listOf(0.0, 1.0), niceTicks(0.0))
    }
}

class DevicesTest {
    private fun client(mac: String, ip: String, download: Long, upload: Long, name: String? = null, hostname: String? = null, network: Long? = null) =
        Client(
            name = name,
            hostname = hostname,
            networkId = network,
            endpoint = Endpoint(mac, ip),
            traffic = Traffic(inBytes = download, outBytes = upload),
        )

    @Test
    fun `client rows are grouped into devices by MAC address`() {
        val devices = groupDevices(
            listOf(
                client("AA:BB:CC:DD:EE:01", "192.168.1.10", 100, 10, network = 1),
                client("aa-bb-cc-dd-ee-01", "fd00::10", 1000, 100, hostname = "laptop.lan.", network = 2),
                client("aa:bb:cc:dd:ee:02", "192.168.1.11", 5, 5, name = "TV"),
            ),
        )
        assertEquals(listOf("aa:bb:cc:dd:ee:01", "aa:bb:cc:dd:ee:02"), devices.map { it.mac })
        val laptop = devices.first()
        assertEquals(1100L, laptop.download)
        assertEquals(110L, laptop.upload)
        assertEquals(listOf("fd00::10", "192.168.1.10"), laptop.addresses.map { it.ip })
        assertEquals(listOf(2L, 1L), laptop.networks)
        assertEquals("laptop.lan", laptop.label)
        assertEquals("TV", devices[1].label)
    }

    @Test
    fun `UniFi's name comes before the hostname`() {
        val device = groupDevices(
            listOf(client("aa:bb:cc:dd:ee:01", "192.168.1.10", 1, 1, hostname = "esp.lan.").copy(uniFi = UniFiClient(name = "Plug"))),
        ).single()
        assertEquals("Plug", device.label)
    }

    @Test
    fun `MAC addresses`() {
        assertTrue(isMacAddress("aa:bb:cc:dd:ee:ff"))
        assertTrue(isMacAddress("AA-BB-CC-DD-EE-FF"))
        assertFalse(isMacAddress("192.168.1.1"))
        assertTrue(isRandomizedMac("da:a1:19:00:00:01"))
        assertFalse(isRandomizedMac("a8:20:66:00:00:01"))
        assertEquals("aa:bb:cc:dd:ee:ff", normalizeMac("AA-BB-CC-DD-EE-FF"))
    }

    @Test
    fun `known devices are called by their best name`() {
        assertEquals("Phone", KnownDevice("aa", name = "Phone", hostname = "x.lan.").label())
        assertEquals("x.lan", KnownDevice("aa", hostname = "x.lan.").label())
        assertEquals("Apple, Inc. device", KnownDevice("aa", vendor = "Apple, Inc.").label())
        assertEquals("aa", KnownDevice("aa").label())
    }
}

class FlowsTest {
    private val laptop = Endpoint("aa:bb:cc:dd:ee:01", "192.168.1.10")
    private val remote = Endpoint("", "1.1.1.1")

    @Test
    fun `a flow the subject opened is seen as is`() {
        val flow = Flow(laptop, remote, 6, 443, Traffic(inBytes = 1000, outBytes = 10, inPackets = 3, outPackets = 2))
        val seen = flow.fromSide(Subject.parse("AA:BB:CC:DD:EE:01"))
        assertTrue(seen.outbound)
        assertEquals("1.1.1.1", seen.peer.ipAddress)
        assertEquals(1000L, seen.download)
        assertEquals(10L, seen.upload)
        assertEquals(5L, seen.packets)
    }

    @Test
    fun `a flow the peer opened is turned around`() {
        val flow = Flow(remote, laptop, 6, 22, Traffic(inBytes = 1000, outBytes = 10))
        val seen = flow.fromSide(Subject.parse("aa:bb:cc:dd:ee:01"))
        assertFalse(seen.outbound)
        assertEquals("1.1.1.1", seen.peer.ipAddress)
        assertEquals(10L, seen.download)
        assertEquals(1000L, seen.upload)
    }

    @Test
    fun `a remote host's flows are seen from its side`() {
        val flow = Flow(laptop, remote, 17, 53, Traffic(inBytes = 100, outBytes = 40))
        val seen = flow.fromSide(Subject.parse("1.1.1.1"))
        assertFalse(seen.outbound)
        assertEquals("192.168.1.10", seen.peer.ipAddress)
        assertEquals(40L, seen.download)
    }
}

class ServicesTest {
    @Test
    fun `services are named by protocol and port`() {
        assertEquals("HTTPS · TCP 443", serviceLabel(6, 443))
        assertEquals("QUIC · UDP 443", serviceLabel(17, 443))
        assertEquals("TCP 8123", serviceLabel(6, 8123))
        assertEquals("ICMP", serviceLabel(1, 0))
        assertEquals("IP 99", protocolName(99))
        assertEquals("DNS · UDP 53", serviceKeyLabel("17/53"))
    }

    @Test
    fun `countries and autonomous systems`() {
        assertEquals("🇩🇪", countryFlag("de"))
        assertEquals("", countryFlag("EU1"))
        assertEquals("Germany", countryName("DE", Locale.US))
        assertEquals("AS15169 · GOOGLE", asnLabel(15169, "GOOGLE"))
        assertEquals("AS15169", asnLabel("15169"))
    }
}
