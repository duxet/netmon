package io.github.duxet.netmon.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.duxet.netmon.model.DateFormats
import io.github.duxet.netmon.model.Granularity
import io.github.duxet.netmon.model.LIVE_WINDOW
import io.github.duxet.netmon.model.LivePoint
import io.github.duxet.netmon.model.TrafficSeries
import io.github.duxet.netmon.model.formatBytes
import io.github.duxet.netmon.model.formatRate
import io.github.duxet.netmon.ui.theme.Netmon
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * Round axis ticks: steps of 1, 2, 2.5 or 5 times a power of ten, which the
 * decimal units print as clean labels (250 MB, 2 GB).
 */
fun niceTicks(max: Double, target: Int = 4): List<Double> {
    if (max <= 0) return listOf(0.0, 1.0)
    val raw = max / target
    val magnitude = 10.0.pow(floor(log10(raw)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * magnitude }.firstOrNull { it >= raw } ?: raw
    return (0..ceil(max / step).toInt()).map { it * step }
}

@Composable
fun Legend(modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        LegendItem(Netmon.colors.download, "Download")
        LegendItem(Netmon.colors.upload, "Upload")
    }
}

@Composable
fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private data class ChartStyle(val label: TextStyle, val grid: Color, val highlight: Color)

@Composable
private fun chartStyle() = ChartStyle(
    label = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
    grid = MaterialTheme.colorScheme.outlineVariant,
    highlight = MaterialTheme.colorScheme.surfaceContainerHighest,
)

/** Where the bars go, right of the axis labels and above the time labels. */
private class Plot(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

private fun DrawScope.drawYAxis(
    measurer: TextMeasurer,
    style: ChartStyle,
    ticks: List<Double>,
    label: (Double) -> String,
    bottomLabelHeight: Float,
): Plot {
    val labels = ticks.map { measurer.measure(label(it), style.label) }
    val axisWidth = (labels.maxOfOrNull { it.size.width } ?: 0) + 6.dp.toPx()
    val top = (labels.lastOrNull()?.size?.height ?: 0) / 2f
    val plot = Plot(axisWidth, top, size.width, size.height - bottomLabelHeight)
    val max = ticks.last()
    ticks.forEachIndexed { i, tick ->
        val y = plot.bottom - (tick / max * plot.height).toFloat()
        drawLine(style.grid, Offset(plot.left, y), Offset(plot.right, y), strokeWidth = 1.dp.toPx())
        val text = labels[i]
        drawText(text, topLeft = Offset(axisWidth - 6.dp.toPx() - text.size.width, y - text.size.height / 2f))
    }
    return plot
}

private fun DrawScope.drawXLabels(
    measurer: TextMeasurer,
    style: ChartStyle,
    plot: Plot,
    labels: List<Pair<Float, String>>,
) {
    for ((x, label) in labels) {
        val text = measurer.measure(label, style.label)
        val left = (x - text.size.width / 2f).coerceIn(plot.left, size.width - text.size.width)
        drawText(text, topLeft = Offset(left, plot.bottom + 4.dp.toPx()))
    }
}

/**
 * Download and upload per bucket, stacked. Tapping or dragging across the
 * bars tells the traffic of one bucket above the chart.
 */
@Composable
fun TrafficChart(series: TrafficSeries, modifier: Modifier = Modifier) {
    val colors = Netmon.colors
    val style = chartStyle()
    val measurer = rememberTextMeasurer()
    val formats = remember { DateFormats() }
    val zone = remember { ZoneId.systemDefault() }
    var selected by remember(series) { mutableStateOf<Int?>(null) }

    fun bucketLabel(index: Int): String {
        val time = series.buckets[index].time
        return when (series.granularity) {
            Granularity.Minute -> formats.time(time)
            Granularity.Hour -> if (series.spansDays) formats.dayTime(time) else formats.time(time)
            Granularity.Day -> formats.longDay(time)
        }
    }

    Column(modifier) {
        val bucket = selected?.let { series.buckets.getOrNull(it) }
        Text(
            text = if (bucket != null) {
                "${bucketLabel(selected!!)}  ·  ↓ ${formatBytes(bucket.download)}  ↑ ${formatBytes(bucket.upload)}"
            } else {
                when (series.granularity) {
                    Granularity.Minute -> "Tap the chart to see a minute's traffic"
                    Granularity.Hour -> "Tap the chart to see an hour's traffic"
                    Granularity.Day -> "Tap the chart to see a day's traffic"
                }
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Spacer(Modifier.height(8.dp))

        val n = series.buckets.size
        val maxTotal = series.buckets.maxOfOrNull { it.total } ?: 0
        val ticks = niceTicks(maxTotal.toDouble())
        val description = "Traffic chart: ${formatBytes(series.totals.download)} downloaded and " +
            "${formatBytes(series.totals.upload)} uploaded"

        // Where the bars were drawn, for telling which one a touch is on.
        val bounds = remember { floatArrayOf(0f, 1f) }
        fun indexAt(x: Float): Int? {
            if (n == 0 || x < bounds[0]) return null
            return (((x - bounds[0]) / (bounds[1] - bounds[0])) * n).toInt().coerceIn(0, n - 1)
        }

        Canvas(
            Modifier
                .fillMaxWidth()
                .height(200.dp)
                .semantics { contentDescription = description }
                .pointerInput(series) { detectTapGestures { selected = indexAt(it.x)?.takeIf { i -> i != selected } } }
                .pointerInput(series) {
                    detectHorizontalDragGestures { change, _ -> selected = indexAt(change.position.x) }
                },
        ) {
            val labelHeight = measurer.measure("0", style.label).size.height + 4.dp.toPx()
            val plot = drawYAxis(measurer, style, ticks, { formatBytes(it.toLong(), 0) }, labelHeight)
            bounds[0] = plot.left
            bounds[1] = plot.right
            if (n == 0) return@Canvas

            val slot = plot.width / n
            val barWidth = (slot * 0.72f).coerceAtLeast(1f)
            val max = ticks.last()
            val radius = CornerRadius((barWidth / 4f).coerceAtMost(3.dp.toPx()))
            series.buckets.forEachIndexed { i, b ->
                val x = plot.left + slot * i + (slot - barWidth) / 2f
                if (i == selected) {
                    drawRect(style.highlight, Offset(plot.left + slot * i, plot.top), Size(slot, plot.height))
                }
                val downloadHeight = (b.download / max * plot.height).toFloat()
                val uploadHeight = (b.upload / max * plot.height).toFloat()
                if (downloadHeight > 0) {
                    drawRoundRect(colors.download, Offset(x, plot.bottom - downloadHeight), Size(barWidth, downloadHeight), radius)
                }
                if (uploadHeight > 0) {
                    drawRoundRect(
                        colors.upload,
                        Offset(x, plot.bottom - downloadHeight - uploadHeight),
                        Size(barWidth, uploadHeight),
                        radius,
                    )
                }
            }

            // Days start at midnight on ranges of hours over several days;
            // otherwise a handful of evenly spaced times.
            val indices = if (series.granularity == Granularity.Hour && series.spansDays) {
                val midnights = series.buckets.indices.filter { series.buckets[it].time.atZone(zone).hour == 0 }
                val every = ceil(midnights.size / 5.0).toInt().coerceAtLeast(1)
                midnights.filterIndexed { i, _ -> i % every == 0 }
            } else {
                val step = ceil(n / 4.0).toInt().coerceAtLeast(1)
                (0 until n step step).toList()
            }
            drawXLabels(
                measurer,
                style,
                plot,
                indices.map { i ->
                    val time = series.buckets[i].time
                    val label = when (series.granularity) {
                        Granularity.Minute -> formats.time(time)
                        Granularity.Hour -> if (series.spansDays) formats.day(time) else formats.time(time)
                        Granularity.Day -> formats.day(time)
                    }
                    plot.left + slot * i + slot / 2f to label
                },
            )
        }
    }
}

/** Average traffic in each hour of the day. */
@Composable
fun HourOfDayChart(hours: List<Double>, modifier: Modifier = Modifier) {
    val color = Netmon.colors.download
    val style = chartStyle()
    val measurer = rememberTextMeasurer()
    val formats = remember { DateFormats() }
    var selected by remember(hours) { mutableStateOf<Int?>(null) }

    Column(modifier) {
        Text(
            text = selected?.let { "Around ${formats.hourOfDay(it)}  ·  ${formatBytes(hours[it].toLong())} on average" }
                ?: "Tap an hour to see its average",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        val bounds = remember { floatArrayOf(0f, 1f) }
        val ticks = niceTicks(hours.maxOrNull() ?: 0.0, 3)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(140.dp)
                .pointerInput(hours) {
                    detectTapGestures { offset ->
                        if (offset.x >= bounds[0]) {
                            val i = (((offset.x - bounds[0]) / (bounds[1] - bounds[0])) * 24).toInt().coerceIn(0, 23)
                            selected = i.takeIf { it != selected }
                        }
                    }
                },
        ) {
            val labelHeight = measurer.measure("0", style.label).size.height + 4.dp.toPx()
            val plot = drawYAxis(measurer, style, ticks, { formatBytes(it.toLong(), 0) }, labelHeight)
            bounds[0] = plot.left
            bounds[1] = plot.right
            val slot = plot.width / 24
            val barWidth = slot * 0.7f
            val max = ticks.last()
            hours.forEachIndexed { hour, value ->
                if (hour == selected) drawRect(style.highlight, Offset(plot.left + slot * hour, plot.top), Size(slot, plot.height))
                val h = (value / max * plot.height).toFloat()
                if (h > 0) {
                    drawRoundRect(
                        color,
                        Offset(plot.left + slot * hour + (slot - barWidth) / 2f, plot.bottom - h),
                        Size(barWidth, h),
                        CornerRadius(2.dp.toPx()),
                    )
                }
            }
            drawXLabels(measurer, style, plot, listOf(0, 6, 12, 18).map { plot.left + slot * it + slot / 2f to formats.hourOfDay(it) })
        }
    }
}

/** Download and upload rates over the last two minutes, as lines over areas. */
@Composable
fun LiveChart(points: List<LivePoint>, modifier: Modifier = Modifier) {
    val colors = Netmon.colors
    val style = chartStyle()
    val measurer = rememberTextMeasurer()
    val newest = points.lastOrNull()?.time
    val peak = points.maxOfOrNull { maxOf(it.download, it.upload) } ?: 0
    // In bits per second, so that the ticks are round in the unit shown.
    val ticks = niceTicks(maxOf(peak * 8.0, 8_000.0), 3)

    Canvas(modifier.fillMaxWidth().height(180.dp)) {
        val labelHeight = measurer.measure("0", style.label).size.height + 4.dp.toPx()
        val plot = drawYAxis(measurer, style, ticks, { formatRate(it / 8) }, labelHeight)
        drawXLabels(measurer, style, plot, listOf(plot.left + 20.dp.toPx() to "2 min ago", plot.right - 12.dp.toPx() to "now"))
        if (newest == null) return@Canvas

        val windowMillis = LIVE_WINDOW.toMillis().toFloat()
        val max = ticks.last() / 8
        fun x(point: LivePoint) =
            plot.right - (java.time.Duration.between(point.time, newest).toMillis() / windowMillis) * plot.width
        fun y(rate: Long) = plot.bottom - (rate / max * plot.height).toFloat()

        for ((color, rate) in listOf<Pair<Color, (LivePoint) -> Long>>(colors.download to { it.download }, colors.upload to { it.upload })) {
            val visible = points.filter { x(it) >= plot.left }
            if (visible.size < 2) continue
            val line = Path().apply {
                visible.forEachIndexed { i, p -> if (i == 0) moveTo(x(p), y(rate(p))) else lineTo(x(p), y(rate(p))) }
            }
            val area = Path().apply {
                addPath(line)
                lineTo(x(visible.last()), plot.bottom)
                lineTo(x(visible.first()), plot.bottom)
                close()
            }
            drawPath(area, color.copy(alpha = 0.15f))
            drawPath(line, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** A device's total rate over the window, small enough for a list row. */
@Composable
fun Sparkline(points: List<LivePoint>, peak: Long, modifier: Modifier = Modifier) {
    val download = Netmon.colors.download
    val upload = Netmon.colors.upload
    Canvas(modifier.width(72.dp).height(28.dp)) {
        if (points.size < 2 || peak <= 0) {
            drawLine(download.copy(alpha = 0.3f), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            return@Canvas
        }
        val step = size.width / (points.size - 1)
        for ((color, rate) in listOf<Pair<Color, (LivePoint) -> Long>>(upload to { it.upload }, download to { it.download })) {
            val path = Path()
            points.forEachIndexed { i, p ->
                val y = size.height - (rate(p).toFloat() / peak) * size.height
                if (i == 0) path.moveTo(0f, y) else path.lineTo(i * step, y)
            }
            drawPath(path, color, style = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round))
        }
    }
}
