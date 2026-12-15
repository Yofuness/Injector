package dev.johann.injector

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.johann.injector.connection.ConnectionManager
import dev.johann.injector.core.sim.SimulatedEcuTransport
import dev.johann.injector.core.session.SessionState
import dev.johann.injector.data.DriveEntity
import dev.johann.injector.data.FillUpEntity
import dev.johann.injector.data.InjectorDatabase
import dev.johann.injector.data.SettingsRepository
import dev.johann.injector.data.TransportKind
import dev.johann.injector.fillups.FillUpRepository
import dev.johann.injector.vehicles.VehicleRepository
import dev.johann.injector.vehicles.VinLookup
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// A plain Application: InjectorApp would build its own VehicleRepository on the same DataStore, whose
// one-time legacy migration races this test's (it lost on CI and left vehicle 1 unmigrated).
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class VehicleTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, InjectorDatabase::class.java).allowMainThreadQueries().build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val settings = SettingsRepository(context)

    @After fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test fun `old per-car settings move onto vehicle 1, once`() = runBlocking {
        settings.writeLegacyCarSettings(protocol = "3", correction = 1.07, carAddress = "21:C1:7A:46:00:E3", boostVe = 0.94)
        val vehicles = VehicleRepository(db.vehicles(), settings, scope)
        val v = vehicles.current()
        assertEquals(1L, v.id)
        assertEquals("3", v.savedProtocol)
        assertEquals(1.07, v.fuelCorrection, 0.0)
        assertEquals("21:C1:7A:46:00:E3", v.carBluetoothAddress)
        assertEquals(0.94, v.boostVe, 0.0)

        vehicles.update(1) { it.copy(fuelCorrection = 1.2) }
        VehicleRepository(db.vehicles(), settings, scope).current() // a second start must not copy again
        assertEquals(1.2, vehicles.current().fuelCorrection, 0.0)
    }

    @Test fun `create decodes the VIN, delete takes the data with it, the last one stays`() = runBlocking {
        val vehicles = VehicleRepository(db.vehicles(), settings, scope)
        vehicles.current()
        val golf = vehicles.create("Golf", SimulatedEcuTransport.DEMO_VIN)
        val g = vehicles.get(golf)!!
        assertEquals("Volkswagen", g.make)
        assertEquals(2004, g.modelYear)
        db.drives().insertDrive(DriveEntity(vehicleId = golf, startedAt = 1, transport = "Bluetooth"))
        db.fillUps().insert(FillUpEntity(vehicleId = golf, atMillis = 1, liters = 40.0, tripKm = 0.0, full = true))
        db.drives().insertDrive(DriveEntity(vehicleId = 1, startedAt = 2, transport = "Bluetooth"))

        vehicles.setActive(golf)
        assertTrue(vehicles.delete(golf))
        assertEquals("only vehicle 1's drive left", listOf(1L), db.drives().drives().map { it.vehicleId })
        assertTrue(db.fillUps().everything().isEmpty())
        assertEquals("active falls back", 1L, vehicles.current().id)
        assertFalse("the last vehicle can't go", vehicles.delete(1))
    }

    @Test fun `each vehicle learns from its own tanks`() = runBlocking {
        val vehicles = VehicleRepository(db.vehicles(), settings, scope)
        vehicles.current()
        val second = vehicles.create("Second car")
        val repo = FillUpRepository(db.fillUps(), db.drives(), vehicles, scope)
        val day = 86_400_000L

        // Vehicle 1: estimate 5.0, real 5.5 → ×1.1.
        vehicles.setActive(1)
        repo.add(FillUpEntity(atMillis = 0, liters = 50.0, tripKm = 0.0, full = true))
        db.drives().insertDrive(DriveEntity(vehicleId = 1, startedAt = day, endedAt = day + 1, transport = "BT", fuelLiters = 15.0, distanceKm = 300.0, fuelCorrection = 1.0))
        repo.add(FillUpEntity(atMillis = 5 * day, liters = 33.0, tripKm = 600.0, full = true))

        // Second car: estimate 8.0, real 7.2 → ×0.9.
        vehicles.setActive(second)
        repo.add(FillUpEntity(atMillis = 0, liters = 50.0, tripKm = 0.0, full = true))
        db.drives().insertDrive(DriveEntity(vehicleId = second, startedAt = day, endedAt = day + 1, transport = "BT", fuelLiters = 24.0, distanceKm = 300.0, fuelCorrection = 1.0))
        repo.add(FillUpEntity(atMillis = 5 * day, liters = 36.0, tripKm = 500.0, full = true))

        assertEquals(1.1, vehicles.get(1)!!.fuelCorrection, 1e-9)
        assertEquals(0.9, vehicles.get(second)!!.fuelCorrection, 1e-9)
        val overview = withTimeout(5_000) { repo.overview.first { it.tanks.isNotEmpty() && it.fills.size == 2 && it.tanks.first().liters == 36.0 } }
        assertEquals("the tab shows the active car only", 2, overview.fills.size)
    }

    private suspend fun demoDrive(vehicles: VehicleRepository): ConnectionManager {
        settings.update { it.copy(kind = TransportKind.DEMO) }
        val manager = ConnectionManager(context, settings, db.drives(), vehicles, scope, minDriveKm = 0.0)
        manager.connect()
        withTimeout(10_000) { manager.state.first { it is SessionState.Live } }
        delay(1_500)
        manager.disconnect()
        withTimeout(5_000) { manager.state.first { it !is SessionState.Live } }
        delay(300)
        return manager
    }

    @Test fun `first VIN is learned by the car that was expected`() = runBlocking {
        val vehicles = VehicleRepository(db.vehicles(), settings, scope)
        vehicles.current()
        val manager = demoDrive(vehicles)
        assertEquals(SimulatedEcuTransport.DEMO_VIN, vehicles.get(1)!!.vin)
        assertEquals("Volkswagen", vehicles.get(1)!!.make)
        assertEquals(1, vehicles.list().size)
        assertEquals(null, manager.newVehicle.value)
    }

    @Test fun `unknown VIN gets its own vehicle and the drive goes there`() = runBlocking {
        val vehicles = VehicleRepository(db.vehicles(), settings, scope)
        vehicles.update(1) { it.copy(vin = "1VWAA7A31JC000003") } // the active car is something else
        vehicles.setActive(1)
        val manager = demoDrive(vehicles)
        val created = vehicles.list().single { it.id != 1L }
        assertEquals(SimulatedEcuTransport.DEMO_VIN, created.vin)
        assertEquals(ConnectionManager.NEW_VEHICLE_NAME, created.name)
        assertEquals("the new car is active now", created.id, vehicles.current().id)
        assertEquals(listOf(created.id), db.drives().drives().map { it.vehicleId })
        assertNotNull("UI is asked to name it", manager.newVehicle.value)
    }

    @Test fun `parses NHTSA's answer`() {
        val json = """{"Count":1,"Results":[{"Make":"VOLKSWAGEN","Model":"Jetta","ModelYear":"2004","Trim":"GLS TDI",
            "BodyClass":"Sedan/Saloon","EngineModel":"BEW","DisplacementL":"1.9","DisplacementCC":"1896.0","EngineCylinders":"4",
            "FuelTypePrimary":"Diesel","Turbo":"Yes","PlantCity":"PUEBLA","PlantCountry":"MEXICO","ErrorCode":"0"}]}"""
        val d = VinLookup.parse(json)
        assertEquals("Volkswagen", d.make)
        assertEquals("Jetta", d.model)
        assertEquals(2004, d.modelYear)
        assertEquals("BEW 1.9 L diesel turbo", d.engine)
        assertEquals(1896, d.displacementCc)
        assertEquals(4, d.cylinders)
        assertEquals("PUEBLA, MEXICO", d.plant)
    }
}
