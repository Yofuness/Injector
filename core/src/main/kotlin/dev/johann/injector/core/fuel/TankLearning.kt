package dev.johann.injector.core.fuel

import kotlin.math.pow

/** One trip to the pump. [tripKm] is the trip odometer, reset at every fill-up. */
data class FillUp(
    val id: Long,
    val atMillis: Long,
    val liters: Double,
    val tripKm: Double,
    /** False for "not filled to full": those roll into the next full tank. */
    val full: Boolean = true,
    val totalPrice: Double? = null,
    val odometerKm: Double? = null,
)

/** What the app logged for one drive. */
data class DriveSummary(
    val startedAt: Long,
    /** Estimated litres as shown at the time, i.e. already multiplied by [correctionUsed]. */
    val fuelLiters: Double,
    val speedKm: Double,
    val correctionUsed: Double = 1.0,
    val gpsKm: Double? = null,
    /** Uncorrected load × RPM litres; older drives didn't store it, so fall back to shown ÷ correction. */
    val loadLiters: Double? = null,
    /** Uncorrected VCDS-model litres; null for drives before a VCDS model existed. */
    val vcdsLiters: Double? = null,
) {
    val rawLiters: Double get() = loadLiters ?: (fuelLiters / correctionUsed)

    fun litersFor(source: FuelSource): Double? = when (source) {
        FuelSource.LOAD -> rawLiters
        FuelSource.VCDS -> vcdsLiters
    }
}

enum class FuelSource { LOAD, VCDS }

/** Which estimate the app shows, and why. Spreads are the variation of actual ÷ estimate across tanks. */
data class ModelChoice(
    val source: FuelSource,
    val tanksCompared: Int,
    val loadSpread: Double? = null,
    val vcdsSpread: Double? = null,
)

/** Learned distance errors: multiply a reading by its factor to get real (GPS) km. */
data class DistanceFactors(val speedPid: Double = 1.0, val odometer: Double = 1.0)

/** The correction for drives started in [startMillis, endMillis); null when nothing was learned yet. */
data class PeriodCorrection(val startMillis: Long, val endMillis: Long, val correction: Double?)

/** Fill-ups between two full tanks, plus the drives logged in that time. */
data class Tank(
    val startMillis: Long,
    val endMillis: Long,
    val fills: List<FillUp>,
    val drives: List<DriveSummary>,
) {
    val liters: Double get() = fills.sumOf { it.liters }
    val tripKm: Double get() = fills.sumOf { it.tripKm }
    val totalPrice: Double? get() = fills.mapNotNull { it.totalPrice }.takeIf { it.size == fills.size }?.sum()
    val loggedKm: Double get() = drives.sumOf { it.speedKm }

    /** Litres ÷ dashboard trip km. */
    val actualLPer100Km: Double? get() = if (tripKm > 0) liters / tripKm * 100 else null

    /** What the app showed during this tank (with the correction in force then). */
    val shownLPer100Km: Double? get() = if (loggedKm > 0) drives.sumOf { it.fuelLiters } / loggedKm * 100 else null

    /** Positive when the app over-estimated. */
    val estimateError: Double? get() {
        val actual = actualLPer100Km ?: return null
        val shown = shownLPer100Km ?: return null
        return (shown - actual) / actual
    }
}

/**
 * Fill-up learning. Compares rates, not litres: the estimated L/100km over the driving the app
 * saw against the tank's real L/100km. Drives the app missed then don't matter.
 *
 * Everything is recomputed from the full history each time, so a better model or new distance
 * factors apply to old tanks too.
 */
object TankLearning {
    /** Less logged driving than this and the tank says too little about the model. */
    const val MIN_LOGGED_KM = 20.0

    /** Ratios outside this range mean something's broken (missed fill-up, typo), not a calibration. */
    val PLAUSIBLE_RATIO = 0.5..2.0

    /** Weight of each older tank relative to the next newer one. */
    const val DECAY = 0.6

    /** Complete tanks, oldest first. The first full fill-up only marks a start. */
    fun tanks(fills: List<FillUp>, drives: List<DriveSummary>): List<Tank> {
        val sorted = fills.sortedBy { it.atMillis }
        val tanks = mutableListOf<Tank>()
        var start: Long? = null
        val pending = mutableListOf<FillUp>()
        for (fill in sorted) {
            if (start == null) {
                if (fill.full) start = fill.atMillis
                continue
            }
            pending += fill
            if (fill.full) {
                val from = start
                tanks += Tank(from, fill.atMillis, pending.toList(), drives.filter { it.startedAt in from until fill.atMillis })
                pending.clear()
                start = fill.atMillis
            }
        }
        return tanks
    }

    /** Start of the tank currently being driven, or null before the first full fill-up. */
    fun currentTankStart(fills: List<FillUp>): Long? = fills.filter { it.full }.maxOfOrNull { it.atMillis }

    /** actual ÷ raw-estimated rate for one tank, or null if the tank can't be used. */
    fun ratio(tank: Tank, factors: DistanceFactors = DistanceFactors(), source: FuelSource = FuelSource.LOAD): Double? {
        val drives = tank.drives.filter { it.litersFor(source) != null }
        val km = drives.sumOf { it.speedKm }
        if (km < MIN_LOGGED_KM || tank.tripKm <= 0) return null
        val actual = tank.liters / (tank.tripKm * factors.odometer)
        val estimated = drives.sumOf { it.litersFor(source)!! } / (km * factors.speedPid)
        if (estimated <= 0) return null
        return (actual / estimated).takeIf { it in PLAUSIBLE_RATIO }
    }

    /**
     * Correction factor for the estimate: the first usable tank sets it outright, later ones
     * blend in as a rolling average weighted towards recent tanks. Null until a tank is usable.
     * Tanks that started before [sinceMillis] (the last VCDS calibration) are ignored.
     */
    fun correction(
        tanks: List<Tank>,
        factors: DistanceFactors = DistanceFactors(),
        sinceMillis: Long = 0,
        source: FuelSource = FuelSource.LOAD,
    ): Double? {
        // A splitter calibration replaces the load model; tanks driven on the old one no longer apply.
        val ratios = tanks.filter { source == FuelSource.VCDS || it.startMillis >= sinceMillis }.mapNotNull { ratio(it, factors, source) }
        if (ratios.isEmpty()) return null
        var weightSum = 0.0
        var sum = 0.0
        ratios.reversed().forEachIndexed { age, r ->
            val w = DECAY.pow(age)
            weightSum += w
            sum += w * r
        }
        return sum / weightSum
    }

    /**
     * The correction for past drives, per complete tank. A usable tank gets its own ratio: its pump
     * litres are the truth for that stretch, and the real error drifts (winter diesel, a remap, a
     * roof box), so the recent-weighted [correction] would misstate older drives. An unusable tank
     * falls back to the rolling correction from the tanks before it; null when there are none.
     * Drives outside every tank (before the first, or in the tank being driven) aren't covered.
     */
    fun tankCorrections(
        tanks: List<Tank>,
        factors: DistanceFactors = DistanceFactors(),
        sinceMillis: Long = 0,
        source: FuelSource = FuelSource.LOAD,
    ): List<PeriodCorrection> {
        val sorted = tanks.sortedBy { it.startMillis }
        return sorted.mapIndexed { i, t ->
            val c = ratio(t, factors, source) ?: correction(sorted.take(i), factors, sinceMillis, source)
            PeriodCorrection(t.startMillis, t.endMillis, c)
        }
    }

    /**
     * Load × RPM vs the VCDS-trained model, judged on tanks where both ran. A constant offset is
     * what the correction factor fixes, so the winner is the model whose actual ÷ estimate ratio
     * varies least between tanks. With one shared tank, the one closer to 1 wins. With none yet,
     * the VCDS model is shown when it exists: it was fitted to measured fuel.
     */
    fun chooseModel(tanks: List<Tank>, factors: DistanceFactors, hasVcdsModel: Boolean): ModelChoice {
        if (!hasVcdsModel) return ModelChoice(FuelSource.LOAD, 0)
        val pairs = tanks.mapNotNull { t ->
            val l = ratio(t, factors, FuelSource.LOAD) ?: return@mapNotNull null
            val v = ratio(t, factors, FuelSource.VCDS) ?: return@mapNotNull null
            l to v
        }
        return when (pairs.size) {
            0 -> ModelChoice(FuelSource.VCDS, 0)
            1 -> {
                val (l, v) = pairs.single()
                val dl = kotlin.math.abs(l - 1)
                val dv = kotlin.math.abs(v - 1)
                ModelChoice(if (dv <= dl) FuelSource.VCDS else FuelSource.LOAD, 1, dl, dv)
            }
            else -> {
                val sl = spread(pairs.map { it.first })
                val sv = spread(pairs.map { it.second })
                ModelChoice(if (sv <= sl) FuelSource.VCDS else FuelSource.LOAD, pairs.size, sl, sv)
            }
        }
    }

    /** Coefficient of variation. */
    private fun spread(xs: List<Double>): Double {
        val mean = xs.average()
        return kotlin.math.sqrt(xs.sumOf { (it - mean) * (it - mean) } / xs.size) / mean
    }
}
