package dev.johann.injector.core

import dev.johann.injector.core.boost.BoostEstimator
import dev.johann.injector.core.poll.Sample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoostEstimatorTest {
    /** MAF in g/s that gives [mgPerStroke] at [rpm] (4 cylinders, 2 intake strokes per rev). */
    private fun maf(mgPerStroke: Double, rpm: Double) = mgPerStroke * rpm * 2 / 60 / 1000

    @Test fun `below the cap it is plain MAP minus air pressure from idle`() {
        val b = BoostEstimator()
        b.onSample(Sample("rpm", 900.0, 0))
        b.onSample(Sample("map", 99.0, 100)) // idle: this is the air pressure
        b.onSample(Sample("rpm", 2_200.0, 1_000))
        val r = b.onSample(Sample("map", 200.0, 1_100))!!
        assertFalse(r.estimated)
        assertEquals(99.0, r.baroKpa, 0.0)
        assertEquals((200 - 99) * 0.1450377, r.psi, 1e-6)
    }

    @Test fun `pinned at 255 it estimates from air flow (Johann's drive 6 spike)`() {
        val b = BoostEstimator()
        b.onSample(Sample("rpm", 900.0, 0)); b.onSample(Sample("map", 100.0, 100))
        // Logged: 2819 rpm, 1283 mg/stroke, 66 °C intake, OBD MAP pinned at 255.
        b.onSample(Sample("iat", 66.0, 1_000))
        b.onSample(Sample("rpm", 2_819.0, 1_000))
        b.onSample(Sample("maf", maf(1_283.0, 2_819.0), 1_100))
        val r = b.onSample(Sample("map", 255.0, 1_200))!!
        assertTrue(r.estimated)
        assertEquals("~27 psi from the analysis", 26.9, r.psi, 0.6)
    }

    @Test fun `learns VE from full-load pulls below the cap`() {
        val b = BoostEstimator(initialVe = 0.6)
        b.onSample(Sample("iat", 30.0, 0))
        repeat(12) { i ->
            val t = 1_000L + i * 1_000
            // Ideal charge at 180 kPa and 30 °C is 980 mg, so 1000 mg/stroke is VE ≈ 1.02.
            b.onSample(Sample("rpm", 2_400.0, t)); b.onSample(Sample("load", 90.0, t))
            b.onSample(Sample("maf", maf(1_000.0, 2_400.0), t + 10)); b.onSample(Sample("map", 180.0, t + 20))
        }
        assertEquals(1.02, b.ve, 0.01)
    }

    @Test fun `never reports less than the capped reading`() {
        val b = BoostEstimator()
        b.onSample(Sample("iat", 20.0, 0)); b.onSample(Sample("rpm", 3_000.0, 0))
        b.onSample(Sample("maf", maf(400.0, 3_000.0), 10)) // lift-off: little air, MAP still pinned
        val r = b.onSample(Sample("map", 255.0, 20))!!
        assertEquals(255.0, r.absoluteKpa, 0.0)
        assertFalse(r.estimated)
    }
}
