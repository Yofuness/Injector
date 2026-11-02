package dev.johann.injector.core.dtc

import dev.johann.injector.core.elm.Elm327
import dev.johann.injector.core.elm.ElmReply
import dev.johann.injector.core.obd.ObdMessages
import dev.johann.injector.core.obd.Pids

data class FreezeFrameValue(val key: String, val value: Double)

/** Mode 02 frame 0: what the engine was doing when [dtc] was stored. */
data class FreezeFrame(val dtc: Dtc, val values: List<FreezeFrameValue>)

data class DtcReport(
    /** Check-engine light, from PID 01. Null if the ECU didn't answer it. */
    val milOn: Boolean?,
    val stored: List<Dtc>,
    val pending: List<Dtc>,
    val freezeFrame: FreezeFrame?,
    val scannedAt: Long,
    /** Supported readiness monitors; empty if PID 01 didn't answer. */
    val readiness: List<Monitor> = emptyList(),
)

sealed interface ClearResult {
    data object Cleared : ClearResult
    data class Refused(val reason: String) : ClearResult
}

/** Reads and clears engine codes over an initialized [Elm327]. */
class DtcReader(
    private val elm: Elm327,
    private val supportedPids: Set<Int>,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun scan(onStep: (String) -> Unit = {}): DtcReport {
        onStep("Checking engine light")
        val status = mode01Status()
        val milOn = status?.let { it[0] and 0x80 != 0 }
        onStep("Reading stored codes")
        val stored = readCodes("03", 0x43)
        onStep("Reading pending codes")
        val pending = readCodes("07", 0x47)
        val freeze = if (stored.isNotEmpty()) {
            onStep("Reading freeze frame")
            readFreezeFrame()
        } else {
            null
        }
        return DtcReport(milOn, stored, pending, freeze, clock(), status?.let(Readiness::decode).orEmpty())
    }

    suspend fun clear(): ClearResult {
        val reply = elm.send("04", CODES_TIMEOUT)
        val messages = (reply as? ElmReply.Data)?.let { ObdMessages.parse(it.lines) }.orEmpty()
        return when {
            messages.any { it.isNotEmpty() && it[0] == 0x44 } -> ClearResult.Cleared
            // Negative response 7F 04 22: "conditions not correct", usually the engine is running.
            messages.any { it.size >= 3 && it[0] == 0x7F && it[1] == 0x04 } ->
                ClearResult.Refused("The ECU refused. Turn the engine off, leave the ignition on, and try again.")
            reply is ElmReply.Data -> ClearResult.Refused("Unexpected reply: ${reply.lines.joinToString(" ")}")
            else -> ClearResult.Refused("No answer from the ECU (${reply::class.simpleName})")
        }
    }

    /** PID 01 data bytes A–D, or null if unsupported/unanswered. */
    private suspend fun mode01Status(): IntArray? {
        if (0x01 !in supportedPids) return null
        val reply = elm.send("0101") as? ElmReply.Data ?: return null
        return ObdMessages.mode01Data(ObdMessages.parse(reply.lines), 0x01)?.takeIf { it.isNotEmpty() }
    }

    private suspend fun readCodes(mode: String, sid: Int): List<Dtc> {
        // No response-count suffix: K-line ECUs send one line per three codes.
        val reply = elm.send(mode, CODES_TIMEOUT) as? ElmReply.Data ?: return emptyList()
        return DtcParser.parse(ObdMessages.parse(reply.lines), sid)
    }

    private suspend fun readFreezeFrame(): FreezeFrame? {
        val dtcReply = elm.send("020200") as? ElmReply.Data ?: return null
        val dtcData = mode02Data(ObdMessages.parse(dtcReply.lines), 0x02)?.takeIf { it.size >= 2 } ?: return null
        if (dtcData[0] == 0 && dtcData[1] == 0) return null
        val values = Pids.all.filter { it.code in supportedPids }.mapNotNull { pid ->
            val reply = elm.send("02%02X00".format(pid.code)) as? ElmReply.Data ?: return@mapNotNull null
            mode02Data(ObdMessages.parse(reply.lines), pid.code)?.let(pid::decodeOrNull)
                ?.let { FreezeFrameValue(pid.key, it) }
        }
        return FreezeFrame(Dtc.decode(dtcData[0], dtcData[1]), values)
    }

    /** Data bytes of `42 <pid> <frame> ...`. */
    private fun mode02Data(messages: List<IntArray>, pid: Int): IntArray? =
        messages.firstOrNull { it.size >= 3 && it[0] == 0x42 && it[1] == pid }?.let { it.copyOfRange(3, it.size) }

    private companion object {
        const val CODES_TIMEOUT = 5_000L
    }
}
