package io.github.duxet.netmon.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.DevicesOther
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Laptop
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.LocalLaundryService
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Speaker
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Tablet
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.duxet.netmon.data.ApiException
import io.github.duxet.netmon.data.CollectorStatus
import io.github.duxet.netmon.data.describe
import io.github.duxet.netmon.model.TimeRange
import io.github.duxet.netmon.model.formatBytes
import io.github.duxet.netmon.ui.Load
import io.github.duxet.netmon.ui.theme.Netmon

val ScreenPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)

/** A titled card, the app's version of the web UI's chart cards. */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (description != null) {
                        Text(
                            description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                action?.invoke()
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** A number with what it is, such as the traffic downloaded in the range. */
@Composable
fun StatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    footer: String? = null,
    accent: Color? = null,
    delta: String? = null,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (accent != null) {
                    Box(Modifier.size(8.dp).background(accent, CircleShape))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (delta != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        delta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
            if (footer != null) {
                Text(
                    footer,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Two stat cards side by side. */
@Composable
fun StatRow(content: @Composable (Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        content(Modifier.weight(1f))
    }
}

data class RankedRow(
    val key: String,
    val label: String,
    val download: Long,
    val upload: Long,
    val sublabel: String? = null,
    val icon: ImageVector? = null,
    val color: Color? = null,
) {
    val total: Long get() = download + upload
}

/** Rows ranked by traffic, each with a bar split into download and upload. */
@Composable
fun RankedList(rows: List<RankedRow>, modifier: Modifier = Modifier, onClick: ((RankedRow) -> Unit)? = null) {
    val max = rows.maxOfOrNull { it.total }?.coerceAtLeast(1) ?: 1
    val colors = Netmon.colors
    Column(modifier) {
        rows.forEach { row ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .then(if (onClick != null) Modifier.clickable { onClick(row) } else Modifier)
                    .padding(vertical = 6.dp, horizontal = 4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (row.color != null) {
                        Box(Modifier.size(10.dp).background(row.color, CircleShape))
                        Spacer(Modifier.width(8.dp))
                    }
                    if (row.icon != null) {
                        Icon(row.icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(8.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(row.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (row.sublabel != null) {
                            Text(
                                row.sublabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(formatBytes(row.total), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier
                        .fillMaxWidth(row.total.toFloat() / max)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                ) {
                    if (row.download > 0) Box(Modifier.weight(row.download.toFloat()).height(6.dp).background(colors.download))
                    if (row.upload > 0) Box(Modifier.weight(row.upload.toFloat()).height(6.dp).background(colors.upload))
                }
            }
        }
    }
}

@Composable
fun RangeSelector(range: TimeRange, onSelect: (TimeRange) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TimeRange.entries.forEach { option ->
            FilterChip(
                selected = option == range,
                onClick = { onSelect(option) },
                label = { Text(option.short) },
            )
        }
    }
}

/** A page's content, or what keeps it from being shown. */
@Composable
fun <T> LoadContent(
    load: Load<T>,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    val data = load.data
    when {
        data != null -> content(data)
        load.error != null -> ErrorState(load.error, onRetry, modifier)
        else -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}

/** Tells why loading failed, with a way to try again. */
@Composable
fun ErrorState(error: Throwable, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val signIn = LocalAuthActions.current
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            if (error is ApiException) Icons.Outlined.ErrorOutline else Icons.Outlined.CloudOff,
            contentDescription = null,
            modifier = Modifier.size(40.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Text(error.describe(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        if (error is ApiException && error.unauthorized) {
            OutlinedButton(onClick = signIn.reauthenticate) { Text("Sign in again") }
        } else {
            OutlinedButton(onClick = onRetry) { Text("Try again") }
        }
    }
}

/** An error shown above data that is still there from before. */
@Composable
fun ErrorBanner(error: Throwable, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Text(
                error.describe(),
                Modifier.weight(1f).padding(vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (onRetry != null) TextButton(onClick = onRetry) { Text("Retry") }
        }
    }
}

@Composable
fun EmptyState(title: String, modifier: Modifier = Modifier, description: String? = null, icon: ImageVector? = null) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
        }
        Text(title, style = MaterialTheme.typography.bodyMedium)
        if (description != null) {
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A thin bar at the top of a page while it loads again. */
@Composable
fun RefreshIndicator(refreshing: Boolean) {
    if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
}

/** Tells when netmon isn't recording traffic, as the banner on top of the web UI's pages does. */
@Composable
fun CollectorBanner(collector: CollectorStatus?, modifier: Modifier = Modifier) {
    val problem = when {
        collector == null -> null
        !collector.running -> "netmon isn't recording traffic: " + (collector.error ?: "the collector didn't start.")
        collector.error != null -> "Recording traffic failed: ${collector.error}"
        collector.stale -> "netmon hasn't recorded traffic for a while; recording seems stuck."
        collector.warnings.isNotEmpty() -> collector.warnings.joinToString("\n")
        else -> null
    } ?: return
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = Netmon.colors.warning.copy(alpha = 0.15f),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.WarningAmber, null, tint = Netmon.colors.warning)
            Spacer(Modifier.width(12.dp))
            Text(problem, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** A label and its value, for the details of a device or an alert. */
@Composable
fun DetailRow(label: String, value: String, monospace: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(
            label,
            Modifier.width(120.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = if (monospace) FontFamily.Monospace else null,
        )
    }
}

/** What each device icon the API knows looks like. */
fun deviceIcon(name: String?): ImageVector = when (name) {
    "desktop" -> Icons.Outlined.DesktopWindows
    "laptop" -> Icons.Outlined.Laptop
    "tablet" -> Icons.Outlined.Tablet
    "smartphone" -> Icons.Outlined.Smartphone
    "watch" -> Icons.Outlined.Watch
    "tv" -> Icons.Outlined.Tv
    "media_player" -> Icons.Outlined.Cast
    "game_console" -> Icons.Outlined.SportsEsports
    "speaker" -> Icons.Outlined.Speaker
    "router" -> Icons.Outlined.Router
    "access_point" -> Icons.Outlined.Wifi
    "switch" -> Icons.Outlined.Lan
    "server" -> Icons.Outlined.Dns
    "nas" -> Icons.Outlined.Storage
    "printer" -> Icons.Outlined.Print
    "camera" -> Icons.Outlined.Videocam
    "light" -> Icons.Outlined.Lightbulb
    "plug" -> Icons.Outlined.Power
    "thermostat" -> Icons.Outlined.Thermostat
    "appliance" -> Icons.Outlined.LocalLaundryService
    "iot" -> Icons.Outlined.Memory
    "phone" -> Icons.Outlined.Phone
    "car" -> Icons.Outlined.DirectionsCar
    "remote" -> Icons.Outlined.Public
    else -> Icons.Outlined.DevicesOther
}

/** A device's icon in a tinted circle, as list rows lead with it. */
@Composable
fun DeviceAvatar(icon: String?, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.primary) {
    Box(
        modifier
            .size(40.dp)
            .background(tint.copy(alpha = 0.12f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(deviceIcon(icon), contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
    }
}

/** A network's name in its color. */
@Composable
fun NetworkTag(name: String, color: String?) {
    val c = Netmon.colors.network(color)
    Row(
        Modifier
            .background(c.copy(alpha = 0.14f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).background(c, CircleShape))
        Spacer(Modifier.width(4.dp))
        Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
    }
}
