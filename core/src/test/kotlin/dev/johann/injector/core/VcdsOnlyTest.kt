package dev.johann.injector.core

import dev.johann.injector.core.fuel.DriveSummary
import dev.johann.injector.core.fuel.FillUp
import dev.johann.injector.core.fuel.FuelModel
import dev.johann.injector.core.fuel.FuelModelParams
import dev.johann.injector.core.fuel.FuelSource
import dev.johann.injector.core.fuel.DistanceFactors
import dev.johann.injector.core.fuel.TankLearning
import dev.johann.injector.core.vcds.VcdsCalibration
import dev.johann.injector.core.vcds.VcdsCalibrationException
import dev.johann.injector.core.vcds.VcdsFeature
import dev.johann.injector.core.vcds.VcdsLogParser
import dev.johann.injector.core.vcds.VcdsModel
import dev.johann.injector.core.vcds.VcdsModelFitter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

class VcdsOnlyTest {
    private val noise = Random(7)
    private fun rpm(t: Double) = 1_900 + 800 * sin(t / 23) + 250 * sin(t / 4.1)
    private fun boostMbar(t: Double) = 1_010 + max(0.0, 700 * sin(t / 11) + 200)
    private fun airMg(t: Double) = 300 + (boostMbar(t) - 1_010) * 0.45 + 40 * sin(t / 3)
    private fun overrun(t: Double) = sin(t / 17) < -0.85
    /** "Truth" for the synthetic engine: fuel follows air and boost, zero on overrun. */
    private fun iq(t: Double) = if (overrun(t)) 0.0 else max(2.0, airMg(t) / 24 + 0.012 * (boostMbar(t) - 1_010) - 4)

    /** VCDS-style log with groups 001 (IQ), 003 (air mass), 011 (boost), each on its own clock. */
    private fun log(minutes: Int): String = buildString {
        appendLine("Thursday,05,November,2026,08:12:40:00000,VCDS Version: Release 24.7.0,Data version: 20240620 DS371.0")
        appendLine("038 906 018 GN,ADVMB,1.9l R4 EDC  G000SG  6464")
        appendLine(",Group A:,'001,,,,,Group B:,'003,,,,,Group C:,'011,,,")
        appendLine(",STAMP,Engine Speed,Injection Quantity,Modulating Piston Voltage,Coolant Temperature," +
            "STAMP,Engine Speed,Air Mass (specified),Air Mass (actual),EGR Duty Cycle," +
            "STAMP,Engine Speed,Boost Pressure (specified),Boost Pressure (actual),Charge Pressure Control")
        appendLine("Marker,TIME,/min,mg/H,V,°C,TIME,/min,mg/H,mg/H,%,TIME,/min,mbar,mbar,%")
        var t = 0.21
        while (t < minutes * 60) {
            val ta = t; val tb = t + 0.33; val tc = t + 0.66
            appendLine(
                ",%.2f,%.0f,%.1f,%.2f,88,%.2f,%.0f,%.0f,%.0f,%.0f,%.2f,%.0f,%.0f,%.0f,%.0f".format(
                    ta, rpm(ta), iq(ta) + noise.nextDouble(-0.3, 0.3), 1.8,
                    tb, rpm(tb), airMg(tb) + 20, airMg(tb), 35.0,
                    tc, rpm(tc), boostMbar(tc) + 50, boostMbar(tc), 60.0,
                ),
            )
            t += 1.0
        }
    }

    @Test fun `table finds the right channels`() {
        val table = VcdsLogParser.parseTable(log(2))
        assertEquals("Injection Quantity", table.injection()!!.name)
        assertEquals("Air Mass (actual)", table.airMass()!!.name)
        assertEquals("Boost Pressure (actual)", table.boost()!!.name)
        assertEquals("rpm from the injection's own group", table.injection()!!.group, table.rpm(near = table.injection())!!.group)
        assertTrue(table.ecu!!.startsWith("038 906 018"))
    }

    @Test fun `fits a model from a VCDS-only drive and runs it on OBD units`() {
        val fit = VcdsModelFitter.fit(VcdsLogParser.parseTable(log(25)), obdPids = setOf(0x0C, 0x10, 0x0B, 0x04))
        assertTrue("held-out R² ${fit.holdoutR2}", fit.holdoutR2 > 0.9)
        assertTrue("held-out error ${fit.holdoutRmseLph} L/h", fit.holdoutRmseLph < 0.3)
        assertTrue(fit.skipped.isEmpty())

        // Same moment as the app would see it over OBD: MAF in g/s, MAP in kPa.
        val t = 333.0
        val mafGps = airMg(t) * rpm(t) * 2 / 60 / 1000
        val predicted = fit.model.lph(rpm(t), mafGps, boostMbar(t) / 10)!!
        assertEquals(VcdsCalibration.mgPerStrokeToLph(iq(t), rpm(t)), predicted, 0.35)
    }

    @Test fun `features the ECU does not send over OBD are left out`() {
        val fit = VcdsModelFitter.fit(VcdsLogParser.parseTable(log(25)), obdPids = setOf(0x0C, 0x10, 0x04))
        assertEquals(listOf(VcdsFeature.AIR), fit.model.features)
        assertEquals(listOf(VcdsFeature.BOOST), fit.skipped)
    }

    @Test(expected = VcdsCalibrationException::class)
    fun `short log is refused`() {
        VcdsModelFitter.fit(VcdsLogParser.parseTable(log(1)), null)
    }

    @Test fun `model round-trips through settings and needs its inputs`() {
        val m = VcdsModel(listOf(VcdsFeature.AIR, VcdsFeature.BOOST), -3.5, listOf(0.04, 0.11), 0.6)
        assertEquals(m, VcdsModel.deserialize(m.serialize()))
        assertNull(VcdsModel.deserialize("garbage"))
        assertNull("no MAP reading, no estimate", m.lph(2_000.0, 30.0, null))
    }

    @Test fun `fuel model logs the VCDS estimate and shows it when chosen`() {
        val m = VcdsModel(listOf(VcdsFeature.AIR), 0.0, listOf(1 / 24.0), 0.0)
        val p = FuelModelParams(vcdsModel = m)
        val e = FuelModel.estimate(load = 40.0, rpm = 2_000.0, maf = 40.0, p = p, map = 150.0)
        assertTrue(e.vcdsBased!! > 0)
        assertEquals("load × RPM still shown by default", e.loadBased!!, e.shown!!, 1e-9)
        val shownVcds = FuelModel.estimate(40.0, 2_000.0, 40.0, p.copy(useVcds = true), 150.0)
        assertEquals(shownVcds.vcdsBased!!, shownVcds.shown!!, 1e-9)
        val cut = FuelModel.estimate(0.0, 2_500.0, 30.0, p.copy(useVcds = true), 120.0)
        assertEquals("overrun still from load", 0.0, cut.shown!!, 0.0)
    }

    @Test fun `fill-ups pick the steadier model`() {
        val day = 86_400_000L
        // Load model: ratios 1.10, 0.92, 1.12 (jumpy). VCDS model: 1.03, 1.02, 1.04 (steady).
        val loadRates = listOf(5.0 / 1.10, 5.0 / 0.92, 5.0 / 1.12)
        val vcdsRates = listOf(5.0 / 1.03, 5.0 / 1.02, 5.0 / 1.04)
        val fills = listOf(FillUp(0, 0, 50.0, 0.0)) + (1..3).map { FillUp(it.toLong(), it * 10 * day, 40.0, 800.0) }
        val drives = (0..2).map { i ->
            DriveSummary(i * 10 * day + 1, 0.0, 400.0, loadLiters = loadRates[i] * 4, vcdsLiters = vcdsRates[i] * 4)
        }
        val tanks = TankLearning.tanks(fills, drives)
        val choice = TankLearning.chooseModel(tanks, DistanceFactors(), hasVcdsModel = true)
        assertEquals(FuelSource.VCDS, choice.source)
        assertEquals(3, choice.tanksCompared)
        assertTrue(choice.vcdsSpread!! < choice.loadSpread!!)
        assertEquals(1.03, TankLearning.correction(tanks, DistanceFactors(), source = FuelSource.VCDS)!!, 0.01)

        assertEquals("no tanks yet: show the measured model", FuelSource.VCDS, TankLearning.chooseModel(emptyList(), DistanceFactors(), true).source)
        assertEquals(FuelSource.LOAD, TankLearning.chooseModel(tanks, DistanceFactors(), hasVcdsModel = false).source)
    }
}
