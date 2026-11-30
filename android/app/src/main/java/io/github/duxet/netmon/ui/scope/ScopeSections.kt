package io.github.duxet.netmon.ui.scope

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMade
import androidx.compose.material.icons.automirrored.outlined.CallReceived
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.duxet.netmon.data.AppTraffic
import io.github.duxet.netmon.data.Filter
import io.github.duxet.netmon.data.FlowSort
import io.github.duxet.netmon.data.FlowSummary
import io.github.duxet.netmon.data.Groups
import io.github.duxet.netmon.data.NetmonApi
import io.github.duxet.netmon.model.Subject
import io.github.duxet.netmon.model.SubjectFlow
import io.github.duxet.netmon.model.TimeRange
import io.github.duxet.netmon.model.TrafficSeries
import io.github.duxet.netmon.model.asnLabel
import io.github.duxet.netmon.model.buildTrafficSeries
import io.github.duxet.netmon.model.cleanHostname
import io.github.duxet.netmon.model.countryFlag
import io.github.duxet.netmon.model.countryName
import io.github.duxet.netmon.model.formatBytes
import io.github.duxet.netmon.model.fromSide
import io.github.duxet.netmon.model.serviceKeyLabel
import io.github.duxet.netmon.model.serviceLabel
import io.github.duxet.netmon.ui.components.EmptyState
import io.github.duxet.netmon.ui.components.Legend
import io.github.duxet.netmon.ui.components.RankedList
import io.github.duxet.netmon.ui.components.RankedRow
import io.github.duxet.netmon.ui.components.SectionCard
import io.github.duxet.netmon.ui.components.TrafficChart
import io.github.duxet.netmon.ui.dashboard.AppsCard
import io.github.duxet.netmon.ui.dashboard.granularityLabel
import io.github.duxet.netmon.ui.theme.Netmon
import java.time.Instant
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The traffic of a device, a remote host or a network over a range. */
data class ScopeData(
    val range: TimeRange,
    val series: TrafficSeries,
    val summary: FlowSummary,
    val apps: List<AppTraffic>,
)

/** Bars per ranked list: the largest groups, then the rest as "Other". */
private const val TOP_GROUPS = 7

/** Loads what the sections show, for [base] (a device, host or network) over [range]. */
suspend fun loadScope(api: NetmonApi, base: Filter, range: TimeRange, now: Instant = Instant.now()): ScopeData = coroutineScope {
    val inRange = base.copy(from = range.start(now))
    val traffic = async { api.traffic(base.copy(from = range.startWithPrevious(now)), perMinute = range.perMinute) }
    val summary = async { api.flowSummary(inRange, TOP_GROUPS) }
    val apps = async { api.apps(inRange) }
    ScopeData(
        range = range,
        series = buildTrafficSeries(traffic.await(), range, now),
        summary = summary.await(),
        apps = apps.await().sortedByDescending { it.traffic.inBytes + it.traffic.outBytes },
    )
}

/** Ranked rows from summary groups, with the groups past the largest folded into "Other". */
private fun Groups.toRows(row: (key: String, label: String) -> Pair<String, String?>): List<RankedRow> {
    val rows = items.map { group ->
        val (label, sublabel) = row(group.key, group.label)
        RankedRow(group.key, label, group.download, group.upload, sublabel = sublabel)
    }
    return if (rest.download + rest.upload > 0) rows + RankedRow(OTHER, "Other", rest.download, rest.upload) else rows
}

private const val OTHER = "__other__"

/** The traffic chart, the summary's rankings and the apps, as list items. */
fun LazyListScope.scopeSections(data: ScopeData, onHost: (String) -> Unit) {
    item {
        SectionCard(
            title = "Traffic",
            description = "${granularityLabel(data.series.granularity)} download and upload · ${data.range.phrase}",
            action = { Legend() },
        ) {
            if (data.series.hasData) {
                TrafficChart(data.series)
            } else {
                EmptyState("No traffic in this period", icon = Icons.AutoMirrored.Outlined.ShowChart)
            }
        }
    }
    val summary = data.summary
    item {
        SectionCard("Remote hosts", description = "${summary.peers} hosts · by traffic") {
            val rows = summary.topPeers.toRows { key, label -> if (label.isNotEmpty()) label to key else key to null }
            if (rows.isEmpty()) {
                EmptyState("No remote hosts in this period")
            } else {
                RankedList(rows, onClick = { if (it.key != OTHER) onHost(it.key) })
            }
        }
    }
    item {
        SectionCard("Services", description = "By protocol and port") {
            val rows = summary.services.toRows { key, _ -> serviceKeyLabel(key) to null }
            if (rows.isEmpty()) EmptyState("No services in this period") else RankedList(rows)
        }
    }
    if (summary.countries.items.isNotEmpty()) {
        item {
            SectionCard("Countries", description = "Where remote hosts are") {
                RankedList(summary.countries.toRows { key, _ -> "${countryFlag(key)} ${countryName(key)}".trim() to null })
            }
        }
    }
    if (summary.asns.items.isNotEmpty()) {
        item {
            SectionCard("Networks", description = "Who runs the remote hosts") {
                RankedList(summary.asns.toRows { key, label -> (label.ifEmpty { "AS$key" }) to "AS$key" })
            }
        }
    }
    item { AppsCard(data.apps, data.range) }
}

/** Pages through the flows of a device, host or network, as /api/flows sorts them. */
class FlowPager(
    private val scope: CoroutineScope,
    private val api: NetmonApi,
    private val subject: Subject?,
    private val base: Filter,
    range: Flow<TimeRange>,
    private val pageSize: Int = 25,
) {
    data class State(
        val flows: List<SubjectFlow> = emptyList(),
        val total: Int = 0,
        val loading: Boolean = true,
        val error: Throwable? = null,
        val sort: FlowSort = FlowSort.Total,
        /** Names of remote hosts that flows have no looked-up name for. */
        val hostnames: Map<String, String> = emptyMap(),
    ) {
        val more: Boolean get() = flows.size < total
    }

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()
    private var filter: Filter? = null
    private var range: TimeRange? = null
    private var job: Job? = null

    init {
        scope.launch { range.collect { this@FlowPager.range = it; reload() } }
    }

    fun setSort(sort: FlowSort) {
        _state.update { it.copy(sort = sort) }
        reload()
    }

    /** Starts over from the first page, with the window as it is now. */
    fun reload() {
        val range = range ?: return
        // Every page of one listing has the same window, though time goes on.
        filter = base.copy(from = range.start(Instant.now()))
        job?.cancel()
        _state.update { it.copy(flows = emptyList(), total = 0, loading = true, error = null) }
        job = scope.launch { fetch(0) }
    }

    fun loadMore() {
        val current = _state.value
        if (current.loading || !current.more) return
        job = scope.launch { fetch(current.flows.size) }
    }

    private suspend fun fetch(offset: Int) {
        val filter = filter ?: return
        _state.update { it.copy(loading = true, error = null) }
        try {
            val page = api.flows(filter, sort = _state.value.sort, limit = pageSize, offset = offset)
            val flows = page.items.map { it.fromSide(subject) }
            _state.update { it.copy(flows = it.flows + flows, total = page.total, loading = false) }
            lookUpNames(flows)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, error = e) }
        }
    }

    /** Asks for the reverse DNS names of hosts without a looked-up name; API tokens may not, which is fine. */
    private suspend fun lookUpNames(flows: List<SubjectFlow>) {
        val known = _state.value.hostnames
        val missing = flows.filter { it.peer.domain == null }.map { it.peer.ipAddress }.filter { it !in known }.distinct()
        if (missing.isEmpty()) return
        val entries = try {
            api.hostnames(missing)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        val names = entries.mapNotNull { entry -> (entry.domain ?: cleanHostname(entry.hostname))?.let { entry.ipAddress to it } }
        _state.update { it.copy(hostnames = it.hostnames + names) }
    }
}

/** The flows, a page at a time, as list items. */
fun LazyListScope.flowSection(state: FlowPager.State, pager: FlowPager, onHost: (String) -> Unit) {
    item {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Flows", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (state.total > 0) {
                        "${state.total} ${if (state.total == 1) "flow" else "flows"} · by ${state.sort.name.lowercase()}" +
                            if (state.sort == FlowSort.Packets) "" else " traffic"
                    } else {
                        "Connections, by remote host and port"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, "Sort flows") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    FlowSort.entries.forEach { sort ->
                        DropdownMenuItem(
                            text = { Text(sort.name, fontWeight = if (sort == state.sort) FontWeight.Bold else null) },
                            onClick = {
                                menu = false
                                pager.setSort(sort)
                            },
                        )
                    }
                }
            }
        }
    }
    items(state.flows.size) { index ->
        val flow = state.flows[index]
        FlowRow(flow, state.hostnames[flow.peer.ipAddress], onHost)
        if (index < state.flows.size - 1) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
    item {
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.size(24.dp))
                state.error != null -> OutlinedButton(onClick = { if (state.flows.isEmpty()) pager.reload() else pager.loadMore() }) {
                    Text("Loading flows failed. Try again")
                }
                state.more -> OutlinedButton(onClick = pager::loadMore) {
                    Text("Show more (${state.total - state.flows.size} left)")
                }
                state.flows.isEmpty() -> EmptyState("No flows in this period", icon = Icons.Outlined.Public)
            }
        }
    }
}

@Composable
private fun FlowRow(flow: SubjectFlow, hostname: String?, onHost: (String) -> Unit) {
    val peer = flow.peer
    val name = peer.domain ?: hostname
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onHost(peer.ipAddress) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (flow.outbound) Icons.AutoMirrored.Outlined.CallMade else Icons.AutoMirrored.Outlined.CallReceived,
            contentDescription = if (flow.outbound) "Outbound: opened from this side" else "Inbound: opened by the remote host",
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                name ?: peer.ipAddress,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = if (name == null) FontFamily.Monospace else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(
                    peer.ipAddress.takeIf { name != null },
                    serviceLabel(flow.protocol, flow.port),
                    peer.country?.let { "${countryFlag(it)} ${it.uppercase()}" },
                    peer.asn?.let { asnLabel(it.number, it.organization) },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.Center) {
            Text(formatBytes(flow.total), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Row {
                Text("↓ ${formatBytes(flow.download)}", style = MaterialTheme.typography.labelSmall, color = Netmon.colors.download)
                Spacer(Modifier.width(6.dp))
                Text("↑ ${formatBytes(flow.upload)}", style = MaterialTheme.typography.labelSmall, color = Netmon.colors.upload)
            }
        }
    }
}
