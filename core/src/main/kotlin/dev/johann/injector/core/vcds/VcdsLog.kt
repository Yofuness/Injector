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

/** One logged field, timed by its own group's STAMP column. */
data class VcdsChannel(
    val name: String,
    val unit: String,
    /** Column of the STAMP this field belongs to; fields of one measuring group share it. */
    val group: Int,
    val seconds: DoubleArray,
    val values: DoubleArray,
) {
    private val label = "$name $unit".lowercase(Locale.ROOT)

    fun matches(vararg words: String) = words.any { it in label }

    /** Linear interpolation; null outside the logged range or across gaps over 3 s. */
    fun at(t: Double): Double? {
        if (seconds.isEmpty() || t < seconds.first() || t > seconds.last()) return null
        var lo = 0
        var hi = seconds.size - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (seconds[mid] <= t) lo = mid else hi = mid
        }
        if (seconds[hi] - seconds[lo] > 3.0) return null
        if (seconds[hi] == seconds[lo]) return values[lo]
        return values[lo] + (values[hi] - values[lo]) * (t - seconds[lo]) / (seconds[hi] - seconds[lo])
    }

    override fun equals(other: Any?) = this === other
    override fun hashCode() = System.identityHashCode(this)
    override fun toString() = "VcdsChannel($name [$unit], ${values.size} rows)"
}

/** Every field of a VCDS log, plus finders for the ones Injector cares about. */
data class VcdsTable(
    val start: LocalDateTime?,
    /** The ECU line from the header, e.g. "038 906 019 LM,ADVMB,1.9l R4 EDC G000SG 0604". */
    val ecu: String?,
    val channels: List<VcdsChannel>,
) {
    /** "Actual" beats "specified": groups often log both side by side. */
    private fun best(candidates: List<VcdsChannel>, near: VcdsChannel? = null): VcdsChannel? =
        candidates.sortedWith(
            compareBy<VcdsChannel> { if (near != null && it.group == near.group) 0 else 1 }
                .thenBy { if (it.matches("act")) 0 else 1 },
        ).firstOrNull()

    private val excludedSpecs = arrayOf("spec", "request", "limit", "target", "desired", "duty", "control", "n75")

    fun injection(): VcdsChannel? = best(
        channels.filter {
            (it.matches("quantity", "inject", "fuel") || it.unit.equals("mg/str", true)) &&
                !it.matches("start", "timing", "begin", "temp", "pump", "volt", *excludedSpecs) &&
                (it.unit.contains("mg", true) || it.unit.isBlank())
        },
    )

    fun rpm(near: VcdsChannel? = null): VcdsChannel? =
        best(channels.filter { it.matches("engine speed", "rpm", "/min") && !it.matches("vehicle", "idle") }, near)

    fun airMass(): VcdsChannel? =
        best(channels.filter { it.matches("air mass", "maf", "air flow") && !it.matches(*excludedSpecs) })

    fun boost(): VcdsChannel? = best(
        channels.filter {
            it.matches("boost", "charge pressure", "charge air pressure", "intake manifold pressure") &&
                !it.matches("temp", *excludedSpecs) && !it.unit.contains("%")
        },
    )

    fun vehicleSpeed(): VcdsChannel? =
        best(channels.filter { it.matches("vehicle speed", "km/h") && !it.matches("engine") })
}

class VcdsParseException(message: String) : Exception(message)

/**
 * Lenient reader for VCDS measuring-block CSV logs. The layout varies with VCDS version and with
 * the groups logged, so columns are found by name/unit instead of position:
 *
 * ```
 * Monday,03,November,2026,14:23:11:00000,VCDS Version: ...
 * 038 906 019 LM,ADVMB,1.9l R4 EDC G000SG  0604
 * ,Group A:,'001,,,,Group B:,'003
 * ,STAMP,Engine Speed,Injection Quantity,...,STAMP,Engine Speed,Air Mass (actual),...
 * Marker,TIME,/min,mg/H,...,TIME,/min,mg/H,...
 * ,0.12,903,4.1,...,0.31,905,402,...
 * ```
 *
 * Each field is timed by the nearest STAMP/TIME column to its left (its measuring group).
 */
object VcdsLogParser {
    private val START = Regex("""^\w+day,(\d{1,2}),(\w+),(\d{4}),(\d{1,2}):(\d{2}):(\d{2})""", RegexOption.IGNORE_CASE)

    fun parseTable(text: String): VcdsTable {
        val lines = text.lineSequence().map { it.trimEnd('\r') }.toList()
        val start = lines.firstOrNull()?.let(::parseStart)
        val cells = lines.map(::splitCsv)

        fun isStamp(cell: String) = cell.equals("STAMP", true) || cell.equals("TIME", true)
        val header = cells.indices.drop(1).firstOrNull { i -> cells[i].any(::isStamp) && cells[i].count { it.isNotBlank() } >= 2 }
            ?: throw VcdsParseException("No measuring-block header (STAMP/TIME columns) found. Is this a VCDS log CSV?")
        val names = cells[header]
        val hasUnits = cells.getOrNull(header + 1)?.firstOrNull()?.equals("Marker", true) == true ||
            cells.getOrNull(header + 1)?.any(::isStamp) == true
        val units = if (hasUnits) cells[header + 1] else emptyList()
        val dataRows = cells.drop(header + if (hasUnits) 2 else 1)
        val ecu = lines.getOrNull(1)?.takeIf { header > 1 && it.isNotBlank() && !it.contains("Group", true) }?.trim()

        val width = maxOf(names.size, units.size)
        val stampCols = (0 until width).filter { c -> isStamp(names.getOrNull(c).orEmpty()) || isStamp(units.getOrNull(c).orEmpty()) }
        val channels = (0 until width).mapNotNull { c ->
            if (c in stampCols) return@mapNotNull null
            val name = names.getOrNull(c).orEmpty().trim()
            val unit = units.getOrNull(c).orEmpty().trim()
            if (name.isBlank() && unit.isBlank()) return@mapNotNull null
            val stamp = stampCols.lastOrNull { it < c } ?: return@mapNotNull null
            val t = mutableListOf<Double>()
            val v = mutableListOf<Double>()
            for (row in dataRows) {
                val time = row.getOrNull(stamp)?.toNumber() ?: continue
                val value = row.getOrNull(c)?.toNumber() ?: continue
                t += time
                v += value
            }
            if (v.isEmpty()) null else VcdsChannel(name.ifBlank { unit }, unit, stamp, t.toDoubleArray(), v.toDoubleArray())
        }
        if (channels.isEmpty()) throw VcdsParseException("The log has a header but no numeric data rows.")
        return VcdsTable(start, ecu, channels)
    }

    /** RPM + injected quantity rows, for aligning against a drive the app logged at the same time. */
    fun parse(text: String): VcdsLog {
        val table = parseTable(text)
        val iq = table.injection()
            ?: throw VcdsParseException("No injected quantity column found. Log the group with Injection Quantity (mg/H) in VCDS.")
        val rpm = table.rpm(near = iq)
            ?: throw VcdsParseException("No engine speed column found.")
        val rows = iq.seconds.indices.mapNotNull { i ->
            val t = iq.seconds[i]
            rpm.at(t)?.let { VcdsRow(t, it, iq.values[i]) }
        }
        if (rows.size < 10) throw VcdsParseException("Only ${rows.size} usable rows; log at least a few minutes of driving.")
        return VcdsLog(table.start, rows)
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
