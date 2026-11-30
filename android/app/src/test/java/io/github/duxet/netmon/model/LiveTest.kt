package io.github.duxet.netmon.model

import io.github.duxet.netmon.data.LiveDevice
import io.github.duxet.netmon.data.LiveSample
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTest {
    private val start = Instant.parse("2026-11-24T08:00:00Z")

    private fun sample(second: Long, vararg devices: LiveDevice) = LiveSample(start.plusSeconds(second).toString(), devices.toList())

    private fun device(mac: String, download: Long, upload: Long = 0, ip: String = "") = LiveDevice(mac, ip, download, upload)

    @Test
    fun `new samples are added after the known ones`() {
        val first = listOf(sample(1), sample(2))
        val merged = mergeSamples(first, listOf(sample(2), sample(3)))
        assertEquals(listOf(1L, 2L, 3L), merged.map { it.instant.epochSecond - start.epochSecond })
    }

    @Test
    fun `nothing new keeps the same list`() {
        val first = listOf(sample(1), sample(2))
        assertSame(first, mergeSamples(first, listOf(sample(1))))
        assertSame(first, mergeSamples(first, emptyList()))
    }

    @Test
    fun `a long silence starts over`() {
        val merged = mergeSamples(listOf(sample(1), sample(2)), listOf(sample(30), sample(31)))
        assertEquals(listOf(30L, 31L), merged.map { it.instant.epochSecond - start.epochSecond })
    }

    @Test
    fun `only the last two minutes are kept`() {
        var samples = emptyList<LiveSample>()
        for (second in 0L..200L) samples = mergeSamples(samples, listOf(sample(second)))
        assertEquals(121, samples.size)
        assertEquals(80L, samples.first().instant.epochSecond - start.epochSecond)
    }

    @Test
    fun `devices are ordered by their recent traffic, and the network's adds up`() {
        val samples = listOf(
            sample(1, device("aa", 1000), device("bb", 10)),
            sample(2, device("bb", 50, ip = "192.168.1.5")),
            sample(20, device("cc", 5, 5)),
        )
        val view = buildLiveView(samples)
        // cc is the only one with recent traffic; the others go by their traffic in the window.
        assertEquals(listOf("cc", "aa", "bb"), view.devices.map { it.mac })
        assertEquals(1, view.active)
        assertEquals(1010L, view.peakDownload)
        val bb = view.devices.first { it.mac == "bb" }
        assertEquals("192.168.1.5", bb.ip)
        assertEquals(0L, bb.download)
        assertFalse(bb.active)
        assertEquals(50L, bb.peak)
        assertEquals(listOf(10L, 50L, 0L), bb.points.map { it.download })
        assertTrue(view.devices.first().active)
    }

    @Test
    fun `no samples are an empty view`() {
        val view = buildLiveView(emptyList())
        assertTrue(view.devices.isEmpty())
        assertEquals(null, view.newest)
    }
}
