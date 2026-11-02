package dev.johann.injector.core.dtc

/** One OBD readiness monitor; [complete] false means it hasn't finished since codes were cleared. */
data class Monitor(val name: String, val complete: Boolean)

/** PID 01 bytes B–D (SAE J1979): which monitors the ECU runs and which have completed. */
object Readiness {
    private val CONTINUOUS = listOf("Misfire", "Fuel system", "Components")
    private val SPARK = listOf("Catalyst", "Heated catalyst", "Evaporative system", "Secondary air", "A/C refrigerant", "Oxygen sensor", "Oxygen sensor heater", "EGR")
    private val DIESEL = listOf("NMHC catalyst", "NOx after-treatment", null, "Boost pressure", null, "Exhaust gas sensor", "Particulate filter", "EGR / VVT")

    /** @param data PID 01 data bytes A–D. Only supported monitors are returned. */
    fun decode(data: IntArray): List<Monitor> {
        if (data.size < 4) return emptyList()
        val (_, b, c, d) = data
        val monitors = mutableListOf<Monitor>()
        CONTINUOUS.forEachIndexed { i, name ->
            if (b and (1 shl i) != 0) monitors += Monitor(name, b and (1 shl (i + 4)) == 0)
        }
        val names = if (b and 0x08 != 0) DIESEL else SPARK
        names.forEachIndexed { i, name ->
            if (name != null && c and (1 shl i) != 0) monitors += Monitor(name, d and (1 shl i) == 0)
        }
        return monitors
    }
}
