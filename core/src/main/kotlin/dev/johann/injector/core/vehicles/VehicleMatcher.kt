package dev.johann.injector.core.vehicles

/** What the matcher needs to know about each stored vehicle. */
data class KnownVehicle(val id: Long, val vin: String?, val carBluetoothAddress: String?)

sealed interface VehicleMatch {
    /** An existing vehicle. [learnVin]: it had no VIN yet; store the one just read. */
    data class Existing(val id: Long, val learnVin: Boolean = false) : VehicleMatch

    /** A VIN nobody has: create a vehicle for it so its data stays separate. */
    data class New(val vin: String) : VehicleMatch
}

/**
 * Which vehicle a drive belongs to. One adapter moves between cars, so the adapter can't tell
 * them apart. In order: the VIN (if the ECU sends one), the car Bluetooth that started the
 * drive, the vehicle that was active.
 */
object VehicleMatcher {
    fun match(vin: String?, carAddress: String?, activeId: Long, vehicles: List<KnownVehicle>): VehicleMatch {
        val byCar = carAddress?.let { a -> vehicles.firstOrNull { it.carBluetoothAddress.equals(a, ignoreCase = true) } }
        val guess = byCar ?: vehicles.firstOrNull { it.id == activeId } ?: vehicles.first()
        if (vin == null) return VehicleMatch.Existing(guess.id)

        vehicles.firstOrNull { it.vin == vin }?.let { return VehicleMatch.Existing(it.id) }
        // First VIN seen for the car we expected (e.g. the Jetta before it reported one).
        if (guess.vin == null) return VehicleMatch.Existing(guess.id, learnVin = true)
        return VehicleMatch.New(vin)
    }
}
