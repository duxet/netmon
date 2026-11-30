package io.github.duxet.netmon.model

import java.text.NumberFormat
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow

// Numbers as the web UI writes them, which uses pretty-bytes: decimal units
// (1 kB is 1000 bytes), with at most one decimal.

private val BYTE_UNITS = listOf("B", "kB", "MB", "GB", "TB", "PB", "EB")
private val BIT_UNITS = listOf("b", "kbit", "Mbit", "Gbit", "Tbit", "Pbit", "Ebit")

private fun scaled(value: Double, units: List<String>, digits: Int, locale: Locale): String {
    if (value < 1) {
        return "${number(value, if (value == 0.0) 0 else digits, locale)} ${units[0]}"
    }
    val exponent = min(floor(log10(value) / 3).toInt(), units.size - 1)
    val amount = value / 1000.0.pow(exponent)
    return "${number(amount, digits, locale)} ${units[exponent]}"
}

private fun number(value: Double, digits: Int, locale: Locale): String =
    NumberFormat.getNumberInstance(locale).apply {
        maximumFractionDigits = digits
        minimumFractionDigits = 0
    }.format(value)

/** "1.2 GB". */
fun formatBytes(bytes: Long, digits: Int = 1, locale: Locale = Locale.getDefault()): String =
    scaled(bytes.toDouble(), BYTE_UNITS, digits, locale)

/** A rate in bytes per second as bits per second: "12.4 Mbit/s". */
fun formatRate(bytesPerSecond: Double, locale: Locale = Locale.getDefault()): String =
    scaled(bytesPerSecond * 8, BIT_UNITS, 1, locale) + "/s"

/** The average rate of [bytes] over [seconds]: "12.4 Mbit/s", or a dash for no time. */
fun formatAverageRate(bytes: Long, seconds: Double, locale: Locale = Locale.getDefault()): String =
    if (seconds <= 0) "—" else formatRate(bytes / seconds, locale)

/** "1,234". */
fun formatNumber(value: Long, locale: Locale = Locale.getDefault()): String =
    NumberFormat.getIntegerInstance(locale).format(value)

/** "1.2K", "3.4M": for counts where only the magnitude matters. */
fun formatCompact(value: Long, locale: Locale = Locale.getDefault()): String {
    val units = listOf("", "K", "M", "B", "T")
    if (abs(value) < 1000) return formatNumber(value, locale)
    val exponent = min(floor(log10(abs(value).toDouble()) / 3).toInt(), units.size - 1)
    return number(value / 1000.0.pow(exponent), 1, locale) + units[exponent]
}

/** "+12%", "−5%", "0%": a change against the previous period. */
fun formatDelta(ratio: Double, locale: Locale = Locale.getDefault()): String {
    val percent = NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 0 }.format(abs(ratio))
    return when {
        ratio > 0.005 -> "+$percent"
        ratio < -0.005 -> "−$percent"
        else -> percent
    }
}

private fun formatter(pattern: String, locale: Locale) =
    DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, pattern), locale)

/** Localized date and time formats; they need Android's skeletons, so they live apart from the rest. */
class DateFormats(private val locale: Locale = Locale.getDefault(), private val zone: ZoneId = ZoneId.systemDefault()) {
    private val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    private val clock = DateTimeFormatter.ofLocalizedTime(FormatStyle.MEDIUM).withLocale(locale)
    private val day by lazy { formatter("MMMd", locale) }
    private val dayTime by lazy { formatter("EEEMMMdjmm", locale) }
    private val longDay by lazy { formatter("EEEMMMdyyyy", locale) }
    private val hourOfDay by lazy { formatter("j", locale) }
    private val dateTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)

    fun time(instant: Instant): String = time.format(instant.atZone(zone))
    fun clock(instant: Instant): String = clock.format(instant.atZone(zone))
    fun day(instant: Instant): String = day.format(instant.atZone(zone))
    fun dayTime(instant: Instant): String = dayTime.format(instant.atZone(zone))
    fun longDay(instant: Instant): String = longDay.format(instant.atZone(zone))
    fun dateTime(instant: Instant): String = dateTime.format(instant.atZone(zone))
    fun hourOfDay(hour: Int): String = hourOfDay.format(java.time.LocalTime.of(hour, 0))
}

/** "just now", "5 min ago", "3 h ago", "2 days ago", or "in 5 min" for times to come. */
fun formatRelative(instant: Instant, now: Instant): String {
    val seconds = Duration.between(instant, now).seconds
    val past = seconds >= 0
    val s = abs(seconds)
    val amount = when {
        s < 45 -> return "just now"
        s < 3600 -> "${(s + 30) / 60} min"
        s < 86_400 -> "${(s + 1800) / 3600} h"
        else -> ((s + 43_200) / 86_400).let { if (it == 1L) "1 day" else "$it days" }
    }
    return if (past) "$amount ago" else "in $amount"
}

/** A duration in words: "15 minutes", "1 hour", "2 days". */
fun formatDuration(seconds: Long): String = when {
    seconds % 86_400 == 0L && seconds >= 86_400 -> (seconds / 86_400).let { if (it == 1L) "1 day" else "$it days" }
    seconds % 3600 == 0L && seconds >= 3600 -> (seconds / 3600).let { if (it == 1L) "1 hour" else "$it hours" }
    else -> (seconds / 60).let { if (it == 1L) "1 minute" else "$it minutes" }
}
