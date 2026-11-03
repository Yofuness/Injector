package dev.johann.injector.vehicles

import dev.johann.injector.DebugLog
import dev.johann.injector.core.obd.Vin
import dev.johann.injector.core.vehicles.KnownVehicle
import dev.johann.injector.data.SettingsRepository
import dev.johann.injector.data.VehicleDao
import dev.johann.injector.data.VehicleDriveStats
import dev.johann.injector.data.VehicleEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class VehicleRepository(
    private val dao: VehicleDao,
    private val settings: SettingsRepository,
    scope: CoroutineScope,
) {
    private val ready = CompletableDeferred<Unit>()

    val vehicles: StateFlow<List<VehicleEntity>> = dao.all().stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The vehicle the app shows; null only for a moment on first start. */
    val active: StateFlow<VehicleEntity?> = combine(vehicles, settings.settings) { list, s ->
        list.firstOrNull { it.id == s.activeVehicleId } ?: list.firstOrNull()
    }.stateIn(scope, SharingStarted.Eagerly, null)

    init {
        scope.launch {
            ensureFirstVehicle()
            ready.complete(Unit)
        }
    }

    /**
     * Before vehicles existed everything belonged to one car: make it vehicle 1 (old drives and
     * fill-ups already point there) and move the per-car settings onto it, once.
     */
    private suspend fun ensureFirstVehicle() {
        if (dao.list().isEmpty()) dao.insert(VehicleEntity(id = 1, name = FIRST_NAME))
        val moved = settings.migrateLegacyCarSettings { transform ->
            dao.get(1)?.let { dao.update(transform(it)) }
        }
        if (moved) DebugLog.i("Vehicles", "moved the existing calibration onto vehicle 1")
    }

    suspend fun list(): List<VehicleEntity> {
        ready.await()
        return dao.list()
    }

    suspend fun get(id: Long): VehicleEntity? {
        ready.await()
        return dao.get(id)
    }

    /** The active vehicle, read fresh from the database. */
    suspend fun current(): VehicleEntity {
        ready.await()
        val id = settings.current().activeVehicleId
        return dao.get(id) ?: dao.list().first()
    }

    suspend fun update(id: Long, transform: (VehicleEntity) -> VehicleEntity) {
        ready.await()
        dao.get(id)?.let { dao.update(transform(it)) }
    }

    suspend fun setActive(id: Long) {
        settings.update { it.copy(activeVehicleId = id) }
    }

    /** New vehicle; a VIN fills in what can be decoded offline. */
    suspend fun create(name: String, vin: String? = null): Long {
        ready.await()
        val info = vin?.let(Vin::decode)
        return dao.insert(
            VehicleEntity(
                name = name,
                vin = vin,
                make = info?.maker,
                model = info?.modelName,
                modelYear = info?.modelYear,
            ),
        )
    }

    /** Deletes a vehicle with all its drives and fill-ups. The last vehicle can't be deleted. */
    suspend fun delete(id: Long): Boolean {
        ready.await()
        val all = dao.list()
        if (all.size <= 1) return false
        dao.deleteDrives(id)
        dao.deleteFillUps(id)
        dao.delete(id)
        if (settings.current().activeVehicleId == id) setActive(all.first { it.id != id }.id)
        return true
    }

    fun stats(id: Long): Flow<VehicleDriveStats> = dao.stats(id)

    suspend fun known(): List<KnownVehicle> = list().map { KnownVehicle(it.id, it.vin, it.carBluetoothAddress) }

    companion object {
        const val FIRST_NAME = "My car"
    }
}
