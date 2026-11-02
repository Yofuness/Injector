package dev.johann.injector.core

import dev.johann.injector.core.fuel.FuelModel
import dev.johann.injector.core.fuel.FuelModelParams
import dev.johann.injector.core.poll.Sample
import dev.johann.injector.core.vcds.VcdsCalibration
import dev.johann.injector.core.vcds.VcdsCalibrationException
import dev.johann.injector.core.vcds.VcdsLogParser
import dev.johann.injector.core.vcds.VcdsParseException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import kotlin.math.max
import kotlin.math.sin

class VcdsTest {
    /** A synthetic drive: rpm and load wander, injection follows load exactly at [mgPerLoadPct]. */
    private fun rpmAt(t: Double) = 1_800 + 700 * sin(t / 9) + 300 * sin(t / 2.7)
    private fun loadAt(t: Double) = max(0.0, 40 + 30 * sin(t / 5.3 + 1))
    private val mgFullLoad = 48.0
    private fun iqAt(t: Double) = mgFullLoad * loadAt(t) / 100

    private fun vcdsCsv(seconds: Int, step: Double = 0.4): String = buildString {
        appendLine("Monday,03,November,2026,14:23:11:00000,VCDS Version: Release 23.11.0,Data version: 20231020 DS355.0")
        appendLine("038 906 019 LM,ADVMB,1.9l R4 EDC G000SG  0604")
        appendLine(",Group A:,'000,,,,Group B:,'013,,,")
        appendLine(",STAMP,Engine Speed,Injection Start,Injected Quantity,,STAMP,Smooth Running Cyl1,Cyl2,Cyl3")
        appendLine("Marker,TIME,/min,°BTDC,mg/H,,TIME,mg/H,mg/H,mg/H")
        var t = 0.13
        while (t < seconds) {
            appendLine(",%.2f,%.0f,%.1f,%.2f,,%.2f,0.1,-0.2,0.0".format(t, rpmAt(t), 3.4, iqAt(t), t + 0.1))
            t += step
        }
    }

    @Test fun `parses a VCDS measuring-block log`() {
        val log = VcdsLogParser.parse(vcdsCsv(60))
        assertEquals(LocalDateTime.of(2026, 11, 3, 14, 23, 11), log.start)
        val first = log.rows.first()
        assertEquals(0.13, first.seconds, 1e-9)
        assertEquals(rpmAt(0.13), first.rpm, 0.5)
        assertEquals("picked Injected Quantity, not Injection Start", iqAt(0.13), first.injectionMg, 0.01)
    }

    @Test(expected = VcdsParseException::class)
    fun `log without injection quantity is rejected`() {
        VcdsLogParser.parse("Monday,03,November,2026,14:23:11\n,STAMP,Engine Speed\nMarker,TIME,/min\n,0.1,900\n")
    }

    @Test fun `finds the clock offset and fits the load scale`() {
        val log = VcdsLogParser.parse(vcdsCsv(300))
        val logStart = 1_793_800_000_000L
        val phoneAhead = 7_250L // phone clock runs 7.25 s ahead of the laptop
        // App polls at ~2.5 Hz per PID, round-robin, on the phone clock.
        val samples = (0 until 300 * 10).flatMap { i ->
            val t = i * 0.1
            val at = logStart + phoneAhead + (t * 1000).toLong()
            when (i % 4) {
                0 -> listOf(Sample("rpm", rpmAt(t), at))
                1 -> listOf(Sample("load", loadAt(t), at))
                2 -> listOf(Sample("maf", 5 + rpmAt(t) / 60, at)) // air: irrelevant to fuel here
                else -> emptyList()
            }
        }
        val r = VcdsCalibration.calibrate(log, logStart, samples)
        assertEquals(phoneAhead.toDouble(), r.clockOffsetMillis.toDouble(), 250.0)
        assertTrue(r.rpmCorrelation > 0.99)
        val expectedScale = VcdsCalibration.mgPerStrokeToLph(mgFullLoad, 1.0)
        assertEquals(expectedScale, r.loadRpmScale, expectedScale * 0.02)
        assertTrue(r.loadOnly.r2 > 0.98)
        assertFalse("MAF adds nothing here, so no blend", r.useBlend)

        // The fitted model now reproduces measured fuel.
        val p = FuelModelParams(loadRpmScale = r.loadRpmScale)
        val lph = FuelModel.estimate(loadAt(100.0), rpmAt(100.0), null, p).shown!!
        assertEquals(VcdsCalibration.mgPerStrokeToLph(iqAt(100.0), rpmAt(100.0)), lph, 0.15)
    }

    @Test(expected = VcdsCalibrationException::class)
    fun `unrelated drive is refused`() {
        val log = VcdsLogParser.parse(vcdsCsv(120))
        val samples = (0 until 1200).flatMap { i ->
            listOf(Sample("rpm", 2_000 + 500 * sin(i / 3.0 + 50), 1_000L + i * 100), Sample("load", 30.0, 1_000L + i * 100))
        }
        VcdsCalibration.calibrate(log, 1_000L, samples)
    }

    @Test fun `blend term enters the model`() {
        val p = FuelModelParams(loadRpmScale = 0.005, mafCoef = 0.02)
        assertEquals(0.005 * 0.4 * 2_000 + 0.02 * 30, FuelModel.estimate(40.0, 2_000.0, 30.0, p.copy(minAfr = 1.0)).shown!!, 1e-9)
    }

    @Test fun `blend is chosen when load alone misses part of the fuel`() {
        val log = VcdsLogParser.parse(vcdsCsv(300))
        val logStart = 1_793_800_000_000L
        // This ECU's load PID under-reads by a boost-dependent amount that MAF captures.
        fun badLoad(t: Double) = loadAt(t) * 0.6
        fun maf(t: Double) = loadAt(t) * rpmAt(t) / 2_000
        val samples = (0 until 3_000).flatMap { i ->
            val t = i * 0.1
            val at = logStart + (t * 1000).toLong()
            listOf(Sample("rpm", rpmAt(t), at), Sample("load", badLoad(t) + 8 * sin(t / 1.3), at), Sample("maf", maf(t), at))
        }
        val r = VcdsCalibration.calibrate(log, logStart, samples)
        assertTrue("blend ${r.blend} vs load ${r.loadOnly}", r.useBlend)
    }
}
