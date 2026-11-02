package dev.johann.injector.core.fuel

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Sums distance between GPS fixes, skipping ones too inaccurate to trust and jumps no car makes.
 * Jitter while parked is ignored by requiring each step to beat the fixes' combined accuracy.
 */
class GpsDistance(
    private val maxAccuracyM: Double = 25.0,
    private val maxSpeedKmh: Double = 250.0,
) {
    private data class Fix(val lat: Double, val lon: Double, val accuracyM: Double, val atMillis: Long)

    private var anchor: Fix? = null
    var km = 0.0
        private set

    fun onFix(lat: Double, lon: Double, accuracyM: Double, atMillis: Long) {
        if (accuracyM > maxAccuracyM) return
        val fix = Fix(lat, lon, accuracyM, atMillis)
        val prev = anchor
        if (prev == null) {
            anchor = fix
            return
        }
        val meters = haversineM(prev.lat, prev.lon, lat, lon)
        val hours = (atMillis - prev.atMillis) / 3_600_000.0
        if (hours <= 0) return
        if (meters / 1000 / hours > maxSpeedKmh) return // glitch: keep the old anchor
        if (meters < prev.accuracyM + accuracyM) return // within noise: wait for real movement
        km += meters / 1000
        anchor = fix
    }

    companion object {
        fun haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
            return 2 * r * asin(sqrt(a))
        }
    }
}
