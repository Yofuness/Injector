package dev.johann.injector.carlink

import dev.johann.injector.connection.LiveDataSource
import dev.johann.injector.core.fuel.FuelSnapshot
import dev.johann.injector.core.poll.Sample
import dev.johann.injector.core.session.SessionState

/**
 * The contract with the Car Dash Companion (github: car-dash, `companion/`), which relays live
 * values to the dash in the car. The Companion keeps its own copy of these constants: change both,
 * and only ever add keys.
 */
object CarLink {
    const val VERSION = 1

    /** Client → service: start pushing snapshots to `replyTo`. */
    const val MSG_SUBSCRIBE = 1
    const val MSG_UNSUBSCRIBE = 2

    /** Service → client: `data` is a snapshot bundle (keys below). */
    const val MSG_SNAPSHOT = 100

    const val KEY_VERSION = "v"

    /** True while a session is polling the ECU; values are only present then. */
    const val KEY_LIVE = "live"
    const val KEY_AT_MILLIS = "atMillis"

    /** Values older than this are left out rather than shown as current (SLOW PIDs come every 5 s). */
    const val MAX_AGE_MILLIS = 15_000L

    /** Snapshot key → Injector sample key. Units are in the snapshot key's name. */
    val SAMPLE_KEYS = mapOf(
        "coolantC" to "coolant",
        "iatC" to "iat",
        "rpm" to "rpm",
        "speedKph" to "speed",
        "boostPsi" to LiveDataSource.BOOST_KEY,
        "oilC" to "oil",
        "ambientC" to "ambient",
        "fuelLevelPct" to "fuel_level",
        // ATRV, measured by the adapter: works even where the ECU lacks PID 42.
        "voltageV" to "battery",
        "loadPct" to "load",
        "throttlePct" to "throttle",
    )

    /**
     * Everything the dash can show, as plain values. Fuel figures come from the fuel model (the
     * same numbers as the Dashboard tab), not raw PIDs.
     */
    fun snapshot(
        state: SessionState,
        latest: Map<String, Sample>,
        fuel: FuelSnapshot?,
        now: Long,
    ): Map<String, Any> {
        val live = state is SessionState.Live
        val out = mutableMapOf<String, Any>(KEY_VERSION to VERSION, KEY_LIVE to live, KEY_AT_MILLIS to now)
        if (!live) return out
        fun fresh(at: Long) = now - at <= MAX_AGE_MILLIS
        for ((name, key) in SAMPLE_KEYS) {
            val s = latest[key] ?: continue
            if (fresh(s.atMillis)) out[name] = s.value
        }
        if ("voltageV" !in out) latest["ecu_voltage"]?.let { if (fresh(it.atMillis)) out["voltageV"] = it.value }
        latest[LiveDataSource.BOOST_ESTIMATED_KEY]?.let { if (fresh(it.atMillis)) out["boostEstimated"] = it.value > 0.5 }
        if (fuel != null && fresh(fuel.atMillis)) {
            fuel.instantLPer100Km?.let { out["fuelLPer100km"] = it }
            out["fuelLPerHour"] = fuel.instantLPerHour
            fuel.tripLPer100Km?.let { out["tripLPer100km"] = it }
        }
        return out
    }
}
