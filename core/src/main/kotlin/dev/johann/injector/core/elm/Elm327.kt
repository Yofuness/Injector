package dev.johann.injector.core.elm

import dev.johann.injector.core.transport.Transport
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Command/response channel to an ELM327. One command in flight at a time; each [send] writes the
 * command and collects bytes until the `>` prompt.
 */
class Elm327(
    private val transport: Transport,
    private val recorder: SessionRecorder? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    /** Set after a timeout: the late remainder of that response must be drained before reuse. */
    private var dirty = false

    suspend fun send(command: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS): ElmReply =
        mutex.withLock {
            if (dirty) drain()
            val start = clock()
            transport.write("$command\r".toByteArray(Charsets.US_ASCII))
            val (raw, complete) = readUntilPrompt(timeoutMillis)
            recorder?.record(Exchange(start, command, raw, clock() - start))
            if (complete) {
                ElmReply.parse(command, raw)
            } else {
                dirty = true
                ElmReply.Timeout(raw)
            }
        }

    private suspend fun readUntilPrompt(timeoutMillis: Long): Pair<String, Boolean> {
        val buffer = StringBuilder()
        val deadline = clock() + timeoutMillis
        while (true) {
            val remaining = deadline - clock()
            if (remaining <= 0) return buffer.toString() to false
            val chunk = transport.read(remaining) ?: continue
            buffer.append(chunk.toString(Charsets.US_ASCII))
            val prompt = buffer.indexOf(">")
            if (prompt >= 0) return buffer.substring(0, prompt) to true
        }
    }

    /**
     * Discard the late tail of a timed-out response. Writing to wake the adapter is avoided on
     * purpose: a bare CR makes the ELM repeat its last command. If it's still busy, the next
     * command interrupts it and comes back as [ElmReply.Stopped], which callers retry.
     */
    private suspend fun drain() {
        val deadline = clock() + DRAIN_TIMEOUT_MILLIS
        while (clock() < deadline) {
            val chunk = transport.read(DRAIN_QUIET_MILLIS) ?: break
            if (chunk.toString(Charsets.US_ASCII).contains('>')) break
        }
        dirty = false
    }

    companion object {
        const val DEFAULT_TIMEOUT_MILLIS = 2_000L
        private const val DRAIN_TIMEOUT_MILLIS = 3_000L
        private const val DRAIN_QUIET_MILLIS = 300L
    }
}
