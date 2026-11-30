package io.github.duxet.netmon.ui.alerts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.duxet.netmon.Connection
import io.github.duxet.netmon.data.Alert
import io.github.duxet.netmon.model.formatRelative
import io.github.duxet.netmon.ui.Loader
import io.github.duxet.netmon.ui.components.EmptyState
import io.github.duxet.netmon.ui.components.ErrorBanner
import io.github.duxet.netmon.ui.components.LoadContent
import io.github.duxet.netmon.ui.components.Page
import io.github.duxet.netmon.ui.components.RefreshableList
import io.github.duxet.netmon.ui.components.pageViewModel
import io.github.duxet.netmon.ui.theme.Netmon
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AlertTab(val label: String, val state: String?) { Firing("Firing", "firing"), Resolved("Resolved", "resolved"), All("All", null) }

data class AlertList(val alerts: List<Alert>, val total: Int)

class AlertsViewModel(private val connection: Connection) : ViewModel() {
    private val _tab = MutableStateFlow(AlertTab.Firing)
    val tab = _tab.asStateFlow()

    private val loader = Loader(viewModelScope, tab, every = Duration.ofSeconds(30)) { tab ->
        val page = connection.api.alerts(tab.state, limit = PAGE_SIZE)
        AlertList(page.items, page.total)
    }
    val state = loader.state

    private val _more = MutableStateFlow<List<Alert>>(emptyList())
    /** Alerts past the first page, for the tab they were loaded on. */
    val more = _more.asStateFlow()
    private val _loadingMore = MutableStateFlow(false)
    val loadingMore = _loadingMore.asStateFlow()

    fun select(tab: AlertTab) {
        _more.value = emptyList()
        _tab.value = tab
    }

    fun refresh() {
        _more.value = emptyList()
        loader.refresh()
    }

    fun loadMore() {
        val first = state.value.data ?: return
        if (_loadingMore.value) return
        _loadingMore.value = true
        viewModelScope.launch {
            try {
                val page = connection.api.alerts(tab.value.state, limit = PAGE_SIZE, offset = first.alerts.size + _more.value.size)
                _more.value += page.items
            } catch (_: Exception) {
                // The button stays, to try again.
            } finally {
                _loadingMore.value = false
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 50
    }
}

@Composable
fun AlertsScreen(onSettings: () -> Unit, onAlert: (Long) -> Unit) {
    val model = pageViewModel { connection, _ -> AlertsViewModel(connection) }
    val load by model.state.collectAsStateWithLifecycle()
    val tab by model.tab.collectAsStateWithLifecycle()
    val more by model.more.collectAsStateWithLifecycle()
    val loadingMore by model.loadingMore.collectAsStateWithLifecycle()

    Page(
        title = "Alerts",
        subtitle = load.data?.let { "${it.total} ${tab.label.lowercase()}" },
        actions = { IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") } },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                AlertTab.entries.forEach {
                    Tab(selected = it == tab, onClick = { model.select(it) }, text = { Text(it.label) })
                }
            }
            LoadContent(load, model::refresh) { data ->
                val alerts = data.alerts + more
                RefreshableList(PaddingValues(), load.refreshing, model::refresh) {
                    load.error?.let { error -> item { ErrorBanner(error, model::refresh) } }
                    if (alerts.isEmpty()) {
                        item {
                            EmptyState(
                                if (tab == AlertTab.Firing) "Nothing is firing" else "No alerts",
                                description = "Alert rules are set up under Settings → Alert rules in netmon's web UI.",
                                icon = if (tab == AlertTab.Firing) Icons.Outlined.CheckCircle else Icons.Outlined.NotificationsNone,
                            )
                        }
                    }
                    items(alerts, key = { it.id }) { alert -> AlertRow(alert) { onAlert(alert.id) } }
                    if (alerts.size < data.total) {
                        item {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                if (loadingMore) {
                                    CircularProgressIndicator(Modifier.size(24.dp))
                                } else {
                                    OutlinedButton(onClick = model::loadMore) { Text("Show more (${data.total - alerts.size} left)") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun severityColor(severity: String): Color = when (severity) {
    "critical" -> Netmon.colors.critical
    "info" -> Netmon.colors.download
    else -> Netmon.colors.warning
}

@Composable
fun SeverityBadge(severity: String) {
    val color = severityColor(severity)
    Text(
        severity.replaceFirstChar { it.uppercase() },
        style = MaterialTheme.typography.labelSmall,
        color = color,
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun AlertRow(alert: Alert, onClick: () -> Unit) {
    val now = remember(alert) { Instant.now() }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
    ) {
        Box(
            Modifier
                .padding(top = 6.dp)
                .size(width = 4.dp, height = 36.dp)
                .background(if (alert.firing) severityColor(alert.severity) else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SeverityBadge(alert.severity)
                if (alert.acknowledgedAt != null) {
                    Text("Acknowledged", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.weight(1f))
                (if (alert.firing) alert.startedAt else alert.resolvedAt ?: alert.startedAt)?.let {
                    Text(formatRelative(it, now), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(alert.title.ifEmpty { alert.ruleName }, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                alert.ruleName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
