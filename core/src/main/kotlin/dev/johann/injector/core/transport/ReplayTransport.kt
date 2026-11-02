package dev.johann.injector.core.transport

import dev.johann.injector.core.elm.Exchange
import kotlinx.coroutines.delay

/**
 * Plays back a recorded session: each command written is answered with the response recorded
 * for it. Lookups move forward through the log so repeated commands (010C, 010C, ...) replay
 * their changing values in order; once a command runs out, its last response repeats.
 * Commands that never appear in the log answer `?`, like a clone that doesn't know them.
 */
class ReplayTransport(
    private val exchanges: List<Exchange>,
    private val realtime: Boolean = false,
) : Transport {
    private val cursors = mutableMapOf<String, Int>()
    private val pending = ArrayDeque<ByteArray>()
    private var pendingDelayMillis = 0L
    private var open = false

    override val description = "Replay (${exchanges.size} exchanges)"

    override suspend fun open() {
        open = true
    }

    override suspend fun write(data: ByteArray) {
        if (!open) throw TransportClosedException("$description: not open")
        val text = data.toString(Charsets.US_ASCII)
        for (command in text.split('\r').map(::normalize).filter { it.isNotEmpty() }) {
            val exchange = lookup(command)
            val response = exchange?.response ?: "?\r\r"
            pending.addLast("$response>".toByteArray(Charsets.US_ASCII))
            pendingDelayMillis = if (realtime) exchange?.latencyMillis ?: 0 else 0
        }
    }

    private fun lookup(command: String): Exchange? {
        val start = cursors[command] ?: 0
        for (i in start until exchanges.size) {
            if (normalize(exchanges[i].command) == command) {
                cursors[command] = i + 1
                return exchanges[i]
            }
        }
        return exchanges.lastOrNull { normalize(it.command) == command }
    }

    override suspend fun read(timeoutMillis: Long): ByteArray? {
        if (!open) throw TransportClosedException("$description: closed")
        val next = pending.removeFirstOrNull()
        if (next == null) {
            delay(timeoutMillis)
            return null
        }
        if (pendingDelayMillis > 0) delay(minOf(pendingDelayMillis, timeoutMillis))
        return next
    }

    override suspend fun close() {
        open = false
    }

    private fun normalize(command: String) = command.replace(" ", "").uppercase()
}
