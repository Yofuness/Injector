package dev.johann.injector.connection

import dev.johann.injector.core.fuel.FuelSnapshot
import dev.johann.injector.core.poll.PollStats
import dev.johann.injector.core.poll.Sample
import dev.johann.injector.core.session.SessionState
import kotlinx.coroutines.flow.StateFlow

/** What the UI reads. [ConnectionManager] is the real one; previews and screenshot tests fake it. */
interface LiveDataSource {
    val state: StateFlow<SessionState>
    val latest: StateFlow<Map<String, Sample>>

    /** The last [HISTORY_MILLIS] of samples per key, for mini graphs. */
    val history: StateFlow<Map<String, List<Sample>>>
    val stats: StateFlow<List<PollStats>>

    /** Fuel figures for the current drive; null until the first estimate. */
    val fuel: StateFlow<FuelSnapshot?>

    fun connect()
    fun disconnect()

    companion object {
        const val HISTORY_MILLIS = 60_000L

        /** History key of the displayed fuel rate (L/h). Also its key in the samples table. */
        const val FUEL_RATE_KEY = "est_lh"

        /** Boost in psi gauge, derived from MAP (and air flow above the PID 0B cap). */
        const val BOOST_KEY = "boost"

        /** 1 while the boost value is estimated from air flow, 0 while measured. */
        const val BOOST_ESTIMATED_KEY = "boost_est"
    }
}
