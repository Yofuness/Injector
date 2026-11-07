package dev.johann.injector.core

import dev.johann.injector.core.fuel.DistanceCalibration
import dev.johann.injector.core.fuel.DistanceFactors
import dev.johann.injector.core.fuel.DriveSummary
import dev.johann.injector.core.fuel.FillUp
import dev.johann.injector.core.fuel.GpsDistance
import dev.johann.injector.core.fuel.TankLearning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TankLearningTest {
    private val day = 86_400_000L

    /** Drives during [fromDay, toDay) totalling [km], shown at [lPer100] with [correction] in force. */
    private fun drives(fromDay: Int, toDay: Int, km: Double, lPer100: Double, correction: Double = 1.0, gpsFactor: Double? = null) =
        (fromDay until toDay).map { d ->
            val k = km / (toDay - fromDay)
            DriveSummary(d * day + 1000, k * lPer100 / 100, k, correction, gpsFactor?.let { k * it })
        }

    @Test fun `first full fill-up only starts a tank`() {
        val fills = listOf(FillUp(1, 0, 40.0, 0.0))
        assertEquals(emptyList<Any>(), TankLearning.tanks(fills, emptyList()))
        assertEquals(0L, TankLearning.currentTankStart(fills))
    }

    @Test fun `first usable tank sets the correction directly`() {
        // App estimated 5.0 L/100km; real was 45 L over 800 km = 5.625.
        val fills = listOf(FillUp(1, 0, 50.0, 0.0), FillUp(2, 10 * day, 45.0, 800.0))
        val tanks = TankLearning.tanks(fills, drives(0, 10, 600.0, 5.0))
        assertEquals(1, tanks.size)
        assertEquals(5.625, tanks[0].actualLPer100Km!!, 1e-9)
        assertEquals(-0.111, tanks[0].estimateError!!, 0.001)
        assertEquals(1.125, TankLearning.correction(tanks)!!, 1e-9)
    }

    @Test fun `rates not litres - missed drives do not matter`() {
        // App only saw 100 of 800 km, but its rate is still comparable.
        val tanks = TankLearning.tanks(listOf(FillUp(1, 0, 50.0, 0.0), FillUp(2, 10 * day, 45.0, 800.0)), drives(0, 2, 100.0, 5.0))
        assertEquals(1.125, TankLearning.correction(tanks)!!, 1e-9)
    }

    @Test fun `later tanks weigh recent ones most and use the raw estimate`() {
        val fills = listOf(
            FillUp(1, 0, 50.0, 0.0),
            FillUp(2, 10 * day, 50.0, 1000.0), // actual 5.0
            FillUp(3, 20 * day, 60.0, 1000.0), // actual 6.0 (winter)
        )
        // Tank 1 raw estimate 5.0 → ratio 1.0. Tank 2 shown 6.0 with correction 1.2 → raw 5.0 → ratio 1.2.
        val drives = drives(0, 10, 500.0, 5.0) + drives(10, 20, 500.0, 6.0, correction = 1.2)
        val c = TankLearning.correction(TankLearning.tanks(fills, drives))!!
        assertEquals((1.0 * 0.6 + 1.2 * 1.0) / 1.6, c, 1e-9)
    }

    @Test fun `partial fill rolls into the next full tank`() {
        val fills = listOf(
            FillUp(1, 0, 50.0, 0.0),
            FillUp(2, 5 * day, 20.0, 400.0, full = false, totalPrice = 36.0),
            FillUp(3, 10 * day, 30.0, 600.0, totalPrice = 54.0),
        )
        val tank = TankLearning.tanks(fills, emptyList()).single()
        assertEquals(50.0, tank.liters, 0.0)
        assertEquals(1000.0, tank.tripKm, 0.0)
        assertEquals(90.0, tank.totalPrice!!, 0.0)
        assertNull("no logged driving", TankLearning.correction(listOf(tank)))
    }

    @Test fun `implausible tank is ignored`() {
        // Forgot to log a fill-up: 20 L over 1000 km vs estimate 5.0 → ratio 0.4.
        val tanks = TankLearning.tanks(listOf(FillUp(1, 0, 50.0, 0.0), FillUp(2, 10 * day, 20.0, 1000.0)), drives(0, 10, 500.0, 5.0))
        assertNull(TankLearning.correction(tanks))
    }

    @Test fun `past drives get their own tank's correction`() {
        val fills = listOf(
            FillUp(1, 0, 50.0, 0.0),
            FillUp(2, 10 * day, 50.0, 1000.0), // actual 5.0 vs estimate 5.0 → 1.0
            FillUp(3, 20 * day, 60.0, 1000.0), // actual 6.0 (winter) → 1.2
            FillUp(4, 30 * day, 20.0, 1000.0), // forgot a fill-up → implausible
            FillUp(5, 40 * day, 50.0, 1000.0), // only 10 km logged → unusable
        )
        val ds = drives(0, 10, 500.0, 5.0) + drives(10, 20, 500.0, 5.0) + drives(20, 30, 500.0, 5.0) + drives(30, 31, 10.0, 5.0)
        val periods = TankLearning.tankCorrections(TankLearning.tanks(fills, ds))
        assertEquals(listOf(0L, 10 * day, 20 * day, 30 * day), periods.map { it.startMillis })
        assertEquals(1.0, periods[0].correction!!, 1e-9)
        assertEquals(1.2, periods[1].correction!!, 1e-9)
        // Unusable tanks fall back to the rolling correction of the tanks before them.
        assertEquals((1.0 * 0.6 + 1.2) / 1.6, periods[2].correction!!, 1e-9)
        assertEquals((1.0 * 0.6 + 1.2) / 1.6, periods[3].correction!!, 1e-9)
    }

    @Test fun `unusable first tank has no correction`() {
        val tanks = TankLearning.tanks(listOf(FillUp(1, 0, 50.0, 0.0), FillUp(2, 10 * day, 50.0, 1000.0)), drives(0, 1, 10.0, 5.0))
        assertNull(TankLearning.tankCorrections(tanks).single().correction)
    }

    @Test fun `distance factors from GPS`() {
        // Speedo reads 4 % high vs GPS; odometer 2 % high; logging covered the whole tank.
        val fills = listOf(FillUp(1, 0, 50.0, 0.0), FillUp(2, 10 * day, 50.0, 1000.0 * 1.02))
        val ds = drives(0, 10, 1040.0, 5.0, gpsFactor = 1 / 1.04)
        val tanks = TankLearning.tanks(fills, ds)
        val f = DistanceCalibration.factors(tanks, ds)
        assertEquals(1 / 1.04, f.speedPid, 1e-9)
        assertEquals(1000.0 / 1020.0, f.odometer, 1e-9)

        // True 1000 km, 50 L, and the model got the litres exactly right: once both distance
        // errors are known the fuel correction comes out at 1.0.
        val exact = TankLearning.tanks(
            listOf(FillUp(1, 0, 50.0, 0.0), FillUp(2, 10 * day, 50.0, 1020.0)),
            drives(0, 10, 1040.0, 50.0 / 1040 * 100),
        )
        assertEquals(1.0, TankLearning.correction(exact, DistanceFactors(1 / 1.04, 1000.0 / 1020.0))!!, 1e-6)
    }

    @Test fun `no GPS keeps factors at 1`() {
        assertEquals(DistanceFactors(), DistanceCalibration.factors(emptyList(), drives(0, 3, 300.0, 5.0)))
    }

    @Test fun `gps distance ignores jitter and glitches`() {
        val g = GpsDistance()
        val lat0 = 52.0
        val metersPerDegLat = 111_195.0
        // Parked: 60 fixes jittering ±3 m.
        repeat(60) { i -> g.onFix(lat0 + (if (i % 2 == 0) 3 else -3) / metersPerDegLat, 5.0, 5.0, i * 1000L) }
        assertEquals(0.0, g.km, 0.0)
        // Drive north 1 km at ~72 km/h (20 m/s), one glitch fix 5 km away, one inaccurate fix.
        for (i in 1..50) {
            g.onFix(lat0 + i * 20 / metersPerDegLat, 5.0, 5.0, 60_000L + i * 1000)
            if (i == 20) g.onFix(lat0 + 0.05, 5.0, 5.0, 60_000L + i * 1000 + 500)
            if (i == 30) g.onFix(lat0, 5.3, 80.0, 60_000L + i * 1000 + 500)
        }
        assertEquals(1.0, g.km, 0.01)
    }
}
