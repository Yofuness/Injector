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

/** Builds a database exactly as schema v1 (from the exported JSON), then opens it with the current Room. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun `v1 database with a drive survives the upgrade`() = runBlocking {
        val name = "migration-test.db"
        context.deleteDatabase(name)
        val schema = JSONObject(File("schemas/dev.johann.injector.data.InjectorDatabase/1.json").readText()).getJSONObject("database")
        val v1 = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null)
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            v1.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices") ?: continue
            for (j in 0 until indices.length()) {
                v1.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        val identity = schema.getString("identityHash")
        v1.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
        v1.execSQL("INSERT INTO room_master_table VALUES (42, '$identity')")
        v1.execSQL("INSERT INTO drives (startedAt, endedAt, transport, protocol, endReason) VALUES (1000, 2000, 'Demo car', '3', 'ECU_LOST')")
        v1.execSQL("INSERT INTO samples (driveId, atMillis, `key`, value) VALUES (1, 1500, 'rpm', 900.0)")
        v1.version = 1
        v1.close()

        val db = Room.databaseBuilder(context, InjectorDatabase::class.java, name)
            .addMigrations(InjectorDatabase.MIGRATION_1_2)
            .build()
        val drive = db.drives().drives().single()
        assertEquals("pre-vehicle drives belong to vehicle 1", 1L, drive.vehicleId)
        assertEquals("3", drive.protocol)
        assertNull(drive.fuelLiters)
        assertEquals(1, db.drives().sampleCount(drive.id))
        db.close()
    }
}
