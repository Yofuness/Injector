package dev.johann.injector

import dev.johann.injector.connection.BluetoothLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothLinkTest {
    /** Johann's clone as Android reported it on 2026-11-02 (dumpsys bluetooth_manager). */
    private val clone = BluetoothLink.describe(
        name = "OBDII", address = "01:23:45:67:89:BA", deviceType = 1, classOfDevice = 0x1F00,
        method = "secure SPP", channel = 2, maxTxBytes = 990, maxRxBytes = 990,
        services = listOf("00001101-0000-1000-8000-00805f9b34fb"), atMillis = 0,
    )

    @Test fun `describes a classic SPP clone`() {
        val rows = clone.rows.toMap()
        assertEquals("Classic Bluetooth (BR/EDR)", rows["Radio"])
        assertEquals("Serial Port Profile (SPP) over RFCOMM", rows["Profile"])
        assertEquals("2", rows["RFCOMM channel"])
        assertEquals("Uncategorised (factory default) (0x001F00)", rows["Device class"])
        assertEquals("Serial Port (1101)", rows["Services"])
        assertTrue(rows.getValue("Address").contains("placeholder"))
    }

    @Test fun `round trips through settings`() {
        assertEquals(clone, BluetoothLink.parse(clone.serialize()))
    }
}
