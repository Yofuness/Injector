package dev.johann.injector.core.poll

import dev.johann.injector.core.elm.ElmReply
import dev.johann.injector.core.obd.ObdMessages
import dev.johann.injector.core.obd.Pid
import dev.johann.injector.core.obd.PollRate

/** One thing the poll loop asks for: a command and how to read a value out of its reply. */
class PollItem(
    val key: String,
    val command: String,
    val rate: PollRate,
    val parse: (ElmReply.Data) -> Double?,
) {
    override fun toString() = "PollItem($key: $command)"

    companion object {
        /** @param singleResponse append the response-count suffix so the ELM returns on the first reply. */
        fun of(pid: Pid, singleResponse: Boolean) = PollItem(
            key = pid.key,
            command = if (singleResponse) pid.command + "1" else pid.command,
            rate = pid.rate,
        ) { reply -> ObdMessages.mode01Data(ObdMessages.parse(reply.lines), pid.code)?.let(pid::decodeOrNull) }

        /** Battery voltage as measured by the adapter at the OBD port (works without the ECU). */
        val BATTERY = PollItem("battery", "ATRV", PollRate.SLOW) { reply ->
            reply.lines.firstOrNull()?.trim()?.removeSuffix("V")?.toDoubleOrNull()
        }
    }
}
