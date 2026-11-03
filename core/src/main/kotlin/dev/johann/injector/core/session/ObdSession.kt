package dev.johann.injector.core.session

import dev.johann.injector.core.dtc.ClearResult
import dev.johann.injector.core.dtc.DtcReader
import dev.johann.injector.core.dtc.DtcReport
import dev.johann.injector.core.elm.Elm327
import dev.johann.injector.core.elm.ElmInitializer
import dev.johann.injector.core.elm.ElmSetup
import dev.johann.injector.core.elm.SessionRecorder
import dev.johann.injector.core.obd.Pids
import dev.johann.injector.core.obd.PollRate
import dev.johann.injector.core.poll.LivePoller
import dev.johann.injector.core.poll.PollItem
import dev.johann.injector.core.poll.PollScheduler
import dev.johann.injector.core.poll.PollStats
import dev.johann.injector.core.poll.Sample
import dev.johann.injector.core.poll.StopReason
import dev.johann.injector.core.transport.Transport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

sealed interface SessionState {
    data object Idle : SessionState
    data class Connecting(val target: String) : SessionState
    data object Initializing : SessionState
    data class Live(val setup: ElmSetup) : SessionState
    data class Ended(val reason: StopReason) : SessionState
    data class Failed(val message: String) : SessionState
}

/**
 * One connection from open to close: connect, initialize, then poll every supported PID until
 * the ECU goes quiet. Exposes state and the latest value per key for the UI.
 */
class ObdSession(
    private val transport: Transport,
    private val savedProtocol: String? = null,
    private val recorder: SessionRecorder? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ecuLostAfterMillis: Long = 30_000,
    /** Keys to poll fast on top of the defaults, e.g. boost when the VCDS model needs it. */
    private val promoteToFast: Set<String> = emptySet(),
    /** Keys not worth polling on this car (e.g. readings that never change). */
    private val skipKeys: Set<String> = emptySet(),
) {
    private val _state = MutableStateFlow<SessionState>(SessionState.Idle)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _latest = MutableStateFlow<Map<String, Sample>>(emptyMap())
    val latest: StateFlow<Map<String, Sample>> = _latest.asStateFlow()

    private val _stats = MutableStateFlow<List<PollStats>>(emptyList())
    val stats: StateFlow<List<PollStats>> = _stats.asStateFlow()

    /** Set while live; code reads share the adapter with the poll loop (one command at a time). */
    @Volatile
    private var dtcReader: DtcReader? = null

    /** Scan engine codes. Requires a live session. */
    suspend fun scanCodes(onStep: (String) -> Unit = {}): DtcReport =
        checkNotNull(dtcReader) { "Not connected" }.scan(onStep)

    suspend fun clearCodes(): ClearResult = checkNotNull(dtcReader) { "Not connected" }.clear()

    /** Runs until the ECU stops answering or the transport fails; never throws except on cancel. */
    suspend fun run(
        onSetup: suspend (ElmSetup) -> Unit = {},
        onSample: suspend (Sample) -> Unit = {},
    ): SessionState {
        val end = try {
            _state.value = SessionState.Connecting(transport.description)
            transport.open()
            _state.value = SessionState.Initializing
            val elm = Elm327(transport, recorder, clock)
            val setup = ElmInitializer(elm).initialize(savedProtocol)
            onSetup(setup)
            dtcReader = DtcReader(elm, setup.supportedPids, clock)
            _state.value = SessionState.Live(setup)

            val items = pollItemsFor(setup, promoteToFast, skipKeys)
            val poller = LivePoller(elm, PollScheduler(items), clock, ecuLostAfterMillis)
            val reason = poller.run(onStats = { _stats.value = it }) { sample ->
                _latest.update { it + (sample.key to sample) }
                onSample(sample)
            }
            SessionState.Ended(reason)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SessionState.Failed(e.message ?: e::class.simpleName ?: "error")
        } finally {
            dtcReader = null
            withContext(NonCancellable) { runCatching { transport.close() } }
        }
        _state.value = end
        return end
    }

    companion object {
        fun pollItemsFor(setup: ElmSetup, promoteToFast: Set<String> = emptySet(), skipKeys: Set<String> = emptySet()): List<PollItem> =
            Pids.all.filter { it.code in setup.supportedPids && it.key !in skipKeys }
                .map { pid ->
                    val item = PollItem.of(pid, setup.singleResponseSuffix)
                    if (pid.key in promoteToFast) PollItem(item.key, item.command, PollRate.FAST, item.parse) else item
                } + PollItem.BATTERY
    }
}
