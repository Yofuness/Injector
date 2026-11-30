package dev.johann.injector.core

import dev.johann.injector.core.fuel.SpeedCalibration
import dev.johann.injector.core.fuel.SpeedCalibrations
import dev.johann.injector.core.fuel.SpeedCalibrator
import dev.johann.injector.core.fuel.SpeedCalibrator.Companion.GPS_SPEED_ACCURACY_KEY
import dev.johann.injector.core.fuel.SpeedCalibrator.Companion.GPS_SPEED_KEY
import dev.johann.injector.core.poll.Sample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.random.Random

class SpeedCalibrationTest {
    /**
     * [seconds] of driving at [trueKmh]; the PID reads [pidError] high in whole km/h every ~2.5 s
     * (Johann's K-line), GPS at 1 Hz with a little noise.
     */
    private fun drive(
        c: SpeedCalibrator,
        seconds: Int,
        pidError: Double = 1.02,
        accuracyKmh: Double = 0.5,
        startMillis: Long = 0,
        trueKmh: (Double) -> Double,
    ) {
        val rnd = Random(7)
        var nextPid = startMillis
        for (ms in startMillis until startMillis + seconds * 1000L step 100) {
            val t = (ms - startMillis) / 1000.0
            if (ms % 1000 == 0L) {
                c.onSample(Sample(GPS_SPEED_ACCURACY_KEY, accuracyKmh, ms))
                c.onSample(Sample(GPS_SPEED_KEY, trueKmh(t) + rnd.nextDouble(-0.3, 0.3), ms))
            }
            if (ms >= nextPid) {
                c.onSample(Sample("speed", (trueKmh(t) * pidError).roundToLong().toDouble(), ms))
                nextPid = ms + 2_000 + rnd.nextLong(0, 1_500)
            }
        }
    }

    @Test fun `steady highway finds the PID error`() {
        val c = SpeedCalibrator()
        // Cruise control drifting slowly between ~100 and ~120: whole-km/h steps average out.
        drive(c, 900) { t -> 110 + 10 * sin(t / 120) }
        val r = c.result(1L)
        assertNotNull("10 minutes of highway is enough", r)
        assertEquals(1 / 1.02, r!!.factor, 0.003)
    }

    @Test fun `town driving, acceleration and poor GPS never count`() {
        val town = SpeedCalibrator().also { c -> drive(c, 900) { 50.0 } }
        assertEquals(0.0, town.seconds, 0.0)

        // 70 ↔ 130 every 20 s: never steady for 5 s.
        val surging = SpeedCalibrator().also { c -> drive(c, 900) { t -> 100 + 30 * sin(t / 3) } }
        assertEquals(0.0, surging.seconds, 0.0)

        val blurry = SpeedCalibrator().also { c -> drive(c, 900, accuracyKmh = 5.0) { 110.0 } }
        assertEquals(0.0, blurry.seconds, 0.0)
        assertNull(blurry.result(1L))
    }

    @Test fun `not enough steady driving yet gives progress, not a result`() {
        val c = SpeedCalibrator()
        drive(c, 120) { 110.0 }
        assertNull(c.result(1L))
        assertEquals(0.4, c.progress, 0.05)
        // More highway later (another drive, replayed from storage) completes it.
        drive(c, 300, startMillis = 3_600_000) { t -> 105 + 8 * sin(t / 60) }
        assertNotNull(c.result(1L))
    }

    @Test fun `factor in force by date`() {
        val cals = listOf(SpeedCalibration(1_000, 0.98, 300.0, 0.001), SpeedCalibration(5_000, 1.01, 300.0, 0.001))
        assertEquals("before the first: best guess is the first", 0.98, SpeedCalibrations.factorAt(cals, 0), 0.0)
        assertEquals(0.98, SpeedCalibrations.factorAt(cals, 4_999), 0.0)
        assertEquals("new tyres", 1.01, SpeedCalibrations.factorAt(cals, 5_000), 0.0)
        assertEquals(1.0, SpeedCalibrations.factorAt(emptyList(), 5_000), 0.0)
        assertEquals(cals, SpeedCalibrations.deserialize(SpeedCalibrations.serialize(cals)))
        assertEquals(emptyList<SpeedCalibration>(), SpeedCalibrations.deserialize(null))
    }
}
