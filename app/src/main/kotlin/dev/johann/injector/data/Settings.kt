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
import dev.johann.injector.core.fuel.LoadVerdict
import dev.johann.injector.core.vcds.VcdsModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class TransportKind { BLUETOOTH, TCP, DEMO }

enum class EconomyUnit { L_PER_100KM, MPG_US, MPG_UK }

data class AppSettings(
    val kind: TransportKind = TransportKind.BLUETOOTH,
    val bluetoothAddress: String? = null,
    val bluetoothName: String? = null,
    val tcpHost: String = "192.168.1.10",
    val tcpPort: Int = 35000,
    /** Protocol found on the last successful connect; skips the slow auto-search next time. */
    val savedProtocol: String? = null,
    /** Debug: write every raw command/response to a session log for replay tests. */
    val recordSessions: Boolean = false,
    val economyUnit: EconomyUnit = EconomyUnit.L_PER_100KM,
    /** Fill-up learned multiplier for the fuel estimate (phase 4). */
    val fuelCorrection: Double = 1.0,
    /** Outcome of the first-drive check on PID 04; BROKEN switches the estimate to MAF. */
    val loadVerdict: LoadVerdict = LoadVerdict.UNKNOWN,
    /** Log GPS distance during drives to learn speedometer and odometer error. */
    val useGps: Boolean = false,
    val speedPidFactor: Double = 1.0,
    val odometerFactor: Double = 1.0,
    /** The car's Bluetooth audio board, associated via CompanionDeviceManager. Its presence starts a drive. */
    val carAddress: String? = null,
    val carName: String? = null,
    /** Base model from a VCDS injection-quantity fit; defaults until one is applied. */
    val loadRpmScale: Double = FuelModelParams.DEFAULT_LOAD_RPM_SCALE,
    val mafCoef: Double? = null,
    /** When the VCDS fit was applied; only tanks after this train the fill-up correction. 0 = never. */
    val vcdsCalibratedAt: Long = 0,
    /** Model trained on a VCDS-only drive (serialized [VcdsModel]), and a one-line summary of its fit. */
    val vcdsModel: String? = null,
    val vcdsModelInfo: String? = null,
    /** Fill-ups decided the VCDS model is the better estimate. */
    val useVcds: Boolean = false,
    /** PIDs the ECU answered on the last connect; tells the VCDS fit which signals it may use. */
    val obdPids: Set<Int>? = null,
    /** Dashboard tile order/style/visibility, see DashboardLayout. Null = defaults. */
    val dashboardLayout: String? = null,
    /** Volumetric efficiency learned from hard pulls, for boost above the OBD cap. */
    val boostVe: Double = BoostEstimator.DEFAULT_VE,
) {
    val fuelParams: FuelModelParams
        get() = FuelModelParams(
            loadRpmScale = loadRpmScale,
            correction = fuelCorrection,
            preferMaf = loadVerdict == LoadVerdict.BROKEN,
            mafCoef = mafCoef,
            vcdsModel = VcdsModel.deserialize(vcdsModel),
            useVcds = useVcds,
        )
}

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
        val economyUnit = stringPreferencesKey("economy_unit")
        val correction = doublePreferencesKey("fuel_correction")
        val loadVerdict = stringPreferencesKey("load_verdict")
        val useGps = booleanPreferencesKey("use_gps")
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
            p.setOrRemove(Keys.protocol, new.savedProtocol)
            p[Keys.record] = new.recordSessions
            p[Keys.economyUnit] = new.economyUnit.name
            p[Keys.correction] = new.fuelCorrection
            p[Keys.loadVerdict] = new.loadVerdict.name
            p[Keys.useGps] = new.useGps
            p[Keys.speedFactor] = new.speedPidFactor
            p[Keys.odoFactor] = new.odometerFactor
            p.setOrRemove(Keys.carAddress, new.carAddress)
            p.setOrRemove(Keys.carName, new.carName)
            p[Keys.loadRpmScale] = new.loadRpmScale
            p.setOrRemove(Keys.mafCoef, new.mafCoef)
            p[Keys.vcdsAt] = new.vcdsCalibratedAt
            p.setOrRemove(Keys.vcdsModel, new.vcdsModel)
            p.setOrRemove(Keys.vcdsModelInfo, new.vcdsModelInfo)
            p[Keys.useVcds] = new.useVcds
            p.setOrRemove(Keys.obdPids, new.obdPids?.sorted()?.joinToString(","))
            p.setOrRemove(Keys.dashboard, new.dashboardLayout)
            p[Keys.boostVe] = new.boostVe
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
            savedProtocol = this[Keys.protocol],
            recordSessions = this[Keys.record] ?: defaults.recordSessions,
            economyUnit = enumOr(this[Keys.economyUnit], defaults.economyUnit),
            fuelCorrection = this[Keys.correction] ?: defaults.fuelCorrection,
            loadVerdict = enumOr(this[Keys.loadVerdict], defaults.loadVerdict),
            useGps = this[Keys.useGps] ?: defaults.useGps,
            speedPidFactor = this[Keys.speedFactor] ?: defaults.speedPidFactor,
            odometerFactor = this[Keys.odoFactor] ?: defaults.odometerFactor,
            carAddress = this[Keys.carAddress],
            carName = this[Keys.carName],
            loadRpmScale = this[Keys.loadRpmScale] ?: defaults.loadRpmScale,
            mafCoef = this[Keys.mafCoef],
            vcdsCalibratedAt = this[Keys.vcdsAt] ?: defaults.vcdsCalibratedAt,
            vcdsModel = this[Keys.vcdsModel],
            vcdsModelInfo = this[Keys.vcdsModelInfo],
            useVcds = this[Keys.useVcds] ?: defaults.useVcds,
            obdPids = this[Keys.obdPids]?.split(",")?.mapNotNull { it.toIntOrNull() }?.toSet(),
            dashboardLayout = this[Keys.dashboard],
            boostVe = this[Keys.boostVe] ?: defaults.boostVe,
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: default

    private fun <T> MutablePreferences.setOrRemove(key: Preferences.Key<T>, value: T?) {
        if (value == null) remove(key) else set(key, value)
    }
}
