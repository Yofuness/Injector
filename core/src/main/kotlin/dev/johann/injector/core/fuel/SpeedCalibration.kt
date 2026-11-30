package dev.johann.injector.core.fuel

import dev.johann.injector.core.poll.Sample
import kotlin.math.sqrt

/**
 * One finished speed calibration: speed-PID km × [factor] = real km. Applies from [atMillis] until
 * the next one (new tyres change it). The trip meter gets the same factor: on the Mk4 the ECU's
 * speed and the cluster's odometer come from one speed signal.
 */
data class SpeedCalibration(val atMillis: Long, val factor: Double, val seconds: Double, val stdErr: Double)

object SpeedCalibrations {
    /**
     * The factor in force at [millis]. Before the first calibration the first one is the best guess
     * (most likely the same tyres); with none at all, 1.
     */
    fun factorAt(calibrations: List<SpeedCalibration>, millis: Long): Double {
        val sorted = calibrations.sortedBy { it.atMillis }
        return (sorted.lastOrNull { it.atMillis <= millis } ?: sorted.firstOrNull())?.factor ?: 1.0
    }

    fun serialize(calibrations: List<SpeedCalibration>): String? =
        calibrations.takeIf { it.isNotEmpty() }?.joinToString(";") { "${it.atMillis},${it.factor},${it.seconds},${it.stdErr}" }

    fun deserialize(s: String?): List<SpeedCalibration> = s.orEmpty().split(";").mapNotNull { entry ->
        val p = entry.split(",")
        runCatching { SpeedCalibration(p[0].toLong(), p[1].toDouble(), p[2].toDouble(), p[3].toDouble()) }.getOrNull()
    }
}

/**
 * Calibrates the speed PID against GPS speed. GPS speed comes from the Doppler shift, accurate to a
 * few tenths of a km/h and immune to the corner-cutting and dropped fixes that make summed GPS
 * distance read short. Only steady highway driving counts: PID and GPS update at different moments,
 * so any acceleration shows up as error. The PID is whole km/h (±0.5 % at 100); varying speeds over
 * minutes of driving averages that out.
 *
 * Fed the same raw samples live and on replay, so a calibration can be recomputed from history.
 */
class SpeedCalibrator(
    private val targetSeconds: Double = 300.0,
    private val minSpeedKmh: Double = 70.0,
    private val steadyKmh: Double = 2.0,
    /** Long enough to hold a few PID readings on a slow K-line (one every 2–4 s). */
    private val steadyMillis: Long = 8_000,
    private val maxGpsAccuracyKmh: Double = 2.0,
    /** A PID reading pairs with a GPS fix at most this far apart. */
    private val maxPairMillis: Long = 1_000,
    private val blockSeconds: Double = 30.0,
    private val minBlocks: Int = 5,
    private val maxStdErr: Double = 0.003,
    /** Further out than this is a broken reading (wrong unit, GPS glitch), not tyres. */
    private val plausible: ClosedFloatingPointRange<Double> = 0.85..1.15,
) {
    private val pid = ArrayDeque<Pair<Long, Double>>()
    private val gps = ArrayDeque<Pair<Long, Double>>()
    private var pendingAccuracy: Pair<Long, Double>? = null
    private var gpsAccuracy: Double? = null
    private var lastPaired: Long? = null

    private var sumPid = 0.0
    private var sumGps = 0.0
    private var blockPid = 0.0
    private var blockGps = 0.0
    private var blockSecs = 0.0
    private val blockRatios = mutableListOf<Double>()

    /** Steady driving collected so far. */
    var seconds = 0.0
        private set

    val progress: Double get() = (seconds / targetSeconds).coerceAtMost(1.0)

    fun onSample(sample: Sample) {
        when (sample.key) {
            "speed" -> onPid(sample.value, sample.atMillis)
            // Written just before its speed, with the same timestamp.
            GPS_SPEED_ACCURACY_KEY -> pendingAccuracy = sample.atMillis to sample.value
            GPS_SPEED_KEY -> {
                gpsAccuracy = pendingAccuracy?.takeIf { it.first == sample.atMillis }?.second
                push(gps, sample.atMillis, sample.value)
            }
        }
    }

    private fun onPid(kmh: Double, at: Long) {
        push(pid, at, kmh)
        val previous = lastPaired
        lastPaired = null
        val fix = gps.lastOrNull() ?: return
        val accuracy = gpsAccuracy ?: return
        if (kmh < minSpeedKmh || accuracy > maxGpsAccuracyKmh || kotlin.math.abs(at - fix.first) > maxPairMillis) return
        if (!steady(pid, at) || !steady(gps, at)) return
        lastPaired = at
        // Time-weighted, so a fast-polling stretch doesn't outweigh a slow one. The first pair of a
        // steady run only opens it.
        val dt = (at - (previous ?: return)) / 1000.0
        if (dt > steadyMillis / 1000.0) return
        sumPid += kmh * dt
        sumGps += fix.second * dt
        seconds += dt
        blockPid += kmh * dt
        blockGps += fix.second * dt
        blockSecs += dt
        if (blockSecs >= blockSeconds) {
            blockRatios += blockGps / blockPid
            blockPid = 0.0
            blockGps = 0.0
            blockSecs = 0.0
        }
    }

    /** Covers most of the window and stays within [steadyKmh]. */
    private fun steady(q: ArrayDeque<Pair<Long, Double>>, now: Long): Boolean {
        if (q.size < 2 || now - q.first().first < steadyMillis / 2) return false
        return q.maxOf { it.second } - q.minOf { it.second } <= steadyKmh
    }

    private fun push(q: ArrayDeque<Pair<Long, Double>>, at: Long, v: Double) {
        q.addLast(at to v)
        while (at - q.first().first > steadyMillis) q.removeFirst()
    }

    /** Block-to-block standard error of the factor; null before there are enough blocks. */
    val stdErr: Double? get() {
        if (blockRatios.size < 2) return null
        val mean = blockRatios.average()
        val sd = sqrt(blockRatios.sumOf { (it - mean) * (it - mean) } / (blockRatios.size - 1))
        return sd / sqrt(blockRatios.size.toDouble())
    }

    val factor: Double? get() = if (sumPid > 0) sumGps / sumPid else null

    /** The calibration once there's enough steady driving and it agrees with itself; null until then. */
    fun result(atMillis: Long): SpeedCalibration? {
        val f = factor ?: return null
        val err = stdErr ?: return null
        if (seconds < targetSeconds || blockRatios.size < minBlocks || err > maxStdErr || f !in plausible) return null
        return SpeedCalibration(atMillis, f, seconds, err)
    }

    companion object {
        const val GPS_SPEED_KEY = "gps_speed"
        const val GPS_SPEED_ACCURACY_KEY = "gps_speed_acc"
    }
}
