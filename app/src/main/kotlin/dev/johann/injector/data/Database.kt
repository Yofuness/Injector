package dev.johann.injector.data

import android.content.Context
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

/** One connection from ECU-up to ECU-quiet. */
@Entity(tableName = "drives")
data class DriveEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    val endedAt: Long? = null,
    val transport: String,
    val protocol: String? = null,
    val endReason: String? = null,
    /** Estimated litres burned, from the model in force during the drive. */
    val fuelLiters: Double? = null,
    /** Distance integrated from the speed PID. */
    val distanceKm: Double? = null,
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

@Dao
interface DriveDao {
    @Insert
    suspend fun insertDrive(drive: DriveEntity): Long

    @Query("UPDATE drives SET endedAt = :endedAt, endReason = :reason, fuelLiters = :fuelLiters, distanceKm = :distanceKm WHERE id = :id")
    suspend fun endDrive(id: Long, endedAt: Long, reason: String, fuelLiters: Double?, distanceKm: Double?)

    @Insert
    suspend fun insertSamples(samples: List<SampleEntity>)

    @Query("SELECT * FROM drives ORDER BY startedAt DESC")
    suspend fun drives(): List<DriveEntity>

    @Query("SELECT COUNT(*) FROM samples WHERE driveId = :driveId")
    suspend fun sampleCount(driveId: Long): Int
}

@Database(entities = [DriveEntity::class, SampleEntity::class], version = 2)
abstract class InjectorDatabase : RoomDatabase() {
    abstract fun drives(): DriveDao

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
