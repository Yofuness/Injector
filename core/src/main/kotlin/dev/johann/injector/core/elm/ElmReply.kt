package dev.johann.injector.core.elm

/** A cleaned-up ELM327 response: echo, `SEARCHING...` and bus-init chatter removed. */
sealed interface ElmReply {
    val raw: String

    /** Response lines; for OBD commands these are hex strings (spaces may still be present). */
    data class Data(val lines: List<String>, override val raw: String) : ElmReply

    /** ECU answered nothing for this request; usually an unsupported PID. */
    data class NoData(override val raw: String) : ElmReply

    /** Adapter didn't understand the command (`?`). Clones answer this for AT commands they lack. */
    data class Unsupported(override val raw: String) : ElmReply

    /** The adapter aborted the request because a byte arrived mid-command. */
    data class Stopped(override val raw: String) : ElmReply

    /** Bus or adapter error such as `UNABLE TO CONNECT`, `BUS INIT: ...ERROR` or `CAN ERROR`. */
    data class Error(val message: String, override val raw: String) : ElmReply

    /** No `>` prompt before the deadline. */
    data class Timeout(override val raw: String) : ElmReply

    companion object {
        private val ERROR_PREFIXES = listOf(
            "UNABLE TO CONNECT", "CAN ERROR", "BUS ERROR", "BUS BUSY", "BUFFER FULL", "DATA ERROR",
            "<DATA ERROR", "FB ERROR", "LV RESET", "ACT ALERT", "ERR", "RX ERROR", "LP ALERT",
        )

        /**
         * Progress text the adapter prints before the answer. Some clones put the answer on the
         * same line, without a line break or "OK": `BUS INIT: . . .4100983B8019` (Johann's
         * clone, K-line). Keep whatever follows; leave `BUS INIT: ...ERROR` for the error check.
         */
        private val CHATTER = Regex("""^(SEARCHING\.*|BUS INIT:?[ .]*(OK)?)\s*""")

        private fun stripChatter(line: String): String {
            if (line.endsWith("ERROR")) return line
            val m = CHATTER.find(line) ?: return line
            return line.substring(m.range.last + 1).trim()
        }

        fun parse(command: String, raw: String): ElmReply {
            val normalizedCommand = command.replace(" ", "").uppercase()
            val lines = raw.replace("\u0000", "")
                .split('\r', '\n')
                .map { stripChatter(it.trim()) }
                .filter { it.isNotEmpty() }
                .filterNot { it.replace(" ", "").uppercase() == normalizedCommand } // echo left on

            lines.firstOrNull { it == "?" }?.let { return Unsupported(raw) }
            if (lines.any { it == "NO DATA" }) return NoData(raw)
            if (lines.any { it == "STOPPED" }) return Stopped(raw)
            lines.firstOrNull { line ->
                (line.startsWith("BUS INIT") && line.endsWith("ERROR")) ||
                    ERROR_PREFIXES.any { line.startsWith(it) }
            }?.let { return Error(it, raw) }
            return Data(lines, raw)
        }
    }
}
