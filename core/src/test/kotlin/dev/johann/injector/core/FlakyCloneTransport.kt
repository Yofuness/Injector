package dev.johann.injector.core

import dev.johann.injector.core.sim.SimulatedEcuTransport
import dev.johann.injector.core.transport.Transport
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * A cheap K-line clone on top of the simulated TDI: rejects some AT commands, takes a few
 * seconds for the first bus init, and now and then answers STOPPED, NO DATA or nothing at all.
 */
class FlakyCloneTransport(
    clock: () -> Long,
    private val random: Random = Random(1234),
    private val stoppedRate: Double = 0.03,
    private val noDataRate: Double = 0.05,
    private val silentRate: Double = 0.01,
) : Transport {
    private val inner = SimulatedEcuTransport(clock, latencyMillis = 120)
    private val pending = ArrayDeque<String>()
    private var busInitDone = false
    private var swallowNextRead = false

    override val description = "Flaky clone"
    override suspend fun open() = inner.open()
    override suspend fun close() = inner.close()

    override suspend fun write(data: ByteArray) {
        val cmd = data.toString(Charsets.US_ASCII).trim().uppercase()
        when {
            cmd in UNSUPPORTED -> pending.addLast("?\r\r>")
            cmd.startsWith("01") && !busInitDone -> {
                busInitDone = true
                delay(3_500) // 5-baud init on K-line
                inner.write(data)
                pending.addLast("SEARCHING...\rBUS INIT: ...OK\r" + readInner())
            }
            cmd.startsWith("01") && random.nextDouble() < silentRate -> swallowNextRead = true
            cmd.startsWith("01") && random.nextDouble() < stoppedRate -> pending.addLast("STOPPED\r\r>")
            cmd.startsWith("01") && random.nextDouble() < noDataRate -> pending.addLast("NO DATA\r\r>")
            else -> {
                inner.write(data)
                pending.addLast(readInner())
            }
        }
    }

    private suspend fun readInner(): String = inner.read(5_000)!!.toString(Charsets.US_ASCII)

    override suspend fun read(timeoutMillis: Long): ByteArray? {
        if (swallowNextRead) {
            swallowNextRead = false
            delay(timeoutMillis)
            return null
        }
        val next = pending.removeFirstOrNull() ?: run { delay(timeoutMillis); return null }
        return next.toByteArray(Charsets.US_ASCII)
    }

    private companion object {
        val UNSUPPORTED = setOf("ATAT2", "ATAT1", "ATS0", "01001")
    }
}
