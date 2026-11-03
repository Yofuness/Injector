package dev.johann.injector.core

import dev.johann.injector.core.elm.Elm327
import dev.johann.injector.core.elm.ElmInitializer
import dev.johann.injector.core.obd.ObdMessages
import dev.johann.injector.core.obd.Vin
import dev.johann.injector.core.sim.SimulatedEcuTransport
import dev.johann.injector.core.vehicles.KnownVehicle
import dev.johann.injector.core.vehicles.VehicleMatch
import dev.johann.injector.core.vehicles.VehicleMatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleIdentityTest {
    private val vin = SimulatedEcuTransport.DEMO_VIN

    @Test fun `VIN from a CAN multi-frame reply`() {
        val hex = "490201" + vin.map { "%02X".format(it.code) }.joinToString("")
        val frames = listOf("014", "0: " + hex.substring(0, 12), "1: " + hex.substring(12, 26), "2: " + hex.substring(26))
        assertEquals(vin, Vin.parse(ObdMessages.parse(frames)))
    }

    @Test fun `VIN from five K-line messages, first zero padded`() {
        val bytes = listOf(0, 0, 0) + vin.map { it.code }
        val lines = bytes.chunked(4).mapIndexed { i, c -> "4902%02X".format(i + 1) + c.joinToString("") { "%02X".format(it) } }
        assertEquals(vin, Vin.parse(ObdMessages.parse(lines.shuffled())))
        assertNull(Vin.parse(ObdMessages.parse(listOf("NO DATA"))))
    }

    @Test fun `decodes a Mk4 Jetta VIN`() {
        val info = Vin.decode(vin)
        assertEquals("Volkswagen", info.maker)
        assertEquals("Mexico", info.country)
        assertEquals(2004, info.modelYear)
        assertEquals("9M", info.modelCode)
        assertEquals("Jetta (Mk4)", info.modelName)
        assertEquals("Puebla, Mexico", info.plant)
        assertEquals(true, info.checkDigitOk)
        assertEquals("2010+ letter in position 7", 2014, Vin.decode("3VWD17AJ4EM000001").modelYear)
    }

    @Test fun `ECU setup reads the VIN when mode 09 offers it`() = runTest {
        val clock = { testScheduler.currentTime }
        val withVin = ElmInitializer(Elm327(SimulatedEcuTransport(clock).also { it.open() }, clock = clock)).initialize()
        assertEquals(vin, withVin.vin)
        val without = ElmInitializer(Elm327(SimulatedEcuTransport(clock, vin = null).also { it.open() }, clock = clock)).initialize()
        assertNull(without.vin)
        assertTrue(without.log.any { "VIN: not offered" in it })
    }

    @Test fun `matching rules`() {
        val jetta = KnownVehicle(1, vin = null, carBluetoothAddress = "21:C1:7A:46:00:E3")
        val golf = KnownVehicle(2, vin = "WVWZZZ1KZ6W000002", carBluetoothAddress = "AA:BB:CC:DD:EE:FF")
        val all = listOf(jetta, golf)
        assertEquals("VIN hit", VehicleMatch.Existing(2), VehicleMatcher.match("WVWZZZ1KZ6W000002", null, 1, all))
        assertEquals("first VIN for the Jetta", VehicleMatch.Existing(1, learnVin = true), VehicleMatcher.match(vin, null, 1, all))
        assertEquals("car stereo hint", VehicleMatch.Existing(2), VehicleMatcher.match(null, "aa:bb:cc:dd:ee:ff", 1, all))
        assertEquals("fallback: active", VehicleMatch.Existing(1), VehicleMatcher.match(null, null, 1, all))
        val jettaKnown = jetta.copy(vin = vin)
        assertEquals("unknown VIN, expected car already has another", VehicleMatch.New("1VWAA7A31JC000003"),
            VehicleMatcher.match("1VWAA7A31JC000003", null, 1, listOf(jettaKnown, golf)))
    }
}
