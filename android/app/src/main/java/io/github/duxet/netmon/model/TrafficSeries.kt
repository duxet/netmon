package io.github.duxet.netmon.model

import io.github.duxet.netmon.data.TrafficMeasurement
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

// A port of client/src/lib/timeseries.ts, so that the app's numbers are the
// web UI's: the same buckets, totals, comparison and busiest hours.

enum class Granularity { Minute, Hour, Day }

data class Totals(val download: Long = 0, val upload: Long = 0) {
    val total: Long get() = download + upload
}

data class Bucket(val time: Instant, val download: Long, val upload: Long) {
    val total: Long get() = download + upload
}

data class Peak(val time: Instant, val total: Long)

data class TrafficSeries(
    val granularity: Granularity,
    /** Start and end of the window drawn. */
    val start: Instant,
    val end: Instant,
    /** Whether the window spans more than a day, so that labels show dates. */
    val spansDays: Boolean,
    val buckets: List<Bucket>,
    val totals: Totals,
    /** Totals of the window of equal length right before, when it was monitored throughout. */
    val previous: Totals?,
    /** The busiest hour (or minute) with traffic. */
    val peak: Peak?,
    /** Average bytes in each hour of the day, 0 to 23 in local time. */
    val hourOfDay: List<Double>,
    /** Seconds of the window that had monitoring, for average rates. */
    val coveredSeconds: Double,
) {
    val hasData: Boolean get() = totals.total > 0
}

private data class Point(val time: Instant, val download: Long, val upload: Long, val hours: Int)

private val MINUTE = Duration.ofMinutes(1)
private val HOUR = Duration.ofHours(1)
private val DAY = Duration.ofDays(1)

fun buildTrafficSeries(
    measurements: List<TrafficMeasurement>,
    range: TimeRange,
    now: Instant,
    zone: ZoneId = ZoneId.systemDefault(),
): TrafficSeries {
    // Traffic is counted from the client's or the whole network's side: "In" is
    // download, whichever end opened the connection.
    val points = measurements
        .map { Point(it.date, it.inBytes, it.outBytes, it.hours) }
        .sortedBy { it.time }

    val unit = if (range.perMinute) MINUTE else HOUR
    val unitChrono = if (range.perMinute) ChronoUnit.MINUTES else ChronoUnit.HOURS
    val first = points.firstOrNull()?.time

    val end = now.truncatedTo(unitChrono).plus(unit)
    val start = range.hours?.let { end.minus(Duration.ofHours(it)) }
        ?: (first ?: end.minus(DAY)).truncatedTo(ChronoUnit.HOURS)
    val span = Duration.between(start, end)
    val inRange = points.filter { it.time >= start && it.time < end }

    val granularity = when {
        range.perMinute -> Granularity.Minute
        span > Duration.ofDays(7) -> Granularity.Day
        else -> Granularity.Hour
    }

    val buckets = if (granularity != Granularity.Day) {
        val step = if (granularity == Granularity.Minute) MINUTE else HOUR
        val count = (span.toMillis() / step.toMillis()).toInt()
        val download = LongArray(count)
        val upload = LongArray(count)
        for (point in inRange) {
            val index = (Duration.between(start, point.time).toMillis() / step.toMillis()).toInt()
            if (index in 0 until count) {
                download[index] += point.download
                upload[index] += point.upload
            }
        }
        List(count) { Bucket(start.plus(step.multipliedBy(it.toLong())), download[it], upload[it]) }
    } else {
        // Days are the viewer's local days, which hourly data can be split into.
        val days = mutableListOf<java.time.LocalDate>()
        var day = start.atZone(zone).toLocalDate()
        while (day.atStartOfDay(zone).toInstant() < end) {
            days += day
            day = day.plusDays(1)
        }
        val index = days.withIndex().associate { (i, d) -> d to i }
        val download = LongArray(days.size)
        val upload = LongArray(days.size)
        for (point in inRange) {
            val i = index[point.time.atZone(zone).toLocalDate()] ?: continue
            download[i] += point.download
            upload[i] += point.upload
        }
        days.mapIndexed { i, d -> Bucket(d.atStartOfDay(zone).toInstant(), download[i], upload[i]) }
    }

    // Compare only with a previous window that was monitored throughout: data
    // from before it began (see TimeRange.startWithPrevious) shows it was.
    val previous = if (range.hours != null && first != null && first < start.minus(span)) {
        points.filter { it.time >= start.minus(span) && it.time < start }.totals()
    } else {
        null
    }

    // Days whose hours were rolled up say nothing about their hours.
    val hourly = inRange.filter { it.hours <= 1 }
    val peak = hourly
        .filter { it.download + it.upload > 0 }
        .maxByOrNull { it.download + it.upload }
        ?.let { Peak(it.time, it.download + it.upload) }

    val coveredFrom = maxOf(start, first ?: start)
    val coveredMillis = maxOf(HOUR.toMillis(), Duration.between(coveredFrom, minOf(now, end)).toMillis())
    val coveredSeconds = coveredMillis / 1000.0
    val days = maxOf(1.0, coveredMillis.toDouble() / DAY.toMillis())

    val hourSums = DoubleArray(24)
    for (point in hourly) {
        hourSums[point.time.atZone(zone).hour] += (point.download + point.upload).toDouble()
    }
    val hourlyDays = if (hourly.size == inRange.size) {
        days
    } else {
        val coverage = if (hourly.isEmpty()) {
            HOUR.toMillis()
        } else {
            maxOf(HOUR.toMillis(), Duration.between(hourly.first().time, minOf(now, end)).toMillis())
        }
        maxOf(1.0, coverage.toDouble() / DAY.toMillis())
    }

    return TrafficSeries(
        granularity = granularity,
        start = start,
        end = end,
        spansDays = span > DAY,
        buckets = buckets,
        totals = inRange.totals(),
        previous = previous,
        peak = peak,
        hourOfDay = hourSums.map { it / hourlyDays },
        coveredSeconds = coveredSeconds,
    )
}

private fun List<Point>.totals() = Totals(sumOf { it.download }, sumOf { it.upload })
