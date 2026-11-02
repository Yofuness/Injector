package dev.johann.injector.core

import dev.johann.injector.core.dtc.Dtc
import dev.johann.injector.core.dtc.DtcDescriptions
import dev.johann.injector.core.dtc.DtcParser
import dev.johann.injector.core.obd.ObdMessages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DtcTest {
    private fun parse(vararg lines: String, sid: Int = 0x43) = DtcParser.parse(ObdMessages.parse(lines.toList()), sid).map { it.code }

    @Test fun `decodes all four systems`() {
        assertEquals("P0401", Dtc.decode(0x04, 0x01).code)
        assertEquals("C0123", Dtc.decode(0x41, 0x23).code)
        assertEquals("B1234", Dtc.decode(0x92, 0x34).code)
        assertEquals("U0100", Dtc.decode(0xC1, 0x00).code)
        assertEquals("P2A00", Dtc.decode(0x2A, 0x00).code)
    }

    @Test fun `K-line reply with padding, codes spread over lines`() {
        assertEquals(
            listOf("P0401", "P0380", "P0102", "P1556"),
            parse("43 04 01 03 80 01 02", "43 15 56 00 00 00 00"),
        )
    }

    @Test fun `CAN reply with count byte`() {
        assertEquals(listOf("P0401", "P0380"), parse("43 02 04 01 03 80"))
        assertEquals(emptyList<String>(), parse("4300"))
    }

    @Test fun `CAN reply without count byte (ELM327-emulator style)`() {
        assertEquals(listOf("P0401", "P0380"), parse("4304010380"))
    }

    @Test fun `pending codes use SID 47`() {
        assertEquals(listOf("P0234"), parse("47 02 34 00 00 00 00", sid = 0x47))
        assertEquals(emptyList<String>(), parse("47 02 34 00 00 00 00", sid = 0x43))
    }

    @Test fun `descriptions and fallbacks`() {
        assertEquals("EGR flow too low", DtcDescriptions.describe(Dtc("P0401")))
        assertTrue("VW" in DtcDescriptions.describe(Dtc("P1403")))
        assertEquals("Auxiliary emissions controls", DtcDescriptions.describe(Dtc("P0499")))
        assertEquals("Network code", DtcDescriptions.describe(Dtc("U0100")))
    }
}
