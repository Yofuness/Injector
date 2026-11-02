package dev.johann.injector.core.obd

/** Decodes the "PIDs supported" bitmaps returned by 0100, 0120, 0140, ... */
object SupportedPids {
    /** Request PIDs for each 32-PID block: 0x00, 0x20, ..., 0xE0. */
    val BLOCKS = (0x00..0xE0 step 0x20).toList()

    /** PIDs flagged in a 4-byte bitmap for the block starting at [base]; MSB of byte 0 is base+1. */
    fun decode(base: Int, data: IntArray): Set<Int> {
        require(data.size >= 4) { "Supported-PID bitmap needs 4 bytes, got ${data.size}" }
        val bits = (data[0].toLong() shl 24) or (data[1].toLong() shl 16) or (data[2].toLong() shl 8) or data[3].toLong()
        return (0 until 32).filter { bits and (1L shl (31 - it)) != 0L }.map { base + it + 1 }.toSet()
    }
}
