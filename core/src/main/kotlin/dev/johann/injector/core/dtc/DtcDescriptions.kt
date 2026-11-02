package dev.johann.injector.core.dtc

/**
 * Plain-English text for generic SAE J2012 codes, weighted towards what a 1.9 TDI can set.
 * Codes not listed fall back to a description of their group.
 */
object DtcDescriptions {
    fun describe(dtc: Dtc): String = KNOWN[dtc.code] ?: fallback(dtc)

    private fun fallback(dtc: Dtc): String {
        if (dtc.manufacturerSpecific) return "VW-specific code. VCDS shows the full description."
        if (dtc.code[0] != 'P') return "${dtc.system} code"
        return when (dtc.code[2]) {
            '0', '1', '2' -> "Fuel and air metering"
            '3' -> "Ignition / glow plug system or misfire"
            '4' -> "Auxiliary emissions controls"
            '5' -> "Vehicle speed, idle control or auxiliary inputs"
            '6' -> "Engine computer or output circuits"
            '7', '8', '9' -> "Transmission"
            else -> "Powertrain code"
        }
    }

    private val KNOWN = mapOf(
        "P0100" to "Air flow (MAF) sensor circuit malfunction",
        "P0101" to "Air flow (MAF) sensor range/performance problem",
        "P0102" to "Air flow (MAF) sensor signal too low",
        "P0103" to "Air flow (MAF) sensor signal too high",
        "P0104" to "Air flow (MAF) sensor signal intermittent",
        "P0105" to "Manifold / barometric pressure sensor circuit malfunction",
        "P0106" to "Manifold / barometric pressure sensor range/performance problem",
        "P0107" to "Manifold / barometric pressure sensor signal too low",
        "P0108" to "Manifold / barometric pressure sensor signal too high",
        "P0110" to "Intake air temperature sensor circuit malfunction",
        "P0111" to "Intake air temperature sensor range/performance problem",
        "P0112" to "Intake air temperature sensor signal too low",
        "P0113" to "Intake air temperature sensor signal too high",
        "P0115" to "Coolant temperature sensor circuit malfunction",
        "P0116" to "Coolant temperature sensor range/performance problem",
        "P0117" to "Coolant temperature sensor signal too low",
        "P0118" to "Coolant temperature sensor signal too high",
        "P0120" to "Throttle / accelerator pedal sensor A circuit malfunction",
        "P0121" to "Throttle / accelerator pedal sensor A range/performance problem",
        "P0122" to "Throttle / accelerator pedal sensor A signal too low",
        "P0123" to "Throttle / accelerator pedal sensor A signal too high",
        "P0128" to "Coolant stays below thermostat temperature (thermostat stuck open?)",
        "P0180" to "Fuel temperature sensor circuit malfunction",
        "P0181" to "Fuel temperature sensor range/performance problem",
        "P0182" to "Fuel temperature sensor signal too low",
        "P0183" to "Fuel temperature sensor signal too high",
        "P0190" to "Fuel rail pressure sensor circuit malfunction",
        "P0191" to "Fuel rail pressure sensor range/performance problem",
        "P0192" to "Fuel rail pressure sensor signal too low",
        "P0193" to "Fuel rail pressure sensor signal too high",
        "P0200" to "Injector circuit malfunction",
        "P0201" to "Injector circuit malfunction, cylinder 1",
        "P0202" to "Injector circuit malfunction, cylinder 2",
        "P0203" to "Injector circuit malfunction, cylinder 3",
        "P0204" to "Injector circuit malfunction, cylinder 4",
        "P0215" to "Engine shut-off solenoid malfunction",
        "P0216" to "Injection timing control circuit malfunction",
        "P0219" to "Engine overspeed",
        "P0220" to "Throttle / accelerator pedal sensor B circuit malfunction",
        "P0222" to "Throttle / accelerator pedal sensor B signal too low",
        "P0223" to "Throttle / accelerator pedal sensor B signal too high",
        "P0234" to "Turbo overboost",
        "P0235" to "Boost pressure sensor circuit malfunction",
        "P0236" to "Boost pressure sensor range/performance problem",
        "P0237" to "Boost pressure sensor signal too low",
        "P0238" to "Boost pressure sensor signal too high",
        "P0251" to "Injection pump fuel metering control malfunction",
        "P0299" to "Turbo underboost",
        "P0335" to "Crankshaft position (RPM) sensor circuit malfunction",
        "P0336" to "Crankshaft position (RPM) sensor range/performance problem",
        "P0340" to "Camshaft position sensor circuit malfunction",
        "P0380" to "Glow plug circuit malfunction",
        "P0381" to "Glow plug warning light circuit malfunction",
        "P0382" to "Glow plug circuit B malfunction",
        "P0400" to "EGR flow malfunction",
        "P0401" to "EGR flow too low",
        "P0402" to "EGR flow too high",
        "P0403" to "EGR valve circuit malfunction",
        "P0404" to "EGR circuit range/performance problem",
        "P0405" to "EGR sensor signal too low",
        "P0406" to "EGR sensor signal too high",
        "P0420" to "Catalytic converter efficiency below threshold",
        "P0480" to "Cooling fan 1 control circuit malfunction",
        "P0500" to "Vehicle speed sensor malfunction",
        "P0501" to "Vehicle speed sensor range/performance problem",
        "P0502" to "Vehicle speed sensor signal too low",
        "P0503" to "Vehicle speed sensor signal intermittent or erratic",
        "P0560" to "System voltage malfunction",
        "P0562" to "System voltage too low",
        "P0563" to "System voltage too high",
        "P0571" to "Brake switch circuit malfunction (cruise control)",
        "P0600" to "Serial communication link malfunction",
        "P0601" to "Engine computer memory checksum error",
        "P0603" to "Engine computer keep-alive memory error",
        "P0604" to "Engine computer RAM error",
        "P0605" to "Engine computer ROM error",
        "P0606" to "Engine computer processor fault",
        "P0670" to "Glow plug control module circuit malfunction",
        "P0671" to "Glow plug circuit, cylinder 1",
        "P0672" to "Glow plug circuit, cylinder 2",
        "P0673" to "Glow plug circuit, cylinder 3",
        "P0674" to "Glow plug circuit, cylinder 4",
        "P0700" to "Transmission control system malfunction",
        "P1556" to "Boost pressure control: negative deviation (underboost)",
        "P1557" to "Boost pressure control: positive deviation (overboost)",
    )
}
