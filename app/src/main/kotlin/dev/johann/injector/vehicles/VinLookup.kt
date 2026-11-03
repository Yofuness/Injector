package dev.johann.injector.vehicles

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** The fields of NHTSA's answer the details screen uses. */
data class VinDetails(
    val make: String?,
    val model: String?,
    val modelYear: Int?,
    val trim: String?,
    val body: String?,
    val engine: String?,
    val displacementCc: Int?,
    val cylinders: Int?,
    val fuelType: String?,
    val plant: String?,
    /** The whole answer, stored so other fields can be shown later without asking again. */
    val raw: String,
)

/**
 * NHTSA vPIC VIN decoder (free, no account). The only network call in the app, and only when
 * "Look up online" is tapped: it sends the VIN to the US government service.
 */
class VinLookup(private val baseUrl: String = "https://vpic.nhtsa.dot.gov/api/vehicles/DecodeVinValuesExtended/") {
    suspend fun lookup(vin: String): VinDetails = withContext(Dispatchers.IO) {
        val connection = URL("$baseUrl$vin?format=json").openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        try {
            check(connection.responseCode == 200) { "VIN lookup failed (HTTP ${connection.responseCode})" }
            parse(connection.inputStream.bufferedReader().readText())
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        fun parse(json: String): VinDetails {
            val r = JSONObject(json).getJSONArray("Results").getJSONObject(0)
            fun field(name: String) = r.optString(name).trim().takeIf { it.isNotEmpty() && it != "Not Applicable" && it != "0" }
            val litres = field("DisplacementL")?.toDoubleOrNull()
            val cc = field("DisplacementCC")?.toDoubleOrNull()?.toInt() ?: litres?.let { (it * 1000).toInt() }
            val engineParts = listOfNotNull(
                field("EngineModel"),
                litres?.let { "%.1f L".format(it) },
                field("FuelTypePrimary")?.let { if (it.contains("Diesel", true)) "diesel" else it.lowercase() },
                field("Turbo")?.takeIf { it.equals("Yes", true) }?.let { "turbo" },
            )
            return VinDetails(
                make = field("Make")?.lowercase()?.replaceFirstChar { it.uppercase() },
                model = field("Model"),
                modelYear = field("ModelYear")?.toIntOrNull(),
                trim = field("Trim"),
                body = field("BodyClass"),
                engine = engineParts.joinToString(" ").takeIf { it.isNotBlank() },
                displacementCc = cc,
                cylinders = field("EngineCylinders")?.toIntOrNull(),
                fuelType = field("FuelTypePrimary"),
                plant = listOfNotNull(field("PlantCity"), field("PlantCountry")).joinToString(", ").takeIf { it.isNotBlank() },
                raw = json,
            )
        }
    }
}
