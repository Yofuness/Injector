package dev.johann.injector.core.sim

import dev.johann.injector.core.obd.SupportedPids
import dev.johann.injector.core.transport.Transport
import dev.johann.injector.core.transport.TransportClosedException
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A pretend ELM327 on a warming-up 1.9 TDI driving a gentle loop, for demo mode and UI work
 * without an adapter. Answers like a K-line clone, with a realistic per-request delay.
 */
class SimulatedEcuTransport(
    private val clock: () -> Long = System::currentTimeMillis,
    private val latencyMillis: Long = 90,
    /** VIN the demo car reports over mode 09; null behaves like an older ECU without it. */
    private val vin: String? = DEMO_VIN,
) : Transport {
    private var open = false
    private var codesCleared = false
    private var startedAt = 0L
    private val pending = ArrayDeque<String>()

    override val description = DESCRIPTION

    override suspend fun open() {
        open = true
        startedAt = clock()
    }

    override suspend fun write(data: ByteArray) {
        if (!open) throw TransportClosedException("$description: not open")
        data.toString(Charsets.US_ASCII).split('\r').map { it.trim().uppercase() }.filter { it.isNotEmpty() }
            .forEach { pending.addLast(respond(it) + "\r\r>") }
    }

    override suspend fun read(timeoutMillis: Long): ByteArray? {
        if (!open) throw TransportClosedException("$description: closed")
        val next = pending.removeFirstOrNull()
        if (next == null) {
            delay(timeoutMillis)
            return null
        }
        delay(minOf(latencyMillis, timeoutMillis))
        return next.toByteArray(Charsets.US_ASCII)
    }

    override suspend fun close() {
        open = false
    }

    private fun respond(command: String): String = when {
        command == "ATZ" || command == "ATI" -> "\rELM327 v1.5"
        command == "ATDPN" -> "A3"
        command == "ATDP" -> "AUTO, ISO 9141-2"
        command == "ATRV" -> "%.1fV".format(13.9)
        command.startsWith("AT") -> "OK"
        command.startsWith("01") && command.length >= 4 -> mode01(command.substring(2, 4).toInt(16))
        command == "03" -> if (codesCleared) "43000000000000" else "43040103800000"
        command == "07" -> if (codesCleared) "47000000000000" else "47023400000000"
        command == "04" -> "44".also { codesCleared = true }
        command == "0900" -> if (vin != null) "490040000000" else "NO DATA"
        // K-line style: five messages, sequence number then four bytes, first one zero-padded.
        command == "0902" -> vin?.let { v ->
            val bytes = listOf(0, 0, 0) + v.map { it.code }
            bytes.chunked(4).mapIndexed { i, chunk -> "4902%02X".format(i + 1) + chunk.joinToString("") { "%02X".format(it) } }
                .joinToString("\r")
        } ?: "NO DATA"
        command.startsWith("02") && command.length >= 6 -> mode02(command.substring(2, 4).toInt(16))
        else -> "?"
    }

    private fun mode01(pid: Int): String {
        val bytes = when (pid) {
            in SupportedPids.BLOCKS -> bitmap(pid)
            // Diesel readiness: boost + EGR monitors; clearing codes leaves them incomplete.
            0x01 -> if (codesCleared) listOf(0x00, 0x0F, 0x88, 0x88) else listOf(0x82, 0x0F, 0x88, 0x00)
            else -> values(pid, (clock() - startedAt) / 1000.0) ?: return "NO DATA"
        }
        return "41%02X".format(pid) + bytes.joinToString("") { "%02X".format(it) }
    }

    /** Freeze frame 0, stored with P0401 two minutes into the drive. */
    private fun mode02(pid: Int): String {
        if (codesCleared) return "NO DATA"
        val bytes = if (pid == 0x02) listOf(0x04, 0x01) else values(pid, FREEZE_FRAME_AT) ?: return "NO DATA"
        return "42%02X00".format(pid) + bytes.joinToString("") { "%02X".format(it) }
    }

    private fun bitmap(base: Int): List<Int> {
        var bits = 0L
        for (pid in SUPPORTED) if (pid in base + 1..base + 32) bits = bits or (1L shl (32 - (pid - base)))
        return listOf(24, 16, 8, 0).map { ((bits shr it) and 0xFF).toInt() }
    }

    private fun values(pid: Int, t: Double): List<Int>? {
        // Loop: pull away, cruise near 100 km/h, slow down for town, repeat every 4 minutes.
        val phase = (t % 240) / 240 * 2 * PI
        val speed = max(0.0, 55 - 50 * sin(phase + PI / 2) + 6 * sin(t / 7))
        val accel = -50 * sin(phase) * 2 * PI / 240 + 6 / 7.0 * kotlin.math.cos(t / 7)
        val gearRatio = when {
            speed < 15 -> 110.0; speed < 30 -> 60.0; speed < 50 -> 38.0; speed < 75 -> 28.0; else -> 23.0
        }
        val rpm = max(850.0, speed * gearRatio)
        val load = (18 + speed * 0.25 + accel * 120).coerceIn(0.0, 99.0).let { if (accel < -0.6) 0.0 else it }
        val maf = rpm / 60 * 1.9 / 2 * 1.2 * (0.55 + load / 180) // g/s: displacement x boost-ish density
        val coolant = 90 - 72 * exp(-t / 420)
        return when (pid) {
            0x04 -> listOf((load * 255 / 100).roundToInt())
            0x05 -> listOf((coolant + 40).roundToInt())
            0x0B -> listOf((100 + load * 1.1).roundToInt())
            0x0C -> (rpm * 4).roundToInt().let { listOf(it shr 8, it and 0xFF) }
            0x0D -> listOf(speed.roundToInt())
            0x0F -> listOf((18 + 40).toInt())
            0x10 -> (maf * 100).roundToInt().let { listOf(it shr 8, it and 0xFF) }
            0x11 -> listOf((load * 0.9 * 255 / 100).roundToInt())
            0x1F -> t.toInt().coerceAtMost(0xFFFF).let { listOf(it shr 8, it and 0xFF) }
            0x33 -> listOf(101)
            else -> null
        }
    }

    companion object {
        /** Stored as the drive's transport; queries use it to keep demo drives out of real figures. */
        const val DESCRIPTION = "Demo car"
        /** A made-up but well-formed Mk4 Jetta VIN (Puebla, 2004). */
        const val DEMO_VIN = "3VWSE69M74M000001"
        private const val FREEZE_FRAME_AT = 125.0
        private val SUPPORTED = setOf(0x01, 0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x1C, 0x1F, 0x20, 0x33)
    }
}
