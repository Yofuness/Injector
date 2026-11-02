package dev.johann.injector.core

import dev.johann.injector.core.obd.Pids
import dev.johann.injector.core.obd.SupportedPids
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PidsTest {
    private fun decode(pid: dev.johann.injector.core.obd.Pid, vararg bytes: Int) = pid.decodeOrNull(bytes)!!

    @Test fun `J1979 formulas`() {
        assertEquals(1726.0, decode(Pids.RPM, 0x1A, 0xF8), 1e-9)
        assertEquals(50.0, decode(Pids.SPEED, 0x32), 1e-9)
        assertEquals(100.0, decode(Pids.ENGINE_LOAD, 0xFF), 1e-9)
        assertEquals(-40.0, decode(Pids.COOLANT_TEMP, 0x00), 1e-9)
        assertEquals(61.75, decode(Pids.MAF, 0x18, 0x1F), 1e-9)
        assertEquals(13.5, decode(Pids.MODULE_VOLTAGE, 0x34, 0xBC), 1e-9)
        assertEquals(12.5, decode(Pids.FUEL_RATE, 0x00, 0xFA), 1e-9)
    }

    @Test fun `short payload decodes to null`() {
        assertNull(Pids.RPM.decodeOrNull(intArrayOf(0x1A)))
    }

    @Test fun `supported pid bitmap`() {
        val pids = SupportedPids.decode(0x00, intArrayOf(0xBE, 0x3F, 0xA8, 0x13))
        assertEquals(
            setOf(0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x10, 0x11, 0x13, 0x15, 0x1C, 0x1F, 0x20),
            pids,
        )
        assertEquals(setOf(0x21), SupportedPids.decode(0x20, intArrayOf(0x80, 0, 0, 0)))
    }
}
