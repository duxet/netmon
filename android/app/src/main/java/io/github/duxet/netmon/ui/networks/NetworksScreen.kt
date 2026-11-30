package io.github.duxet.netmon.ui.networks

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.duxet.netmon.Connection
import io.github.duxet.netmon.data.Filter
import io.github.duxet.netmon.data.Network
import io.github.duxet.netmon.data.NetworkSummary
import io.github.duxet.netmon.data.NetworkTraffic
import io.github.duxet.netmon.data.settings.SettingsRepository
import io.github.duxet.netmon.model.Device
import io.github.duxet.netmon.model.Subject
import io.github.duxet.netmon.model.TimeRange
import io.github.duxet.netmon.model.formatBytes
import io.github.duxet.netmon.model.groupDevices
import io.github.duxet.netmon.ui.Loader
import io.github.duxet.netmon.ui.clients.DeviceRow
import io.github.duxet.netmon.ui.components.EmptyState
import io.github.duxet.netmon.ui.components.ErrorBanner
import io.github.duxet.netmon.ui.components.ErrorState
import io.github.duxet.netmon.ui.components.LoadContent
import io.github.duxet.netmon.ui.components.Page
import io.github.duxet.netmon.ui.components.RangeSelector
import io.github.duxet.netmon.ui.components.RankedList
import io.github.duxet.netmon.ui.components.RankedRow
import io.github.duxet.netmon.ui.components.RefreshableList
import io.github.duxet.netmon.ui.components.SectionCard
import io.github.duxet.netmon.ui.components.StatCard
import io.github.duxet.netmon.ui.components.StatRow
import io.github.duxet.netmon.ui.components.pageViewModel
import io.github.duxet.netmon.ui.scope.FlowPager
import io.github.duxet.netmon.ui.scope.ScopeData
import io.github.duxet.netmon.ui.scope.flowSection
import io.github.duxet.netmon.ui.scope.loadScope
import io.github.duxet.netmon.ui.scope.scopeSections
import io.github.duxet.netmon.ui.theme.Netmon
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class NetworksData(val networks: List<Network>, val summary: NetworkSummary?)

class NetworksViewModel(private val connection: Connection, private val settings: SettingsRepository) : ViewModel() {
    val range = settings.settings.map { it.range }.distinctUntilChanged()

    private val loader = Loader(viewModelScope, range, every = Duration.ofMinutes(1)) { range ->
        val networks = connection.directory.networks()
        val summary = if (networks.isEmpty()) null else connection.api.networkSummary(range.start(Instant.now()), null)
        NetworksData(networks, summary)
    }
    val state = loader.state

    fun refresh() = loader.refresh()

    fun setRange(range: TimeRange) {
        viewModelScope.launch { settings.setRange(range) }
    }
}

@Composable
fun NetworksScreen(onSettings: () -> Unit, onNetwork: (Long) -> Unit) {
    val model = pageViewModel { connection, settings -> NetworksViewModel(connection, settings) }
    val load by model.state.collectAsStateWithLifecycle()
    val range by model.range.collectAsStateWithLifecycle(TimeRange.Day)

    Page(
        title = "Networks",
        subtitle = "VLANs and subnets · ${range.phrase}",
        actions = { IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") } },
    ) { padding ->
        LoadContent(load, model::refresh, Modifier.padding(padding)) { data ->
            val traffic = data.summary?.networks.orEmpty().associateBy { it.networkId }
            RefreshableList(padding, load.refreshing, model::refresh) {
                item { RangeSelector(range, model::setRange) }
                load.error?.let { error -> item { ErrorBanner(error, model::refresh) } }
                if (data.networks.isEmpty()) {
                    item {
                        EmptyState(
                            "No networks yet",
                            description = "Group devices by their addresses, such as VLANs or subnets, under Networks in netmon's web UI.",
                            icon = Icons.Outlined.Hub,
                        )
                    }
                } else {
                    item {
                        val rows = data.networks.map {
                            val t = traffic[it.id]
                            RankedRow(it.id.toString(), it.name, t?.download ?: 0, t?.upload ?: 0, color = Netmon.colors.network(it.color))
                        }.sortedByDescending { it.total }
                        SectionCard("Traffic by network", description = "Counted from each network's side") {
                            RankedList(rows, onClick = { onNetwork(it.key.toLong()) })
                        }
                    }
                    items(data.networks, key = { it.id }) { network ->
                        NetworkCard(network, traffic[network.id]) { onNetwork(network.id) }
                    }
                    data.summary?.unassignedDevices?.takeIf { it > 0 }?.let { count ->
                        item {
                            Text(
                                "$count ${if (count == 1) "device has" else "devices have"} traffic from no network's addresses.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NetworkCard(network: Network, traffic: NetworkTraffic?, onClick: () -> Unit) {
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).background(Netmon.colors.network(network.color), CircleShape))
                Spacer(Modifier.width(10.dp))
                Text(network.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                network.vlan?.let {
                    Text("VLAN $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                network.prefixes.joinToString("  "),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("${traffic?.devices ?: 0} devices", style = MaterialTheme.typography.bodyMedium)
                Text("↓ ${formatBytes(traffic?.download ?: 0)}", color = Netmon.colors.download, fontWeight = FontWeight.Medium)
                Text("↑ ${formatBytes(traffic?.upload ?: 0)}", color = Netmon.colors.upload, fontWeight = FontWeight.Medium)
            }
        }
    }
}

data class NetworkData(val network: Network?, val networks: List<Network>, val scope: ScopeData, val devices: List<Device>)

class NetworkDetailViewModel(
    private val connection: Connection,
    private val settings: SettingsRepository,
    private val id: Long,
) : ViewModel() {
    private val base = Filter(network = id)
    val range = settings.settings.map { it.range }.distinctUntilChanged()

    private val loader = Loader(viewModelScope, range, every = Duration.ofMinutes(1)) { range ->
        coroutineScope {
            val now = Instant.now()
            val scope = async { loadScope(connection.api, base, range, now) }
            val clients = async { connection.api.clients(Filter(network = id, from = range.start(now))) }
            val networks = connection.directory.networks()
            NetworkData(networks.find { it.id == id }, networks, scope.await(), groupDevices(clients.await()))
        }
    }
    val state = loader.state

    // A network's flows have no one subject: the side that opened each is shown as its own.
    val flows = FlowPager(viewModelScope, connection.api, subject = null as Subject?, base = base, range = range)

    fun refresh() {
        loader.refresh()
        flows.reload()
    }

    fun setRange(range: TimeRange) {
        viewModelScope.launch { settings.setRange(range) }
    }
}

@Composable
fun NetworkDetailScreen(id: Long, onBack: () -> Unit, onClient: (String) -> Unit) {
    val model = pageViewModel(key = "network:$id") { connection, settings -> NetworkDetailViewModel(connection, settings, id) }
    val load by model.state.collectAsStateWithLifecycle()
    val flows by model.flows.state.collectAsStateWithLifecycle()
    val range by model.range.collectAsStateWithLifecycle(TimeRange.Day)
    val network = load.data?.network

    Page(
        title = network?.name ?: "Network",
        subtitle = listOfNotNull(network?.vlan?.let { "VLAN $it" }, range.phrase).joinToString(" · "),
        onBack = onBack,
    ) { padding ->
        LoadContent(load, model::refresh, Modifier.padding(padding)) { data ->
            if (data.network == null) {
                ErrorState(IllegalStateException("netmon has no network $id any more."), model::refresh)
                return@LoadContent
            }
            val networks = data.networks.associateBy { it.id }
            RefreshableList(padding, load.refreshing, model::refresh) {
                item { RangeSelector(range, model::setRange) }
                load.error?.let { error -> item { ErrorBanner(error, model::refresh) } }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatRow { modifier ->
                            StatCard("Downloaded", formatBytes(data.scope.summary.download), modifier, accent = Netmon.colors.download)
                            StatCard("Uploaded", formatBytes(data.scope.summary.upload), modifier, accent = Netmon.colors.upload)
                        }
                        StatRow { modifier ->
                            StatCard("Devices", data.devices.size.toString(), modifier, footer = "With traffic in this period")
                            StatCard("Remote hosts", data.scope.summary.peers.toString(), modifier)
                        }
                    }
                }
                scopeSections(data.scope, onClient)
                item {
                    SectionCard("Devices", description = "Whose own address is in ${data.network.name}") {
                        if (data.devices.isEmpty()) {
                            EmptyState("No devices with traffic in this period")
                        } else {
                            Column { data.devices.forEach { DeviceRow(it, networks) { onClient(it.mac) } } }
                        }
                    }
                }
                flowSection(flows, model.flows, onClient)
            }
        }
    }
}
