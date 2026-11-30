package io.github.duxet.netmon.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.duxet.netmon.Connection
import io.github.duxet.netmon.data.AppTraffic
import io.github.duxet.netmon.data.Filter
import io.github.duxet.netmon.data.Network
import io.github.duxet.netmon.data.NetworkSummary
import io.github.duxet.netmon.data.Stats
import io.github.duxet.netmon.data.Status
import io.github.duxet.netmon.data.settings.SettingsRepository
import io.github.duxet.netmon.model.DateFormats
import io.github.duxet.netmon.model.Device
import io.github.duxet.netmon.model.Granularity
import io.github.duxet.netmon.model.TimeRange
import io.github.duxet.netmon.model.about
import io.github.duxet.netmon.model.TrafficSeries
import io.github.duxet.netmon.model.buildTrafficSeries
import io.github.duxet.netmon.model.formatAverageRate
import io.github.duxet.netmon.model.formatBytes
import io.github.duxet.netmon.model.formatCompact
import io.github.duxet.netmon.model.formatDelta
import io.github.duxet.netmon.model.formatNumber
import io.github.duxet.netmon.model.groupDevices
import io.github.duxet.netmon.ui.Loader
import io.github.duxet.netmon.ui.components.CollectorBanner
import io.github.duxet.netmon.ui.components.EmptyState
import io.github.duxet.netmon.ui.components.ErrorBanner
import io.github.duxet.netmon.ui.components.HourOfDayChart
import io.github.duxet.netmon.ui.components.Legend
import io.github.duxet.netmon.ui.components.LoadContent
import io.github.duxet.netmon.ui.components.Page
import io.github.duxet.netmon.ui.components.RangeSelector
import io.github.duxet.netmon.ui.components.RankedList
import io.github.duxet.netmon.ui.components.RankedRow
import io.github.duxet.netmon.ui.components.RefreshableList
import io.github.duxet.netmon.ui.components.SectionCard
import io.github.duxet.netmon.ui.components.StatCard
import io.github.duxet.netmon.ui.components.StatRow
import io.github.duxet.netmon.ui.components.TrafficChart
import io.github.duxet.netmon.ui.components.deviceIcon
import io.github.duxet.netmon.ui.components.pageViewModel
import io.github.duxet.netmon.ui.theme.Netmon
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class Dashboard(
    val range: TimeRange,
    val series: TrafficSeries,
    val stats: Stats,
    val devices: List<Device>,
    val apps: List<AppTraffic>,
    val networks: List<Network>,
    val networkSummary: NetworkSummary?,
    val status: Status?,
)

class DashboardViewModel(private val connection: Connection, private val settings: SettingsRepository) : ViewModel() {
    val range = settings.settings.map { it.range }.distinctUntilChanged()

    private val loader = Loader(viewModelScope, range, every = Duration.ofMinutes(1)) { range -> load(range) }
    val state = loader.state

    fun refresh() = loader.refresh()

    fun setRange(range: TimeRange) {
        viewModelScope.launch { settings.setRange(range) }
    }

    private suspend fun load(range: TimeRange): Dashboard = coroutineScope {
        val api = connection.api
        val now = Instant.now()
        val start = range.start(now)
        val filter = Filter(from = start)
        val traffic = async { api.traffic(Filter(from = range.startWithPrevious(now)), perMinute = range.perMinute) }
        val stats = async { api.stats(filter) }
        val clients = async { api.clients(filter) }
        val apps = async { api.apps(filter) }
        val status = async { runCatching { api.status() }.getOrNull() }
        val networks = connection.directory.networks()
        val summary = if (networks.isNotEmpty()) api.networkSummary(start, null) else null
        Dashboard(
            range = range,
            series = buildTrafficSeries(traffic.await(), range, now),
            stats = stats.await(),
            devices = groupDevices(clients.await()),
            apps = apps.await().sortedByDescending { it.traffic.inBytes + it.traffic.outBytes },
            networks = networks,
            networkSummary = summary,
            status = status.await(),
        )
    }
}

private const val TOP_DEVICES = 8

@Composable
fun DashboardScreen(
    onSettings: () -> Unit,
    onClient: (String) -> Unit,
    onNetwork: (Long) -> Unit,
    onClients: () -> Unit,
) {
    val model = pageViewModel { connection, settings -> DashboardViewModel(connection, settings) }
    val load by model.state.collectAsStateWithLifecycle()
    val range by model.range.collectAsStateWithLifecycle(TimeRange.Day)
    val formats = remember { DateFormats() }

    Page(
        title = "Dashboard",
        subtitle = "Traffic across your network · ${range.phrase}",
        actions = { IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") } },
    ) { padding ->
        LoadContent(load, model::refresh, Modifier.padding(padding)) { data ->
            RefreshableList(padding, load.refreshing, model::refresh) {
                item { RangeSelector(range, model::setRange) }
                load.error?.let { error -> item { ErrorBanner(error, model::refresh) } }
                item { CollectorBanner(data.status?.collector) }
                item { Stats(data, formats) }
                item {
                    SectionCard(
                        title = "Traffic",
                        description = "${granularityLabel(data.series.granularity)} download and upload · ${data.range.phrase}",
                        action = { Legend() },
                    ) {
                        if (data.series.hasData) {
                            TrafficChart(data.series)
                        } else {
                            EmptyState(
                                "No traffic in this period",
                                description = "netmon records flows as they close. Try a longer range.",
                                icon = Icons.AutoMirrored.Outlined.ShowChart,
                            )
                        }
                    }
                }
                item {
                    SectionCard(
                        title = "Top clients",
                        description = "By total traffic · ${data.range.phrase}",
                        action = { TextButton(onClick = onClients) { Text("All") } },
                    ) {
                        val rows = data.devices.take(TOP_DEVICES).map {
                            RankedRow(it.mac, it.label, it.download, it.upload, sublabel = it.about(), icon = deviceIcon(it.icon))
                        }
                        if (rows.isEmpty()) {
                            EmptyState("No clients active in this period")
                        } else {
                            RankedList(rows, onClick = { onClient(it.key) })
                        }
                    }
                }
                if (data.networks.isNotEmpty()) {
                    item { NetworkTraffic(data, onNetwork) }
                }
                item { AppsCard(data.apps, data.range) }
                item {
                    val peak = data.series.hourOfDay.withIndex().maxByOrNull { it.value }
                    SectionCard(
                        title = "Busiest hours",
                        description = if (peak != null && peak.value > 0) {
                            "Average per hour of day · peaks around ${formats.hourOfDay(peak.index)}"
                        } else {
                            "Average traffic per hour of day"
                        },
                    ) {
                        if (data.series.hasData) HourOfDayChart(data.series.hourOfDay) else EmptyState("No traffic in this period")
                    }
                }
            }
        }
    }
}

fun granularityLabel(granularity: Granularity) = when (granularity) {
    Granularity.Minute -> "Per-minute"
    Granularity.Hour -> "Hourly"
    Granularity.Day -> "Daily"
}

@Composable
private fun Stats(data: Dashboard, formats: DateFormats) {
    val series = data.series
    fun delta(current: Long, previous: Long?): String? =
        if (previous != null && previous > 0 && data.range != TimeRange.All) {
            "${formatDelta((current - previous).toDouble() / previous)} vs previous ${data.range.short}"
        } else {
            null
        }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StatRow { modifier ->
            StatCard(
                "Downloaded",
                formatBytes(series.totals.download),
                modifier,
                footer = delta(series.totals.download, series.previous?.download)
                    ?: "Avg ${formatAverageRate(series.totals.download, series.coveredSeconds)}",
                accent = Netmon.colors.download,
            )
            StatCard(
                "Uploaded",
                formatBytes(series.totals.upload),
                modifier,
                footer = delta(series.totals.upload, series.previous?.upload)
                    ?: "Avg ${formatAverageRate(series.totals.upload, series.coveredSeconds)}",
                accent = Netmon.colors.upload,
            )
        }
        StatRow { modifier ->
            StatCard(
                if (series.granularity == Granularity.Minute) "Busiest minute" else "Busiest hour",
                series.peak?.let { formatBytes(it.total) } ?: "—",
                modifier,
                footer = series.peak?.let { formats.dayTime(it.time) } ?: "No traffic yet",
            )
            val addresses = data.devices.sumOf { it.addresses.size }
            StatCard(
                "Active clients",
                formatNumber(data.stats.totalClients),
                modifier,
                footer = listOfNotNull(
                    "${formatNumber(addresses.toLong())} addresses".takeIf { addresses > 0 },
                    data.stats.totalPackets?.takeIf { it > 0 }?.let { "${formatCompact(it)} packets" },
                ).joinToString(" · ").ifEmpty { "None in this period" },
            )
        }
    }
}

@Composable
private fun NetworkTraffic(data: Dashboard, onNetwork: (Long) -> Unit) {
    val traffic = data.networkSummary?.networks.orEmpty().associateBy { it.networkId }
    val rows = data.networks.map { network ->
        val t = traffic[network.id]
        RankedRow(
            network.id.toString(),
            network.name,
            t?.download ?: 0,
            t?.upload ?: 0,
            sublabel = t?.let { "${it.devices} devices" },
            color = Netmon.colors.network(network.color),
        )
    }.sortedByDescending { it.total }
    SectionCard(title = "Traffic by network", description = "Counted from each network's side · ${data.range.phrase}") {
        if (rows.none { it.total > 0 }) {
            EmptyState("No traffic in any network in this period")
        } else {
            RankedList(rows, onClick = { onNetwork(it.key.toLong()) })
        }
    }
}

@Composable
fun AppsCard(apps: List<AppTraffic>, range: TimeRange, modifier: Modifier = Modifier) {
    SectionCard(title = "Apps", description = "Traffic to popular services · ${range.phrase}", modifier = modifier) {
        val rows = apps.filter { it.traffic.inBytes + it.traffic.outBytes > 0 }.map {
            RankedRow(it.name, it.name, it.traffic.inBytes, it.traffic.outBytes)
        }
        if (rows.isEmpty()) {
            EmptyState("No app traffic in this period", icon = Icons.Outlined.Apps)
        } else {
            RankedList(rows)
        }
    }
}
