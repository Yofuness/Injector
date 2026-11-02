package dev.johann.injector.connection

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

    fun connect()
    fun disconnect()

    companion object {
        const val HISTORY_MILLIS = 60_000L
    }
}
