package dev.johann.injector.core.vcds

import java.time.LocalDateTime
import java.time.Month
import java.util.Locale

/** One logged row: seconds since the log started, engine speed and injected quantity. */
data class VcdsRow(val seconds: Double, val rpm: Double, val injectionMg: Double)

data class VcdsLog(
    /** Wall-clock start from the first line (laptop local time), if present. */
    val start: LocalDateTime?,
    val rows: List<VcdsRow>,
)

class VcdsParseException(message: String) : Exception(message)

/**
 * Lenient reader for VCDS measuring-block CSV logs. The layout varies with VCDS version and with
 * the groups logged, so columns are found by name/unit instead of position:
 *
 * ```
 * Monday,03,November,2026,14:23:11:00000,VCDS Version: ...
 * ,Group A:,'001,,,,Group B:,'013
 * ,STAMP,Engine Speed,Injection Quantity,...
 * Marker,TIME,/min,mg/H,...
 * ,0.12,903,4.1,...
 * ```
 *
 * Engine speed: a column named like "engine speed"/"RPM" or with unit "/min".
 * Injection quantity: unit "mg/H" or "mg/str", or named like "quantity"/"inject"/"IQ".
 * Time: the nearest STAMP/TIME column to the left of the injection column.
 */
object VcdsLogParser {
    private val START = Regex("""^\w+day,(\d{1,2}),(\w+),(\d{4}),(\d{1,2}):(\d{2}):(\d{2})""", RegexOption.IGNORE_CASE)

    fun parse(text: String): VcdsLog {
        val lines = text.lineSequence().map { it.trimEnd('\r') }.toList()
        val start = lines.firstOrNull()?.let(::parseStart)
        val cells = lines.map { splitCsv(it) }

        // Header rows: names and units may sit on separate lines, so look at both together.
        var rpmCol = -1
        var iqCol = -1
        var timeCol = -1
        var dataFrom = -1
        for (i in cells.indices) {
            val window = cells.subList(i, minOf(i + 2, cells.size))
            val width = window.maxOf { it.size }
            fun label(c: Int) = window.joinToString(" ") { it.getOrNull(c).orEmpty() }.lowercase(Locale.ROOT)
            val rpm = (0 until width).firstOrNull { c -> label(c).let { "engine speed" in it || "rpm" in it || "/min" in it } } ?: continue
            // Prefer the unit or "quantity": groups also carry "Injection Start"/"Injection Timing".
            val iq = (0 until width).firstOrNull { c -> label(c).let { "mg/h" in it || "mg/str" in it || "quantity" in it } }
                ?: (0 until width).firstOrNull { c -> label(c).let { "inject" in it || "iq" in it.split(' ') } }
                ?: continue
            rpmCol = rpm
            iqCol = iq
            timeCol = (iq downTo 0).firstOrNull { c -> label(c).let { "stamp" in it || "time" in it } } ?: -1
            dataFrom = i + 1
            break
        }
        if (rpmCol < 0) throw VcdsParseException("No engine speed and injection quantity columns found. Log RPM and injected quantity (mg/stroke) in VCDS.")
        if (timeCol < 0) throw VcdsParseException("No STAMP/TIME column found next to the injection quantity.")

        val rows = cells.drop(dataFrom).mapNotNull { row ->
            val t = row.getOrNull(timeCol)?.toNumber() ?: return@mapNotNull null
            val rpm = row.getOrNull(rpmCol)?.toNumber() ?: return@mapNotNull null
            val iq = row.getOrNull(iqCol)?.toNumber() ?: return@mapNotNull null
            VcdsRow(t, rpm, iq)
        }
        if (rows.size < 10) throw VcdsParseException("Only ${rows.size} usable rows; log at least a few minutes of driving.")
        return VcdsLog(start, rows)
    }

    private fun parseStart(line: String): LocalDateTime? {
        val m = START.find(line) ?: return null
        val month = runCatching { Month.valueOf(m.groupValues[2].uppercase(Locale.ROOT)) }.getOrNull() ?: return null
        return LocalDateTime.of(m.groupValues[3].toInt(), month, m.groupValues[1].toInt(), m.groupValues[4].toInt(), m.groupValues[5].toInt(), m.groupValues[6].toInt())
    }

    private fun String.toNumber(): Double? = trim().trim('\'').toDoubleOrNull()

    private fun splitCsv(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quoted = false
        for (c in line) {
            when {
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { out += cur.toString().trim(); cur.clear() }
                else -> cur.append(c)
            }
        }
        out += cur.toString().trim()
        return out
    }
}
