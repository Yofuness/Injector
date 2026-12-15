package dev.johann.injector

import android.app.Application
import dev.johann.injector.vehicles.VehicleRepository
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import dev.johann.injector.codes.CodesController
import dev.johann.injector.codes.CodesState
import dev.johann.injector.connection.ConnectionManager
import dev.johann.injector.core.session.SessionState
import dev.johann.injector.data.DriveEntity
import dev.johann.injector.data.InjectorDatabase
import dev.johann.injector.data.SampleEntity
import dev.johann.injector.data.SettingsRepository
import dev.johann.injector.data.TransportKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Demo transport end to end: init, poll, raw samples into Room under one drive. */
// Plain Application: InjectorApp would start its own repositories on the shared DataStore.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ConnectionManagerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, InjectorDatabase::class.java).allowMainThreadQueries().build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test fun `demo session logs a drive with raw samples`() = runBlocking {
        val settings = SettingsRepository(context)
        settings.update { it.copy(kind = TransportKind.DEMO) }
        val vehicles = VehicleRepository(db.vehicles(), settings, scope)
        // A few seconds of demo driving is far below the short-drive cut-off; keep it here.
        val manager = ConnectionManager(context, settings, db.drives(), vehicles, scope, minDriveKm = 0.0)

        manager.connect()
        withTimeout(10_000) { manager.state.first { it is SessionState.Live } }
        delay(4_000)
        val keys = manager.latest.value.keys
        val fuel = manager.fuel.value
        manager.disconnect()
        withTimeout(5_000) { manager.state.first { it !is SessionState.Live } }
        delay(300)

        assertTrue("fast PIDs live: $keys", keys.containsAll(listOf("rpm", "speed", "load", "maf")))
        assertTrue("boost derived from MAP: $keys", "boost" in keys)
        val drive = db.drives().drives().single()
        assertEquals("3", drive.protocol)
        assertNotNull(drive.endedAt)
        assertEquals("DISCONNECTED", drive.endReason)
        assertTrue("samples stored", db.drives().sampleCount(drive.id) > 10)
        assertEquals("protocol saved for next connect", "3", vehicles.current().savedProtocol)

        assertNotNull("fuel estimate running", fuel)
        assertTrue("trip distance from speed PID", fuel!!.tripKm > 0)
        assertEquals(fuel.tripLiters, drive.fuelLiters!!, fuel.tripLiters * 0.5)
        val keysStored = db.query("SELECT DISTINCT `key` FROM samples", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        assertTrue("both estimates logged: $keysStored", keysStored.containsAll(listOf("est_load_lh", "est_maf_lh", "est_lh", "rpm")))
    }

    @Test fun `scan connects on demand, then clear wipes demo codes`() = runBlocking {
        val settings = SettingsRepository(context)
        settings.update { it.copy(kind = TransportKind.DEMO) }
        val manager = ConnectionManager(context, settings, db.drives(), VehicleRepository(db.vehicles(), settings, scope), scope)
        val codes = CodesController(manager::liveSession, scope)

        codes.scan()
        val first = withTimeout(20_000) { codes.state.first { it is CodesState.Result || it is CodesState.Error } }
        assertTrue("got $first", first is CodesState.Result)
        assertEquals(listOf("P0401", "P0380"), (first as CodesState.Result).report.stored.map { it.code })
        assertEquals("P0401", first.report.freezeFrame?.dtc?.code)

        codes.clear()
        val cleared = withTimeout(20_000) {
            codes.state.first { it is CodesState.Result && it.message != null || it is CodesState.Error }
        }
        assertEquals("Codes cleared", (cleared as CodesState.Result).message)
        assertTrue(cleared.report.stored.isEmpty())
        assertEquals(false, cleared.report.milOn)
        manager.disconnect()
    }

    @Test fun `short brief drives are discarded with their samples`() = runBlocking {
        val settings = SettingsRepository(context)
        settings.update { it.copy(kind = TransportKind.DEMO) }
        val manager = ConnectionManager(context, settings, db.drives(), VehicleRepository(db.vehicles(), settings, scope), scope)
        manager.connect()
        withTimeout(10_000) { manager.state.first { it is SessionState.Live } }
        delay(1_500)
        manager.disconnect()
        withTimeout(5_000) { manager.state.first { it !is SessionState.Live } }
        delay(300)
        assertTrue("drive discarded", db.drives().drives().isEmpty())
        assertEquals(0, db.query("SELECT COUNT(*) FROM samples", null).use { it.moveToFirst(); it.getInt(0) })
    }

    @Test fun `readings that never change across drives stop being polled`() = runBlocking {
        val dao = db.drives()
        for (d in 0 until 3) {
            val id = dao.insertDrive(DriveEntity(startedAt = d * 1_000_000L, transport = "Bluetooth"))
            dao.insertSamples((0 until 20).flatMap { i ->
                listOf(
                    // Johann's ECU: PID 11 is 94.12 % on every sample of every drive.
                    SampleEntity(driveId = id, atMillis = d * 1_000_000L + i, key = "throttle", value = 94.11764705882354),
                    // Warm engine: coolant steady within a drive, but different between drives.
                    SampleEntity(driveId = id, atMillis = d * 1_000_000L + i, key = "coolant", value = 80.0 + d),
                ) + if (d < 2) listOf(SampleEntity(driveId = id, atMillis = d * 1_000_000L + i, key = "baro", value = 101.0)) else emptyList()
            })
        }
        // A demo drive in between must not count against the real adapter.
        val demo = dao.insertDrive(DriveEntity(startedAt = 5_000_000L, transport = "Demo car"))
        dao.insertSamples(listOf(SampleEntity(driveId = demo, atMillis = 5_000_000L, key = "throttle", value = 37.0)))
        assertEquals("constant on 3 drives; coolant varies; baro only seen on 2", setOf("throttle"), ConnectionManager.staticKeys(dao, "Bluetooth", vehicleId = 1))
    }
}
