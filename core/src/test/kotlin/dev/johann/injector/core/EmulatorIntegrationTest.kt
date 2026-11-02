package dev.johann.injector.core

import dev.johann.injector.core.session.ObdSession
import dev.johann.injector.core.session.SessionState
import dev.johann.injector.core.transport.TcpTransport
import dev.johann.injector.core.dtc.ClearResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Full session against a running ELM327-emulator. Skipped unless `-Delm.emulator=host:port`
 * is passed (see tools/emulator.sh).
 */
class EmulatorIntegrationTest {
    private val target = System.getProperty("elm.emulator").orEmpty()

    @Test fun `connects, initializes and streams live values`() = runBlocking {
        assumeTrue("set -Delm.emulator=host:port to run", target.isNotEmpty())
        val (host, port) = target.split(":").let { it[0] to it[1].toInt() }
        val session = ObdSession(TcpTransport(host, port))
        withTimeoutOrNull(8_000) { session.run() }

        val state = session.state.value
        assertTrue("expected live session, got $state", state is SessionState.Live)
        val latest = session.latest.value
        for (key in listOf("rpm", "speed", "load", "maf", "coolant", "battery")) {
            assertTrue("no $key reading in ${latest.keys}", key in latest)
        }
        val fastHz = session.stats.value.filter { it.key in setOf("rpm", "speed", "load", "maf") }.sumOf { it.hz }
        println("Setup: ${(state as SessionState.Live).setup}")
        println("Stats: ${session.stats.value}")
        assertTrue("fast PIDs should be polled, got $fastHz Hz", fastHz > 0)
        assertEquals(false, session.stats.value.first { it.key == "rpm" }.disabled)
    }

    /** Needs the Jetta setup (`JETTA=1 tools/emulator.sh`), which stores P0401, P0380 and pending P0234. */
    @Test fun `scans and clears codes`() = runBlocking {
        assumeTrue("set -Delm.emulator=host:port to run", target.isNotEmpty())
        val (host, port) = target.split(":").let { it[0] to it[1].toInt() }
        val session = ObdSession(TcpTransport(host, port))
        val job = launch { session.run() }
        withTimeout(15_000) { session.state.first { it is SessionState.Live } }

        val before = session.scanCodes()
        assumeTrue("emulator has no stored codes; start it with JETTA=1", before.stored.isNotEmpty())
        assertEquals(listOf("P0401", "P0380"), before.stored.map { it.code })
        assertEquals(listOf("P0234"), before.pending.map { it.code })
        assertEquals(true, before.milOn)

        assertEquals(ClearResult.Cleared, session.clearCodes())
        val after = session.scanCodes()
        assertTrue(after.stored.isEmpty())
        assertEquals(false, after.milOn)
        job.cancel()
    }
}
