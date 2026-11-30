package dev.johann.injector.ui

import dev.johann.injector.core.fuel.FuelSnapshot
import dev.johann.injector.core.obd.Pids
import dev.johann.injector.core.poll.PollItem
import dev.johann.injector.data.DistanceUnit
import dev.johann.injector.data.EconomyUnit
import dev.johann.injector.data.VolumeUnit
import java.util.Locale

/** How a reading key is shown: label, unit, decimals. */
data class Readout(
    val key: String,
    val label: String,
    val unit: String,
    val decimals: Int,
    /** Gauge scale. */
    val min: Double = 0.0,
    val max: Double = 100.0,
) {
    fun format(value: Double): String = String.format(Locale.getDefault(), "%.${decimals}f", value)
}

object Readouts {
    private val decimalsByUnit = mapOf("g/s" to 1, "V" to 1, "L/h" to 1)

    /** Dashboard order: fuel-model inputs first. */
    private val order = listOf("speed", "rpm", "boost", "load", "maf", "fuel_rate", "coolant", "battery", "iat", "map", "throttle")

    /** Gauge scales for a 1.9 TDI. */
    private val ranges = mapOf(
        "rpm" to (0.0 to 5_000.0), "speed" to (0.0 to 200.0), "maf" to (0.0 to 120.0), "coolant" to (40.0 to 120.0),
        "battery" to (11.0 to 15.0), "iat" to (-20.0 to 80.0), "map" to (90.0 to 250.0), "baro" to (80.0 to 110.0),
        "fuel_rate" to (0.0 to 30.0), "oil" to (40.0 to 140.0), "ambient" to (-20.0 to 45.0), "ecu_voltage" to (11.0 to 15.0),
        "rail" to (0.0 to 180_000.0), "runtime" to (0.0 to 3_600.0), "dist_clear" to (0.0 to 10_000.0),
    )

    fun of(key: String): Readout {
        val (min, max) = ranges[key] ?: (0.0 to 100.0)
        if (key == PollItem.BATTERY.key) return Readout(key, "Battery", "V", 1, min, max)
        if (key == "boost") return Readout(key, "Boost", "psi", 1, 0.0, 35.0)
        val pid = Pids.byKey[key] ?: return Readout(key, key, "", 1, min, max)
        return Readout(key, pid.label, pid.unit, decimalsByUnit[pid.unit] ?: 0, min, max)
    }

    fun sorted(keys: Collection<String>): List<String> =
        keys.sortedBy { order.indexOf(it).let { i -> if (i < 0) order.size else i } }
}

/** Fuel economy in the user's unit. Rates (car stopped) stay per hour. */
object Economy {
    const val US_GALLON_L = 3.785411784
    private const val UK_GALLON_L = 4.54609
    const val KM_PER_MILE = 1.609344

    fun unitLabel(unit: EconomyUnit) = when (unit) {
        EconomyUnit.L_PER_100KM -> "L/100km"
        EconomyUnit.MPG_US -> "mpg"
        EconomyUnit.MPG_UK -> "mpg (UK)"
    }

    fun rateUnitLabel(unit: EconomyUnit) = when (unit) {
        EconomyUnit.L_PER_100KM -> "L/h"
        EconomyUnit.MPG_US -> "gal/h"
        EconomyUnit.MPG_UK -> "gal/h (UK)"
    }

    /** Null for zero consumption in mpg (infinite), which shows as a dash. */
    fun economy(lPer100Km: Double, unit: EconomyUnit): Double? = when (unit) {
        EconomyUnit.L_PER_100KM -> lPer100Km
        EconomyUnit.MPG_US -> if (lPer100Km > 0.01) 100 * US_GALLON_L / KM_PER_MILE / lPer100Km else null
        EconomyUnit.MPG_UK -> if (lPer100Km > 0.01) 100 * UK_GALLON_L / KM_PER_MILE / lPer100Km else null
    }

    fun rate(lPerHour: Double, unit: EconomyUnit): Double = when (unit) {
        EconomyUnit.L_PER_100KM -> lPerHour
        EconomyUnit.MPG_US -> lPerHour / US_GALLON_L
        EconomyUnit.MPG_UK -> lPerHour / UK_GALLON_L
    }

    fun format(value: Double?): String = value?.let { String.format(Locale.getDefault(), if (it >= 100) "%.0f" else "%.1f", it) } ?: "–"

    /** Main reading: L/100km while moving, a rate while stopped. Returns value and unit. */
    fun instant(snapshot: FuelSnapshot?, unit: EconomyUnit): Pair<String, String> {
        if (snapshot == null) return "–" to unitLabel(unit)
        val per100 = snapshot.instantLPer100Km
        return if (per100 != null) {
            format(economy(per100, unit)) to unitLabel(unit)
        } else {
            format(rate(snapshot.instantLPerHour, unit)) to rateUnitLabel(unit)
        }
    }

    /** "+1.3 %" when the speed PID reads 1.3 % high, from a PID → real km factor. */
    fun speedError(factor: Double): String = String.format(Locale.getDefault(), "%+.1f %%", (1 / factor - 1) * 100)

    fun trip(snapshot: FuelSnapshot?, unit: EconomyUnit): String =
        snapshot?.tripLPer100Km?.let { format(economy(it, unit)) } ?: "–"
}

/** Fill-up entry in pump units. Converted on save; tank learning only ever sees litres and km. */
object PumpUnits {
    fun liters(value: Double, unit: VolumeUnit): Double = when (unit) {
        VolumeUnit.LITERS -> value
        VolumeUnit.US_GALLONS -> value * Economy.US_GALLON_L
    }

    fun km(value: Double, unit: DistanceUnit): Double = when (unit) {
        DistanceUnit.KM -> value
        DistanceUnit.MILES -> value * Economy.KM_PER_MILE
    }

    fun label(unit: VolumeUnit) = when (unit) {
        VolumeUnit.LITERS -> "L"
        VolumeUnit.US_GALLONS -> "gal"
    }

    fun label(unit: DistanceUnit) = when (unit) {
        DistanceUnit.KM -> "km"
        DistanceUnit.MILES -> "mi"
    }
}
