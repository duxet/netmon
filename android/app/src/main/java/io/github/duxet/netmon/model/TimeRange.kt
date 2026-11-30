package io.github.duxet.netmon.model

import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/** The time ranges every page can show, as the web UI's range filter offers them. */
enum class TimeRange(val key: String, val label: String, val short: String, val hours: Long?) {
    Hour("1h", "Last hour", "1h", 1),
    Day("24h", "Last 24 hours", "24h", 24),
    Week("7d", "Last 7 days", "7d", 24 * 7),
    Month("30d", "Last 30 days", "30d", 24 * 30),
    All("all", "All time", "All", null);

    /** The last hour is drawn per minute, which netmon keeps for the last hour or two. */
    val perMinute: Boolean get() = this == Hour

    /** "last 7 days", "all time": for use inside a sentence. */
    val phrase: String get() = label.lowercase()

    /**
     * Start of the window drawn: whole hours ending with the current one, which
     * also matches netmon's hourly rollups, or for the last hour whole minutes.
     * Null for all time.
     */
    fun start(now: Instant): Instant? {
        val hours = hours ?: return null
        return if (perMinute) {
            now.truncatedTo(ChronoUnit.MINUTES).plus(MINUTE).minus(Duration.ofHours(hours))
        } else {
            now.truncatedTo(ChronoUnit.HOURS).plus(HOUR).minus(Duration.ofHours(hours))
        }
    }

    /** End of the window drawn, exclusive: the end of the current minute or hour. */
    fun end(now: Instant): Instant =
        if (perMinute) now.truncatedTo(ChronoUnit.MINUTES).plus(MINUTE) else now.truncatedTo(ChronoUnit.HOURS).plus(HOUR)

    /**
     * Like [start], but including the window before (to compare with it) and a
     * day before that, which tells whether that window was monitored throughout.
     */
    fun startWithPrevious(now: Instant): Instant? {
        val start = start(now) ?: return null
        val span = Duration.between(start, end(now))
        return start.minus(span).minus(Duration.ofDays(1))
    }

    companion object {
        fun fromKey(key: String?): TimeRange? = entries.find { it.key == key }

        private val MINUTE: Duration = Duration.ofMinutes(1)
        private val HOUR: Duration = Duration.ofHours(1)
    }
}
