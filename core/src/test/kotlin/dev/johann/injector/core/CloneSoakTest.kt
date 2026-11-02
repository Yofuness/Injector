package dev.johann.injector.core

import dev.johann.injector.core.session.ObdSession
import dev.johann.injector.core.session.SessionState
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Twenty virtual minutes against a misbehaving clone: the session must stay live and useful. */
class CloneSoakTest {
    @Test fun `session survives a flaky K-line clone`() = runTest {
        val clock = { testScheduler.currentTime }
        val session = ObdSession(FlakyCloneTransport(clock), clock = clock)
        val counts = mutableMapOf<String, Int>()
        val job = launch { session.run { counts.merge(it.key, 1, Int::plus) } }
        testScheduler.advanceTimeBy(20 * 60_000L)

        val state = session.state.value
        assertTrue("still live: $state", state is SessionState.Live)
        val setup = (state as SessionState.Live).setup
        assertEquals("3", setup.protocol)
        assertFalse("clone rejected the response-count suffix", setup.singleResponseSuffix)
        assertEquals(null, setup.adaptiveTiming)

        val stats = session.stats.value.associateBy { it.key }
        for (key in listOf("rpm", "load", "speed", "maf", "coolant", "battery")) {
            assertFalse("$key must not be dropped for intermittent NO DATA", stats.getValue(key).disabled)
        }
        // ~120 ms per request: 4 fast PIDs share most of 8 req/s.
        assertTrue("rpm readings: ${counts["rpm"]}", counts.getValue("rpm") > 20 * 60 * 1.2)
        assertTrue("coolant every ~5 s: ${counts["coolant"]}", counts.getValue("coolant") in 150..260)
        job.cancel()
    }
}
