package dev.johann.injector

import android.app.Application
import dev.johann.injector.vehicles.VehicleRepository
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.johann.injector.core.fuel.FuelModelParams
import dev.johann.injector.core.vcds.VcdsCalibration
import dev.johann.injector.data.DriveEntity
import dev.johann.injector.data.InjectorDatabase
import dev.johann.injector.data.SampleEntity
import dev.johann.injector.data.SettingsRepository
import dev.johann.injector.fillups.FillUpRepository
import dev.johann.injector.vcds.VcdsImport
import dev.johann.injector.vcds.VcdsImporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.sin

// Plain Application: InjectorApp would start its own repositories on the shared DataStore.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class VcdsImporterTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, InjectorDatabase::class.java).allowMainThreadQueries().build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After fun tearDown() {
        scope.cancel()
        db.close()
    }

    @Test fun `import finds the logged drive and applying sets the model`() = runBlocking {
        val zone = ZoneId.of("Europe/Amsterdam")
        val start = LocalDateTime.of(2026, 11, 3, 14, 23, 11)
        val startMillis = start.atZone(zone).toInstant().toEpochMilli()
        fun rpm(t: Double) = 1_800 + 700 * sin(t / 9)
        fun load(t: Double) = 40 + 30 * sin(t / 5.3 + 1)

        val csv = buildString {
            appendLine("Tuesday,03,November,2026,14:23:11:00000,VCDS Version: Release 23.11.0")
            appendLine(",Group A:,'000")
            appendLine(",STAMP,Engine Speed,Injected Quantity")
            appendLine("Marker,TIME,/min,mg/H")
            for (i in 0 until 600) {
                val t = i * 0.5
                appendLine(",%.2f,%.0f,%.2f".format(t, rpm(t), 50.0 * load(t) / 100))
            }
        }
        val driveId = db.drives().insertDrive(DriveEntity(startedAt = startMillis - 60_000, transport = "Bluetooth"))
        db.drives().insertSamples((0 until 3_000).flatMap { i ->
            val t = i * 0.1
            val at = startMillis + 3_000 + (t * 1000).toLong()
            listOf(SampleEntity(driveId = driveId, atMillis = at, key = "rpm", value = rpm(t)), SampleEntity(driveId = driveId, atMillis = at, key = "load", value = load(t)))
        })

        val settings = SettingsRepository(context)
        val vehicles = VehicleRepository(db.vehicles(), settings, scope)
        vehicles.update(1) { it.copy(fuelCorrection = 1.2, vcdsCalibratedAt = 0) }
        val importer = VcdsImporter(db.drives(), vehicles, FillUpRepository(db.fillUps(), db.drives(), vehicles, scope)) { zone }
        val import = importer.analyse(csv)
        assertTrue("app logged the same drive: $import", import is VcdsImport.SameDrive)
        assertEquals(3_000.0, (import as VcdsImport.SameDrive).result.clockOffsetMillis.toDouble(), 300.0)

        importer.apply(import, now = 42)
        val s = vehicles.current()
        assertTrue("scale moved from default", s.loadRpmScale != FuelModelParams.DEFAULT_LOAD_RPM_SCALE)
        assertNull(s.mafCoef)
        assertEquals(1.0, s.fuelCorrection, 0.0)
        assertEquals(42L, s.vcdsCalibratedAt)
    }

    @Test fun `VCDS-only drive trains a model, backfills drives and gets shown`() = runBlocking {
        fun rpm(t: Double) = 1_900 + 800 * sin(t / 23) + 250 * sin(t / 4.1)
        fun boost(t: Double) = 1_010 + maxOf(0.0, 700 * sin(t / 11) + 200)
        fun air(t: Double) = 300 + (boost(t) - 1_010) * 0.45 + 40 * sin(t / 3)
        fun iq(t: Double) = maxOf(2.0, air(t) / 24 + 0.012 * (boost(t) - 1_010) - 4)
        val csv = buildString {
            appendLine("Thursday,05,November,2026,08:12:40:00000,VCDS Version: Release 24.7.0")
            appendLine("038 906 018 GN,ADVMB,1.9l R4 EDC  G000SG  6464")
            appendLine(",Group A:,'001,,,Group B:,'003,,,Group C:,'011,,")
            appendLine(",STAMP,Engine Speed,Injection Quantity,STAMP,Engine Speed,Air Mass (actual),STAMP,Engine Speed,Boost Pressure (actual)")
            appendLine("Marker,TIME,/min,mg/H,TIME,/min,mg/H,TIME,/min,mbar")
            for (i in 0 until 1_500) {
                val t = i * 1.0
                appendLine(",%.1f,%.0f,%.2f,%.1f,%.0f,%.0f,%.1f,%.0f,%.0f".format(t, rpm(t), iq(t), t + .3, rpm(t + .3), air(t + .3), t + .6, rpm(t + .6), boost(t + .6)))
            }
        }
        // An earlier OBD drive, on another day: nothing overlaps the VCDS log.
        val driveId = db.drives().insertDrive(DriveEntity(startedAt = 1_000, transport = "Bluetooth", fuelLiters = 1.0, distanceKm = 20.0))
        db.drives().insertSamples((0 until 6_000).flatMap { i ->
            val t = i * 0.25
            val at = 1_000L + (t * 1000).toLong()
            listOf(
                SampleEntity(driveId = driveId, atMillis = at, key = "rpm", value = rpm(t)),
                SampleEntity(driveId = driveId, atMillis = at, key = "load", value = 40.0),
                SampleEntity(driveId = driveId, atMillis = at, key = "speed", value = 60.0),
                SampleEntity(driveId = driveId, atMillis = at, key = "maf", value = air(t) * rpm(t) * 2 / 60 / 1000),
                SampleEntity(driveId = driveId, atMillis = at, key = "map", value = boost(t) / 10),
            )
        })

        val settings = SettingsRepository(context)
        val vehicles = VehicleRepository(db.vehicles(), settings, scope)
        vehicles.update(1) { it.copy(obdPids = "4,11,12,13,16", vcdsModel = null, useVcds = false) }
        val importer = VcdsImporter(db.drives(), vehicles, FillUpRepository(db.fillUps(), db.drives(), vehicles, scope))
        val import = importer.analyse(csv)
        assertTrue("standalone: $import", import is VcdsImport.Standalone)
        assertTrue((import as VcdsImport.Standalone).fit.holdoutR2 > 0.9)

        importer.apply(import)
        val s = vehicles.current()
        assertTrue(s.vcdsModel != null && s.vcdsModelInfo != null)
        assertTrue("no tanks yet, so the measured model is shown", s.useVcds)
        val backfilled = db.drives().drives().single().vcdsLiters!!
        // 25 min of the synthetic engine: compare against integrating its true fuel.
        val truth = (0 until 1_500).sumOf { VcdsCalibration.mgPerStrokeToLph(iq(it.toDouble()), rpm(it.toDouble())) / 3_600 }
        assertEquals(truth, backfilled, truth * 0.1)
    }
}
