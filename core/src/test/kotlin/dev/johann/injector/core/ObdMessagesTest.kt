package dev.johann.injector.core

import dev.johann.injector.core.obd.ObdMessages
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ObdMessagesTest {
    @Test fun `single frame with and without spaces`() {
        val msgs = ObdMessages.parse(listOf("41 0C 1A F8", "410D32"))
        assertArrayEquals(intArrayOf(0x41, 0x0C, 0x1A, 0xF8), msgs[0])
        assertArrayEquals(intArrayOf(0x41, 0x0D, 0x32), msgs[1])
    }

    @Test fun `CAN multi-frame is joined and trimmed to its length`() {
        val msgs = ObdMessages.parse(listOf("014", "0: 490201575030", "1: 5A5A5A39395A54", "2: 53333930303030"))
        assertEquals(1, msgs.size)
        assertEquals(0x14, msgs[0].size)
        val vin = msgs[0].drop(3).map { it.toChar() }.joinToString("")
        assertEquals("WP0ZZZ99ZTS390000", vin)
    }

    @Test fun `mode01Data picks the matching pid and skips junk lines`() {
        val msgs = ObdMessages.parse(listOf("garbage", "410D32", "410C1AF8"))
        assertArrayEquals(intArrayOf(0x1A, 0xF8), ObdMessages.mode01Data(msgs, 0x0C))
        assertNull(ObdMessages.mode01Data(msgs, 0x10))
    }
}
