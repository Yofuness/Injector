package dev.johann.injector.core

import dev.johann.injector.core.elm.Exchange
import dev.johann.injector.core.transport.ReplayTransport

/** Builds a [ReplayTransport] from `command to response` pairs, ELM-style (`\r` line ends). */
fun replay(vararg pairs: Pair<String, String>, realtime: Boolean = false) =
    ReplayTransport(pairs.map { (cmd, resp) -> Exchange(0, cmd, resp.replace("\n", "\r") + "\r\r", 0) }, realtime)

/** Typical clone on a K-line car after power-up, echo on until ATE0. */
val CLONE_INIT = arrayOf(
    "ATZ" to "ATZ\n\nELM327 v1.5",
    "ATE0" to "ATE0\nOK",
    "ATL0" to "OK",
    "ATS0" to "OK",
    "ATH0" to "OK",
    "ATAT2" to "?",
    "ATAT1" to "OK",
    "ATSP0" to "OK",
    "0100" to "SEARCHING...\nBUS INIT: ...OK\n4100BE3FA813",
    "ATDPN" to "A3",
    "ATDP" to "AUTO, ISO 9141-2",
    "0120" to "4120 80000000",
)
