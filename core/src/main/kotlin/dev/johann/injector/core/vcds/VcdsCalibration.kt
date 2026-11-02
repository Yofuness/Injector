package dev.johann.injector.core.vcds

import dev.johann.injector.core.fuel.FuelModelParams
import dev.johann.injector.core.poll.Sample
import kotlin.math.abs
import kotlin.math.sqrt

/** How well a fuel model matched the VCDS injection quantity. RMSE in L/h. */
data class FitQuality(val rmse: Double, val r2: Double)

data class VcdsCalibrationResult(
    val points: Int,
    /** Phone clock minus laptop clock, found by lining up the two RPM traces. */
    val clockOffsetMillis: Long,
    val rpmCorrelation: Double,
    /** L/h per (load fraction × rpm); replaces the default 0.0062. */
    val loadRpmScale: Double,
    val loadOnly: FitQuality,
    /** Blend L/h = a × load×rpm + b × MAF(g/s). Null when MAF wasn't logged. */
    val blendLoadCoef: Double?,
    val blendMafCoef: Double?,
    val blend: FitQuality?,
) {
    /**
     * Use the blend only if it beats load alone clearly, both relatively and by at least
     * 0.1 L/h: two weights need to earn their keep, not just fit noise.
     */
    val useBlend: Boolean get() = blend != null && blend.rmse < loadOnly.rmse * 0.9 && loadOnly.rmse - blend.rmse > 0.1
}

class VcdsCalibrationException(message: String) : Exception(message)

/**
 * Fits the app's fuel model to VCDS-measured injection quantity logged at the same time
 * (both tools on the port via a Y-splitter).
 */
object VcdsCalibration {
    /** 4 cylinders, 4-stroke: two injections per crank revolution. */
    fun mgPerStrokeToLph(mg: Double, rpm: Double) = mg * rpm * 2 * 60 / 1000 / FuelModelParams.DIESEL_DENSITY_G_PER_L

    /**
     * @param logStartMillis the log's first line as epoch millis (converted with the phone's time zone).
     * @param samples app samples (load, rpm, maf) covering the log, any order.
     */
    fun calibrate(log: VcdsLog, logStartMillis: Long, samples: List<Sample>, maxOffsetMillis: Long = 120_000): VcdsCalibrationResult {
        val byKey = samples.groupBy { it.key }.mapValues { (_, v) -> v.sortedBy { it.atMillis } }
        val rpm = byKey["rpm"].orEmpty()
        val load = byKey["load"].orEmpty()
        val maf = byKey["maf"].orEmpty()
        if (rpm.size < 10 || load.size < 10) throw VcdsCalibrationException("No app drive overlaps this log. Log with both tools at once.")

        val vcdsTimes = log.rows.map { logStartMillis + (it.seconds * 1000).toLong() }
        val (offset, corr) = bestOffset(vcdsTimes, log.rows.map { it.rpm }, rpm, maxOffsetMillis)
        if (corr < 0.8) throw VcdsCalibrationException("The RPM traces don't line up (best match %.2f). Were both logging the same drive?".format(corr))

        data class Point(val y: Double, val xLoad: Double, val xMaf: Double?)
        val points = log.rows.indices.mapNotNull { i ->
            val t = vcdsTimes[i] + offset
            val l = interpolate(load, t) ?: return@mapNotNull null
            val row = log.rows[i]
            Point(mgPerStrokeToLph(row.injectionMg, row.rpm), l / 100 * row.rpm, interpolate(maf, t))
        }
        if (points.size < 20) throw VcdsCalibrationException("Only ${points.size} matching points; log for longer.")

        // Least squares through the origin: y = s × x.
        val scale = points.sumOf { it.y * it.xLoad } / points.sumOf { it.xLoad * it.xLoad }
        val loadFit = quality(points.map { it.y }, points.map { scale * it.xLoad })

        val withMaf = points.filter { it.xMaf != null }
        var a: Double? = null
        var b: Double? = null
        var blendFit: FitQuality? = null
        if (withMaf.size >= 20) {
            // Normal equations for y = a·x1 + b·x2.
            val s11 = withMaf.sumOf { it.xLoad * it.xLoad }
            val s12 = withMaf.sumOf { it.xLoad * it.xMaf!! }
            val s22 = withMaf.sumOf { it.xMaf!! * it.xMaf }
            val t1 = withMaf.sumOf { it.xLoad * it.y }
            val t2 = withMaf.sumOf { it.xMaf!! * it.y }
            val det = s11 * s22 - s12 * s12
            if (abs(det) > 1e-12) {
                a = (t1 * s22 - t2 * s12) / det
                b = (s11 * t2 - s12 * t1) / det
                blendFit = quality(withMaf.map { it.y }, withMaf.map { a * it.xLoad + b * it.xMaf!! })
            }
        }
        return VcdsCalibrationResult(points.size, offset, corr, scale, loadFit, a, b, blendFit)
    }

    /** Shift (phone − laptop) maximising the correlation of the two RPM traces, in 250 ms steps. */
    private fun bestOffset(times: List<Long>, vcdsRpm: List<Double>, appRpm: List<Sample>, maxOffset: Long): Pair<Long, Double> {
        var best = 0L to -1.0
        var offset = -maxOffset
        while (offset <= maxOffset) {
            val pairs = times.indices.mapNotNull { i -> interpolate(appRpm, times[i] + offset)?.let { vcdsRpm[i] to it } }
            if (pairs.size >= 10) {
                val c = correlation(pairs)
                if (c > best.second) best = offset to c
            }
            offset += 250
        }
        return best
    }

    private fun correlation(pairs: List<Pair<Double, Double>>): Double {
        val mx = pairs.sumOf { it.first } / pairs.size
        val my = pairs.sumOf { it.second } / pairs.size
        var sxy = 0.0
        var sxx = 0.0
        var syy = 0.0
        for ((x, y) in pairs) {
            sxy += (x - mx) * (y - my); sxx += (x - mx) * (x - mx); syy += (y - my) * (y - my)
        }
        return if (sxx > 0 && syy > 0) sxy / sqrt(sxx * syy) else 0.0
    }

    /** Linear interpolation; null outside the sampled range or across gaps over 3 s. */
    private fun interpolate(series: List<Sample>, t: Long): Double? {
        if (series.isEmpty() || t < series.first().atMillis || t > series.last().atMillis) return null
        var lo = 0
        var hi = series.size - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (series[mid].atMillis <= t) lo = mid else hi = mid
        }
        val a = series[lo]
        val b = series[hi]
        if (b.atMillis - a.atMillis > 3_000) return null
        if (b.atMillis == a.atMillis) return a.value
        return a.value + (b.value - a.value) * (t - a.atMillis) / (b.atMillis - a.atMillis)
    }

    private fun quality(y: List<Double>, predicted: List<Double>): FitQuality {
        val mean = y.average()
        val ssRes = y.indices.sumOf { (y[it] - predicted[it]).let { d -> d * d } }
        val ssTot = y.sumOf { (it - mean) * (it - mean) }
        return FitQuality(sqrt(ssRes / y.size), if (ssTot > 0) 1 - ssRes / ssTot else 0.0)
    }
}
