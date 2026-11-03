package dev.johann.injector.core.boost

import dev.johann.injector.core.poll.Sample

/** Boost as shown: gauge pressure above the surrounding air. */
data class BoostReading(
    val atMillis: Long,
    /** Absolute intake pressure, kPa: measured, or estimated from air flow above the OBD cap. */
    val absoluteKpa: Double,
    val baroKpa: Double,
    /** True when the ECU's reading was pinned at the OBD maximum and this came from air flow. */
    val estimated: Boolean,
) {
    val gaugeKpa: Double get() = (absoluteKpa - baroKpa).coerceAtLeast(0.0)
    val psi: Double get() = gaugeKpa * PSI_PER_KPA

    companion object {
        const val PSI_PER_KPA = 0.1450377
    }
}

/**
 * Boost pressure, including above the 255 kPa ceiling of standard PID 0B.
 *
 * PID 0B is one byte of kPa, so it pins at 255 kPa absolute (about 22 psi of boost at sea
 * level). Air flow (PID 10) isn't capped, and at full load (EGR shut) the air drawn in per
 * stroke follows the gas law: mass = displacement × pressure ÷ (R × temperature) × VE. Below
 * the cap the estimator learns VE from hard pulls; above it, it solves for pressure.
 */
class BoostEstimator(
    /** Displacement per cylinder, m³ (1.9 TDI: 1896 cc ÷ 4). */
    private val cylinderM3: Double = 1.896e-3 / 4,
    /** Starting VE, from Johann's BEW pulls; replaced by the learned median as pulls come in. */
    initialVe: Double = DEFAULT_VE,
) {
    private val latest = mutableMapOf<String, Sample>()
    private val veSamples = ArrayDeque<Double>()
    private var baro: Double? = null
    private var fallbackVe = initialVe

    /** Current volumetric efficiency used above the cap. */
    val ve: Double get() = if (veSamples.size >= MIN_VE_SAMPLES) veSamples.sorted()[veSamples.size / 2] else fallbackVe

    val learnedVeSamples: Int get() = veSamples.size

    fun onSample(sample: Sample): BoostReading? {
        latest[sample.key] = sample
        if (sample.key == "baro") baro = sample.value
        if (sample.key != "map" && sample.key != "maf") return null
        val now = sample.atMillis
        val map = current("map", now, 2_000) ?: return null
        val rpm = current("rpm", now, 2_000)

        // No baro PID on many diesels: MAP at idle is the surrounding air pressure.
        if (latest["baro"] == null && rpm != null && rpm < 1_000 && map in 85.0..110.0) {
            baro = baro?.let { minOf(it, map) } ?: map
        }
        val ambient = baro ?: DEFAULT_BARO

        val maf = current("maf", now, 1_000)
        val iat = current("iat", now, 30_000)
        val load = current("load", now, 2_000)
        val airKg = if (maf != null && rpm != null && rpm >= 1_500) maf * 60 / (rpm * 2) / 1000 else null

        if (map >= CAP_KPA) {
            if (airKg == null || iat == null) return BoostReading(now, map, ambient, estimated = false)
            val estimate = airKg * R * (iat + 273.15) / (cylinderM3 * ve) / 1000
            // Never report less than the ECU's own (capped) reading.
            return BoostReading(now, maxOf(map, estimate), ambient, estimated = estimate > map)
        }

        // Learn VE from full-load moments below the cap, where EGR is shut.
        if (airKg != null && iat != null && (load ?: 0.0) >= 60 && map >= 140) {
            val ideal = cylinderM3 * map * 1000 / (R * (iat + 273.15))
            val v = airKg / ideal
            if (v in 0.5..1.4) {
                veSamples.addLast(v)
                if (veSamples.size > MAX_VE_SAMPLES) veSamples.removeFirst()
            }
        }
        return BoostReading(now, map, ambient, estimated = false)
    }

    private fun current(key: String, now: Long, maxAgeMillis: Long): Double? =
        latest[key]?.takeIf { now - it.atMillis <= maxAgeMillis }?.value

    companion object {
        /** Readings at or above this are the ECU's PID 0B ceiling, not real pressure. */
        const val CAP_KPA = 254.5
        const val DEFAULT_BARO = 101.3
        const val DEFAULT_VE = 0.92
        private const val R = 287.05
        private const val MIN_VE_SAMPLES = 10
        private const val MAX_VE_SAMPLES = 200
    }
}
