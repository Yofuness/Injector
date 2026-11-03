package dev.johann.injector.vcds

import dev.johann.injector.core.fuel.FuelTracker
import dev.johann.injector.core.poll.Sample
import dev.johann.injector.core.vcds.VcdsCalibration
import dev.johann.injector.core.vcds.VcdsCalibrationResult
import dev.johann.injector.core.vcds.VcdsLogParser
import dev.johann.injector.core.vcds.VcdsModelFit
import dev.johann.injector.core.vcds.VcdsModelFitter
import dev.johann.injector.data.DriveDao
import dev.johann.injector.vehicles.VehicleRepository
import dev.johann.injector.fillups.FillUpRepository
import java.time.ZoneId

sealed interface VcdsImport {
    /** The app logged the same drive (Y-splitter): calibrate load × RPM directly. */
    data class SameDrive(val result: VcdsCalibrationResult) : VcdsImport

    /** VCDS drove alone: a model of injected quantity from signals the app can also read. */
    data class Standalone(val fit: VcdsModelFit) : VcdsImport
}

/** Reads a VCDS log, decides how it can be used, and applies the result on request. */
/** Applies to the active vehicle: the VCDS log is from whichever car is selected. */
class VcdsImporter(
    private val dao: DriveDao,
    private val vehicles: VehicleRepository,
    private val fillUps: FillUpRepository,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    /** Throws VcdsParseException / VcdsCalibrationException with user-facing messages. */
    suspend fun analyse(csv: String): VcdsImport {
        val table = VcdsLogParser.parseTable(csv)
        val overlap = table.start?.let { start ->
            val startMillis = start.atZone(zone()).toInstant().toEpochMilli()
            val seconds = table.injection()?.seconds?.lastOrNull() ?: 0.0
            val margin = 2 * 60_000L
            val vehicleId = vehicles.current().id
            val samples = dao.samplesBetween(startMillis - margin, startMillis + (seconds * 1000).toLong() + margin, listOf("rpm", "load", "maf"), vehicleId)
            if (samples.count { it.key == "rpm" } >= 10) startMillis to samples.map { Sample(it.key, it.value, it.atMillis) } else null
        }
        if (overlap != null) {
            return VcdsImport.SameDrive(VcdsCalibration.calibrate(VcdsLogParser.parse(csv), overlap.first, overlap.second))
        }
        return VcdsImport.Standalone(VcdsModelFitter.fit(table, vehicles.current().pidSet))
    }

    suspend fun apply(import: VcdsImport, now: Long = System.currentTimeMillis()) {
        val id = vehicles.current().id
        when (import) {
            is VcdsImport.SameDrive -> applySameDrive(id, import.result, now)
            is VcdsImport.Standalone -> applyStandalone(id, import.fit)
        }
        fillUps.relearn(id)
    }

    private suspend fun applySameDrive(id: Long, result: VcdsCalibrationResult, now: Long) {
        vehicles.update(id) {
            it.copy(
                loadRpmScale = if (result.useBlend) result.blendLoadCoef!! else result.loadRpmScale,
                mafCoef = if (result.useBlend) result.blendMafCoef else null,
                vcdsCalibratedAt = now,
                // Measured, so start from 1; fill-ups after today refine it again.
                fuelCorrection = 1.0,
            )
        }
    }

    private suspend fun applyStandalone(id: Long, fit: VcdsModelFit) {
        val info = "%s from %.0f min · ±%.2f L/h".format(
            fit.model.features.joinToString(" + ") { it.name.lowercase() } + " + rpm", fit.minutes, fit.holdoutRmseLph,
        )
        vehicles.update(id) { it.copy(vcdsModel = fit.model.serialize(), vcdsModelInfo = info) }
        backfill(id)
    }

    /**
     * Re-runs every logged drive through the new model, so fill-ups can compare it with load × RPM
     * on tanks that were driven before the model existed.
     */
    suspend fun backfill(vehicleId: Long) {
        val params = vehicles.get(vehicleId)?.fuelParams ?: return
        for (drive in dao.drives(vehicleId)) {
            // Older drives polled boost only every 5 s; hold readings a bit longer so the model
            // doesn't drop out between them and under-count.
            val tracker = FuelTracker(params, staleMillis = 6_000)
            var last: Double? = null
            for (s in dao.samplesForDrive(drive.id)) {
                tracker.onSample(Sample(s.key, s.value, s.atMillis))?.let { last = it.rawVcdsLiters }
            }
            dao.setVcdsLiters(drive.id, last)
        }
    }
}
