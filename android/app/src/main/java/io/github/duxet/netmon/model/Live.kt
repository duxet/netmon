package io.github.duxet.netmon.model

import io.github.duxet.netmon.data.LiveSample
import java.time.Duration
import java.time.Instant

// A port of client/src/lib/live.ts: turns the samples of /api/live into what
// the live page shows, as pure functions of their arguments.

/** How much history the page keeps; netmon keeps the same. */
val LIVE_WINDOW: Duration = Duration.ofMinutes(2)

/** How often the page asks for new samples. */
val LIVE_POLL: Duration = Duration.ofSeconds(1)

/**
 * A longer silence than this between two samples means measuring stopped in
 * between (nobody was looking, or netmon restarted), so what came before says
 * nothing about now.
 */
val LIVE_MAX_GAP: Duration = Duration.ofSeconds(10)

/** A device is active for this long after its last traffic. */
val LIVE_ACTIVE: Duration = Duration.ofSeconds(10)

/**
 * Adds the samples a poll returned to the ones already known, keeping the last
 * [LIVE_WINDOW] of them. Returns [current] itself when nothing was added.
 */
fun mergeSamples(current: List<LiveSample>, incoming: List<LiveSample>): List<LiveSample> {
    val knownTime = current.lastOrNull()?.instant

    // A poll asks for what is after the newest sample, but a slow one can
    // overlap with the next.
    val fresh = incoming.filter { knownTime == null || it.instant > knownTime }
    if (fresh.isEmpty()) return current

    val restart = knownTime == null || Duration.between(knownTime, fresh.first().instant) > LIVE_MAX_GAP
    val merged = if (restart) fresh else current + fresh

    val cutoff = merged.last().instant.minus(LIVE_WINDOW)
    val first = merged.indexOfFirst { it.instant >= cutoff }
    return if (first > 0) merged.subList(first, merged.size).toList() else merged
}

/** Traffic in bytes per second at a moment. */
data class LivePoint(val time: Instant, val download: Long, val upload: Long)

data class LiveDeviceSeries(
    val mac: String,
    /** The last address the device was seen with, if netmon knew one. */
    val ip: String?,
    /** The rate in the newest sample; zero when the device was quiet in it. */
    val download: Long,
    val upload: Long,
    /** Whether it had traffic during the last [LIVE_ACTIVE]. */
    val active: Boolean,
    /** Its busiest second of the window, in either direction. */
    val peak: Long,
    /** Its rate in every sample of the window, zero where it was quiet. */
    val points: List<LivePoint>,
    /** What the list is ordered by: its traffic of the last [LIVE_ACTIVE]. */
    val recent: Long,
    /** Its traffic over the whole window; the tie breaker for [recent]. */
    val weight: Long,
)

data class LiveView(
    val total: List<LivePoint> = emptyList(),
    val devices: List<LiveDeviceSeries> = emptyList(),
    /** Time of the newest sample; null before there is one. */
    val newest: Instant? = null,
    /** Devices that are active. */
    val active: Int = 0,
    val peakDownload: Long = 0,
    val peakUpload: Long = 0,
)

fun buildLiveView(samples: List<LiveSample>): LiveView {
    if (samples.isEmpty()) return LiveView()

    val times = samples.map { it.instant }
    val newest = times.last()
    val count = samples.size

    class Entry(var ip: String?, val download: LongArray, val upload: LongArray)

    val byMac = LinkedHashMap<String, Entry>()
    val totalDownload = LongArray(count)
    val totalUpload = LongArray(count)

    samples.forEachIndexed { i, sample ->
        for (device in sample.devices) {
            val entry = byMac.getOrPut(device.macAddress) { Entry(null, LongArray(count), LongArray(count)) }
            entry.download[i] = device.download
            entry.upload[i] = device.upload
            if (device.ipAddress.isNotEmpty()) entry.ip = device.ipAddress
            totalDownload[i] += device.download
            totalUpload[i] += device.upload
        }
    }

    val devices = byMac.map { (mac, entry) ->
        val points = times.mapIndexed { i, time -> LivePoint(time, entry.download[i], entry.upload[i]) }
        var recent = 0L
        var weight = 0L
        var peak = 0L
        for (point in points) {
            val rate = point.download + point.upload
            weight += rate
            if (Duration.between(point.time, newest) < LIVE_ACTIVE) recent += rate
            peak = maxOf(peak, point.download, point.upload)
        }
        val last = points.last()
        LiveDeviceSeries(mac, entry.ip, last.download, last.upload, recent > 0, peak, points, recent, weight)
    }.sortedWith(
        compareByDescending<LiveDeviceSeries> { it.recent }.thenByDescending { it.weight }.thenBy { it.mac },
    )

    return LiveView(
        total = times.mapIndexed { i, time -> LivePoint(time, totalDownload[i], totalUpload[i]) },
        devices = devices,
        newest = newest,
        active = devices.count { it.active },
        peakDownload = totalDownload.maxOrNull() ?: 0,
        peakUpload = totalUpload.maxOrNull() ?: 0,
    )
}
