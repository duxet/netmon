package io.github.duxet.netmon.ui.clients

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.duxet.netmon.Connection
import io.github.duxet.netmon.data.Filter
import io.github.duxet.netmon.data.KnownDevice
import io.github.duxet.netmon.data.Network
import io.github.duxet.netmon.data.describe
import io.github.duxet.netmon.data.settings.SettingsRepository
import io.github.duxet.netmon.model.DEVICE_ICONS
import io.github.duxet.netmon.model.DEVICE_ICON_LABELS
import io.github.duxet.netmon.model.DateFormats
import io.github.duxet.netmon.model.Device
import io.github.duxet.netmon.model.Subject
import io.github.duxet.netmon.model.TimeRange
import io.github.duxet.netmon.model.cleanHostname
import io.github.duxet.netmon.model.connectionLabel
import io.github.duxet.netmon.model.formatBytes
import io.github.duxet.netmon.model.formatNumber
import io.github.duxet.netmon.model.formatRelative
import io.github.duxet.netmon.model.groupDevices
import io.github.duxet.netmon.model.isRandomizedMac
import io.github.duxet.netmon.model.label
import io.github.duxet.netmon.ui.Loader
import io.github.duxet.netmon.ui.components.DetailRow
import io.github.duxet.netmon.ui.components.DeviceAvatar
import io.github.duxet.netmon.ui.components.ErrorBanner
import io.github.duxet.netmon.ui.components.LoadContent
import io.github.duxet.netmon.ui.components.LocalConnection
import io.github.duxet.netmon.ui.components.NetworkTag
import io.github.duxet.netmon.ui.components.Page
import io.github.duxet.netmon.ui.components.RangeSelector
import io.github.duxet.netmon.ui.components.RefreshableList
import io.github.duxet.netmon.ui.components.StatCard
import io.github.duxet.netmon.ui.components.StatRow
import io.github.duxet.netmon.ui.components.deviceIcon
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class ClientData(
    val scope: ScopeData,
    /** What netmon knows about the device, for a MAC address it has seen. */
    val known: KnownDevice?,
    /** Its addresses and their traffic in the range. */
    val device: Device?,
    val networks: List<Network>,
    /** The name of a remote host, for an IP address. */
    val hostname: String?,
)

class ClientDetailViewModel(
    private val connection: Connection,
    private val settings: SettingsRepository,
    val id: String,
) : ViewModel() {
    val subject = Subject.parse(id)
    private val base = when (subject) {
        is Subject.Mac -> Filter(mac = subject.mac)
        is Subject.Ip -> Filter(ip = subject.ip)
    }
    val range = settings.settings.map { it.range }.distinctUntilChanged()

    private val loader = Loader(viewModelScope, range, every = Duration.ofMinutes(1)) { range -> load(range) }
    val state = loader.state
    val flows = FlowPager(viewModelScope, connection.api, subject, base, range)

    /** What happened to the last change, for the snackbar. */
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    fun refresh() {
        loader.refresh()
        flows.reload()
    }

    fun setRange(range: TimeRange) {
        viewModelScope.launch { settings.setRange(range) }
    }

    fun messageShown() {
        _message.value = null
    }

    /** Saves a name and an icon; a blank name or a null icon takes the device's back. */
    fun save(mac: String, name: String, icon: String?, previous: KnownDevice?) {
        viewModelScope.launch {
            try {
                val trimmed = name.trim()
                if (trimmed != (previous?.name ?: "")) {
                    if (trimmed.isEmpty()) connection.api.resetDeviceName(mac) else connection.api.renameDevice(mac, trimmed)
                }
                if (icon != previous?.icon) {
                    if (icon == null) connection.api.resetDeviceIcon(mac) else connection.api.setDeviceIcon(mac, icon)
                }
                connection.directory.invalidateDevices()
                _message.value = "Saved"
                loader.refresh()
            } catch (e: Exception) {
                _message.value = e.describe()
            }
        }
    }

    private suspend fun load(range: TimeRange): ClientData = coroutineScope {
        val now = Instant.now()
        val scope = async { loadScope(connection.api, base, range, now) }
        val networks = async { connection.directory.networks() }
        when (subject) {
            is Subject.Mac -> {
                val known = async { connection.directory.devicesByMac()[subject.mac] }
                val clients = async { connection.api.clients(Filter(from = range.start(now))) }
                val device = groupDevices(clients.await()).find { it.mac == subject.mac }
                ClientData(scope.await(), known.await(), device, networks.await(), null)
            }
            is Subject.Ip -> {
                val hostname = async {
                    runCatching { connection.api.hostnames(listOf(subject.ip)).firstOrNull() }.getOrNull()
                        ?.let { it.domain ?: cleanHostname(it.hostname) }
                }
                ClientData(scope.await(), null, null, networks.await(), hostname.await())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClientDetailScreen(id: String, onBack: () -> Unit, onHost: (String) -> Unit) {
    val model = pageViewModel(key = "client:$id") { connection, settings -> ClientDetailViewModel(connection, settings, id) }
    val load by model.state.collectAsStateWithLifecycle()
    val flows by model.flows.state.collectAsStateWithLifecycle()
    val range by model.range.collectAsStateWithLifecycle(TimeRange.Day)
    val message by model.message.collectAsStateWithLifecycle()
    val readOnly = LocalConnection.current.server.readOnly
    val snackbar = remember { SnackbarHostState() }
    var editing by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            model.messageShown()
        }
    }

    val data = load.data
    val subject = model.subject
    val title = when (subject) {
        is Subject.Mac -> data?.known?.label() ?: data?.device?.label ?: subject.mac
        is Subject.Ip -> data?.hostname ?: subject.ip
    }

    Page(
        title = title,
        subtitle = range.phrase.replaceFirstChar { it.uppercase() },
        onBack = onBack,
        snackbar = snackbar,
        actions = {
            if (subject is Subject.Mac && !readOnly && data != null) {
                IconButton(onClick = { editing = true }) { Icon(Icons.Outlined.Edit, "Edit name and icon") }
            }
        },
    ) { padding ->
        LoadContent(load, model::refresh, Modifier.padding(padding)) { client ->
            RefreshableList(padding, load.refreshing, model::refresh) {
                item { RangeSelector(range, model::setRange) }
                load.error?.let { error -> item { ErrorBanner(error, model::refresh) } }
                item { Header(subject, client) }
                item { Totals(client.scope) }
                scopeSections(client.scope, onHost)
                flowSection(flows, model.flows, onHost)
            }
        }
    }

    val known = data?.known
    if (editing && subject is Subject.Mac) {
        EditDeviceSheet(
            known = known,
            fallbackName = data?.device?.hostname ?: known?.let { cleanHostname(it.hostname) },
            onDismiss = { editing = false },
            onSave = { name, icon ->
                editing = false
                model.save(subject.mac, name, icon, known)
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(subject: Subject, data: ClientData) {
    val formats = remember { DateFormats() }
    val known = data.known
    val device = data.device
    val networks = data.networks.associateBy { it.id }
    val deviceNetworks = (device?.networks ?: listOfNotNull(known?.networkId)).mapNotNull { networks[it] }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val tint = deviceNetworks.firstOrNull()?.let { Netmon.colors.network(it.color) } ?: MaterialTheme.colorScheme.primary
                DeviceAvatar(if (subject is Subject.Ip) "remote" else known?.icon ?: device?.icon, tint = tint)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when (subject) {
                            is Subject.Mac -> subject.mac
                            is Subject.Ip -> subject.ip
                        },
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    val vendor = known?.vendor ?: device?.vendor
                    val about = when {
                        subject is Subject.Ip -> "Remote host"
                        vendor != null -> vendor
                        subject is Subject.Mac && isRandomizedMac(subject.mac) -> "Private (randomized) address"
                        else -> null
                    }
                    if (about != null) {
                        Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (deviceNetworks.isNotEmpty() || known?.uniFi != null) {
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    deviceNetworks.forEach { NetworkTag(it.name, it.color) }
                    known?.uniFi?.let { unifi ->
                        AssistChip(
                            onClick = {},
                            label = { Text(unifi.connectionLabel() + if (unifi.connected) "" else " (offline)") },
                        )
                    }
                }
            }
            if (subject is Subject.Mac) {
                Spacer(Modifier.height(8.dp))
                val addresses = device?.addresses?.map { it.ip } ?: listOfNotNull(known?.ipAddress?.takeIf { it.isNotEmpty() })
                if (addresses.isNotEmpty()) DetailRow("Addresses", addresses.joinToString("\n"), monospace = true)
                known?.hostname?.let { DetailRow("Hostname", cleanHostname(it) ?: it) }
                known?.firstSeen?.let { DetailRow("First seen", formats.dateTime(it)) }
                known?.lastSeen?.let { DetailRow("Last seen", formatRelative(it, Instant.now())) }
                if (known != null && known.aliases.isNotEmpty()) {
                    DetailRow("Merged", known.aliases.joinToString("\n"), monospace = true)
                }
            }
        }
    }
}

@Composable
private fun Totals(scope: ScopeData) {
    val summary = scope.summary
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StatRow { modifier ->
            StatCard("Downloaded", formatBytes(summary.download), modifier, accent = Netmon.colors.download)
            StatCard("Uploaded", formatBytes(summary.upload), modifier, accent = Netmon.colors.upload)
        }
        StatRow { modifier ->
            StatCard("Connections", formatNumber(summary.connections), modifier)
            StatCard("Remote hosts", formatNumber(summary.peers), modifier)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EditDeviceSheet(
    known: KnownDevice?,
    fallbackName: String?,
    onDismiss: () -> Unit,
    onSave: (name: String, icon: String?) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(known?.name ?: "") }
    var icon by rememberSaveable { mutableStateOf(known?.icon) }
    val valid = name.trim().length <= 64

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .navigationBarsPadding(),
        ) {
            Text("Edit device", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                placeholder = { fallbackName?.let { Text(it) } },
                supportingText = { Text(if (valid) "Leave empty to use the name the device goes by." else "At most 64 characters.") },
                isError = !valid,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Text("Icon", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IconChoice(null, "None", selected = icon == null) { icon = null }
                DEVICE_ICONS.forEach { option ->
                    IconChoice(option, DEVICE_ICON_LABELS.getValue(option), selected = icon == option) { icon = option }
                }
            }
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { onSave(name, icon) }, enabled = valid) { Text("Save") }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun IconChoice(icon: String?, label: String, selected: Boolean, onClick: () -> Unit) {
    OutlinedCard(
        onClick = onClick,
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else CardDefaults.outlinedCardBorder(),
        modifier = Modifier.width(84.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(deviceIcon(icon), contentDescription = null, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2)
        }
    }
}
