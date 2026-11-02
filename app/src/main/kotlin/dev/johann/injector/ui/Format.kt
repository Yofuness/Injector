package dev.johann.injector.ui

import dev.johann.injector.core.fuel.FuelSnapshot
import dev.johann.injector.core.obd.Pids
import dev.johann.injector.core.poll.PollItem
import dev.johann.injector.data.EconomyUnit
import java.util.Locale

/** How a reading key is shown: label, unit, decimals. */
data class Readout(val key: String, val label: String, val unit: String, val decimals: Int) {
    fun format(value: Double): String = String.format(Locale.getDefault(), "%.${decimals}f", value)
}

object Readouts {
    private val decimalsByUnit = mapOf("g/s" to 1, "V" to 1, "L/h" to 1)

    /** Dashboard order: fuel-model inputs first. */
    private val order = listOf("speed", "rpm", "load", "maf", "fuel_rate", "coolant", "battery", "iat", "map", "throttle")

    fun of(key: String): Readout {
        if (key == PollItem.BATTERY.key) return Readout(key, "Battery", "V", 1)
        val pid = Pids.byKey[key] ?: return Readout(key, key, "", 1)
        return Readout(key, pid.label, pid.unit, decimalsByUnit[pid.unit] ?: 0)
    }

    fun sorted(keys: Collection<String>): List<String> =
        keys.sortedBy { order.indexOf(it).let { i -> if (i < 0) order.size else i } }
}

/** Fuel economy in the user's unit. Rates (car stopped) stay per hour. */
object Economy {
    private const val US_GALLON_L = 3.785411784
    private const val UK_GALLON_L = 4.54609
    private const val KM_PER_MILE = 1.609344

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

    fun trip(snapshot: FuelSnapshot?, unit: EconomyUnit): String =
        snapshot?.tripLPer100Km?.let { format(economy(it, unit)) } ?: "–"
}
