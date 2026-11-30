package dev.johann.injector

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.johann.injector.data.InjectorDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Builds databases exactly as old schemas (from the exported JSON), then opens them with the current Room. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** A database built exactly as schema [version] from its exported JSON, filled by [fill]. */
    private fun createAt(name: String, version: Int, fill: (SQLiteDatabase) -> Unit) {
        context.deleteDatabase(name)
        val schema = JSONObject(File("schemas/dev.johann.injector.data.InjectorDatabase/$version.json").readText()).getJSONObject("database")
        val old = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null)
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                old.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        val identity = schema.getString("identityHash")
        old.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
        old.execSQL("INSERT INTO room_master_table VALUES (42, '$identity')")
        fill(old)
        old.version = version
        old.close()
    }

    private fun open(name: String) = Room.databaseBuilder(context, InjectorDatabase::class.java, name)
        .addMigrations(InjectorDatabase.MIGRATION_1_2)
        .build()

    @Test fun `v1 database with a drive survives the upgrade`() = runBlocking {
        val name = "migration-test.db"
        createAt(name, 1) { v1 ->
            v1.execSQL("INSERT INTO drives (startedAt, endedAt, transport, protocol, endReason) VALUES (1000, 2000, 'Bluetooth', '3', 'ECU_LOST')")
            v1.execSQL("INSERT INTO samples (driveId, atMillis, `key`, value) VALUES (1, 1500, 'rpm', 900.0)")
        }
        val db = open(name)
        val drive = db.drives().drives().single()
        assertEquals("pre-vehicle drives belong to vehicle 1", 1L, drive.vehicleId)
        assertEquals("3", drive.protocol)
        assertNull(drive.fuelLiters)
        assertEquals(1, db.drives().sampleCount(drive.id))
        db.close()
    }

    @Test fun `v5 vehicle keeps its learning and starts uncalibrated`() = runBlocking {
        val name = "migration-test-5.db"
        createAt(name, 5) { v5 ->
            v5.execSQL("INSERT INTO vehicles (name, fuelCorrection, speedPidFactor) VALUES ('Jetta', 1.264, 1.0)")
        }
        val db = open(name)
        val v = db.vehicles().list().single()
        assertEquals(1.264, v.fuelCorrection, 1e-9)
        assertEquals(emptyList<Any>(), v.calibrations)
        assertNull(v.speedCalibrationArmedAt)
        db.close()
    }
}
