package dev.johann.injector.core.dtc

/** A diagnostic trouble code such as P0401, decoded from its two SAE J2012 bytes. */
@JvmInline
value class Dtc(val code: String) {
    val system: String
        get() = when (code[0]) {
            'P' -> "Powertrain"
            'C' -> "Chassis"
            'B' -> "Body"
            else -> "Network"
        }

    /** P1xxx/P3xxx and friends are defined by VW, not SAE. */
    val manufacturerSpecific: Boolean get() = code[1] == '1' || code[1] == '3'

    override fun toString() = code

    companion object {
        fun decode(a: Int, b: Int): Dtc {
            val letter = "PCBU"[(a shr 6) and 0x3]
            return Dtc("%c%d%X%02X".format(letter, (a shr 4) and 0x3, a and 0xF, b))
        }
    }
}

/** Codes from a mode 03 / 07 / 0A reply (response SID 43 / 47 / 4A). */
object DtcParser {
    /**
     * K-line replies carry three codes per message (`43 a b c d e f`, zero-padded). CAN replies
     * add a count byte after the SID (`43 02 a b c d`). The two are told apart by length: with
     * a count byte the message length is even, without it odd.
     */
    fun parse(messages: List<IntArray>, responseSid: Int): List<Dtc> {
        val codes = LinkedHashSet<Dtc>()
        for (msg in messages.filter { it.isNotEmpty() && it[0] == responseSid }) {
            val start = if (msg.size % 2 == 0) 2 else 1
            for (i in start until msg.size - 1 step 2) {
                if (msg[i] == 0 && msg[i + 1] == 0) continue
                codes += Dtc.decode(msg[i], msg[i + 1])
            }
        }
        return codes.toList()
    }
}
