package dev.johann.injector.codes

import dev.johann.injector.core.dtc.ClearResult
import dev.johann.injector.core.dtc.DtcReport
import dev.johann.injector.core.session.ObdSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface CodesState {
    data object Idle : CodesState
    data class Working(val step: String) : CodesState

    /** @param message one-off note shown above the result, e.g. why a clear was refused. */
    data class Result(val report: DtcReport, val message: String? = null) : CodesState
    data class Error(val message: String) : CodesState
}

/** Scan/clear flow for the Codes tab. Lives in [dev.johann.injector.AppContainer] so it survives tab switches. */
class CodesController(
    private val liveSession: suspend () -> ObdSession,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<CodesState>(CodesState.Idle)
    val state: StateFlow<CodesState> = _state.asStateFlow()
    private var job: Job? = null

    fun scan() = launchExclusive { scanNow() }

    fun clear() = launchExclusive {
        val previous = (_state.value as? CodesState.Result)?.report
        _state.value = CodesState.Working("Clearing codes")
        when (val result = liveSession().clearCodes()) {
            ClearResult.Cleared -> scanNow(message = "Codes cleared")
            is ClearResult.Refused -> _state.value =
                previous?.let { CodesState.Result(it, result.reason) } ?: CodesState.Error(result.reason)
        }
    }

    private suspend fun scanNow(message: String? = null) {
        _state.value = CodesState.Working("Connecting")
        val session = liveSession()
        val report = session.scanCodes { _state.value = CodesState.Working(it) }
        _state.value = CodesState.Result(report, message)
    }

    private fun launchExclusive(block: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = CodesState.Error(e.message ?: "Scan failed")
            }
        }
    }
}
