package io.github.duxet.netmon.model

import io.github.duxet.netmon.data.TrafficMeasurement
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrafficSeriesTest {
    private val now = Instant.parse("2026-11-24T14:23:45Z")
    private val utc = ZoneOffset.UTC

    private fun hour(at: String, download: Long, upload: Long, hours: Int = 1) =
        TrafficMeasurement(download, upload, Instant.parse(at), hours)

    @Test
    fun `ranges end with the current hour, or minute for the last hour`() {
        assertEquals(Instant.parse("2026-11-23T15:00:00Z"), TimeRange.Day.start(now))
        assertEquals(Instant.parse("2026-11-24T15:00:00Z"), TimeRange.Day.end(now))
        assertEquals(Instant.parse("2026-11-24T13:24:00Z"), TimeRange.Hour.start(now))
        assertEquals(Instant.parse("2026-11-24T14:24:00Z"), TimeRange.Hour.end(now))
        assertNull(TimeRange.All.start(now))
        // The window before, and a day before that.
        assertEquals(Instant.parse("2026-11-21T15:00:00Z"), TimeRange.Day.startWithPrevious(now))
    }

    @Test
    fun `a day is 24 hourly buckets with the traffic in its hours`() {
        val series = buildTrafficSeries(
            listOf(
                hour("2026-11-24T14:00:00Z", 100, 10),
                hour("2026-11-24T10:00:00Z", 50, 5),
                hour("2026-11-23T15:00:00Z", 1, 1),
                // Before the range: not in the totals.
                hour("2026-11-23T14:00:00Z", 1000, 1000),
            ),
            TimeRange.Day,
            now,
            utc,
        )
        assertEquals(Granularity.Hour, series.granularity)
        assertEquals(24, series.buckets.size)
        assertEquals(Instant.parse("2026-11-23T15:00:00Z"), series.buckets.first().time)
        assertEquals(100L, series.buckets.last().download)
        assertEquals(Totals(151, 16), series.totals)
        assertEquals(Peak(Instant.parse("2026-11-24T14:00:00Z"), 110), series.peak)
        assertTrue(series.hasData)
        assertTrue(series.spansDays.not())
        // Monitoring began within the previous window, so there is nothing to compare with.
        assertNull(series.previous)
        assertEquals(110.0 + 55.0 + 2.0, series.hourOfDay.sum(), 0.001)
    }

    @Test
    fun `the previous window is compared when it was monitored throughout`() {
        val series = buildTrafficSeries(
            listOf(
                hour("2026-11-24T14:00:00Z", 200, 20),
                hour("2026-11-23T12:00:00Z", 100, 10),
                hour("2026-11-21T12:00:00Z", 1, 1),
            ),
            TimeRange.Day,
            now,
            utc,
        )
        assertEquals(Totals(100, 10), series.previous)
    }

    @Test
    fun `the last hour is per minute`() {
        val series = buildTrafficSeries(
            listOf(TrafficMeasurement(5, 1, Instant.parse("2026-11-24T14:23:00Z"))),
            TimeRange.Hour,
            now,
            utc,
        )
        assertEquals(Granularity.Minute, series.granularity)
        assertEquals(60, series.buckets.size)
        assertEquals(5L, series.buckets.last().download)
    }

    @Test
    fun `thirty days are per local day, rolled-up days included`() {
        val series = buildTrafficSeries(
            listOf(
                hour("2026-11-24T01:00:00Z", 10, 1),
                hour("2026-11-24T13:00:00Z", 10, 1),
                hour("2026-11-01T00:00:00Z", 500, 50, hours = 24),
            ),
            TimeRange.Month,
            now,
            utc,
        )
        assertEquals(Granularity.Day, series.granularity)
        assertEquals(Instant.parse("2026-11-24T00:00:00Z"), series.buckets.last().time)
        assertEquals(20L, series.buckets.last().download)
        assertEquals(500L, series.buckets.first { it.time == Instant.parse("2026-11-01T00:00:00Z") }.download)
        assertTrue(series.spansDays)
        // A rolled-up day says nothing about its hours.
        assertEquals(Peak(Instant.parse("2026-11-24T01:00:00Z"), 11), series.peak)
    }

    @Test
    fun `all time starts with the first measurement`() {
        val series = buildTrafficSeries(listOf(hour("2026-11-20T08:00:00Z", 1, 1)), TimeRange.All, now, utc)
        assertEquals(Instant.parse("2026-11-20T08:00:00Z"), series.start)
        assertEquals(Duration.ofDays(4).plusHours(7), Duration.between(series.start, series.end))
    }

    @Test
    fun `no measurements are no data`() {
        val series = buildTrafficSeries(emptyList(), TimeRange.Week, now, utc)
        assertFalse(series.hasData)
        assertEquals(24 * 7, series.buckets.size)
        assertNull(series.peak)
    }
}
