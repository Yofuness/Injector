package dev.johann.injector.core.fuel

/**
 * Learns how far the speed PID and the trip odometer are from GPS distance.
 *
 * Speed PID: compared drive by drive, wherever both were logged.
 * Odometer: compared per tank, but only when the app's GPS distance covers nearly the whole
 * tank (otherwise the gap is missed drives, not odometer error).
 */
object DistanceCalibration {
    const val MIN_GPS_KM = 20.0
    private val TANK_COVERAGE = 0.85..1.15
    private val PLAUSIBLE = 0.8..1.2

    fun factors(tanks: List<Tank>, allDrives: List<DriveSummary>): DistanceFactors {
        val paired = allDrives.filter { it.gpsKm != null && it.speedKm > 0 }
        val gps = paired.sumOf { it.gpsKm!! }
        val speedFactor = if (gps >= MIN_GPS_KM) (gps / paired.sumOf { it.speedKm }).takeIf { it in PLAUSIBLE } else null

        var odoGps = 0.0
        var odoTrip = 0.0
        for (tank in tanks) {
            val tankGps = tank.drives.sumOf { it.gpsKm ?: 0.0 }
            if (tank.tripKm <= 0 || tankGps < MIN_GPS_KM || tankGps / tank.tripKm !in TANK_COVERAGE) continue
            odoGps += tankGps
            odoTrip += tank.tripKm
        }
        val odoFactor = if (odoTrip > 0) (odoGps / odoTrip).takeIf { it in PLAUSIBLE } else null
        return DistanceFactors(speedPid = speedFactor ?: 1.0, odometer = odoFactor ?: 1.0)
    }
}
