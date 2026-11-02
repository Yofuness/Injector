package dev.johann.injector.core

import dev.johann.injector.core.elm.Exchange
import dev.johann.injector.core.elm.SessionLog
import org.junit.Assert.assertEquals
import org.junit.Test

class SessionLogTest {
    @Test fun `round trips control characters`() {
        val ex = Exchange(1234, "0100", "SEARCHING...\r41 00 BE\t3F\\A8\r\r", 87)
        val text = SessionLog.HEADER + "\n" + SessionLog.format(ex) + "\n"
        assertEquals(listOf(ex), SessionLog.parse(text))
    }
}
