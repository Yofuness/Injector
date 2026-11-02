package dev.johann.injector.ui

import dev.johann.injector.core.obd.Pids
import dev.johann.injector.core.poll.PollItem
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
