package dev.johann.injector.vcds

import dev.johann.injector.core.poll.Sample
import dev.johann.injector.core.vcds.VcdsCalibration
import dev.johann.injector.core.vcds.VcdsCalibrationResult
import dev.johann.injector.core.vcds.VcdsLogParser
import dev.johann.injector.core.vcds.VcdsParseException
import dev.johann.injector.data.DriveDao
import dev.johann.injector.data.SettingsRepository
import dev.johann.injector.fillups.FillUpRepository
import java.time.ZoneId

/** Reads a VCDS log, matches it against logged drives and applies the fitted model on request. */
class VcdsImporter(
    private val dao: DriveDao,
    private val settings: SettingsRepository,
    private val fillUps: FillUpRepository,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    /** Throws [VcdsParseException] / [dev.johann.injector.core.vcds.VcdsCalibrationException] with user-facing messages. */
    suspend fun analyse(csv: String): VcdsCalibrationResult {
        val log = VcdsLogParser.parse(csv)
        val start = log.start ?: throw VcdsParseException("The log has no start time on its first line.")
        // The laptop's local time; assume it shares the phone's time zone.
        val startMillis = start.atZone(zone()).toInstant().toEpochMilli()
        val endMillis = startMillis + (log.rows.last().seconds * 1000).toLong()
        val margin = 2 * 60_000L
        val samples = dao.samplesBetween(startMillis - margin, endMillis + margin, listOf("rpm", "load", "maf"))
            .map { Sample(it.key, it.value, it.atMillis) }
        return VcdsCalibration.calibrate(log, startMillis, samples)
    }

    suspend fun apply(result: VcdsCalibrationResult, now: Long = System.currentTimeMillis()) {
        settings.update {
            it.copy(
                loadRpmScale = if (result.useBlend) result.blendLoadCoef!! else result.loadRpmScale,
                mafCoef = if (result.useBlend) result.blendMafCoef else null,
                vcdsCalibratedAt = now,
                // Measured, so start from 1; fill-ups after today refine it again.
                fuelCorrection = 1.0,
            )
        }
        fillUps.relearn()
    }
}
