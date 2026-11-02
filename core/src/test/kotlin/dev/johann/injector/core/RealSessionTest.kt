package dev.johann.injector.core

import dev.johann.injector.core.elm.ElmInitializer
import dev.johann.injector.core.elm.ElmReply
import dev.johann.injector.core.elm.Elm327
import dev.johann.injector.core.elm.SessionLog
import dev.johann.injector.core.poll.LivePoller
import dev.johann.injector.core.poll.PollScheduler
import dev.johann.injector.core.poll.Sample
import dev.johann.injector.core.session.ObdSession
import dev.johann.injector.core.transport.ReplayTransport
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Replays of Johann's own BEW drives (session recorder logs, 2026-11-02). */
class RealSessionTest {
    private fun log(name: String) = SessionLog.parse(javaClass.getResource("/sessions/$name")!!.readText())

    @Test fun `clone puts BUS INIT and the answer on one line`() {
        val r = ElmReply.parse("0100", "BUS INIT: . . .4100983B8019\r\r")
        assertEquals(listOf("4100983B8019"), (r as ElmReply.Data).lines)
        assertTrue(ElmReply.parse("0100", "BUS INIT: ...ERROR\r") is ElmReply.Error)
        assertEquals(listOf("4100BE3FA813"), (ElmReply.parse("0100", "SEARCHING...4100BE3FA813\r") as ElmReply.Data).lines)
    }

    @Test fun `saved protocol connect that failed in the car now succeeds`() = runTest {
        // The car's replies up to the ECU answering on ATSP3; the rest is the first drive's.
        val failed = log("bew-saved-protocol-busint-inline.log").takeWhile { it.command != "ATSP0" }
        val transport = ReplayTransport(failed + log("bew-first-drive-autosearch.log").filter { it.command !in setOf("ATZ", "ATSP0", "0100") }).also { it.open() }
        val setup = ElmInitializer(Elm327(transport)).initialize(savedProtocol = "3")
        assertEquals("3", setup.protocol)
        assertTrue("RPM supported", 0x0C in setup.supportedPids)
        assertTrue(setup.log.any { "saved protocol 3" in it })
    }

    @Test fun `first drive replays end to end`() = runTest {
        val clock = { testScheduler.currentTime }
        // realtime: replies take their recorded time, so virtual time moves as it did in the car.
        val session = ObdSession(ReplayTransport(log("bew-first-drive-autosearch.log"), realtime = true), clock = clock)
        val samples = mutableListOf<Sample>()
        val job = launch { session.run { samples += it } }
        testScheduler.advanceTimeBy(60_000)
        job.cancel()
        assertTrue("rpm readings from the real drive: ${samples.count { it.key == "rpm" }}", samples.count { it.key == "rpm" } > 20)
        assertTrue(samples.filter { it.key == "rpm" }.all { it.value in 600.0..5_000.0 })
    }
}
