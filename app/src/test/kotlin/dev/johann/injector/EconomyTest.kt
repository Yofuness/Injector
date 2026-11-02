package dev.johann.injector

import dev.johann.injector.data.EconomyUnit
import dev.johann.injector.ui.Economy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EconomyTest {
    @Test fun `mpg conversions`() {
        // Reference values: 235.215 / (L/100km) for US, 282.481 for UK.
        assertEquals(42.0, Economy.economy(5.6, EconomyUnit.MPG_US)!!, 0.01)
        assertEquals(50.44, Economy.economy(5.6, EconomyUnit.MPG_UK)!!, 0.01)
        assertEquals(5.6, Economy.economy(5.6, EconomyUnit.L_PER_100KM)!!, 0.0)
        assertNull("fuel cut is infinite mpg", Economy.economy(0.0, EconomyUnit.MPG_US))
    }

    @Test fun `rate in gallons`() {
        assertEquals(1.0, Economy.rate(3.785411784, EconomyUnit.MPG_US), 1e-9)
    }
}
