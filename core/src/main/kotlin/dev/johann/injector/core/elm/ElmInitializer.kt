package dev.johann.injector.core.elm

import dev.johann.injector.core.obd.ObdMessages
import dev.johann.injector.core.obd.SupportedPids
import dev.johann.injector.core.obd.Vin

/** What the adapter and ECU turned out to support. */
data class ElmSetup(
    val adapterVersion: String,
    /** ELM protocol number as used by `ATSPn` (e.g. "3" = ISO 9141-2, "5" = KWP fast init). */
    val protocol: String,
    val protocolName: String?,
    val supportedPids: Set<Int>,
    /** Adapter accepts the response-count suffix (`010C1`), so it returns without waiting out ATST. */
    val singleResponseSuffix: Boolean,
    /** The `ATAT` level the adapter accepted, or null if it rejected both. */
    val adaptiveTiming: Int?,
    val log: List<String>,
    /** PID 4F byte D × 10: the MAP range the ECU claims for PID 0B, if it reports one. */
    val mapMaxKpa: Int? = null,
    /** From mode 09 PID 02; null when the ECU doesn't offer it (common before ~2005). */
    val vin: String? = null,
)

class AdapterNotRespondingException(message: String) : Exception(message)

/** The adapter is fine but no ECU answered: ignition off, or a protocol the ELM can't reach. */
class EcuNotRespondingException(message: String) : Exception(message)

/**
 * Brings the adapter from power-on to ready-to-poll. Every optional step tolerates `?`, since
 * clones implement different subsets of the AT command set.
 */
class ElmInitializer(private val elm: Elm327) {
    private val log = mutableListOf<String>()

    /**
     * @param savedProtocol protocol stored from an earlier connect; tried first so a slow K-line
     *   auto-search only happens once.
     */
    suspend fun initialize(savedProtocol: String? = null): ElmSetup {
        val version = reset()
        for (cmd in listOf("ATE0", "ATL0", "ATS0", "ATH0")) optional(cmd)
        val adaptiveTiming = listOf(2, 1).firstOrNull { optional("ATAT$it") }

        val first0100 = connectEcu(savedProtocol)
        val protocol = (send("ATDPN") as? ElmReply.Data)?.lines?.firstOrNull()?.removePrefix("A")
            ?: savedProtocol ?: "0"
        val protocolName = (send("ATDP") as? ElmReply.Data)?.lines?.firstOrNull()?.removePrefix("AUTO, ")

        val supported = discoverPids(first0100)
        val mapMax = if (0x4F in supported) readMapMax() else null
        val vin = readVin()
        val suffix = (send("01001") as? ElmReply.Data)
            ?.let { ObdMessages.mode01Data(ObdMessages.parse(it.lines), 0x00) } != null
        note("Response-count suffix ${if (suffix) "supported" else "not supported"}")

        return ElmSetup(version, protocol, protocolName, supported, suffix, adaptiveTiming, log.toList(), mapMax, vin)
    }

    private suspend fun reset(): String {
        // ATZ takes up to a second on real chips; some clones ignore it, so fall back to ATI.
        val reply = send("ATZ", 5_000).takeIf { it is ElmReply.Data } ?: send("ATI", 2_000)
        val lines = (reply as? ElmReply.Data)?.lines
            ?: throw AdapterNotRespondingException("Adapter did not answer ATZ/ATI (${reply::class.simpleName})")
        val version = lines.lastOrNull { "ELM" in it.uppercase() } ?: lines.lastOrNull() ?: "unknown"
        note("Adapter: $version")
        return version
    }

    private suspend fun connectEcu(savedProtocol: String?): IntArray {
        if (savedProtocol != null && savedProtocol != "0") {
            send("ATSP$savedProtocol")
            pidBitmap(0x00, SEARCH_TIMEOUT_SAVED)?.let {
                note("ECU answered on saved protocol $savedProtocol")
                return it
            }
            note("Saved protocol $savedProtocol failed, auto-searching")
        }
        send("ATSP0")
        return pidBitmap(0x00, SEARCH_TIMEOUT_AUTO)
            ?: throw EcuNotRespondingException("No ECU answered 0100. Is the ignition on?")
    }

    private suspend fun discoverPids(first: IntArray): Set<Int> {
        val supported = SupportedPids.decode(0x00, first).toMutableSet()
        for (base in SupportedPids.BLOCKS.drop(1)) {
            if (base !in supported) break // "next block supported" flag is the block's own PID
            val bitmap = pidBitmap(base, Elm327.DEFAULT_TIMEOUT_MILLIS) ?: break
            supported += SupportedPids.decode(base, bitmap)
        }
        note("Supported PIDs: " + supported.sorted().joinToString(" ") { "%02X".format(it) })
        return supported
    }

    /**
     * PID 4F reports maximum values; byte D × 10 is the full scale of PID 0B in kPa. Logged so a
     * tuned car's boost range can be checked; PID 0B is still decoded as plain kPa.
     */
    private suspend fun readMapMax(): Int? {
        val reply = send("014F") as? ElmReply.Data ?: return null
        val d = ObdMessages.mode01Data(ObdMessages.parse(reply.lines), 0x4F)?.getOrNull(3) ?: return null
        note("PID 4F: MAP range ${d * 10} kPa")
        return (d * 10).takeIf { it > 0 }
    }

    /** Mode 09: only asks for the VIN if PID 02 is flagged, so older ECUs cost one request. */
    private suspend fun readVin(): String? {
        val bitmap = (send("0900") as? ElmReply.Data)?.let { reply ->
            ObdMessages.parse(reply.lines).firstOrNull { it.size >= 6 && it[0] == 0x49 && it[1] == 0x00 }?.copyOfRange(2, 6)
        }
        if (bitmap == null) {
            note("VIN: not offered (no mode 09)")
            return null
        }
        if (0x02 !in SupportedPids.decode(0x00, bitmap)) {
            note("VIN: not offered (mode 09 without PID 02)")
            return null
        }
        val reply = send("0902", 5_000) as? ElmReply.Data
        val vin = reply?.let { Vin.parse(ObdMessages.parse(it.lines)) }
        note(vin?.let { "VIN: $it" } ?: "VIN: unreadable reply")
        return vin
    }

    private suspend fun pidBitmap(base: Int, timeoutMillis: Long): IntArray? {
        val reply = send("01%02X".format(base), timeoutMillis) as? ElmReply.Data ?: return null
        return ObdMessages.mode01Data(ObdMessages.parse(reply.lines), base)?.takeIf { it.size >= 4 }
    }

    /** Sends an AT command whose failure is acceptable; returns whether the adapter accepted it. */
    private suspend fun optional(command: String): Boolean {
        val ok = send(command) is ElmReply.Data
        if (!ok) note("$command not supported, continuing")
        return ok
    }

    private suspend fun send(command: String, timeoutMillis: Long = Elm327.DEFAULT_TIMEOUT_MILLIS) =
        elm.send(command, timeoutMillis)

    private fun note(message: String) {
        log += message
    }

    companion object {
        /** A K-line 5-baud init alone takes ~3 s; a full auto-search over all protocols longer. */
        const val SEARCH_TIMEOUT_AUTO = 20_000L
        const val SEARCH_TIMEOUT_SAVED = 10_000L
    }
}
