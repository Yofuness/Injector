package dev.johann.injector.core

import dev.johann.injector.core.elm.AdapterNotRespondingException
import dev.johann.injector.core.elm.Elm327
import dev.johann.injector.core.elm.EcuNotRespondingException
import dev.johann.injector.core.elm.ElmInitializer
import dev.johann.injector.core.elm.Exchange
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ElmInitializerTest {
    private suspend fun init(vararg script: Pair<String, String>, saved: String? = null): Pair<dev.johann.injector.core.elm.ElmSetup, List<Exchange>> {
        val sent = mutableListOf<Exchange>()
        val transport = replay(*script).also { it.open() }
        val setup = ElmInitializer(Elm327(transport, recorder = { sent += it })).initialize(saved)
        return setup to sent
    }

    @Test fun `clone init falls back from ATAT2 and finds K-line protocol`() = runTest {
        val (setup, _) = init(*CLONE_INIT, "01001" to "4100BE3FA813")
        assertEquals("ELM327 v1.5", setup.adapterVersion)
        assertEquals("3", setup.protocol)
        assertEquals("ISO 9141-2", setup.protocolName)
        assertEquals(1, setup.adaptiveTiming)
        assertTrue(setup.singleResponseSuffix)
        assertTrue(0x0C in setup.supportedPids)
        assertTrue("block 0x20 is flagged, so 0120 is read too", 0x21 in setup.supportedPids)
    }

    @Test fun `no response-count suffix when clone rejects it`() = runTest {
        val (setup, _) = init(*CLONE_INIT, "01001" to "?")
        assertFalse(setup.singleResponseSuffix)
    }

    @Test fun `saved protocol skips the auto search`() = runTest {
        val (setup, sent) = init(*CLONE_INIT, "ATSP3" to "OK", saved = "3")
        assertEquals("3", setup.protocol)
        assertFalse(sent.any { it.command == "ATSP0" })
    }

    @Test fun `saved protocol that fails falls back to auto`() = runTest {
        val script = CLONE_INIT.filterNot { it.first == "0100" }.toTypedArray()
        val (setup, sent) = init(
            *script, "ATSP5" to "OK",
            "0100" to "BUS INIT: ...ERROR", "0100" to "SEARCHING...\n4100BE3FA813",
            saved = "5",
        )
        assertEquals("3", setup.protocol)
        assertTrue(sent.any { it.command == "ATSP0" })
    }

    @Test(expected = EcuNotRespondingException::class)
    fun `ignition off`() = runTest {
        val script = CLONE_INIT.filterNot { it.first == "0100" }.toTypedArray()
        init(*script, "0100" to "SEARCHING...\nUNABLE TO CONNECT")
    }

    @Test(expected = AdapterNotRespondingException::class)
    fun `silent adapter`() = runTest {
        // A transport that never answers: every send times out (virtual time, so this is instant).
        val transport = dev.johann.injector.core.transport.ReplayTransport(emptyList()).also { it.open() }
        val silent = object : dev.johann.injector.core.transport.Transport by transport {
            override suspend fun read(timeoutMillis: Long): ByteArray? {
                kotlinx.coroutines.delay(timeoutMillis)
                return null
            }
        }
        ElmInitializer(Elm327(silent, clock = { testScheduler.currentTime })).initialize()
    }
}
