package io.github.duxet.netmon.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.duxet.netmon.Connection
import io.github.duxet.netmon.data.KnownDevice
import io.github.duxet.netmon.data.LiveSample
import io.github.duxet.netmon.model.LIVE_POLL
import io.github.duxet.netmon.model.LiveDeviceSeries
import io.github.duxet.netmon.model.LiveView
import io.github.duxet.netmon.model.buildLiveView
import io.github.duxet.netmon.model.formatNumber
import io.github.duxet.netmon.model.formatRate
import io.github.duxet.netmon.model.label
import io.github.duxet.netmon.model.mergeSamples
import io.github.duxet.netmon.model.normalizeMac
import io.github.duxet.netmon.ui.components.EmptyState
import io.github.duxet.netmon.ui.components.ErrorBanner
import io.github.duxet.netmon.ui.components.Legend
import io.github.duxet.netmon.ui.components.LiveChart
import io.github.duxet.netmon.ui.components.Page
import io.github.duxet.netmon.ui.components.ScreenPadding
import io.github.duxet.netmon.ui.components.SectionCard
import io.github.duxet.netmon.ui.components.Sparkline
import io.github.duxet.netmon.ui.components.StatCard
import io.github.duxet.netmon.ui.components.StatRow
import io.github.duxet.netmon.ui.components.DeviceAvatar
import io.github.duxet.netmon.ui.components.pageViewModel
import io.github.duxet.netmon.ui.theme.Netmon
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

class LiveViewModel(private val connection: Connection) : ViewModel() {
    enum class Status { Connecting, Live, Failing }

    data class State(
        val view: LiveView = LiveView(),
        val status: Status = Status.Connecting,
        val error: Throwable? = null,
        val devices: Map<String, KnownDevice> = emptyMap(),
    )

    private var samples = emptyList<LiveSample>()

    /**
     * Asks for the samples it doesn't have yet once a second, while the page
     * is visible: asking is what makes netmon measure, so it stops as soon as
     * the page is left. Samples stay for as long as they make a continuous
     * history; after a longer break, it starts over.
     */
    val state = flow {
        var current = State(view = buildLiveView(samples))
        var failures = 0
        while (true) {
            try {
                val incoming = connection.api.live(samples.lastOrNull()?.time)
                samples = mergeSamples(samples, incoming)
                val devices = runCatching { connection.directory.devicesByMac() }.getOrDefault(current.devices)
                failures = 0
                current = State(buildLiveView(samples), Status.Live, null, devices)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures += 1
                current = current.copy(status = Status.Failing, error = e)
            }
            emit(current)
            delay(if (failures == 0) LIVE_POLL.toMillis() else min(LIVE_POLL.toMillis() shl failures, MAX_RETRY_DELAY))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(1_000), State())

    private companion object {
        const val MAX_RETRY_DELAY = 10_000L
    }
}

@Composable
fun LiveScreen(onSettings: () -> Unit, onClient: (String) -> Unit) {
    val model = pageViewModel { connection, _ -> LiveViewModel(connection) }
    val state by model.state.collectAsStateWithLifecycle()
    val view = state.view
    val newest = view.total.lastOrNull()

    Page(
        title = "Live",
        subtitle = when (state.status) {
            LiveViewModel.Status.Connecting -> "Connecting…"
            LiveViewModel.Status.Live -> "What each device uses right now"
            LiveViewModel.Status.Failing -> "Reconnecting…"
        },
        actions = {
            StatusDot(state.status)
            IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = ScreenPadding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.error?.takeIf { state.status == LiveViewModel.Status.Failing }?.let { error ->
                item { ErrorBanner(error, onRetry = null) }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatRow { modifier ->
                        StatCard("Download", newest?.let { formatRate(it.download.toDouble()) } ?: "—", modifier, accent = Netmon.colors.download,
                            footer = "Peak ${formatRate(view.peakDownload.toDouble())}")
                        StatCard("Upload", newest?.let { formatRate(it.upload.toDouble()) } ?: "—", modifier, accent = Netmon.colors.upload,
                            footer = "Peak ${formatRate(view.peakUpload.toDouble())}")
                    }
                    StatRow { modifier ->
                        StatCard("Active devices", formatNumber(view.active.toLong()), modifier, footer = "In the last 10 seconds")
                        StatCard("Seen", formatNumber(view.devices.size.toLong()), modifier, footer = "In the last 2 minutes")
                    }
                }
            }
            item {
                SectionCard(title = "Whole network", description = "The last two minutes, per second", action = { Legend() }) {
                    LiveChart(view.total)
                }
            }
            if (view.devices.isEmpty()) {
                item {
                    EmptyState(
                        if (state.status == LiveViewModel.Status.Connecting) "Waiting for the first samples…" else "No device has traffic right now",
                        description = "On Linux, netmon starts measuring when the page is opened.",
                        icon = Icons.Outlined.Speed,
                    )
                }
            }
            items(view.devices, key = { it.mac }) { device ->
                LiveDeviceRow(device, state.devices[normalizeMac(device.mac)]) { onClient(device.mac) }
            }
        }
    }
}

@Composable
private fun StatusDot(status: LiveViewModel.Status) {
    val color = when (status) {
        LiveViewModel.Status.Live -> Netmon.colors.good
        LiveViewModel.Status.Connecting -> MaterialTheme.colorScheme.outline
        LiveViewModel.Status.Failing -> Netmon.colors.critical
    }
    Box(Modifier.padding(horizontal = 8.dp).size(10.dp).background(color, CircleShape))
}

@Composable
private fun LiveDeviceRow(device: LiveDeviceSeries, known: KnownDevice?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .alpha(if (device.active) 1f else 0.55f)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DeviceAvatar(known?.icon)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(known?.label() ?: device.ip ?: device.mac, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                device.ip ?: device.mac,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Sparkline(device.points, device.peak)
        Spacer(Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.width(96.dp)) {
            Text(
                "↓ ${formatRate(device.download.toDouble())}",
                style = MaterialTheme.typography.labelMedium,
                color = Netmon.colors.download,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            Text(
                "↑ ${formatRate(device.upload.toDouble())}",
                style = MaterialTheme.typography.labelMedium,
                color = Netmon.colors.upload,
                maxLines = 1,
            )
        }
    }
}
