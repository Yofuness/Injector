package dev.johann.injector.core.fuel

import dev.johann.injector.core.vcds.VcdsModel

/**
 * Fuel-rate estimate for a 1.9 TDI from standard PIDs.
 *
 * Main signal: load × RPM. Injected quantity scales roughly with load, injections per minute
 * with RPM. MAF alone is a poor fuel signal on a diesel (air-fuel ratio swings from ~17:1 under
 * full boost to 60:1+ at idle), so it only acts as a guard rail: fuel can never exceed
 * MAF ÷ the smoke-limit AFR.
 */
data class FuelModelParams(
    /** L/h per (load fraction × rpm). ~45 mg/stroke at full load, 4 cyl, diesel at 0.832 kg/L. */
    val loadRpmScale: Double = DEFAULT_LOAD_RPM_SCALE,
    /** Learned from fill-ups (phase 4); multiplies the shown estimate. */
    val correction: Double = 1.0,
    /** Load at or below this with the engine spinning above idle is overrun fuel cut. */
    val overrunLoadPercent: Double = 3.0,
    val overrunMinRpm: Double = 1_100.0,
    /** Richest a diesel runs before smoke; caps the estimate at MAF ÷ this. */
    val minAfr: Double = 17.0,
    /** Assumed AFR for the MAF-only estimate. Logged for later analysis, rarely shown. */
    val nominalAfr: Double = 22.0,
    /** Use MAF as the main estimate (set when load fails its sanity check). */
    val preferMaf: Boolean = false,
    /** L/h per g/s of MAF added to the load term, when a VCDS fit found the blend clearly better. */
    val mafCoef: Double? = null,
    /** Model trained on a VCDS-only drive; always computed and logged when present. */
    val vcdsModel: VcdsModel? = null,
    /** Show the VCDS model instead of load × RPM (fill-ups decided it's the better one). */
    val useVcds: Boolean = false,
) {
    companion object {
        const val DEFAULT_LOAD_RPM_SCALE = 0.0062
        const val DIESEL_DENSITY_G_PER_L = 832.0
    }
}

/** All rates in L/h. */
data class FuelEstimate(
    val loadBased: Double?,
    val mafBased: Double?,
    /** VCDS-trained model, uncorrected; null without a model or its inputs. */
    val vcdsBased: Double? = null,
    /** What the app displays: main estimate, corrected and capped. */
    val shown: Double?,
    val fuelCut: Boolean,
    val capped: Boolean,
)

object FuelModel {
    fun estimate(load: Double?, rpm: Double?, maf: Double?, p: FuelModelParams, map: Double? = null): FuelEstimate {
        val fuelCut = load != null && rpm != null && load <= p.overrunLoadPercent && rpm >= p.overrunMinRpm
        val loadBased = if (load != null && rpm != null) {
            if (fuelCut) 0.0 else p.loadRpmScale * (load / 100) * rpm + (p.mafCoef?.let { c -> maf?.let { c * it } } ?: 0.0)
        } else {
            null
        }
        val mafBased = maf?.let { gramsPerSecondToLph(it / p.nominalAfr) }
        val vcdsBased = p.vcdsModel?.let { if (fuelCut) 0.0 else it.lph(rpm, maf, map) }
        val cap = maf?.let { gramsPerSecondToLph(it / p.minAfr) }

        val primary = when {
            fuelCut -> 0.0
            p.useVcds && vcdsBased != null -> vcdsBased
            p.preferMaf -> mafBased ?: loadBased
            else -> loadBased ?: mafBased
        }
        val corrected = primary?.times(p.correction)
        val capped = corrected != null && cap != null && corrected > cap
        return FuelEstimate(loadBased, mafBased, vcdsBased, if (capped) cap else corrected, fuelCut, capped)
    }

    private fun gramsPerSecondToLph(gps: Double) = gps * 3600 / FuelModelParams.DIESEL_DENSITY_G_PER_L
}
