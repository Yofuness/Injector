package dev.johann.injector.core

import dev.johann.injector.core.obd.Pids
import dev.johann.injector.core.poll.PollItem
import dev.johann.injector.core.poll.PollOutcome
import dev.johann.injector.core.poll.PollScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PollSchedulerTest {
    private val rpm = PollItem.of(Pids.RPM, false)
    private val load = PollItem.of(Pids.ENGINE_LOAD, false)
    private val coolant = PollItem.of(Pids.COOLANT_TEMP, false)

    @Test fun `slow items first, then fast round robin until slow is due again`() {
        val s = PollScheduler(listOf(rpm, load, coolant), slowIntervalMillis = 5_000)
        var now = 0L
        val order = mutableListOf<String>()
        repeat(40) {
            val item = s.next(now)!!
            order += item.key
            now += 150
            s.report(item, PollOutcome.VALUE, 150, now)
        }
        assertEquals("coolant", order[0])
        assertEquals(listOf("rpm", "load", "rpm", "load"), order.subList(1, 5))
        // 40 polls x 150 ms = 6 s: coolant goes out once more after 5 s.
        assertEquals(2, order.count { it == "coolant" })
    }

    @Test fun `repeated NO DATA disables an item`() {
        val s = PollScheduler(listOf(rpm, load), maxNoDataStreak = 3)
        repeat(3) { s.report(load, PollOutcome.NO_DATA, 100, it.toLong()) }
        assertTrue((1..10).map { s.next(100)!!.key }.all { it == "rpm" })
        assertTrue(s.stats(100).first { it.key == "load" }.disabled)
    }

    @Test fun `stats report readings per second`() {
        val s = PollScheduler(listOf(rpm), statsWindowMillis = 5_000)
        for (t in 0L until 5_000L step 250) s.report(rpm, PollOutcome.VALUE, 50, t)
        assertEquals(4.0, s.stats(4_999).single().hz, 0.01)
    }

    @Test fun `NO DATA streak after real answers is noise, not unsupported`() {
        val s = PollScheduler(listOf(rpm), maxNoDataStreak = 3)
        s.report(rpm, PollOutcome.VALUE, 100, 0)
        repeat(10) { s.report(rpm, PollOutcome.NO_DATA, 100, it + 1L) }
        assertTrue(!s.stats(20).single().disabled)
    }

    @Test fun `boost is a fast reading and skipped keys are not polled`() {
        val setup = dev.johann.injector.core.elm.ElmSetup("ELM327 v1.5", "3", null, setOf(0x0B, 0x0C, 0x11), true, 2, emptyList())
        val items = dev.johann.injector.core.session.ObdSession.pollItemsFor(setup, skipKeys = setOf("throttle"))
        assertEquals(listOf("map", "rpm", "battery"), items.map { it.key })
        assertEquals(dev.johann.injector.core.obd.PollRate.FAST, items.first { it.key == "map" }.rate)
    }
}
