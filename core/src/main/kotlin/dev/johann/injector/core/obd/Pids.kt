package dev.johann.injector.core.obd

enum class PollRate {
    /** Fuel-model inputs: share most of the polling budget. */
    FAST,

    /** Slow-changing values, polled every few seconds. */
    SLOW,
}

/** A mode 01 PID: how many data bytes it returns and how to turn them into a value. */
class Pid(
    val code: Int,
    val key: String,
    val label: String,
    val unit: String,
    val dataBytes: Int,
    val rate: PollRate,
    val decode: (IntArray) -> Double,
) {
    val command: String get() = "01%02X".format(code)

    fun decodeOrNull(data: IntArray): Double? = if (data.size >= dataBytes) decode(data) else null

    override fun toString() = "Pid(%02X %s)".format(code, key)
}

/** Standard SAE J1979 mode 01 PIDs that matter for a diesel. Formulas from the J1979 tables. */
object Pids {
    private fun a(d: IntArray) = d[0].toDouble()
    private fun ab(d: IntArray) = (d[0] * 256 + d[1]).toDouble()

    val ENGINE_LOAD = Pid(0x04, "load", "Engine load", "%", 1, PollRate.FAST) { a(it) * 100 / 255 }
    val COOLANT_TEMP = Pid(0x05, "coolant", "Coolant", "°C", 1, PollRate.SLOW) { a(it) - 40 }
    /** Boost on a turbo diesel: changes as fast as fuelling does, so it's polled with the fuel inputs. */
    val INTAKE_MAP = Pid(0x0B, "map", "Boost (intake pressure)", "kPa", 1, PollRate.FAST) { a(it) }
    val RPM = Pid(0x0C, "rpm", "RPM", "rpm", 2, PollRate.FAST) { ab(it) / 4 }
    val SPEED = Pid(0x0D, "speed", "Speed", "km/h", 1, PollRate.FAST) { a(it) }
    val INTAKE_TEMP = Pid(0x0F, "iat", "Intake air", "°C", 1, PollRate.SLOW) { a(it) - 40 }
    val MAF = Pid(0x10, "maf", "Air flow", "g/s", 2, PollRate.FAST) { ab(it) / 100 }
    val THROTTLE = Pid(0x11, "throttle", "Throttle", "%", 1, PollRate.SLOW) { a(it) * 100 / 255 }
    val RUN_TIME = Pid(0x1F, "runtime", "Run time", "s", 2, PollRate.SLOW) { ab(it) }
    val FUEL_RAIL_PRESSURE = Pid(0x23, "rail", "Fuel rail pressure", "kPa", 2, PollRate.SLOW) { ab(it) * 10 }
    val FUEL_LEVEL = Pid(0x2F, "fuel_level", "Fuel level", "%", 1, PollRate.SLOW) { a(it) * 100 / 255 }
    val DISTANCE_SINCE_CLEAR = Pid(0x31, "dist_clear", "Distance since codes cleared", "km", 2, PollRate.SLOW) { ab(it) }
    val BARO = Pid(0x33, "baro", "Barometric pressure", "kPa", 1, PollRate.SLOW) { a(it) }
    val MODULE_VOLTAGE = Pid(0x42, "ecu_voltage", "ECU voltage", "V", 2, PollRate.SLOW) { ab(it) / 1000 }
    val AMBIENT_TEMP = Pid(0x46, "ambient", "Ambient", "°C", 1, PollRate.SLOW) { a(it) - 40 }
    val OIL_TEMP = Pid(0x5C, "oil", "Oil temp", "°C", 1, PollRate.SLOW) { a(it) - 40 }
    val FUEL_RATE = Pid(0x5E, "fuel_rate", "Fuel rate (ECU)", "L/h", 2, PollRate.FAST) { ab(it) / 20 }

    val all: List<Pid> = listOf(
        ENGINE_LOAD, COOLANT_TEMP, INTAKE_MAP, RPM, SPEED, INTAKE_TEMP, MAF, THROTTLE, RUN_TIME,
        FUEL_RAIL_PRESSURE, FUEL_LEVEL, DISTANCE_SINCE_CLEAR, BARO, MODULE_VOLTAGE, AMBIENT_TEMP,
        OIL_TEMP, FUEL_RATE,
    )

    val byKey: Map<String, Pid> = all.associateBy { it.key }
}
