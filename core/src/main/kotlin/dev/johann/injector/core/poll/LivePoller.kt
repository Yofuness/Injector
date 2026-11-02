package dev.johann.injector.core.poll

import dev.johann.injector.core.elm.Elm327
import dev.johann.injector.core.elm.ElmReply
import kotlinx.coroutines.delay

/** A decoded reading as it came off the bus. */
data class Sample(val key: String, val value: Double, val atMillis: Long)

enum class StopReason {
    /** No successful ECU reply for [LivePoller.ecuLostAfterMillis]: engine off or adapter unplugged. */
    ECU_LOST,

    /** Every item was dropped as unsupported. */
    NOTHING_TO_POLL,
}

/** Runs the poll loop until the ECU goes quiet. Transport failures propagate as exceptions. */
class LivePoller(
    private val elm: Elm327,
    private val scheduler: PollScheduler,
    private val clock: () -> Long = System::currentTimeMillis,
    val ecuLostAfterMillis: Long = 30_000,
    private val requestTimeoutMillis: Long = 1_500,
) {
    suspend fun run(onStats: (List<PollStats>) -> Unit = {}, onSample: suspend (Sample) -> Unit): StopReason {
        var lastEcuReply = clock()
        var failStreak = 0
        var lastStats = 0L
        while (true) {
            val item = scheduler.next(clock()) ?: return StopReason.NOTHING_TO_POLL
            val start = clock()
            val reply = elm.send(item.command, requestTimeoutMillis)
            val now = clock()
            val value = (reply as? ElmReply.Data)?.let(item.parse)
            val outcome = when {
                value != null -> PollOutcome.VALUE
                reply is ElmReply.NoData -> PollOutcome.NO_DATA
                else -> PollOutcome.FAILED
            }
            scheduler.report(item, outcome, now - start, now)

            // ATRV is answered by the adapter itself, so it doesn't prove the ECU is still there.
            val fromEcu = item.key != PollItem.BATTERY.key
            if (value != null) {
                onSample(Sample(item.key, value, now))
                if (fromEcu) lastEcuReply = now
                failStreak = 0
            } else if (fromEcu && outcome == PollOutcome.FAILED) {
                // Bus errors while the ECU powers down: back off instead of hammering the adapter.
                if (++failStreak >= 3) delay(500)
            }
            if (now - lastEcuReply > ecuLostAfterMillis) return StopReason.ECU_LOST
            if (now - lastStats >= 1_000) {
                onStats(scheduler.stats(now))
                lastStats = now
            }
        }
    }
}
