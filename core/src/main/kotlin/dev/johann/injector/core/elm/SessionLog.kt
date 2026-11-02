package dev.johann.injector.core.elm

/** One command/response round trip, as sent and received on the wire (response without the `>`). */
data class Exchange(
    val atMillis: Long,
    val command: String,
    val response: String,
    val latencyMillis: Long,
)

fun interface SessionRecorder {
    fun record(exchange: Exchange)
}

/**
 * Plain-text session log: one exchange per line, tab-separated `atMillis, latencyMillis, command,
 * response`, with CR/LF/tab/backslash escaped. Easy to diff and to hand-edit into test fixtures.
 */
object SessionLog {
    const val HEADER = "# injector session log v1: atMillis\tlatencyMillis\tcommand\tresponse"

    fun format(exchange: Exchange): String =
        listOf(exchange.atMillis, exchange.latencyMillis, escape(exchange.command), escape(exchange.response))
            .joinToString("\t")

    fun parse(text: String): List<Exchange> =
        text.lineSequence()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { line ->
                val parts = line.split('\t')
                require(parts.size == 4) { "Bad session log line: $line" }
                Exchange(
                    atMillis = parts[0].toLong(),
                    latencyMillis = parts[1].toLong(),
                    command = unescape(parts[2]),
                    response = unescape(parts[3]),
                )
            }
            .toList()

    private fun escape(s: String) = buildString {
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '\r' -> append("\\r")
                '\n' -> append("\\n")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
    }

    private fun unescape(s: String) = buildString {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    'r' -> append('\r')
                    'n' -> append('\n')
                    't' -> append('\t')
                    else -> append(s[i + 1])
                }
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }
}
