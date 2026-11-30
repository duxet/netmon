package io.github.duxet.netmon.ui.alerts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.duxet.netmon.Connection
import io.github.duxet.netmon.data.Alert
import io.github.duxet.netmon.data.AlertRule
import io.github.duxet.netmon.data.describe
import io.github.duxet.netmon.model.DateFormats
import io.github.duxet.netmon.model.cleanHostname
import io.github.duxet.netmon.model.countryFlag
import io.github.duxet.netmon.model.formatBytes
import io.github.duxet.netmon.model.formatDuration
import io.github.duxet.netmon.model.formatRelative
import io.github.duxet.netmon.ui.Loader
import io.github.duxet.netmon.ui.components.DetailRow
import io.github.duxet.netmon.ui.components.ErrorBanner
import io.github.duxet.netmon.ui.components.LoadContent
import io.github.duxet.netmon.ui.components.LocalConnection
import io.github.duxet.netmon.ui.components.Page
import io.github.duxet.netmon.ui.components.RefreshableList
import io.github.duxet.netmon.ui.components.SectionCard
import io.github.duxet.netmon.ui.components.pageViewModel
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

data class AlertData(val alert: Alert, val rule: AlertRule?, val channels: Map<Long, String>)

class AlertDetailViewModel(private val connection: Connection, private val id: Long) : ViewModel() {
    private val loader = Loader(viewModelScope, flowOf(id), every = Duration.ofSeconds(30)) { id ->
        coroutineScope {
            val alert = connection.api.alert(id)
            val rule = async { runCatching { connection.api.alertRule(alert.ruleId) }.getOrNull() }
            val channels = async { runCatching { connection.api.notificationChannels() }.getOrDefault(emptyList()) }
            AlertData(alert, rule.await(), channels.await().associate { it.id to it.name })
        }
    }
    val state = loader.state

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    fun refresh() = loader.refresh()

    fun messageShown() {
        _message.value = null
    }

    fun acknowledge(acknowledged: Boolean) = act(if (acknowledged) "Acknowledged" else "No longer acknowledged") {
        if (acknowledged) connection.api.acknowledge(id) else connection.api.unacknowledge(id)
    }

    fun snooze(ruleId: Long, seconds: Long?) = act(if (seconds == null) "Rule no longer snoozed" else "Rule snoozed for ${formatDuration(seconds)}") {
        if (seconds == null) connection.api.unsnoozeRule(ruleId) else connection.api.snoozeRule(ruleId, seconds)
    }

    private fun act(done: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                _message.value = done
                loader.refresh()
            } catch (e: Exception) {
                _message.value = e.describe()
            }
        }
    }
}

/** How long to snooze a rule for, as the web UI offers. */
private val SNOOZES = listOf(3600L, 8 * 3600L, 24 * 3600L, 7 * 24 * 3600L)

/** Labels that say who and what an alert is about, in the order they are shown. */
private val LABELS = listOf(
    "device_name" to "Device",
    "hostname" to "Hostname",
    "mac" to "MAC address",
    "ip" to "IP address",
    "vendor" to "Vendor",
    "network" to "Network",
    "port" to "Port",
    "protocol" to "Protocol",
    "country_name" to "Country",
    "peer" to "Remote host",
    "peers" to "Remote hosts",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlertDetailScreen(id: Long, onBack: () -> Unit, onClient: (String) -> Unit) {
    val model = pageViewModel(key = "alert:$id") { connection, _ -> AlertDetailViewModel(connection, id) }
    val load by model.state.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val readOnly = LocalConnection.current.server.readOnly
    val snackbar = remember { SnackbarHostState() }
    val formats = remember { DateFormats() }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            model.messageShown()
        }
    }

    Page(title = load.data?.alert?.ruleName ?: "Alert", onBack = onBack, snackbar = snackbar) { padding ->
        LoadContent(load, model::refresh, Modifier.padding(padding)) { data ->
            val alert = data.alert
            val now = Instant.now()
            RefreshableList(padding, load.refreshing, model::refresh) {
                load.error?.let { error -> item { ErrorBanner(error, model::refresh) } }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SeverityBadge(alert.severity)
                                Text(
                                    if (alert.firing) "Firing" else "Resolved",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (alert.firing) severityColor(alert.severity) else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(alert.title, style = MaterialTheme.typography.titleLarge)
                            if (alert.body.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(alert.body, style = MaterialTheme.typography.bodyMedium)
                            }
                            Spacer(Modifier.height(12.dp))
                            alert.startedAt?.let { DetailRow("Started", "${formats.dateTime(it)} (${formatRelative(it, now)})") }
                            alert.resolvedAt?.let { DetailRow("Resolved", formats.dateTime(it)) }
                            alert.acknowledgedAt?.let {
                                DetailRow("Acknowledged", listOfNotNull(formats.dateTime(it), alert.acknowledgedBy?.let { by -> "by $by" }).joinToString(" "))
                            }
                            data.rule?.snoozedUntil?.takeIf { it > now }?.let { DetailRow("Snoozed until", formats.dateTime(it)) }
                        }
                    }
                }
                item { Actions(data, readOnly, now, model, onClient) }
                item {
                    SectionCard("About") {
                        val labels = alert.labels
                        LABELS.forEach { (key, label) ->
                            labels[key]?.takeIf { it.isNotEmpty() }?.let { value ->
                                val shown = when (key) {
                                    "country_name" -> "${labels["country"]?.let(::countryFlag) ?: ""} $value".trim()
                                    "hostname" -> cleanHostname(value) ?: value
                                    else -> value
                                }
                                DetailRow(label, shown, monospace = key == "mac" || key == "ip")
                            }
                        }
                        if (labels["scope"] == "network") DetailRow("Scope", "The whole network")
                        alert.value?.let { value ->
                            DetailRow("Value", if (data.rule?.type in setOf("device_inactive", "device_online")) formatDuration(value.toLong()) else formatBytes(value.toLong()))
                        }
                    }
                }
                if (alert.deliveries.isNotEmpty()) {
                    item {
                        SectionCard("Notifications", description = "What netmon sent about this alert") {
                            alert.deliveries.forEachIndexed { i, delivery ->
                                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Column(Modifier.padding(vertical = 8.dp)) {
                                    Text(
                                        "${data.channels[delivery.channelId] ?: "Channel ${delivery.channelId}"} · ${delivery.kind}",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        listOfNotNull(
                                            delivery.status.replaceFirstChar { it.uppercase() },
                                            delivery.createdAt?.let { formats.dateTime(it) },
                                            delivery.error,
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (delivery.status == "failed") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(data: AlertData, readOnly: Boolean, now: Instant, model: AlertDetailViewModel, onClient: (String) -> Unit) {
    val alert = data.alert
    val mac = alert.labels["mac"]?.takeIf { it.isNotEmpty() }
    val rule = data.rule
    val snoozed = rule?.snoozedUntil?.let { it > now } == true
    var snoozeMenu by remember { mutableStateOf(false) }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!readOnly && alert.firing) {
            if (alert.acknowledgedAt == null) {
                Button(onClick = { model.acknowledge(true) }) {
                    Icon(Icons.Outlined.CheckCircle, null, Modifier.padding(end = 8.dp))
                    Text("Acknowledge")
                }
            } else {
                OutlinedButton(onClick = { model.acknowledge(false) }) { Text("Unacknowledge") }
            }
        }
        if (!readOnly && rule != null) {
            if (snoozed) {
                OutlinedButton(onClick = { model.snooze(rule.id, null) }) { Text("Stop snoozing the rule") }
            } else {
                Box {
                    OutlinedButton(onClick = { snoozeMenu = true }, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                        Icon(Icons.Outlined.Snooze, null, Modifier.padding(end = 8.dp))
                        Text("Snooze rule")
                    }
                    DropdownMenu(expanded = snoozeMenu, onDismissRequest = { snoozeMenu = false }) {
                        SNOOZES.forEach { seconds ->
                            DropdownMenuItem(
                                text = { Text("For ${formatDuration(seconds)}") },
                                onClick = {
                                    snoozeMenu = false
                                    model.snooze(rule.id, seconds)
                                },
                            )
                        }
                    }
                }
            }
        }
        if (mac != null) {
            OutlinedButton(onClick = { onClient(mac) }) {
                Icon(Icons.Outlined.Devices, null, Modifier.padding(end = 8.dp))
                Text("Open device")
            }
        }
    }
}
