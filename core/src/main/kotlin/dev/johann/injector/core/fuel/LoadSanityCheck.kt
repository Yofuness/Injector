package dev.johann.injector.core.fuel

enum class LoadVerdict { UNKNOWN, OK, BROKEN }

/**
 * Checks on a drive that PID 04 behaves like fuel demand: near zero when coasting in gear
 * (overrun fuel cut) and actually varying. Some diesel ECUs report a flat or nonsensical value;
 * then MAF becomes the main estimate.
 */
class LoadSanityCheck(
    private val minOverrunSamples: Int = 15,
    private val minSamples: Int = 300,
) {
    private var overrunSamples = 0
    private var overrunLowLoad = 0
    private var samples = 0
    private var minLoad = Double.MAX_VALUE
    private var maxLoad = -Double.MAX_VALUE
    private val speedHistory = ArrayDeque<Pair<Long, Double>>()

    var verdict = LoadVerdict.UNKNOWN
        private set

    fun onStep(now: Long, load: Double?, rpm: Double?, speed: Double?) {
        if (verdict != LoadVerdict.UNKNOWN || load == null) return
        samples++
        minLoad = minOf(minLoad, load)
        maxLoad = maxOf(maxLoad, load)

        if (speed != null) {
            speedHistory.addLast(now to speed)
            while (now - speedHistory.first().first > 2_000) speedHistory.removeFirst()
            val decelerating = speedHistory.size > 1 && speedHistory.first().second - speed >= 2
            if (decelerating && speed > 30 && (rpm ?: 0.0) > 1_200) {
                overrunSamples++
                if (load < 10) overrunLowLoad++
            }
        }

        verdict = when {
            overrunSamples >= minOverrunSamples -> if (overrunLowLoad.toDouble() / overrunSamples >= 0.3) LoadVerdict.OK else LoadVerdict.BROKEN
            samples >= minSamples && maxLoad - minLoad < 10 -> LoadVerdict.BROKEN
            else -> LoadVerdict.UNKNOWN
        }
    }
}
