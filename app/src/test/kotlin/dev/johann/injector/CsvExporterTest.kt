package dev.johann.injector

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.johann.injector.data.DriveEntity
import dev.johann.injector.data.FillUpEntity
import dev.johann.injector.data.InjectorDatabase
import dev.johann.injector.data.SampleEntity
import dev.johann.injector.export.CsvExporter
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
class CsvExporterTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, InjectorDatabase::class.java).allowMainThreadQueries().build()

    @After fun tearDown() = db.close()

    @Test fun `zip holds every table, samples across pages`() = runBlocking {
        val id = db.drives().insertDrive(DriveEntity(startedAt = 10, transport = "Bluetooth 00:11, \"OBDII\"", fuelLiters = 1.5, distanceKm = 30.0))
        db.drives().insertSamples((0 until 12_001).map { SampleEntity(driveId = id, atMillis = it.toLong(), key = "rpm", value = 800.0 + it) })
        db.fillUps().insert(FillUpEntity(atMillis = 20, liters = 45.5, tripKm = 800.0, full = true))

        val bytes = ByteArrayOutputStream().also { CsvExporter(db).writeZip(it) }.toByteArray()
        val files = mutableMapOf<String, List<String>>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                files[entry.name] = zip.readBytes().toString(Charsets.UTF_8).trimEnd().lines()
            }
        }
        assertEquals(setOf("vehicles.csv", "drives.csv", "fillups.csv", "samples.csv"), files.keys)
        assertEquals("1,1,10,,\"Bluetooth 00:11, \"\"OBDII\"\"\",,,1.5,30.0,,", files.getValue("drives.csv")[1])
        assertEquals("1,1,20,45.5,800.0,true,,", files.getValue("fillups.csv")[1])
        val samples = files.getValue("samples.csv")
        assertEquals(12_002, samples.size)
        assertEquals("1,12000,rpm,12800.0", samples.last())
    }
}
