package dev.johann.injector

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.johann.injector.core.fuel.FuelModelParams
import dev.johann.injector.data.DriveEntity
import dev.johann.injector.data.InjectorDatabase
import dev.johann.injector.data.SampleEntity
import dev.johann.injector.data.SettingsRepository
import dev.johann.injector.fillups.FillUpRepository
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
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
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
        settings.update { it.copy(fuelCorrection = 1.2, vcdsCalibratedAt = 0) }
        val importer = VcdsImporter(db.drives(), settings, FillUpRepository(db.fillUps(), db.drives(), settings, scope)) { zone }
        val result = importer.analyse(csv)
        assertEquals(3_000.0, result.clockOffsetMillis.toDouble(), 300.0)

        importer.apply(result, now = 42)
        val s = settings.current()
        assertTrue("scale moved from default", s.loadRpmScale != FuelModelParams.DEFAULT_LOAD_RPM_SCALE)
        assertNull(s.mafCoef)
        assertEquals(1.0, s.fuelCorrection, 0.0)
        assertEquals(42L, s.vcdsCalibratedAt)
    }
}
