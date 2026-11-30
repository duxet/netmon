package io.github.duxet.netmon.ui.clients

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.duxet.netmon.Connection
import io.github.duxet.netmon.data.Filter
import io.github.duxet.netmon.data.Network
import io.github.duxet.netmon.data.settings.SettingsRepository
import io.github.duxet.netmon.model.Device
import io.github.duxet.netmon.model.TimeRange
import io.github.duxet.netmon.model.about
import io.github.duxet.netmon.model.groupDevices
import io.github.duxet.netmon.model.formatBytes
import io.github.duxet.netmon.ui.Loader
import io.github.duxet.netmon.ui.components.DeviceAvatar
import io.github.duxet.netmon.ui.components.EmptyState
import io.github.duxet.netmon.ui.components.ErrorBanner
import io.github.duxet.netmon.ui.components.LoadContent
import io.github.duxet.netmon.ui.components.NetworkTag
import io.github.duxet.netmon.ui.components.Page
import io.github.duxet.netmon.ui.components.RangeSelector
import io.github.duxet.netmon.ui.components.RefreshableList
import io.github.duxet.netmon.ui.components.pageViewModel
import io.github.duxet.netmon.ui.theme.Netmon
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class ClientsData(val devices: List<Device>, val networks: List<Network>)

class ClientsViewModel(private val connection: Connection, private val settings: SettingsRepository) : ViewModel() {
    val range = settings.settings.map { it.range }.distinctUntilChanged()

    private val loader = Loader(viewModelScope, range, every = Duration.ofMinutes(1)) { range ->
        coroutineScope {
            val clients = async { connection.api.clients(Filter(from = range.start(Instant.now()))) }
            val networks = async { connection.directory.networks() }
            ClientsData(groupDevices(clients.await()), networks.await())
        }
    }
    val state = loader.state

    fun refresh() = loader.refresh()

    fun setRange(range: TimeRange) {
        viewModelScope.launch { settings.setRange(range) }
    }
}

enum class ClientSort(val label: String) { Total("Total traffic"), Download("Download"), Upload("Upload"), Name("Name") }

/** A network to show the clients of: all, one, or those in none. */
private const val ALL_NETWORKS = 0L
private const val NO_NETWORK = -1L

@Composable
fun ClientsScreen(onSettings: () -> Unit, onClient: (String) -> Unit) {
    val model = pageViewModel { connection, settings -> ClientsViewModel(connection, settings) }
    val load by model.state.collectAsStateWithLifecycle()
    val range by model.range.collectAsStateWithLifecycle(TimeRange.Day)
    var query by rememberSaveable { mutableStateOf("") }
    var network by rememberSaveable { mutableLongStateOf(ALL_NETWORKS) }
    var sort by rememberSaveable { mutableStateOf(ClientSort.Total) }
    var sortMenu by remember { mutableStateOf(false) }

    Page(
        title = "Clients",
        subtitle = load.data?.let { "${it.devices.size} active · ${range.phrase}" },
        actions = {
            Box {
                IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Outlined.Sort, "Sort") }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    ClientSort.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label, fontWeight = if (option == sort) FontWeight.Bold else null) },
                            onClick = {
                                sort = option
                                sortMenu = false
                            },
                        )
                    }
                }
            }
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") }
        },
    ) { padding ->
        LoadContent(load, model::refresh, Modifier.padding(padding)) { data ->
            val networks = remember(data) { data.networks.associateBy { it.id } }
            val shown = remember(data, query, network, sort) { filterDevices(data.devices, query, network, sort) }

            RefreshableList(padding, load.refreshing, model::refresh) {
                item { RangeSelector(range, model::setRange) }
                load.error?.let { error -> item { ErrorBanner(error, model::refresh) } }
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Name, address, MAC or vendor") },
                        leadingIcon = { Icon(Icons.Outlined.Search, null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "Clear") }
                        },
                        singleLine = true,
                    )
                }
                if (data.networks.isNotEmpty()) {
                    item {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(network == ALL_NETWORKS, { network = ALL_NETWORKS }, { Text("All networks") })
                            data.networks.forEach { n ->
                                FilterChip(network == n.id, { network = n.id }, { Text(n.name) })
                            }
                            FilterChip(network == NO_NETWORK, { network = NO_NETWORK }, { Text("In no network") })
                        }
                    }
                }
                if (shown.isEmpty()) {
                    item {
                        EmptyState(
                            if (data.devices.isEmpty()) "No clients active in this period" else "No clients match",
                            icon = Icons.Outlined.Devices,
                        )
                    }
                }
                items(shown, key = { it.mac }) { device ->
                    DeviceRow(device, networks, onClick = { onClient(device.mac) })
                }
            }
        }
    }
}

private fun filterDevices(devices: List<Device>, query: String, network: Long, sort: ClientSort): List<Device> {
    val q = query.trim().lowercase()
    return devices
        .filter { device ->
            when (network) {
                ALL_NETWORKS -> true
                NO_NETWORK -> device.networks.isEmpty()
                else -> network in device.networks
            }
        }
        .filter { device ->
            q.isEmpty() || listOfNotNull(device.name, device.hostname, device.vendor, device.mac, device.uniFi?.name)
                .plus(device.addresses.map { it.ip })
                .any { it.lowercase().contains(q) }
        }
        .let { list ->
            when (sort) {
                ClientSort.Total -> list.sortedByDescending { it.total }
                ClientSort.Download -> list.sortedByDescending { it.download }
                ClientSort.Upload -> list.sortedByDescending { it.upload }
                ClientSort.Name -> list.sortedBy { it.label.lowercase() }
            }
        }
}

@Composable
fun DeviceRow(device: Device, networks: Map<Long, Network>, onClick: () -> Unit) {
    val network = device.networks.firstOrNull()?.let { networks[it] }
    ListItem(
        modifier = Modifier.clip(MaterialTheme.shapes.medium).clickable(onClick = onClick),
        leadingContent = {
            DeviceAvatar(device.icon, tint = network?.let { Netmon.colors.network(it.color) } ?: MaterialTheme.colorScheme.primary)
        },
        headlineContent = { Text(device.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Text(device.about(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (network != null) {
                    Spacer(Modifier.padding(top = 2.dp))
                    NetworkTag(network.name, network.color)
                }
            }
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text(formatBytes(device.total), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                Row {
                    Text("↓ ${formatBytes(device.download)}", style = MaterialTheme.typography.labelSmall, color = Netmon.colors.download)
                    Spacer(Modifier.width(6.dp))
                    Text("↑ ${formatBytes(device.upload)}", style = MaterialTheme.typography.labelSmall, color = Netmon.colors.upload)
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
    )
}
