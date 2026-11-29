package dev.johann.injector.core

import dev.johann.injector.core.fuel.FuelModel
import dev.johann.injector.core.fuel.FuelModelParams
import dev.johann.injector.core.fuel.FuelSnapshot
import dev.johann.injector.core.fuel.FuelTracker
import dev.johann.injector.core.fuel.LoadSanityCheck
import dev.johann.injector.core.fuel.LoadVerdict
import dev.johann.injector.core.poll.Sample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelModelTest {
    private val p = FuelModelParams()

    @Test fun `default scale gives believable TDI numbers`() {
        // Idle ~0.6-1 L/h, 100 km/h cruise ~5-6 L/h.
        val idle = FuelModel.estimate(load = 15.0, rpm = 850.0, maf = 9.0, p).shown!!
        val cruise = FuelModel.estimate(load = 40.0, rpm = 2_200.0, maf = 40.0, p).shown!!
        assertTrue("idle $idle", idle in 0.5..1.2)
        assertTrue("cruise $cruise", cruise in 4.5..6.5)
    }

    @Test fun `overrun is fuel cut even though air flows`() {
        val e = FuelModel.estimate(load = 0.0, rpm = 2_500.0, maf = 25.0, p)
        assertTrue(e.fuelCut)
        assertEquals(0.0, e.shown!!, 0.0)
        assertTrue("MAF estimate is still logged", e.mafBased!! > 0)
    }

    @Test fun `low load at idle is not fuel cut`() {
        assertTrue(FuelModel.estimate(load = 2.0, rpm = 850.0, maf = 8.0, p).shown!! > 0)
    }

    @Test fun `MAF caps an impossible estimate`() {
        // 100 % load at 4000 rpm with little air: can't burn more than MAF / 17.
        val e = FuelModel.estimate(load = 100.0, rpm = 4_000.0, maf = 20.0, p)
        assertTrue(e.capped)
        assertEquals(20.0 / 17 * 3600 / 832, e.shown!!, 1e-9)
    }

    @Test fun `correction factor and MAF preference`() {
        val corrected = FuelModel.estimate(40.0, 2_000.0, null, p.copy(correction = 1.1)).shown!!
        assertEquals(p.loadRpmScale * 0.4 * 2_000 * 1.1, corrected, 1e-9)
        val mafOnly = FuelModel.estimate(40.0, 2_000.0, 44.0, p.copy(preferMaf = true)).shown!!
        assertEquals(44.0 / 22 * 3600 / 832, mafOnly, 1e-9)
        assertNull(FuelModel.estimate(null, null, null, p).shown)
    }

    @Test fun `tracker integrates a steady cruise`() {
        val t = FuelTracker()
        var snap = t.onSample(Sample("speed", 100.0, 0))
        // 10 minutes at 100 km/h, 2200 rpm, 40 % load; samples every 100 ms round-robin.
        for (i in 1..6_000) {
            val at = i * 100L
            val key = listOf("load", "rpm", "speed", "maf")[i % 4]
            val value = mapOf("load" to 40.0, "rpm" to 2_200.0, "speed" to 100.0, "maf" to 40.0).getValue(key)
            snap = t.onSample(Sample(key, value, at)) ?: snap
        }
        val expectedLph = p.loadRpmScale * 0.4 * 2_200
        assertEquals(16.67, snap!!.tripKm, 0.1)
        assertEquals(expectedLph, snap.instantLPerHour, 0.01)
        assertEquals(expectedLph, snap.instantLPer100Km!!, 0.01) // at 100 km/h, L/h == L/100km
        assertEquals(expectedLph, snap.tripLPer100Km!!, 0.05)
    }

    @Test fun `slow K-line round-robin never falls back to MAF`() {
        // Real drive: each fast PID came round every ~4 s. Load must stay current until its next poll,
        // or the MAF estimate (2× load on the BEW) stands in for the gaps.
        val t = FuelTracker()
        val keys = listOf("load", "rpm", "speed", "maf", "map")
        val values = mapOf("load" to 40.0, "rpm" to 2_200.0, "speed" to 100.0, "maf" to 60.0, "map" to 150.0)
        var snap: FuelSnapshot? = null
        for (i in 0 until 500) {
            val key = keys[i % keys.size]
            snap = t.onSample(Sample(key, values.getValue(key), i * 850L)) ?: snap
            if (i > keys.size) assertTrue("load-based at step $i", snap!!.estimate.loadBased != null)
        }
        assertEquals(p.loadRpmScale * 0.4 * 2_200, snap!!.tripLPer100Km!!, 0.05)
    }

    @Test fun `stopped car shows no L per 100km and gaps are not integrated`() {
        val t = FuelTracker()
        t.onSample(Sample("speed", 0.0, 0))
        t.onSample(Sample("load", 15.0, 0))
        t.onSample(Sample("rpm", 850.0, 100))
        val gap = t.onSample(Sample("rpm", 850.0, 60_000))
        assertNull("stale inputs after a minute's silence", gap)
        val snap = t.onSample(Sample("rpm", 850.0, 200))!!
        assertNull(snap.instantLPer100Km)
        assertTrue(snap.instantLPerHour > 0)
    }

    @Test fun `load sanity check`() {
        fun drive(overrunLoad: Double): LoadVerdict {
            val c = LoadSanityCheck()
            var speed = 90.0
            for (i in 0 until 100) {
                speed -= 1.0 // coasting down in gear
                c.onStep(i * 200L, overrunLoad, 2_000.0, speed)
            }
            return c.verdict
        }
        assertEquals(LoadVerdict.OK, drive(overrunLoad = 0.0))
        assertEquals(LoadVerdict.BROKEN, drive(overrunLoad = 45.0))

        val flat = LoadSanityCheck()
        repeat(300) { flat.onStep(it * 200L, 50.0, 1_800.0, 60.0) }
        assertEquals(LoadVerdict.BROKEN, flat.verdict)
    }
}
