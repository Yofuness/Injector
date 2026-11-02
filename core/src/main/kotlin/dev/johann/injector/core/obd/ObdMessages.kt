package dev.johann.injector.core.obd

/**
 * Turns ELM327 response lines (headers off) into OBD messages as byte arrays.
 *
 * Single-frame replies arrive one message per line (`410C1AF8`). CAN multi-frame replies arrive
 * as a byte-count line followed by numbered frames (`014`, `0: 490201...`, `1: ...`); those
 * frames are joined back into one message and trimmed to the stated length.
 */
object ObdMessages {
    private val HEX = Regex("^[0-9A-F]+$")
    private val FRAME = Regex("^([0-9A-F]):(.*)$")
    private val LENGTH = Regex("^[0-9A-F]{3}$")

    fun parse(lines: List<String>): List<IntArray> {
        val messages = mutableListOf<IntArray>()
        var multi: MutableList<Int>? = null
        var multiLength = 0

        fun flushMulti() {
            multi?.let { messages += it.take(multiLength).toIntArray() }
            multi = null
        }

        for (rawLine in lines) {
            val line = rawLine.replace(" ", "").uppercase()
            val frame = FRAME.matchEntire(line)
            when {
                LENGTH.matches(line) -> {
                    flushMulti()
                    multi = mutableListOf()
                    multiLength = line.toInt(16)
                }
                frame != null && multi != null -> {
                    frame.groupValues[2].takeIf { HEX.matches(it) }?.let { multi!! += hexBytes(it) }
                }
                HEX.matches(line) && line.length % 2 == 0 -> {
                    flushMulti()
                    messages += hexBytes(line).toIntArray()
                }
            }
        }
        flushMulti()
        return messages
    }

    /** Data bytes of the first mode 01 reply for [pid], i.e. everything after `41 <pid>`. */
    fun mode01Data(messages: List<IntArray>, pid: Int): IntArray? =
        messages.firstOrNull { it.size >= 2 && it[0] == 0x41 && it[1] == pid }
            ?.let { it.copyOfRange(2, it.size) }

    private fun hexBytes(hex: String): List<Int> =
        (0 until hex.length / 2).map { hex.substring(it * 2, it * 2 + 2).toInt(16) }
}
