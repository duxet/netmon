package io.github.duxet.netmon.ui.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.duxet.netmon.BuildConfig
import io.github.duxet.netmon.Connection
import io.github.duxet.netmon.data.Session
import io.github.duxet.netmon.data.Status
import io.github.duxet.netmon.data.clearCookies
import io.github.duxet.netmon.data.describe
import io.github.duxet.netmon.data.display
import io.github.duxet.netmon.data.settings.AppSettings
import io.github.duxet.netmon.data.settings.AuthMode
import io.github.duxet.netmon.data.settings.SettingsRepository
import io.github.duxet.netmon.data.settings.ThemeMode
import io.github.duxet.netmon.notifications.AlertNotifications
import io.github.duxet.netmon.ui.Loader
import io.github.duxet.netmon.ui.components.CollectorBanner
import io.github.duxet.netmon.ui.components.DetailRow
import io.github.duxet.netmon.ui.components.LocalConnection
import io.github.duxet.netmon.ui.components.Page
import io.github.duxet.netmon.ui.components.RefreshableList
import io.github.duxet.netmon.ui.components.SectionCard
import io.github.duxet.netmon.ui.components.pageViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.HttpUrl

data class ServerInfo(val session: Session, val status: Status)

class SettingsViewModel(private val connection: Connection, private val settings: SettingsRepository) : ViewModel() {
    val app = settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val loader = Loader(viewModelScope, flowOf(Unit)) {
        coroutineScope {
            val session = async { connection.api.session() }
            val status = async { connection.api.status() }
            ServerInfo(session.await(), status.await())
        }
    }
    val server = loader.state

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    fun refresh() = loader.refresh()

    fun messageShown() {
        _message.value = null
    }

    fun setTheme(theme: ThemeMode) = viewModelScope.launch { settings.setTheme(theme) }

    fun setDynamicColor(enabled: Boolean) = viewModelScope.launch { settings.setDynamicColor(enabled) }

    /**
     * Turns the alert check on or off. Alerts firing now are taken as known, so
     * that turning it on doesn't notify about everything at once.
     */
    fun setAlertNotifications(context: android.content.Context, enabled: Boolean) = viewModelScope.launch {
        if (enabled) {
            try {
                val firing = connection.api.alerts(state = "firing", limit = 100).items
                settings.setNotifiedAlerts(firing.map { it.id }.toSet())
            } catch (e: Exception) {
                _message.value = e.describe()
                return@launch
            }
            settings.setAlertNotifications(true)
            AlertNotifications.schedule(context)
        } else {
            settings.setAlertNotifications(false)
            AlertNotifications.cancel(context)
        }
    }

    /** Ends the session or forgets the token, and goes back to setting up a server. */
    fun disconnect(context: android.content.Context) = viewModelScope.launch {
        if (connection.server.auth == AuthMode.Session) {
            runCatching { connection.api.signOut() }
            clearCookies()
        }
        AlertNotifications.cancel(context)
        settings.forgetServer()
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onSignIn: (HttpUrl) -> Unit) {
    val model = pageViewModel { connection, settings -> SettingsViewModel(connection, settings) }
    val app by model.app.collectAsStateWithLifecycle()
    val server by model.server.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val connection = LocalConnection.current
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var confirmDisconnect by remember { mutableStateOf(false) }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            model.messageShown()
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.setAlertNotifications(context, true)
    }

    Page(title = "Settings", onBack = onBack, snackbar = snackbar) { padding ->
        RefreshableList(padding, server.refreshing, model::refresh) {
            item {
                SectionCard("Server") {
                    val url = connection.server.url
                    DetailRow("Address", url.display())
                    server.data?.let { info ->
                        DetailRow("Version", info.status.version.ifEmpty { "Unknown" })
                        DetailRow(
                            "Signed in",
                            when (connection.server.auth) {
                                AuthMode.None -> "netmon has no sign-in"
                                AuthMode.Token -> "With a read-only API token"
                                AuthMode.Session -> info.session.user?.let { user ->
                                    listOfNotNull(user.name, user.email).joinToString(" · ").ifEmpty { "Yes" }
                                } ?: "Yes"
                            },
                        )
                    }
                    server.error?.let {
                        Text(it.describe(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    server.data?.status?.collector?.let {
                        Spacer(Modifier.height(8.dp))
                        CollectorBanner(it)
                    }
                    if (connection.server.readOnly) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "API tokens only read: names, icons, acknowledgements and snoozes can be changed after signing in.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, url.toString().toUri())) }) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.padding(end = 8.dp))
                            Text("Web UI")
                        }
                        if (connection.server.readOnly) {
                            OutlinedButton(onClick = { onSignIn(url) }) {
                                Icon(Icons.AutoMirrored.Outlined.Login, null, Modifier.padding(end = 8.dp))
                                Text("Sign in")
                            }
                        }
                        OutlinedButton(onClick = { confirmDisconnect = true }) {
                            Icon(Icons.AutoMirrored.Outlined.Logout, null, Modifier.padding(end = 8.dp))
                            Text(if (connection.server.auth == AuthMode.Session) "Sign out" else "Disconnect")
                        }
                    }
                }
            }
            app?.let { settings ->
                item { Appearance(settings, model) }
                item {
                    SectionCard(
                        "Notifications",
                        description = "netmon's own channels (ntfy, Telegram, …) are quicker and work away from home",
                    ) {
                        SwitchRow(
                            title = "Notify about new alerts",
                            description = "Checks netmon for alerts that start firing every 15 minutes, while this phone can reach it.",
                            checked = settings.alertNotifications,
                            onChange = { enabled ->
                                if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !AlertNotifications.canNotify(context)) {
                                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    model.setAlertNotifications(context, enabled)
                                }
                            },
                        )
                    }
                }
            }
            item {
                SectionCard("About") {
                    DetailRow("App version", BuildConfig.VERSION_NAME)
                    TextButton(onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, "https://duxet.github.io/netmon/".toUri()))
                    }) { Text("netmon's project page") }
                }
            }
        }
    }

    if (confirmDisconnect) {
        val session = connection.server.auth == AuthMode.Session
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text(if (session) "Sign out?" else "Disconnect?") },
            text = {
                Text(
                    if (session) {
                        "This ends the app's session on ${connection.server.url.host}. It doesn't sign you out of your identity provider."
                    } else {
                        "The app forgets ${connection.server.url.host}" +
                            (if (connection.server.auth == AuthMode.Token) " and its API token." else ".")
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    model.disconnect(context)
                }) { Text(if (session) "Sign out" else "Disconnect") }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Appearance(settings: AppSettings, model: SettingsViewModel) {
    SectionCard("Appearance") {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ThemeMode.entries.forEachIndexed { i, theme ->
                SegmentedButton(
                    selected = settings.theme == theme,
                    onClick = { model.setTheme(theme) },
                    shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                ) { Text(theme.name) }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Spacer(Modifier.height(8.dp))
            SwitchRow(
                title = "Wallpaper colors",
                description = "Use the colors of your wallpaper instead of netmon's.",
                checked = settings.dynamicColor,
                onChange = { model.setDynamicColor(it) },
            )
        }
    }
}

@Composable
private fun SwitchRow(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    )
}
