package dev.johann.injector.core.poll

import dev.johann.injector.core.obd.PollRate

data class PollStats(
    val key: String,
    val hz: Double,
    val avgLatencyMillis: Double,
    val disabled: Boolean,
)

enum class PollOutcome { VALUE, NO_DATA, FAILED }

/**
 * Decides what to poll next. Slow items go out once their interval has passed; the rest of the
 * budget cycles round-robin through the fast (fuel-model) items. An item answering NO DATA
 * several times in a row before ever giving a value is dropped: the ECU evidently doesn't
 * support it. Once it has answered, NO DATA is clone noise and never drops it.
 */
class PollScheduler(
    items: List<PollItem>,
    private val slowIntervalMillis: Long = 5_000,
    private val maxNoDataStreak: Int = 3,
    private val statsWindowMillis: Long = 5_000,
) {
    private class State(val item: PollItem) {
        var lastPolled: Long? = null
        var noDataStreak = 0
        var everAnswered = false
        var disabled = false
        var avgLatency = 0.0
        val pollTimes = ArrayDeque<Long>()
    }

    private val states = items.map(::State)
    private val byKey = states.associateBy { it.item.key }
    private var fastCursor = 0

    fun next(now: Long): PollItem? {
        val enabled = states.filterNot { it.disabled }
        val (slow, fast) = enabled.partition { it.item.rate == PollRate.SLOW }

        slow.filter { s -> s.lastPolled.let { it == null || now - it >= slowIntervalMillis } }
            .minByOrNull { it.lastPolled ?: Long.MIN_VALUE }
            ?.let { return it.item }

        if (fast.isNotEmpty()) {
            fastCursor %= fast.size
            return fast[fastCursor++].item
        }
        return slow.minByOrNull { it.lastPolled ?: Long.MIN_VALUE }?.item
    }

    fun report(item: PollItem, outcome: PollOutcome, latencyMillis: Long, now: Long) {
        val s = byKey[item.key] ?: return
        s.lastPolled = now
        s.avgLatency = if (s.pollTimes.isEmpty() && s.avgLatency == 0.0) {
            latencyMillis.toDouble()
        } else {
            s.avgLatency * 0.8 + latencyMillis * 0.2
        }
        when (outcome) {
            PollOutcome.VALUE -> {
                s.noDataStreak = 0
                s.everAnswered = true
                s.pollTimes.addLast(now)
            }
            PollOutcome.NO_DATA -> if (++s.noDataStreak >= maxNoDataStreak && !s.everAnswered) s.disabled = true
            PollOutcome.FAILED -> Unit
        }
        while (s.pollTimes.isNotEmpty() && now - s.pollTimes.first() > statsWindowMillis) s.pollTimes.removeFirst()
    }

    /** Successful readings per second for each item over the last few seconds. */
    fun stats(now: Long): List<PollStats> = states.map { s ->
        val recent = s.pollTimes.count { now - it <= statsWindowMillis }
        PollStats(s.item.key, recent * 1000.0 / statsWindowMillis, s.avgLatency, s.disabled)
    }
}
