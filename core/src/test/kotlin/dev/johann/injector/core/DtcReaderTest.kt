package dev.johann.injector.core

import dev.johann.injector.core.dtc.ClearResult
import dev.johann.injector.core.dtc.Dtc
import dev.johann.injector.core.dtc.DtcReader
import dev.johann.injector.core.elm.Elm327
import dev.johann.injector.core.sim.SimulatedEcuTransport
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DtcReaderTest {
    private val supported = setOf(0x01, 0x04, 0x05, 0x0C, 0x0D)

    @Test fun `scan reads MIL, stored, pending and freeze frame`() = runTest {
        val elm = Elm327(
            replay(
                "0101" to "41 01 82 07 65 00",
                "03" to "43 04 01 03 80 00 00",
                "07" to "47 02 34 00 00 00 00",
                "020200" to "42 02 00 04 01",
                "020400" to "42 04 00 69",
                "020500" to "42 05 00 7B",
                "020C00" to "42 0C 00 1A F8",
                "020D00" to "NO DATA",
            ).also { it.open() },
        )
        val report = DtcReader(elm, supported).scan()
        assertEquals(true, report.milOn)
        assertEquals(listOf(Dtc("P0401"), Dtc("P0380")), report.stored)
        assertEquals(listOf(Dtc("P0234")), report.pending)
        val ff = report.freezeFrame!!
        assertEquals(Dtc("P0401"), ff.dtc)
        val values = ff.values.associate { it.key to it.value }
        assertEquals(setOf("load", "coolant", "rpm"), values.keys)
        assertEquals(41.18, values.getValue("load"), 0.01)
        assertEquals(83.0, values.getValue("coolant"), 1e-9)
        assertEquals(1726.0, values.getValue("rpm"), 1e-9)
    }

    @Test fun `clean ECU skips freeze frame`() = runTest {
        val elm = Elm327(replay("0101" to "41 01 00 07 65 00", "03" to "NO DATA", "07" to "NO DATA").also { it.open() })
        val report = DtcReader(elm, supported).scan()
        assertEquals(false, report.milOn)
        assertTrue(report.stored.isEmpty())
        assertNull(report.freezeFrame)
    }

    @Test fun `clear refused with engine running`() = runTest {
        val elm = Elm327(replay("04" to "7F 04 22").also { it.open() })
        assertTrue(DtcReader(elm, supported).clear() is ClearResult.Refused)
    }

    @Test fun `simulated ECU clears its codes`() = runTest {
        val clock = { testScheduler.currentTime }
        val elm = Elm327(SimulatedEcuTransport(clock).also { it.open() }, clock = clock)
        val reader = DtcReader(elm, supported)
        assertEquals(2, reader.scan().stored.size)
        assertEquals(ClearResult.Cleared, reader.clear())
        val after = reader.scan()
        assertEquals(false, after.milOn)
        assertTrue(after.stored.isEmpty() && after.pending.isEmpty())
    }
}
