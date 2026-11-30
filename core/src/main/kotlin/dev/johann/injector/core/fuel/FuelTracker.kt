package dev.johann.injector.core.fuel

import dev.johann.injector.core.poll.Sample

data class FuelSnapshot(
    val atMillis: Long,
    val estimate: FuelEstimate,
    /** Smoothed over [FuelTracker.smoothingMillis]; null when crawling or stopped. */
    val instantLPer100Km: Double?,
    /** Smoothed fuel rate; what to show when the car isn't moving. */
    val instantLPerHour: Double,
    val tripLiters: Double,
    /** Corrected by the learned speed-PID factor. */
    val tripKm: Double,
    /** As integrated from the speed PID; what gets stored, so factors can be re-learned. */
    val rawTripKm: Double,
    /** Uncorrected model outputs integrated over the drive, for fill-ups to compare models. */
    val rawLoadLiters: Double = 0.0,
    val rawVcdsLiters: Double? = null,
) {
    val tripLPer100Km: Double? get() = if (tripKm >= 0.1) tripLiters / tripKm * 100 else null
}

/**
 * Turns the sample stream into fuel figures. Every fast sample is an integration step: the
 * latest load/RPM/MAF/speed give a rate, which is applied over the time since the last step.
 */
class FuelTracker(
    var params: FuelModelParams = FuelModelParams(),
    /** Speed-PID → real distance factor (see SpeedCalibrator); may change mid-drive when a calibration lands. */
    var speedFactor: Double = 1.0,
    val smoothingMillis: Long = 4_000,
    /**
     * Readings older than this don't count as current. A K-line round-robin over the fast PIDs takes
     * up to ~4.5 s; any shorter and load drops out between polls, so the far higher MAF estimate
     * stands in (+25 % fuel on a slow-polling drive).
     */
    private val staleMillis: Long = 5_000,
    /** Longer gaps (adapter hiccup) are skipped rather than integrated. */
    private val maxStepMillis: Long = 5_000,
) {
    private val latest = mutableMapOf<String, Sample>()
    private var lastStep: Long? = null
    private var tripLiters = 0.0
    private var tripKm = 0.0
    private var rawTripKm = 0.0
    private var rawLoadLiters = 0.0
    private var rawVcdsLiters = 0.0
    private var vcdsSeen = false
    private val window = ArrayDeque<Step>()
    val loadCheck = LoadSanityCheck()

    private data class Step(val atMillis: Long, val millis: Long, val liters: Double, val km: Double)

    fun onSample(sample: Sample): FuelSnapshot? {
        latest[sample.key] = sample
        if (sample.key !in FAST_KEYS) return null
        val now = sample.atMillis

        val load = current("load", now)
        val rpm = current("rpm", now)
        val speed = current("speed", now)
        loadCheck.onStep(now, load, rpm, speed)

        val estimate = FuelModel.estimate(load, rpm, current("maf", now), params, current("map", now))
        val rate = estimate.shown ?: return null
        val previous = lastStep
        lastStep = now
        val dt = previous?.let { now - it }?.takeIf { it in 1..maxStepMillis } ?: 0L

        val liters = rate * dt / 3_600_000.0
        val rawKm = (speed ?: 0.0) * dt / 3_600_000.0
        val km = rawKm * speedFactor
        tripLiters += liters
        tripKm += km
        rawTripKm += rawKm
        estimate.loadBased?.let { rawLoadLiters += it * dt / 3_600_000.0 }
        estimate.vcdsBased?.let {
            vcdsSeen = true
            rawVcdsLiters += it * dt / 3_600_000.0
        }
        if (dt > 0) window.addLast(Step(now, dt, liters, km))
        while (window.isNotEmpty() && now - window.first().atMillis > smoothingMillis) window.removeFirst()

        val wMillis = window.sumOf { it.millis }
        val wLiters = window.sumOf { it.liters }
        val wKm = window.sumOf { it.km }
        val avgSpeed = if (wMillis > 0) wKm / (wMillis / 3_600_000.0) else 0.0
        val instantLph = if (wMillis > 0) wLiters / (wMillis / 3_600_000.0) else rate
        val instantPer100 = if (avgSpeed >= MIN_SPEED_FOR_PER_100) wLiters / wKm * 100 else null

        return FuelSnapshot(
            now, estimate, instantPer100, instantLph, tripLiters, tripKm, rawTripKm,
            rawLoadLiters, rawVcdsLiters.takeIf { vcdsSeen },
        )
    }

    private fun current(key: String, now: Long): Double? =
        latest[key]?.takeIf { now - it.atMillis <= staleMillis }?.value

    companion object {
        val FAST_KEYS = setOf("load", "rpm", "maf", "speed", "map")

        /** Below this L/100km is meaningless (approaches infinity); show L/h instead. */
        const val MIN_SPEED_FOR_PER_100 = 5.0
    }
}
