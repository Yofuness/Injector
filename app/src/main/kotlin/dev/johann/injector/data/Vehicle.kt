package dev.johann.injector.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import dev.johann.injector.core.boost.BoostEstimator
import dev.johann.injector.core.fuel.FuelModelParams
import dev.johann.injector.core.fuel.LoadVerdict
import dev.johann.injector.core.fuel.SpeedCalibration
import dev.johann.injector.core.fuel.SpeedCalibrations
import dev.johann.injector.core.vcds.VcdsModel
import kotlinx.coroutines.flow.Flow

/**
 * One car, with everything Injector has learned about it. One adapter moves between cars, so
 * all calibration lives here rather than in app settings.
 */
@Entity(tableName = "vehicles")
data class VehicleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val vin: String? = null,
    /** The car stereo whose presence starts a drive (CompanionDeviceManager association). */
    val carBluetoothAddress: String? = null,
    val carBluetoothName: String? = null,
    @ColumnInfo(defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    val lastSeenAt: Long? = null,

    // Details: decoded offline from the VIN, looked up online, or typed in.
    val make: String? = null,
    val model: String? = null,
    val modelYear: Int? = null,
    /** e.g. "BEW 1.9 TDI". */
    val engine: String? = null,
    val displacementCc: Int? = null,
    val cylinders: Int? = null,
    val fuelType: String? = null,
    /** Raw NHTSA vPIC answer, kept so more fields can be shown later without asking again. */
    val detailsJson: String? = null,

    // Learned per car.
    val savedProtocol: String? = null,
    /** PIDs the ECU answered on the last connect, as comma-separated decimal. */
    val obdPids: String? = null,
    @ColumnInfo(defaultValue = "1.0") val fuelCorrection: Double = 1.0,
    @ColumnInfo(defaultValue = "UNKNOWN") val loadVerdict: String = LoadVerdict.UNKNOWN.name,
    @ColumnInfo(defaultValue = "1.0") val speedPidFactor: Double = 1.0,
    @ColumnInfo(defaultValue = "1.0") val odometerFactor: Double = 1.0,
    @ColumnInfo(defaultValue = "0.0062") val loadRpmScale: Double = FuelModelParams.DEFAULT_LOAD_RPM_SCALE,
    val mafCoef: Double? = null,
    @ColumnInfo(defaultValue = "0") val vcdsCalibratedAt: Long = 0,
    val vcdsModel: String? = null,
    val vcdsModelInfo: String? = null,
    @ColumnInfo(defaultValue = "0") val useVcds: Boolean = false,
    @ColumnInfo(defaultValue = "0.92") val boostVe: Double = BoostEstimator.DEFAULT_VE,
    val dashboardLayout: String? = null,
    /** Finished speed calibrations, oldest first ([SpeedCalibrations.serialize]); [speedPidFactor] is the latest. */
    val speedCalibrations: String? = null,
    /** Set by the Calibrate button: steady driving from this time on counts, across drives, until done. */
    val speedCalibrationArmedAt: Long? = null,
) {
    val calibrations: List<SpeedCalibration> get() = SpeedCalibrations.deserialize(speedCalibrations)

    val verdict: LoadVerdict get() = runCatching { LoadVerdict.valueOf(loadVerdict) }.getOrDefault(LoadVerdict.UNKNOWN)

    val pidSet: Set<Int>? get() = obdPids?.split(",")?.mapNotNull { it.trim().toIntOrNull() }?.toSet()

    val fuelParams: FuelModelParams
        get() = FuelModelParams(
            loadRpmScale = loadRpmScale,
            correction = fuelCorrection,
            preferMaf = verdict == LoadVerdict.BROKEN,
            mafCoef = mafCoef,
            vcdsModel = VcdsModel.deserialize(vcdsModel),
            useVcds = useVcds,
        )

    /** "2004 Volkswagen Jetta (Mk4)", or the name when nothing is known yet. */
    val title: String get() = listOfNotNull(modelYear?.toString(), make, model).joinToString(" ").ifBlank { name }

    companion object {
        fun pidsToString(pids: Set<Int>) = pids.sorted().joinToString(",")
    }
}

/** Totals for the details screen. */
data class VehicleDriveStats(val drives: Int, val km: Double?, val millis: Long?, val liters: Double?)

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles ORDER BY id")
    fun all(): Flow<List<VehicleEntity>>

    @Query("SELECT * FROM vehicles ORDER BY id")
    suspend fun list(): List<VehicleEntity>

    @Query("SELECT * FROM vehicles WHERE id = :id")
    suspend fun get(id: Long): VehicleEntity?

    @Insert
    suspend fun insert(vehicle: VehicleEntity): Long

    @Update
    suspend fun update(vehicle: VehicleEntity)

    @Query("DELETE FROM vehicles WHERE id = :id")
    suspend fun delete(id: Long)

    @Query(
        "SELECT COUNT(*) AS drives, SUM(distanceKm) AS km, SUM(endedAt - startedAt) AS millis, SUM(fuelLiters) AS liters " +
            "FROM drives WHERE vehicleId = :id AND endedAt IS NOT NULL",
    )
    fun stats(id: Long): Flow<VehicleDriveStats>

    // No SQL foreign keys on vehicleId (SQLite can't add one to an existing table), so a
    // vehicle's data is removed explicitly. Samples go with their drives (cascade).
    @Query("DELETE FROM drives WHERE vehicleId = :id")
    suspend fun deleteDrives(id: Long)

    @Query("DELETE FROM fillups WHERE vehicleId = :id")
    suspend fun deleteFillUps(id: Long)
}
