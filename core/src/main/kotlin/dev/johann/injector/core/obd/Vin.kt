package dev.johann.injector.core.obd

/** What can be read straight out of a VIN, without looking anything up. */
data class VinInfo(
    val vin: String,
    val maker: String?,
    val country: String?,
    val modelYear: Int?,
    /** Manufacturer's model code; for VW, characters 7–8 (e.g. "9M" = Jetta Mk4). */
    val modelCode: String?,
    val modelName: String?,
    val plant: String?,
    /** North American check digit (position 9); null where the region doesn't use one. */
    val checkDigitOk: Boolean?,
)

object Vin {
    private val VALID = Regex("^[A-HJ-NPR-Z0-9]{17}$")

    fun isValid(vin: String) = VALID.matches(vin)

    /**
     * VIN from a mode 09 PID 02 reply. CAN sends one multi-frame message (`49 02 01` + 17
     * bytes, joined by [ObdMessages.parse]); K-line sends five messages `49 02 0N` + 4 bytes,
     * the first one zero-padded.
     */
    fun parse(messages: List<IntArray>): String? {
        val parts = messages.filter { it.size >= 3 && it[0] == 0x49 && it[1] == 0x02 }
        if (parts.isEmpty()) return null
        val bytes = if (parts.size == 1) {
            parts.single().drop(3)
        } else {
            parts.sortedBy { it[2] }.flatMap { it.drop(3) }
        }
        val text = bytes.filter { it in 0x30..0x5A }.joinToString("") { it.toChar().toString() }
        return text.takeLast(17).takeIf(::isValid)
    }

    private val TRANSLIT = mapOf(
        'A' to 1, 'B' to 2, 'C' to 3, 'D' to 4, 'E' to 5, 'F' to 6, 'G' to 7, 'H' to 8,
        'J' to 1, 'K' to 2, 'L' to 3, 'M' to 4, 'N' to 5, 'P' to 7, 'R' to 9,
        'S' to 2, 'T' to 3, 'U' to 4, 'V' to 5, 'W' to 6, 'X' to 7, 'Y' to 8, 'Z' to 9,
    )
    private val WEIGHTS = intArrayOf(8, 7, 6, 5, 4, 3, 2, 10, 0, 9, 8, 7, 6, 5, 4, 3, 2)

    /** The check digit position 9 should hold. */
    fun checkDigit(vin: String): Char {
        val sum = vin.withIndex().sumOf { (i, c) -> (if (c.isDigit()) c - '0' else TRANSLIT.getValue(c)) * WEIGHTS[i] }
        return (sum % 11).let { if (it == 10) 'X' else '0' + it }
    }

    private val WMI = mapOf(
        "3VW" to ("Volkswagen" to "Mexico"), "WVW" to ("Volkswagen" to "Germany"), "1VW" to ("Volkswagen" to "USA"),
        "WVG" to ("Volkswagen" to "Germany"), "9BW" to ("Volkswagen" to "Brazil"), "WV1" to ("Volkswagen Commercial" to "Germany"),
        "WV2" to ("Volkswagen Commercial" to "Germany"), "WAU" to ("Audi" to "Germany"), "TRU" to ("Audi" to "Hungary"),
        "TMB" to ("Škoda" to "Czechia"), "VSS" to ("SEAT" to "Spain"), "WBA" to ("BMW" to "Germany"),
        "WDB" to ("Mercedes-Benz" to "Germany"), "1G1" to ("Chevrolet" to "USA"), "1FA" to ("Ford" to "USA"),
        "1FT" to ("Ford" to "USA"), "2HG" to ("Honda" to "Canada"), "JHM" to ("Honda" to "Japan"),
        "JT2" to ("Toyota" to "Japan"), "2T1" to ("Toyota" to "Canada"), "JN1" to ("Nissan" to "Japan"),
    )
    private val COUNTRY_BY_FIRST = mapOf(
        '1' to "USA", '4' to "USA", '5' to "USA", '2' to "Canada", '3' to "Mexico", 'J' to "Japan", 'K' to "South Korea",
        'S' to "United Kingdom", 'V' to "France/Spain", 'W' to "Germany", 'Y' to "Sweden/Finland", 'Z' to "Italy", '9' to "Brazil",
    )
    private val VW_MODELS = mapOf(
        "9M" to "Jetta (Mk4)", "1J" to "Golf / Bora / Jetta (Mk4)", "1K" to "Golf / Jetta (Mk5)", "AJ" to "Jetta (Mk5)",
        "5K" to "Golf (Mk6)", "16" to "Jetta (Mk6)", "AU" to "Golf (Mk7)", "BU" to "Jetta (Mk7)", "1Y" to "New Beetle (convertible)",
        "1C" to "New Beetle", "3B" to "Passat (B5)", "3C" to "Passat (B6/B7)", "7L" to "Touareg", "5N" to "Tiguan",
    )
    private val VW_PLANTS = mapOf(
        'M' to "Puebla, Mexico", 'W' to "Wolfsburg, Germany", 'B' to "Brussels, Belgium", 'E' to "Emden, Germany",
        'P' to "Mosel, Germany", 'H' to "Hannover, Germany", 'K' to "Osnabrück, Germany", 'V' to "Westmoreland, USA",
        'C' to "Chattanooga, USA", 'G' to "Graz, Austria", 'X' to "Poznań, Poland",
    )
    private const val YEAR_CODES = "ABCDEFGHJKLMNPRSTVWXY123456789"

    fun decode(vin: String): VinInfo {
        val wmi = vin.take(3)
        val (maker, country) = WMI[wmi] ?: (null to COUNTRY_BY_FIRST[vin[0]])
        val yearIndex = YEAR_CODES.indexOf(vin[9])
        // The year letters repeat every 30 years. North American VINs mark 2010+ with a letter
        // in position 7; elsewhere assume the most recent cycle that isn't in the future.
        val modelYear = if (yearIndex < 0) null else {
            val early = 1980 + yearIndex
            val northAmerica = vin[0] in "12345"
            when {
                northAmerica && vin[6].isLetter() -> early + 30
                northAmerica -> early
                early + 30 <= java.time.Year.now().value + 1 -> early + 30
                else -> early
            }
        }
        val vw = maker?.startsWith("Volkswagen") == true || maker == "Audi"
        val modelCode = if (vw) vin.substring(6, 8) else null
        return VinInfo(
            vin = vin,
            maker = maker,
            country = country,
            modelYear = modelYear,
            modelCode = modelCode,
            modelName = modelCode?.let { VW_MODELS[it] },
            plant = if (vw) VW_PLANTS[vin[10]] else null,
            checkDigitOk = if (vin[0] in "12345") checkDigit(vin) == vin[8] else null,
        )
    }
}
