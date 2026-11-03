package dev.johann.injector.connection

import java.text.DateFormat
import java.util.Date

/** How the phone talks to the adapter over Bluetooth, as label/value rows for the debug screen. */
data class BluetoothLink(val rows: List<Pair<String, String>>) {
    /** One `label=value` per line, for settings. */
    fun serialize(): String = rows.joinToString("\n") { "${it.first}=${it.second.replace("\n", " ")}" }

    companion object {
        fun parse(text: String?): BluetoothLink? = text?.lines()?.mapNotNull { line ->
            line.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
        }?.takeIf { it.isNotEmpty() }?.let(::BluetoothLink)

        /** Default addresses cheap clone modules ship with; every unit of that batch shares it. */
        private val PLACEHOLDER_ADDRESSES = setOf("01:23:45:67:89:BA", "00:1D:A5:68:98:8B", "11:22:33:44:55:66", "AA:BB:CC:11:22:33")

        /** android.bluetooth.BluetoothDevice.DEVICE_TYPE_* */
        fun radio(deviceType: Int) = when (deviceType) {
            1 -> "Classic Bluetooth (BR/EDR)"
            2 -> "Bluetooth Low Energy"
            3 -> "Dual mode (Classic + LE)"
            else -> "Unknown (not in the phone's cache)"
        }

        /** Major class from the Class of Device (bits 8–12). */
        fun deviceClass(cod: Int): String {
            val major = when (cod and 0x1F00) {
                0x0100 -> "Computer"; 0x0200 -> "Phone"; 0x0300 -> "Network"; 0x0400 -> "Audio/video"
                0x0500 -> "Peripheral"; 0x0600 -> "Imaging"; 0x0700 -> "Wearable"; 0x0800 -> "Toy"; 0x0900 -> "Health"
                0x1F00 -> "Uncategorised (factory default)"
                else -> "Miscellaneous"
            }
            return "$major (0x%06X)".format(cod)
        }

        /** Short names for SDP service UUIDs of the 0000xxxx-0000-1000-8000-00805F9B34FB family. */
        fun service(uuid: String): String {
            val u = uuid.uppercase()
            val short = if (u.endsWith("-0000-1000-8000-00805F9B34FB") && u.startsWith("0000")) u.substring(4, 8) else return uuid
            return when (short) {
                "1101" -> "Serial Port (1101)"
                "1200" -> "PnP information (1200)"
                "1108", "1112" -> "Headset ($short)"
                "110B", "110A" -> "Audio ($short)"
                else -> "0x$short"
            }
        }

        fun describe(
            name: String,
            address: String,
            deviceType: Int,
            classOfDevice: Int?,
            method: String,
            channel: Int?,
            maxTxBytes: Int?,
            maxRxBytes: Int?,
            services: List<String>,
            atMillis: Long,
        ) = BluetoothLink(
            listOfNotNull(
                "Adapter" to name,
                "Address" to address + if (address.uppercase() in PLACEHOLDER_ADDRESSES) " (factory placeholder: many clones share it)" else "",
                "Radio" to radio(deviceType),
                "Profile" to "Serial Port Profile (SPP) over RFCOMM",
                channel?.let { "RFCOMM channel" to it.toString() },
                "Connected via" to method,
                if (maxTxBytes != null && maxRxBytes != null) "Packet size" to "$maxTxBytes / $maxRxBytes bytes (send / receive)" else null,
                classOfDevice?.let { "Device class" to deviceClass(it) },
                services.takeIf { it.isNotEmpty() }?.let { s -> "Services" to s.map(::service).distinct().joinToString(", ") },
                "Checked" to DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(atMillis)),
            ),
        )
    }
}
