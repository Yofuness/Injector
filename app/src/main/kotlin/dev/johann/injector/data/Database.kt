package dev.johann.injector.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.johann.injector.core.fuel.SpeedCalibrator
import dev.johann.injector.core.sim.SimulatedEcuTransport
import kotlinx.coroutines.flow.Flow

/** One connection from ECU-up to ECU-quiet. */
@Entity(tableName = "drives", indices = [Index("vehicleId")])
data class DriveEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Existing rows from before vehicles (schema 4) belong to vehicle 1. */
    @ColumnInfo(defaultValue = "1") val vehicleId: Long = 1,
    val startedAt: Long,
    val endedAt: Long? = null,
    val transport: String,
    val protocol: String? = null,
    val endReason: String? = null,
    /** Estimated litres burned, from the model in force during the drive. */
    val fuelLiters: Double? = null,
    /** Distance integrated from the speed PID (raw, before the learned factor). */
    val distanceKm: Double? = null,
    /** Fill-up correction in force during the drive; fuelLiters ÷ this = raw model output. */
    val fuelCorrection: Double? = null,
    val gpsKm: Double? = null,
    /** Uncorrected load × RPM litres, so fill-ups can compare models. */
    val loadLiters: Double? = null,
    /** Uncorrected VCDS-model litres; backfilled from samples when a model is applied. */
    val vcdsLiters: Double? = null,
)

@Entity(tableName = "fillups", indices = [Index("vehicleId")])
data class FillUpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(defaultValue = "1") val vehicleId: Long = 1,
    val atMillis: Long,
    val liters: Double,
    /** Trip odometer since the previous fill-up. */
    val tripKm: Double,
    val full: Boolean,
    val totalPrice: Double? = null,
    val odometerKm: Double? = null,
)

/**
 * A raw decoded PID reading. Estimates are never stored here: they're recomputed from these,
 * so a better fuel model can be re-run over the whole history.
 */
@Entity(
    tableName = "samples",
    foreignKeys = [ForeignKey(entity = DriveEntity::class, parentColumns = ["id"], childColumns = ["driveId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("driveId", "atMillis")],
)
data class SampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val driveId: Long,
    val atMillis: Long,
    val key: String,
    val value: Double,
)

/** How a reading varied over recent drives; see [DriveDao.recentVariety]. */
data class KeyVariety(val key: String, val distinctValues: Int, val drives: Int, val samples: Int)

@Dao
interface DriveDao {
    /** Per key: distinct values, drives and samples over [vehicleId]'s last [lastDrives] drives on [transport]. */
    @Query(
        "SELECT `key` AS `key`, COUNT(DISTINCT value) AS distinctValues, COUNT(DISTINCT driveId) AS drives, COUNT(*) AS samples " +
            "FROM samples WHERE driveId IN (SELECT id FROM drives WHERE transport = :transport AND vehicleId = :vehicleId " +
            "ORDER BY startedAt DESC LIMIT :lastDrives) AND `key` IN (:keys) GROUP BY `key`",
    )
    suspend fun recentVariety(keys: List<String>, transport: String, vehicleId: Long, lastDrives: Int = 5): List<KeyVariety>

    @Insert
    suspend fun insertDrive(drive: DriveEntity): Long

    /** Samples go with it (foreign key cascade). */
    @Query("DELETE FROM drives WHERE id = :id")
    suspend fun deleteDrive(id: Long)

    @Query(
        "UPDATE drives SET endedAt = :endedAt, endReason = :reason, fuelLiters = :fuelLiters, " +
            "distanceKm = :distanceKm, fuelCorrection = :correction, gpsKm = :gpsKm, " +
            "loadLiters = :loadLiters, vcdsLiters = :vcdsLiters WHERE id = :id",
    )
    suspend fun endDrive(
        id: Long,
        endedAt: Long,
        reason: String,
        fuelLiters: Double?,
        distanceKm: Double?,
        correction: Double?,
        gpsKm: Double?,
        loadLiters: Double?,
        vcdsLiters: Double?,
    )

    @Query("UPDATE drives SET vcdsLiters = :liters WHERE id = :id")
    suspend fun setVcdsLiters(id: Long, liters: Double?)

    @Query("SELECT * FROM samples WHERE driveId = :driveId ORDER BY atMillis")
    suspend fun samplesForDrive(driveId: Long): List<SampleEntity>

    /** [vehicleId]'s finished drives with a fuel estimate, for fill-up learning. Demo drives burnt no real fuel. */
    @Query("SELECT * FROM drives WHERE vehicleId = :vehicleId AND fuelLiters IS NOT NULL AND distanceKm IS NOT NULL AND transport != '${SimulatedEcuTransport.DESCRIPTION}' ORDER BY startedAt")
    fun estimatedDrives(vehicleId: Long): Flow<List<DriveEntity>>

    /** [vehicleId]'s finished real drives, newest first, for the Trips tab. */
    @Query("SELECT * FROM drives WHERE vehicleId = :vehicleId AND endedAt IS NOT NULL AND transport != '${SimulatedEcuTransport.DESCRIPTION}' ORDER BY startedAt DESC")
    fun finishedDrives(vehicleId: Long): Flow<List<DriveEntity>>

    @Insert
    suspend fun insertSamples(samples: List<SampleEntity>)

    @Query(
        "SELECT * FROM samples WHERE atMillis BETWEEN :from AND :to AND `key` IN (:keys) " +
            "AND driveId IN (SELECT id FROM drives WHERE vehicleId = :vehicleId) ORDER BY atMillis",
    )
    suspend fun samplesBetween(from: Long, to: Long, keys: List<String>, vehicleId: Long): List<SampleEntity>

    /** Keyset paging for export: samples can run to millions of rows. */
    @Query("SELECT * FROM samples WHERE id > :afterId ORDER BY id LIMIT :limit")
    suspend fun samplesAfter(afterId: Long, limit: Int): List<SampleEntity>

    @Query("SELECT * FROM drives ORDER BY startedAt DESC")
    suspend fun drives(): List<DriveEntity>

    @Query("SELECT * FROM drives WHERE vehicleId = :vehicleId ORDER BY startedAt DESC")
    suspend fun drives(vehicleId: Long): List<DriveEntity>

    /** What a speed calibration needs, in the order it was recorded (GPS accuracy before its speed). */
    @Query(
        "SELECT * FROM samples WHERE driveId IN (SELECT id FROM drives WHERE vehicleId = :vehicleId AND startedAt >= :since) " +
            "AND `key` IN ('speed', '${SpeedCalibrator.GPS_SPEED_ACCURACY_KEY}', '${SpeedCalibrator.GPS_SPEED_KEY}') ORDER BY atMillis, id",
    )
    suspend fun calibrationSamples(vehicleId: Long, since: Long): List<SampleEntity>

    @Query("SELECT COUNT(*) FROM samples WHERE driveId = :driveId")
    suspend fun sampleCount(driveId: Long): Int
}

@Dao
interface FillUpDao {
    @Insert
    suspend fun insert(fill: FillUpEntity): Long

    @Query("DELETE FROM fillups WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM fillups WHERE vehicleId = :vehicleId ORDER BY atMillis")
    fun all(vehicleId: Long): Flow<List<FillUpEntity>>

    @Query("SELECT * FROM fillups ORDER BY atMillis")
    suspend fun everything(): List<FillUpEntity>
}

@Database(
    entities = [DriveEntity::class, SampleEntity::class, FillUpEntity::class, VehicleEntity::class],
    version = 6,
    // 4 → 5 adds vehicles; old drives and fill-ups default to vehicle 1, which
    // VehicleRepository creates (with the old per-car settings) on first start.
    // 5 → 6 adds dated speed calibrations (two nullable vehicle columns).
    autoMigrations = [AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6)],
)
abstract class InjectorDatabase : RoomDatabase() {
    abstract fun drives(): DriveDao
    abstract fun fillUps(): FillUpDao
    abstract fun vehicles(): VehicleDao

    companion object {
        fun create(context: Context): InjectorDatabase =
            Room.databaseBuilder(context, InjectorDatabase::class.java, "injector.db")
                .addMigrations(MIGRATION_1_2)
                .build()

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE drives ADD COLUMN fuelLiters REAL")
                db.execSQL("ALTER TABLE drives ADD COLUMN distanceKm REAL")
            }
        }
    }
}
