package io.github.duxet.netmon.ui.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.duxet.netmon.AppContainer
import io.github.duxet.netmon.container
import io.github.duxet.netmon.data.ApiException
import io.github.duxet.netmon.data.DEFAULT_PORT
import io.github.duxet.netmon.data.describe
import io.github.duxet.netmon.data.display
import io.github.duxet.netmon.data.parseServerAddress
import io.github.duxet.netmon.data.settings.AuthMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class SetupViewModel(private val container: AppContainer, initialUrl: String?, suggested: String?) : ViewModel() {
    enum class Step { Address, ChooseAuth, Token }

    data class State(
        val address: String = "",
        val token: String = "",
        val step: Step = Step.Address,
        val url: HttpUrl? = null,
        val checking: Boolean = false,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(
        initialUrl?.toHttpUrl()?.let { State(address = it.display(), step = Step.ChooseAuth, url = it) }
            ?: State(address = suggested?.toHttpUrlOrNull()?.display() ?: ""),
    )
    val state = _state.asStateFlow()

    fun setAddress(value: String) = _state.update { it.copy(address = value, error = null) }

    fun setToken(value: String) = _state.update { it.copy(token = value, error = null) }

    fun back() = _state.update {
        when (it.step) {
            Step.Token -> it.copy(step = Step.ChooseAuth, error = null)
            else -> it.copy(step = Step.Address, error = null)
        }
    }

    fun useToken() = _state.update { it.copy(step = Step.Token, error = null) }

    /** Checks that a netmon answers at the address, and whether it asks people to sign in. */
    fun connect() {
        val url = parseServerAddress(state.value.address)
        if (url == null) {
            _state.update { it.copy(error = "That isn't an address. Try 192.168.1.1 or https://netmon.example.com.") }
            return
        }
        check {
            val session = container.api(url).session()
            if (session.authEnabled) {
                _state.update { it.copy(step = Step.ChooseAuth, url = url) }
            } else {
                container.api(url).status()
                container.settings.saveServer(url, AuthMode.None)
            }
        }
    }

    /** Checks the token with netmon before keeping it. */
    fun submitToken() {
        val url = state.value.url ?: return
        val token = state.value.token.trim()
        if (!token.startsWith("netmon_")) {
            _state.update { it.copy(error = "netmon's API tokens start with netmon_.") }
            return
        }
        check {
            try {
                container.api(url, token).session()
            } catch (e: ApiException) {
                if (e.unauthorized) throw IllegalArgumentException("netmon doesn't know this token. Was it revoked?")
                throw e
            }
            container.settings.saveServer(url, AuthMode.Token, token)
        }
    }

    private fun check(block: suspend () -> Unit) {
        _state.update { it.copy(checking = true, error = null) }
        viewModelScope.launch {
            try {
                block()
                _state.update { it.copy(checking = false) }
            } catch (e: Exception) {
                _state.update { it.copy(checking = false, error = if (e is IllegalArgumentException) e.message else e.describe()) }
            }
        }
    }
}

/**
 * Asks for the server, and then how to sign in to it. With [initialUrl] it
 * starts at signing in, for when netmon no longer takes the app's session or
 * token. [suggested] is the address to offer, such as the one used before
 * signing out. Saving the server is what leaves the page.
 */
@Composable
fun SetupScreen(
    initialUrl: String?,
    onSignIn: (HttpUrl) -> Unit,
    suggested: String? = null,
    onCancel: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val model: SetupViewModel = viewModel { SetupViewModel(context.container, initialUrl, suggested) }
    val state by model.state.collectAsStateWithLifecycle()

    Scaffold { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(32.dp))
            Icon(Icons.Outlined.Radar, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            Text("netmon", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Traffic flows of your home network",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(32.dp))

            Column(Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
                when (state.step) {
                    SetupViewModel.Step.Address -> AddressStep(state, model)
                    SetupViewModel.Step.ChooseAuth -> ChooseAuthStep(state, model, onSignIn)
                    SetupViewModel.Step.Token -> TokenStep(state, model)
                }
                state.error?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                if (onCancel != null) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Cancel") }
                }
            }
        }
    }
}

@Composable
private fun AddressStep(state: SetupViewModel.State, model: SetupViewModel) {
    Text("Where does netmon run?", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))
    Text(
        "The address you open its web UI at. Without a port, netmon's own ($DEFAULT_PORT) is used.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(16.dp))
    OutlinedTextField(
        value = state.address,
        onValueChange = model::setAddress,
        label = { Text("Address") },
        placeholder = { Text("192.168.1.1 or https://netmon.example.com") },
        singleLine = true,
        enabled = !state.checking,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onGo = { model.connect() }),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(16.dp))
    Button(
        onClick = model::connect,
        enabled = state.address.isNotBlank() && !state.checking,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (state.checking) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Connect")
    }
}

@Composable
private fun ChooseAuthStep(state: SetupViewModel.State, model: SetupViewModel, onSignIn: (HttpUrl) -> Unit) {
    val url = state.url ?: return
    Text("Sign in to ${url.host}", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))
    Text(
        "This netmon asks people to sign in with single sign-on.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(16.dp))
    AuthOption(
        icon = { Icon(Icons.AutoMirrored.Outlined.Login, null) },
        title = "Sign in",
        description = "With your identity provider, as in the web UI. Lets you rename devices and acknowledge alerts too. " +
            "The session lasts 7 days.",
        onClick = { onSignIn(url) },
    )
    Spacer(Modifier.height(12.dp))
    AuthOption(
        icon = { Icon(Icons.Outlined.Key, null) },
        title = "Use an API token",
        description = "Made under Settings → Configuration → API tokens. Tokens only read: they work until revoked, " +
            "but can't change anything.",
        onClick = model::useToken,
    )
    Spacer(Modifier.height(8.dp))
    TextButton(onClick = model::back) { Text("Use another address") }
}

@Composable
private fun AuthOption(icon: @Composable () -> Unit, title: String, description: String, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            icon()
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TokenStep(state: SetupViewModel.State, model: SetupViewModel) {
    Text("API token", style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(4.dp))
    Text(
        "Make one in netmon's web UI under Settings → Configuration → API tokens, and paste it here. " +
            "It is kept encrypted on this device.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(16.dp))
    OutlinedTextField(
        value = state.token,
        onValueChange = model::setToken,
        label = { Text("Token") },
        placeholder = { Text("netmon_…") },
        singleLine = true,
        enabled = !state.checking,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onDone = { model.submitToken() }),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(16.dp))
    Button(onClick = model::submitToken, enabled = state.token.isNotBlank() && !state.checking, modifier = Modifier.fillMaxWidth()) {
        if (state.checking) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Use token")
    }
    TextButton(onClick = model::back) { Text("Back") }
}
