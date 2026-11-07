package dev.johann.injector.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.johann.injector.core.boost.BoostEstimator
import dev.johann.injector.core.fuel.FuelModelParams
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class TransportKind { BLUETOOTH, TCP, DEMO }

enum class EconomyUnit { L_PER_100KM, MPG_US, MPG_UK }

/** What the pump and trip meter show when typing a fill-up. Fill-ups are always stored in litres and km. */
enum class VolumeUnit { LITERS, US_GALLONS }

enum class DistanceUnit { KM, MILES }

/** App-wide settings. Everything learned about a car lives on its [VehicleEntity] instead. */
data class AppSettings(
    val kind: TransportKind = TransportKind.BLUETOOTH,
    /** The OBD adapter. One adapter moves between cars, so it isn't per vehicle. */
    val bluetoothAddress: String? = null,
    val bluetoothName: String? = null,
    val tcpHost: String = "192.168.1.10",
    val tcpPort: Int = 35000,
    /** Debug: write every raw command/response to a session log for replay tests. */
    val recordSessions: Boolean = false,
    val economyUnit: EconomyUnit = EconomyUnit.L_PER_100KM,
    /** Last units used in the fill-up dialog, so a trip abroad doesn't need re-picking each time. */
    val fillUpVolume: VolumeUnit = VolumeUnit.LITERS,
    val fillUpDistance: DistanceUnit = DistanceUnit.KM,
    /** Log GPS distance during drives to learn speedometer and odometer error. */
    val useGps: Boolean = false,
    /** Vehicle the app shows and logs to unless a connect identifies another. */
    val activeVehicleId: Long = 1,
    /** How the last Bluetooth connect to the adapter went (BluetoothLink, serialised). */
    val adapterLink: String? = null,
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
        val record = booleanPreferencesKey("record_sessions")
        val economyUnit = stringPreferencesKey("economy_unit")
        val fillUpVolume = stringPreferencesKey("fillup_volume")
        val fillUpDistance = stringPreferencesKey("fillup_distance")
        val useGps = booleanPreferencesKey("use_gps")
        val activeVehicle = longPreferencesKey("active_vehicle")
        val vehiclesMigrated = booleanPreferencesKey("vehicles_migrated")
        val adapterLink = stringPreferencesKey("adapter_link")
    }

    /** Per-car keys from before vehicles existed (schema 4); read once to seed vehicle 1. */
    private object LegacyKeys {
        val protocol = stringPreferencesKey("saved_protocol")
        val correction = doublePreferencesKey("fuel_correction")
        val loadVerdict = stringPreferencesKey("load_verdict")
        val speedFactor = doublePreferencesKey("speed_pid_factor")
        val odoFactor = doublePreferencesKey("odometer_factor")
        val carAddress = stringPreferencesKey("car_address")
        val carName = stringPreferencesKey("car_name")
        val loadRpmScale = doublePreferencesKey("load_rpm_scale")
        val mafCoef = doublePreferencesKey("maf_coef")
        val vcdsAt = longPreferencesKey("vcds_calibrated_at")
        val vcdsModel = stringPreferencesKey("vcds_model")
        val vcdsModelInfo = stringPreferencesKey("vcds_model_info")
        val useVcds = booleanPreferencesKey("use_vcds")
        val obdPids = stringPreferencesKey("obd_pids")
        val dashboard = stringPreferencesKey("dashboard_layout")
        val boostVe = doublePreferencesKey("boost_ve")
    }

    val settings: Flow<AppSettings> = store.data.map { it.toSettings() }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { p ->
            val new = transform(p.toSettings())
            p[Keys.kind] = new.kind.name
            p.setOrRemove(Keys.btAddress, new.bluetoothAddress)
            p.setOrRemove(Keys.btName, new.bluetoothName)
            p[Keys.tcpHost] = new.tcpHost
            p[Keys.tcpPort] = new.tcpPort
            p[Keys.record] = new.recordSessions
            p[Keys.economyUnit] = new.economyUnit.name
            p[Keys.fillUpVolume] = new.fillUpVolume.name
            p[Keys.fillUpDistance] = new.fillUpDistance.name
            p[Keys.useGps] = new.useGps
            p[Keys.activeVehicle] = new.activeVehicleId
            p.setOrRemove(Keys.adapterLink, new.adapterLink)
        }
    }

    /**
     * Once only: hands the per-car settings saved before vehicles existed to [seed] (vehicle 1)
     * and marks them moved. Returns false when there was nothing to do.
     */
    suspend fun migrateLegacyCarSettings(seed: suspend (VehicleEntity.() -> VehicleEntity) -> Unit): Boolean {
        val p = store.data.first()
        if (p[Keys.vehiclesMigrated] == true) return false
        seed {
            copy(
                savedProtocol = p[LegacyKeys.protocol],
                fuelCorrection = p[LegacyKeys.correction] ?: fuelCorrection,
                loadVerdict = p[LegacyKeys.loadVerdict] ?: loadVerdict,
                speedPidFactor = p[LegacyKeys.speedFactor] ?: speedPidFactor,
                odometerFactor = p[LegacyKeys.odoFactor] ?: odometerFactor,
                carBluetoothAddress = p[LegacyKeys.carAddress],
                carBluetoothName = p[LegacyKeys.carName],
                loadRpmScale = p[LegacyKeys.loadRpmScale] ?: FuelModelParams.DEFAULT_LOAD_RPM_SCALE,
                mafCoef = p[LegacyKeys.mafCoef],
                vcdsCalibratedAt = p[LegacyKeys.vcdsAt] ?: 0,
                vcdsModel = p[LegacyKeys.vcdsModel],
                vcdsModelInfo = p[LegacyKeys.vcdsModelInfo],
                useVcds = p[LegacyKeys.useVcds] ?: false,
                obdPids = p[LegacyKeys.obdPids],
                dashboardLayout = p[LegacyKeys.dashboard],
                boostVe = p[LegacyKeys.boostVe] ?: BoostEstimator.DEFAULT_VE,
            )
        }
        store.edit { it[Keys.vehiclesMigrated] = true }
        return true
    }

    /** Writes per-car values the way builds before vehicles did, to test the hand-over. */
    @androidx.annotation.VisibleForTesting
    suspend fun writeLegacyCarSettings(protocol: String, correction: Double, carAddress: String, boostVe: Double) {
        store.edit {
            it[LegacyKeys.protocol] = protocol
            it[LegacyKeys.correction] = correction
            it[LegacyKeys.carAddress] = carAddress
            it[LegacyKeys.boostVe] = boostVe
            it.remove(Keys.vehiclesMigrated)
        }
    }

    private fun Preferences.toSettings(): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            kind = enumOr(this[Keys.kind], defaults.kind),
            bluetoothAddress = this[Keys.btAddress],
            bluetoothName = this[Keys.btName],
            tcpHost = this[Keys.tcpHost] ?: defaults.tcpHost,
            tcpPort = this[Keys.tcpPort] ?: defaults.tcpPort,
            recordSessions = this[Keys.record] ?: defaults.recordSessions,
            economyUnit = enumOr(this[Keys.economyUnit], defaults.economyUnit),
            fillUpVolume = enumOr(this[Keys.fillUpVolume], defaults.fillUpVolume),
            fillUpDistance = enumOr(this[Keys.fillUpDistance], defaults.fillUpDistance),
            useGps = this[Keys.useGps] ?: defaults.useGps,
            activeVehicleId = this[Keys.activeVehicle] ?: defaults.activeVehicleId,
            adapterLink = this[Keys.adapterLink],
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: default

    private fun <T> MutablePreferences.setOrRemove(key: Preferences.Key<T>, value: T?) {
        if (value == null) remove(key) else set(key, value)
    }
}
