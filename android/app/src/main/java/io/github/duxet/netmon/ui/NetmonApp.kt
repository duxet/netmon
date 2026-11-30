package io.github.duxet.netmon.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.duxet.netmon.Connection
import io.github.duxet.netmon.container
import io.github.duxet.netmon.data.settings.AuthMode
import io.github.duxet.netmon.data.settings.ThemeMode
import io.github.duxet.netmon.ui.alerts.AlertDetailScreen
import io.github.duxet.netmon.ui.alerts.AlertsScreen
import io.github.duxet.netmon.ui.clients.ClientDetailScreen
import io.github.duxet.netmon.ui.clients.ClientsScreen
import io.github.duxet.netmon.ui.components.AuthActions
import io.github.duxet.netmon.ui.components.LocalAuthActions
import io.github.duxet.netmon.ui.components.LocalConnection
import io.github.duxet.netmon.ui.components.pageViewModel
import io.github.duxet.netmon.ui.dashboard.DashboardScreen
import io.github.duxet.netmon.ui.live.LiveScreen
import io.github.duxet.netmon.ui.networks.NetworkDetailScreen
import io.github.duxet.netmon.ui.networks.NetworksScreen
import io.github.duxet.netmon.ui.settings.SettingsScreen
import io.github.duxet.netmon.ui.setup.SetupScreen
import io.github.duxet.netmon.ui.setup.SignInScreen
import io.github.duxet.netmon.ui.theme.NetmonTheme
import java.time.Duration
import kotlin.reflect.KClass
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Serializable data object SetupRoute
@Serializable data class SignInRoute(val url: String)
@Serializable data object ReauthRoute

@Serializable data object DashboardRoute
@Serializable data object ClientsGraph
@Serializable data object ClientsRoute
@Serializable data class ClientRoute(val id: String)
@Serializable data object LiveRoute
@Serializable data object NetworksGraph
@Serializable data object NetworksRoute
@Serializable data class NetworkRoute(val id: Long)
@Serializable data object AlertsGraph
@Serializable data object AlertsRoute
@Serializable data class AlertRoute(val id: Long)
@Serializable data object SettingsRoute

/** The destinations of the navigation bar, as the web UI's sidebar has them. */
private enum class TopLevel(val label: String, val icon: ImageVector, val route: Any, val routeClass: KClass<*>) {
    Dashboard("Dashboard", Icons.Outlined.SpaceDashboard, DashboardRoute, DashboardRoute::class),
    Clients("Clients", Icons.Outlined.Devices, ClientsGraph, ClientsGraph::class),
    Live("Live", Icons.Outlined.Speed, LiveRoute, LiveRoute::class),
    Networks("Networks", Icons.Outlined.Hub, NetworksGraph, NetworksGraph::class),
    Alerts("Alerts", Icons.Outlined.Notifications, AlertsGraph, AlertsGraph::class),
}

/**
 * The app: setting up a server until there is one, and then its pages.
 * [openAlert] holds an alert a notification was tapped for.
 */
@Composable
fun NetmonApp(openAlert: StateFlow<Long?>, onAlertOpened: () -> Unit) {
    val container = LocalContext.current.container
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
    val current = settings

    NetmonTheme(current?.theme ?: ThemeMode.System, current?.dynamicColor ?: false) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (current == null) return@Surface
            val server = current.server
            if (server == null) {
                Onboarding(current.lastServerUrl)
            } else {
                val connection = remember(server) { container.connect(server) }
                // A server, a token or a session of its own starts the pages afresh.
                key(connection) {
                    CompositionLocalProvider(LocalConnection provides connection) {
                        Pages(connection, openAlert, onAlertOpened)
                    }
                }
            }
        }
    }
}

@Composable
private fun Onboarding(lastServerUrl: String?) {
    val nav = rememberNavController()
    NavHost(nav, startDestination = SetupRoute) {
        composable<SetupRoute> {
            SetupScreen(initialUrl = null, suggested = lastServerUrl, onSignIn = { nav.navigate(SignInRoute(it.toString())) })
        }
        composable<SignInRoute> { entry ->
            val url = entry.toRoute<SignInRoute>().url.toHttpUrl()
            // Saving the session leaves onboarding, so there is nothing to do when it's done.
            SignInScreen(url, onDone = {}, onCancel = { nav.popBackStack() })
        }
    }
}

/** How many alerts are firing, for the badge on the navigation bar. */
class ShellViewModel(connection: Connection) : ViewModel() {
    private val loader = Loader(viewModelScope, flowOf(Unit), every = Duration.ofMinutes(1)) {
        connection.api.alerts(state = "firing", limit = 1).total
    }
    val firing = loader.state
}

@Composable
private fun Pages(connection: Connection, openAlert: StateFlow<Long?>, onAlertOpened: () -> Unit) {
    val nav = rememberNavController()
    // It outlives the pages, so it is one per connection rather than one for the app.
    val shell = pageViewModel(key = "shell:${System.identityHashCode(connection)}") { c, _ -> ShellViewModel(c) }
    val firing by shell.firing.collectAsStateWithLifecycle()
    val entry by nav.currentBackStackEntryAsState()
    val destination = entry?.destination
    val alert by openAlert.collectAsStateWithLifecycle()

    LaunchedEffect(alert) {
        alert?.let {
            nav.navigate(AlertRoute(it))
            onAlertOpened()
        }
    }

    val authActions = remember(connection) {
        AuthActions(reauthenticate = {
            if (connection.server.auth == AuthMode.Session) {
                nav.navigate(SignInRoute(connection.server.url.toString()))
            } else {
                nav.navigate(ReauthRoute)
            }
        })
    }

    CompositionLocalProvider(LocalAuthActions provides authActions) {
        NavigationSuiteScaffold(
            navigationSuiteItems = {
                TopLevel.entries.forEach { top ->
                    item(
                        selected = destination?.hierarchy?.any { it.hasRoute(top.routeClass) } == true,
                        onClick = { nav.navigateTop(top.route) },
                        icon = {
                            val count = firing.data ?: 0
                            if (top == TopLevel.Alerts && count > 0) {
                                BadgedBox(badge = { Badge { Text(if (count > 99) "99+" else count.toString()) } }) {
                                    Icon(top.icon, contentDescription = null)
                                }
                            } else {
                                Icon(top.icon, contentDescription = null)
                            }
                        },
                        label = { Text(top.label) },
                    )
                }
            },
        ) {
            Box(Modifier.fillMaxSize()) {
                PagesHost(nav, connection)
            }
        }
    }
}

@Composable
private fun PagesHost(nav: NavHostController, connection: Connection) {
    val openSettings = { nav.navigate(SettingsRoute) { launchSingleTop = true } }
    val openClient = { id: String -> nav.navigate(ClientRoute(id)) }
    val openNetwork = { id: Long -> nav.navigate(NetworkRoute(id)) }
    val back: () -> Unit = { nav.popBackStack() }
    val signIn = { url: HttpUrl -> nav.navigate(SignInRoute(url.toString())) }

    NavHost(nav, startDestination = DashboardRoute) {
        composable<DashboardRoute> {
            DashboardScreen(
                onSettings = openSettings,
                onClient = openClient,
                onNetwork = openNetwork,
                onClients = { nav.navigateTop(ClientsGraph) },
            )
        }
        navigation<ClientsGraph>(startDestination = ClientsRoute) {
            composable<ClientsRoute> { ClientsScreen(onSettings = openSettings, onClient = openClient) }
            composable<ClientRoute> { entry ->
                ClientDetailScreen(entry.toRoute<ClientRoute>().id, onBack = back, onHost = openClient)
            }
        }
        composable<LiveRoute> { LiveScreen(onSettings = openSettings, onClient = openClient) }
        navigation<NetworksGraph>(startDestination = NetworksRoute) {
            composable<NetworksRoute> { NetworksScreen(onSettings = openSettings, onNetwork = openNetwork) }
            composable<NetworkRoute> { entry ->
                NetworkDetailScreen(entry.toRoute<NetworkRoute>().id, onBack = back, onClient = openClient)
            }
        }
        navigation<AlertsGraph>(startDestination = AlertsRoute) {
            composable<AlertsRoute> { AlertsScreen(onSettings = openSettings, onAlert = { nav.navigate(AlertRoute(it)) }) }
            composable<AlertRoute> { entry ->
                AlertDetailScreen(entry.toRoute<AlertRoute>().id, onBack = back, onClient = openClient)
            }
        }
        composable<SettingsRoute> { SettingsScreen(onBack = back, onSignIn = signIn) }
        composable<ReauthRoute> {
            SetupScreen(initialUrl = connection.server.url.toString(), onSignIn = signIn, onCancel = back)
        }
        composable<SignInRoute> { entry ->
            SignInScreen(entry.toRoute<SignInRoute>().url.toHttpUrl(), onDone = back, onCancel = back)
        }
    }
}

/** Goes to a destination of the navigation bar, keeping each one's own back stack. */
private fun NavHostController.navigateTop(route: Any) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
