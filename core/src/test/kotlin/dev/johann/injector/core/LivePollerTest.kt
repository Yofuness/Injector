package dev.johann.injector.core

import dev.johann.injector.core.elm.Elm327
import dev.johann.injector.core.obd.Pids
import dev.johann.injector.core.poll.LivePoller
import dev.johann.injector.core.poll.PollItem
import dev.johann.injector.core.poll.PollScheduler
import dev.johann.injector.core.poll.Sample
import dev.johann.injector.core.poll.StopReason
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePollerTest {
    @Test fun `stops with ECU_LOST once the bus goes quiet`() = runTest {
        val transport = replay(
            "010C" to "410C1AF8",
            "010C" to "410C1B00",
            // Engine off: the adapter keeps answering but the ECU is gone.
            "010C" to "BUS INIT: ...ERROR",
            "ATRV" to "12.4V",
        ).also { it.open() }
        val clock = { testScheduler.currentTime }
        val items = listOf(PollItem.of(Pids.RPM, false), PollItem.BATTERY)
        val samples = mutableListOf<Sample>()
        val reason = LivePoller(Elm327(transport, clock = clock), PollScheduler(items), clock, ecuLostAfterMillis = 30_000)
            .run { samples += it }
        assertEquals(StopReason.ECU_LOST, reason)
        assertEquals(listOf(1726.0, 1728.0), samples.filter { it.key == "rpm" }.map { it.value })
        assertTrue("battery keeps reading while ECU is gone", samples.count { it.key == "battery" } > 1)
        assertTrue(testScheduler.currentTime >= 30_000)
    }

    @Test fun `unsupported pids drop out`() = runTest {
        val transport = replay("015E" to "NO DATA").also { it.open() }
        val clock = { testScheduler.currentTime }
        val reason = LivePoller(Elm327(transport, clock = clock), PollScheduler(listOf(PollItem.of(Pids.FUEL_RATE, false))), clock)
            .run { }
        assertEquals(StopReason.NOTHING_TO_POLL, reason)
    }
}
