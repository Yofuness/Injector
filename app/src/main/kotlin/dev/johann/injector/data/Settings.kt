package dev.johann.injector.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class TransportKind { BLUETOOTH, TCP, DEMO }

data class ConnectionSettings(
    val kind: TransportKind = TransportKind.BLUETOOTH,
    val bluetoothAddress: String? = null,
    val bluetoothName: String? = null,
    val tcpHost: String = "192.168.1.10",
    val tcpPort: Int = 35000,
    /** Protocol found on the last successful connect; skips the slow auto-search next time. */
    val savedProtocol: String? = null,
    /** Debug: write every raw command/response to a session log for replay tests. */
    val recordSessions: Boolean = false,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("settings")

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.dataStore

    private object Keys {
        val kind = stringPreferencesKey("transport_kind")
        val btAddress = stringPreferencesKey("bt_address")
        val btName = stringPreferencesKey("bt_name")
        val tcpHost = stringPreferencesKey("tcp_host")
        val tcpPort = intPreferencesKey("tcp_port")
        val protocol = stringPreferencesKey("saved_protocol")
        val record = booleanPreferencesKey("record_sessions")
    }

    val settings: Flow<ConnectionSettings> = store.data.map { it.toSettings() }

    suspend fun current(): ConnectionSettings = settings.first()

    suspend fun update(transform: (ConnectionSettings) -> ConnectionSettings) {
        store.edit { p ->
            val new = transform(p.toSettings())
            p[Keys.kind] = new.kind.name
            p.setOrRemove(Keys.btAddress, new.bluetoothAddress)
            p.setOrRemove(Keys.btName, new.bluetoothName)
            p[Keys.tcpHost] = new.tcpHost
            p[Keys.tcpPort] = new.tcpPort
            p.setOrRemove(Keys.protocol, new.savedProtocol)
            p[Keys.record] = new.recordSessions
        }
    }

    private fun Preferences.toSettings(): ConnectionSettings {
        val defaults = ConnectionSettings()
        return ConnectionSettings(
            kind = this[Keys.kind]?.let { runCatching { TransportKind.valueOf(it) }.getOrNull() } ?: defaults.kind,
            bluetoothAddress = this[Keys.btAddress],
            bluetoothName = this[Keys.btName],
            tcpHost = this[Keys.tcpHost] ?: defaults.tcpHost,
            tcpPort = this[Keys.tcpPort] ?: defaults.tcpPort,
            savedProtocol = this[Keys.protocol],
            recordSessions = this[Keys.record] ?: defaults.recordSessions,
        )
    }

    private fun <T> MutablePreferences.setOrRemove(key: Preferences.Key<T>, value: T?) {
        if (value == null) remove(key) else set(key, value)
    }
}
