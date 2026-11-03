package dev.johann.injector

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.johann.injector.data.InjectorDatabase
import dev.johann.injector.data.SettingsRepository
import dev.johann.injector.vehicles.VehicleRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Opens a copy of a real phone database with the current schema. Skipped unless
 * `-Dinjector.realDb=/path/to/injector.db` (with its -wal next to it) is passed; the data
 * itself never goes into the repo.
 */
@RunWith(RobolectricTestRunner::class)
class RealDatabaseMigrationTest {
    @Test fun `real database upgrades with every drive and fill-up on vehicle 1`() = runBlocking {
        val path = System.getProperty("injector.realDb").orEmpty()
        assumeTrue("set -Dinjector.realDb", path.isNotEmpty())
        val context = ApplicationProvider.getApplicationContext<Context>()
        val target = context.getDatabasePath("real-copy.db").apply { parentFile?.mkdirs() }
        for (suffix in listOf("", "-wal", "-shm")) {
            File(path + suffix).takeIf { it.exists() }?.copyTo(File(target.path + suffix), overwrite = true)
        }
        val db = Room.databaseBuilder(context, InjectorDatabase::class.java, "real-copy.db")
            .addMigrations(InjectorDatabase.MIGRATION_1_2).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val vehicles = VehicleRepository(db.vehicles(), SettingsRepository(context), scope)
        val drives = db.drives().drives()
        println("drives: ${drives.size}, by vehicle ${drives.groupBy { it.vehicleId }.mapValues { it.value.size }}")
        println("vehicles: ${vehicles.list().map { "${it.id}:${it.name}" }}")
        assertTrue(drives.isNotEmpty())
        assertTrue(drives.all { it.vehicleId == 1L })
        assertEquals(listOf(1L), vehicles.list().map { it.id })
        val samples = drives.sumOf { db.drives().sampleCount(it.id) }
        println("samples kept: $samples")
        assertTrue(samples > 10_000)
        scope.cancel()
        db.close()
    }
}
