package dev.johann.injector

import android.app.Application
import dev.johann.injector.vehicles.VehicleRepository
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.johann.injector.data.DriveEntity
import dev.johann.injector.data.FillUpEntity
import dev.johann.injector.data.InjectorDatabase
import dev.johann.injector.data.SettingsRepository
import dev.johann.injector.fillups.FillUpRepository
import dev.johann.injector.core.fuel.DriveSummary
import dev.johann.injector.core.fuel.FillUp
import dev.johann.injector.core.fuel.SpeedCalibration
import dev.johann.injector.core.sim.SimulatedEcuTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Plain Application: InjectorApp would start its own repositories on the shared DataStore.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FillUpRepositoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, InjectorDatabase::class.java).allowMainThreadQueries().build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test fun `second full fill-up calibrates and deleting it undoes that`() = runBlocking {
        val settings = SettingsRepository(context)
        val vehicles = VehicleRepository(db.vehicles(), settings, scope)
        val repo = FillUpRepository(db.fillUps(), db.drives(), vehicles, scope)
        val day = 86_400_000L

        repo.add(FillUpEntity(atMillis = 0, liters = 50.0, tripKm = 0.0, full = true))
        // 300 km logged at an estimated 5.0 L/100km.
        db.drives().insertDrive(DriveEntity(startedAt = day, endedAt = day + 1, transport = "Demo", fuelLiters = 15.0, distanceKm = 300.0, fuelCorrection = 1.0))
        repo.add(FillUpEntity(atMillis = 5 * day, liters = 33.0, tripKm = 600.0, full = true))

        assertEquals(1.1, vehicles.current().fuelCorrection, 1e-9)
        val overview = withTimeout(5_000) { repo.overview.first { it.tanks.isNotEmpty() } }
        assertEquals(5.5, overview.tanks.single().actualLPer100Km!!, 1e-9)

        repo.delete(overview.fills.last().id)
        assertEquals(1.0, vehicles.current().fuelCorrection, 1e-9)
    }

    @Test fun `demo drives never count as real fuel`() = runBlocking {
        db.drives().insertDrive(DriveEntity(startedAt = 1, endedAt = 2, transport = SimulatedEcuTransport.DESCRIPTION, fuelLiters = 1.0, distanceKm = 10.0))
        db.drives().insertDrive(DriveEntity(startedAt = 3, endedAt = 4, transport = "Bluetooth 01:23", fuelLiters = 1.0, distanceKm = 10.0))
        assertEquals(listOf(3L), db.drives().estimatedDrives(1).first().map { it.startedAt })
        assertEquals(listOf(3L), db.drives().finishedDrives(1).first().map { it.startedAt })
    }

    @Test fun `speed calibration rescales tanks and drives by date`() {
        val day = 86_400_000L
        // Speedo and trip meter both 2 % high (one speed signal): 1020 km shown for a real 1000.
        val fills = listOf(FillUp(1, 0, 50.0, 0.0), FillUp(2, 10 * day, 50.0, 1020.0))
        val drives = listOf(DriveSummary(day, 51.0, 1020.0))
        val cal = SpeedCalibration(20 * day, 1 / 1.02, 300.0, 0.001)
        val o = FillUpRepository.compute(fills, drives, calibrations = listOf(cal))
        val tank = o.tanks.single()
        assertEquals("before the first calibration, it's the best guess", 5.0, tank.actualLPer100Km!!, 1e-9)
        assertEquals(1000.0, tank.loggedKm, 1e-9)
        assertEquals(50.0 / 51.0, o.correction!!, 1e-9)
    }
}
