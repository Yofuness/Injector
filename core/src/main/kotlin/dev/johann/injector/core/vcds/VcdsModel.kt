package dev.johann.injector.core.vcds

import kotlin.math.abs
import kotlin.math.sqrt

/** Inputs the VCDS-trained model can use; each exists in VCDS and as an OBD PID. */
enum class VcdsFeature(val obdKey: String, val obdPid: Int) {
    /** Air per stroke, mg. VCDS "Air Mass actual" directly; OBD PID 10 (g/s) converted. */
    AIR("maf", 0x10),

    /** Absolute boost, kPa. VCDS mbar ÷ 10; OBD PID 0B. */
    BOOST("map", 0x0B),
}

/**
 * Injected quantity per stroke, learned from a VCDS-only drive:
 * `IQ (mg/stroke) = intercept + Σ coef·feature + rpmCoef·rpm/1000`, clamped at zero.
 * Fuel cut on overrun is not its job: the app still takes that from engine load ≈ 0.
 */
data class VcdsModel(
    val features: List<VcdsFeature>,
    val intercept: Double,
    val coefs: List<Double>,
    val rpmCoef: Double,
) {
    /** Fuel rate in L/h from OBD readings, or null if an input it needs is missing. */
    fun lph(rpm: Double?, mafGps: Double?, mapKpa: Double?): Double? {
        if (rpm == null || rpm < 300) return null
        var iq = intercept + rpmCoef * rpm / 1000
        for ((i, f) in features.withIndex()) {
            val x = when (f) {
                VcdsFeature.AIR -> mafGps?.let { gpsToMgPerStroke(it, rpm) }
                VcdsFeature.BOOST -> mapKpa
            } ?: return null
            iq += coefs[i] * x
        }
        return VcdsCalibration.mgPerStrokeToLph(maxOf(0.0, iq), rpm)
    }

    /** Compact form for settings: `AIR,BOOST|intercept|rpmCoef|c1,c2`. */
    fun serialize(): String =
        listOf(features.joinToString(",") { it.name }, intercept, rpmCoef, coefs.joinToString(",")).joinToString("|")

    companion object {
        /** 4 cylinders, 4-stroke: two intake strokes per crank revolution. */
        fun gpsToMgPerStroke(gps: Double, rpm: Double) = gps * 1000 * 60 / (rpm * 2)

        fun deserialize(s: String?): VcdsModel? = runCatching {
            val parts = s!!.split("|")
            val features = parts[0].split(",").filter { it.isNotBlank() }.map(VcdsFeature::valueOf)
            VcdsModel(features, parts[1].toDouble(), parts[3].split(",").filter { it.isNotBlank() }.map(String::toDouble), parts[2].toDouble())
        }.getOrNull()
    }
}

data class VcdsModelFit(
    val model: VcdsModel,
    /** Fuelling points used (injected quantity above 1 mg). */
    val points: Int,
    /** Accuracy on the fifth of the drive held back from fitting. */
    val holdoutRmseMg: Double,
    val holdoutR2: Double,
    val holdoutRmseLph: Double,
    /** Features VCDS logged but left out because the ECU doesn't report them over OBD. */
    val skipped: List<VcdsFeature>,
    val ecu: String?,
    val minutes: Double,
)

/** Fits [VcdsModel] to a VCDS log on its own; no app drive needed at the same time. */
object VcdsModelFitter {
    const val MIN_R2 = 0.6

    /**
     * @param obdPids PIDs the ECU answered on the app's first drive; null if unknown (then every
     *   feature VCDS logged is allowed, with the risk the app can't feed one later).
     */
    fun fit(table: VcdsTable, obdPids: Set<Int>?): VcdsModelFit {
        val iq = table.injection()
            ?: throw VcdsCalibrationException("No injected quantity in the log. See \"How to log in VCDS\".")
        val rpm = table.rpm(near = iq) ?: throw VcdsCalibrationException("No engine speed in the log.")
        val logged = mapOf(VcdsFeature.AIR to table.airMass(), VcdsFeature.BOOST to table.boost())
            .filterValues { it != null }.mapValues { it.value!! }
        if (logged.isEmpty()) throw VcdsCalibrationException("Log air mass (actual) or boost pressure (actual) next to injected quantity.")
        val usable = logged.keys.filter { obdPids == null || it.obdPid in obdPids }
        val skipped = logged.keys - usable.toSet()
        if (usable.isEmpty()) {
            throw VcdsCalibrationException("The ECU doesn't report ${logged.keys.joinToString { it.name.lowercase() }} over OBD, so a model built on it couldn't run in the app.")
        }

        // Rows on the injection group's clock; other groups interpolated onto it.
        data class Row(val iq: Double, val rpm: Double, val x: Map<VcdsFeature, Double>)
        val rows = iq.seconds.indices.mapNotNull { i ->
            val t = iq.seconds[i]
            val r = rpm.at(t) ?: return@mapNotNull null
            if (iq.values[i] <= 1.0 || r < 600) return@mapNotNull null // overrun and stalls: not this model's job
            val x = usable.associateWith { f ->
                val raw = logged.getValue(f).at(t) ?: return@mapNotNull null
                if (f == VcdsFeature.BOOST && raw > 300) raw / 10 else raw // mbar → kPa
            }
            Row(iq.values[i], r, x)
        }
        if (rows.size < 60) throw VcdsCalibrationException("Only ${rows.size} usable points. Drive at least 10 minutes with the engine pulling.")

        // Every 5th point is held out: interleaved, so town and motorway land on both sides.
        val (test, train) = rows.withIndex().partition { it.index % 5 == 4 }.let { (a, b) -> a.map { it.value } to b.map { it.value } }

        val subsets = buildList {
            for (mask in 1 until (1 shl usable.size)) add(usable.filterIndexed { i, _ -> mask and (1 shl i) != 0 })
        }
        val candidates = subsets.map { features ->
            fun design(r: Row) = doubleArrayOf(1.0, r.rpm / 1000) + features.map { r.x.getValue(it) }
            val beta = leastSquares(train.map(::design), train.map { it.iq })
            val model = VcdsModel(features, beta[0], beta.drop(2), beta[1])
            val predicted = test.map { r -> maxOf(0.0, design(r).zip(beta).sumOf { (a, b) -> a * b }) }
            Triple(model, predicted, features.size)
        }
        // Fewer features win ties within 5 %: simpler models travel better to other drives.
        val bestRmse = candidates.minOf { rmse(test.map { it.iq }, it.second) }
        val (model, predicted, _) = candidates
            .filter { rmse(test.map { r -> r.iq }, it.second) <= bestRmse * 1.05 }
            .minBy { it.third }

        val actual = test.map { it.iq }
        val r2 = r2(actual, predicted)
        if (r2 < MIN_R2) {
            throw VcdsCalibrationException("The fit is too loose (R² %.2f). Log a longer drive with more variety: town, motorway, hills.".format(r2))
        }
        val lphActual = test.map { VcdsCalibration.mgPerStrokeToLph(it.iq, it.rpm) }
        val lphPredicted = test.indices.map { VcdsCalibration.mgPerStrokeToLph(predicted[it], test[it].rpm) }
        return VcdsModelFit(
            model = model,
            points = rows.size,
            holdoutRmseMg = rmse(actual, predicted),
            holdoutR2 = r2,
            holdoutRmseLph = rmse(lphActual, lphPredicted),
            skipped = skipped.toList(),
            ecu = table.ecu,
            minutes = (iq.seconds.last() - iq.seconds.first()) / 60,
        )
    }

    private fun rmse(a: List<Double>, b: List<Double>) = sqrt(a.indices.sumOf { (a[it] - b[it]).let { d -> d * d } } / a.size)

    private fun r2(actual: List<Double>, predicted: List<Double>): Double {
        val mean = actual.average()
        val ssTot = actual.sumOf { (it - mean) * (it - mean) }
        val ssRes = actual.indices.sumOf { (actual[it] - predicted[it]).let { d -> d * d } }
        return if (ssTot > 0) 1 - ssRes / ssTot else 0.0
    }

    /** Ordinary least squares via normal equations and Gaussian elimination (≤ 4 unknowns). */
    private fun leastSquares(x: List<DoubleArray>, y: List<Double>): List<Double> {
        val n = x.first().size
        val a = Array(n) { DoubleArray(n + 1) }
        for ((row, target) in x.zip(y)) {
            for (i in 0 until n) {
                for (j in 0 until n) a[i][j] += row[i] * row[j]
                a[i][n] += row[i] * target
            }
        }
        for (col in 0 until n) {
            val pivot = (col until n).maxBy { abs(a[it][col]) }
            a[col] = a[pivot].also { a[pivot] = a[col] }
            if (abs(a[col][col]) < 1e-12) throw VcdsCalibrationException("The logged signals don't vary enough to fit.")
            for (r in 0 until n) {
                if (r == col) continue
                val f = a[r][col] / a[col][col]
                for (c in col..n) a[r][c] -= f * a[col][c]
            }
        }
        return (0 until n).map { a[it][n] / a[it][it] }
    }
}
