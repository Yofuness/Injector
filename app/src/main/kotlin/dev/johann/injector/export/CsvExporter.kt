package dev.johann.injector.export

import dev.johann.injector.data.InjectorDatabase
import java.io.OutputStream
import java.io.Writer
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Zip of drives.csv, fillups.csv and samples.csv (long format: one reading per row) for analysis
 * outside the app, e.g. testing how MAF and load could be blended.
 */
class CsvExporter(private val db: InjectorDatabase) {
    suspend fun writeZip(out: OutputStream) {
        ZipOutputStream(out).use { zip ->
            val w = zip.writer(Charsets.UTF_8)
            zip.putNextEntry(ZipEntry("vehicles.csv"))
            w.row("id", "name", "vin", "make", "model", "model_year", "engine", "fuel_correction", "load_verdict", "boost_ve")
            for (v in db.vehicles().list()) {
                w.row(v.id, v.name, v.vin, v.make, v.model, v.modelYear, v.engine, v.fuelCorrection, v.loadVerdict, v.boostVe)
            }
            w.flush()

            zip.putNextEntry(ZipEntry("drives.csv"))
            w.row("id", "vehicle_id", "started_at", "ended_at", "transport", "protocol", "end_reason", "fuel_liters_est", "speed_km", "fuel_correction", "gps_km")
            for (d in db.drives().drives().sortedBy { it.startedAt }) {
                w.row(d.id, d.vehicleId, d.startedAt, d.endedAt, d.transport, d.protocol, d.endReason, d.fuelLiters, d.distanceKm, d.fuelCorrection, d.gpsKm)
            }
            w.flush()

            zip.putNextEntry(ZipEntry("fillups.csv"))
            w.row("id", "vehicle_id", "at", "liters", "trip_km", "full", "total_price", "odometer_km")
            for (f in db.fillUps().everything()) {
                w.row(f.id, f.vehicleId, f.atMillis, f.liters, f.tripKm, f.full, f.totalPrice, f.odometerKm)
            }
            w.flush()

            zip.putNextEntry(ZipEntry("samples.csv"))
            w.row("drive_id", "at", "key", "value")
            var after = 0L
            while (true) {
                val page = db.drives().samplesAfter(after, PAGE)
                if (page.isEmpty()) break
                for (s in page) w.row(s.driveId, s.atMillis, s.key, s.value)
                after = page.last().id
            }
            w.flush()
            zip.closeEntry()
        }
    }

    private fun Writer.row(vararg cells: Any?) {
        write(cells.joinToString(",") { cell -> cell?.toString()?.let(::escape) ?: "" })
        write("\n")
    }

    private fun escape(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    private companion object {
        const val PAGE = 5_000
    }
}
