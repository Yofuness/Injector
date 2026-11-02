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
) {
    val rawLiters: Double get() = fuelLiters / correctionUsed
}

/** Learned distance errors: multiply a reading by its factor to get real (GPS) km. */
data class DistanceFactors(val speedPid: Double = 1.0, val odometer: Double = 1.0)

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
    fun ratio(tank: Tank, factors: DistanceFactors = DistanceFactors()): Double? {
        if (tank.loggedKm < MIN_LOGGED_KM || tank.tripKm <= 0) return null
        val actual = tank.liters / (tank.tripKm * factors.odometer)
        val estimated = tank.drives.sumOf { it.rawLiters } / (tank.loggedKm * factors.speedPid)
        if (estimated <= 0) return null
        return (actual / estimated).takeIf { it in PLAUSIBLE_RATIO }
    }

    /**
     * Correction factor for the estimate: the first usable tank sets it outright, later ones
     * blend in as a rolling average weighted towards recent tanks. Null until a tank is usable.
     * Tanks that started before [sinceMillis] (the last VCDS calibration) are ignored.
     */
    fun correction(tanks: List<Tank>, factors: DistanceFactors = DistanceFactors(), sinceMillis: Long = 0): Double? {
        // A VCDS calibration replaces the base model; tanks driven on the old one no longer apply.
        val ratios = tanks.filter { it.startMillis >= sinceMillis }.mapNotNull { ratio(it, factors) }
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
}
