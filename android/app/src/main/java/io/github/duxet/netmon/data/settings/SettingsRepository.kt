package io.github.duxet.netmon.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.duxet.netmon.model.TimeRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** The app's settings, kept in a DataStore, with the API token encrypted. */
class SettingsRepository(context: Context, private val secrets: SecretBox = SecretBox()) {
    private val store = context.applicationContext.dataStore

    // Decrypting the token asks the keystore, which is no work for the main thread.
    val settings: Flow<AppSettings> = store.data.map { prefs -> prefs.toSettings() }.flowOn(Dispatchers.IO)

    suspend fun current(): AppSettings = settings.first()

    suspend fun saveServer(url: HttpUrl, auth: AuthMode, token: String? = null) {
        store.edit { prefs ->
            prefs[SERVER_URL] = url.toString()
            prefs[LAST_SERVER_URL] = url.toString()
            prefs[AUTH_MODE] = auth.name
            if (auth == AuthMode.Token && token != null) {
                prefs[TOKEN] = secrets.encrypt(token)
            } else {
                prefs.remove(TOKEN)
            }
            // Alerts already seen belong to the server they came from.
            prefs.remove(NOTIFIED_ALERTS)
        }
    }

    suspend fun forgetServer() {
        store.edit { prefs ->
            prefs.remove(SERVER_URL)
            prefs.remove(AUTH_MODE)
            prefs.remove(TOKEN)
            prefs.remove(NOTIFIED_ALERTS)
            prefs[ALERT_NOTIFICATIONS] = false
        }
    }

    suspend fun setTheme(theme: ThemeMode) = store.edit { it[THEME] = theme.name }

    suspend fun setDynamicColor(enabled: Boolean) = store.edit { it[DYNAMIC_COLOR] = enabled }

    suspend fun setAlertNotifications(enabled: Boolean) = store.edit { it[ALERT_NOTIFICATIONS] = enabled }

    suspend fun setRange(range: TimeRange) = store.edit { it[RANGE] = range.key }

    /** IDs of the firing alerts that were notified about already. */
    suspend fun notifiedAlerts(): Set<Long> =
        store.data.first()[NOTIFIED_ALERTS].orEmpty().mapNotNull { it.toLongOrNull() }.toSet()

    suspend fun setNotifiedAlerts(ids: Set<Long>) = store.edit { prefs ->
        prefs[NOTIFIED_ALERTS] = ids.map { it.toString() }.toSet()
    }

    private fun Preferences.toSettings(): AppSettings {
        val url = this[SERVER_URL]?.toHttpUrlOrNull()
        val auth = this[AUTH_MODE]?.let { name -> AuthMode.entries.find { it.name == name } } ?: AuthMode.None
        val token = this[TOKEN]?.let(secrets::decrypt)
        // A token that can't be decrypted any more (the key was lost) is no
        // token: the app asks for the server again rather than fail every request.
        val server = url?.takeUnless { auth == AuthMode.Token && token == null }?.let { ServerConfig(it, auth, token) }
        return AppSettings(
            server = server,
            theme = this[THEME]?.let { name -> ThemeMode.entries.find { it.name == name } } ?: ThemeMode.System,
            dynamicColor = this[DYNAMIC_COLOR] ?: false,
            alertNotifications = this[ALERT_NOTIFICATIONS] ?: false,
            range = TimeRange.fromKey(this[RANGE]) ?: TimeRange.Day,
            lastServerUrl = this[LAST_SERVER_URL],
        )
    }

    private companion object {
        val SERVER_URL = stringPreferencesKey("server_url")
        val LAST_SERVER_URL = stringPreferencesKey("last_server_url")
        val AUTH_MODE = stringPreferencesKey("auth_mode")
        val TOKEN = stringPreferencesKey("token")
        val THEME = stringPreferencesKey("theme")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val ALERT_NOTIFICATIONS = booleanPreferencesKey("alert_notifications")
        val RANGE = stringPreferencesKey("range")
        val NOTIFIED_ALERTS = stringSetPreferencesKey("notified_alerts")
    }
}
