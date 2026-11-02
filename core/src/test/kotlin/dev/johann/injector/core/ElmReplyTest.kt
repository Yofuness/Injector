package dev.johann.injector.core

import dev.johann.injector.core.elm.ElmReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ElmReplyTest {
    @Test fun `strips echo and searching`() {
        val r = ElmReply.parse("0100", "0100\rSEARCHING...\r41 00 BE 3F A8 13\r\r")
        assertEquals(listOf("41 00 BE 3F A8 13"), (r as ElmReply.Data).lines)
    }

    @Test fun `bus init ok is chatter but bus init error is an error`() {
        assertTrue(ElmReply.parse("0100", "BUS INIT: ...OK\r4100BE3FA813\r") is ElmReply.Data)
        val err = ElmReply.parse("0100", "BUS INIT: ...ERROR\r")
        assertEquals("BUS INIT: ...ERROR", (err as ElmReply.Error).message)
    }

    @Test fun `classifies clone failure replies`() {
        assertTrue(ElmReply.parse("ATAT2", "?\r") is ElmReply.Unsupported)
        assertTrue(ElmReply.parse("015E", "NO DATA\r") is ElmReply.NoData)
        assertTrue(ElmReply.parse("010C", "STOPPED\r") is ElmReply.Stopped)
        assertTrue(ElmReply.parse("0100", "SEARCHING...\rUNABLE TO CONNECT\r") is ElmReply.Error)
        assertTrue(ElmReply.parse("010C", "CAN ERROR\r") is ElmReply.Error)
    }

    @Test fun `ignores NUL bytes some clones send`() {
        val r = ElmReply.parse("ATRV", "\u000012.6V\r")
        assertEquals(listOf("12.6V"), (r as ElmReply.Data).lines)
    }
}
