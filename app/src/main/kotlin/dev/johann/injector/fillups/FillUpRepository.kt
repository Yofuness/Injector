package dev.johann.injector.fillups

import dev.johann.injector.core.fuel.DistanceFactors
import dev.johann.injector.core.fuel.DriveSummary
import dev.johann.injector.core.fuel.FillUp
import dev.johann.injector.core.fuel.FuelSource
import dev.johann.injector.core.fuel.ModelChoice
import dev.johann.injector.core.fuel.PeriodCorrection
import dev.johann.injector.core.fuel.SpeedCalibration
import dev.johann.injector.core.fuel.SpeedCalibrations
import dev.johann.injector.core.fuel.Tank
import dev.johann.injector.core.fuel.TankLearning
import dev.johann.injector.data.DriveDao
import dev.johann.injector.data.DriveEntity
import dev.johann.injector.data.FillUpDao
import dev.johann.injector.data.FillUpEntity
import dev.johann.injector.vehicles.VehicleRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn

/** Everything the Fill-ups tab and the tank average need, derived from fill-ups + logged drives. */
data class FillUpOverview(
    val fills: List<FillUp> = emptyList(),
    /** Complete tanks, newest first. */
    val tanks: List<Tank> = emptyList(),
    /** Speed calibrations by date; tanks and drives are already scaled by them. */
    val calibrations: List<SpeedCalibration> = emptyList(),
    val correction: Double? = null,
    /** Per complete tank, for past drives: each tank's own correction (see [TankLearning.tankCorrections]). */
    val tankCorrections: List<PeriodCorrection> = emptyList(),
    /** Which estimate is shown (load × RPM or the VCDS model) and the evidence for it. */
    val model: ModelChoice = ModelChoice(FuelSource.LOAD, 0),
    /** Finished drives in the tank being driven now (for the tank average). */
    val currentTankLiters: Double = 0.0,
    val currentTankKm: Double = 0.0,
    val currentTankStart: Long? = null,
) {
    /** Speed-PID (and trip-meter) km → real km for something that happened at [millis]. */
    fun kmFactorAt(millis: Long): Double = SpeedCalibrations.factorAt(calibrations, millis)
}

/** Fill-ups and learning for the active vehicle; every vehicle learns from its own tanks only. */
class FillUpRepository(
    private val fillDao: FillUpDao,
    private val driveDao: DriveDao,
    private val vehicles: VehicleRepository,
    scope: CoroutineScope,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    val overview: StateFlow<FillUpOverview> = vehicles.active.filterNotNull()
        .distinctUntilChanged { a, b -> a.id == b.id && a.vcdsCalibratedAt == b.vcdsCalibratedAt && a.vcdsModel == b.vcdsModel && a.speedCalibrations == b.speedCalibrations }
        .flatMapLatest { v ->
            combine(fillDao.all(v.id), driveDao.estimatedDrives(v.id)) { fills, drives ->
                compute(fills.map { it.toModel() }, drives.map { it.toSummary() }, v.vcdsCalibratedAt, v.vcdsModel != null, v.calibrations)
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, FillUpOverview())

    /** Adds to the active vehicle. */
    suspend fun add(fill: FillUpEntity) {
        val id = vehicles.current().id
        fillDao.insert(fill.copy(vehicleId = id))
        relearn(id)
    }

    suspend fun delete(id: Long) {
        fillDao.delete(id)
        relearn(vehicles.current().id)
    }

    /** Push freshly learned factors onto the vehicle, where its next drive picks them up. */
    suspend fun relearn(vehicleId: Long) {
        val v = vehicles.get(vehicleId) ?: return
        val o = compute(
            fillDao.all(vehicleId).first().map { it.toModel() },
            driveDao.estimatedDrives(vehicleId).first().map { it.toSummary() },
            v.vcdsCalibratedAt,
            v.vcdsModel != null,
            v.calibrations,
        )
        vehicles.update(vehicleId) {
            it.copy(
                fuelCorrection = o.correction ?: 1.0,
                useVcds = o.model.source == FuelSource.VCDS,
            )
        }
    }

    companion object {
        fun compute(
            rawFills: List<FillUp>,
            rawDrives: List<DriveSummary>,
            calibratedSince: Long = 0,
            hasVcdsModel: Boolean = false,
            calibrations: List<SpeedCalibration> = emptyList(),
        ): FillUpOverview {
            // Real km throughout, each by the calibration in force then (tyres change). Stored km stay raw.
            val f = { at: Long -> SpeedCalibrations.factorAt(calibrations, at) }
            val fills = rawFills.map { it.copy(tripKm = it.tripKm * f(it.atMillis)) }
            val drives = rawDrives.map { it.copy(speedKm = it.speedKm * f(it.startedAt)) }
            val tanks = TankLearning.tanks(fills, drives)
            val model = TankLearning.chooseModel(tanks, DistanceFactors(), hasVcdsModel)
            val start = TankLearning.currentTankStart(fills)
            val current = if (start != null) drives.filter { it.startedAt >= start } else emptyList()
            return FillUpOverview(
                fills = fills,
                tanks = tanks.reversed(),
                calibrations = calibrations,
                correction = TankLearning.correction(tanks, sinceMillis = calibratedSince, source = model.source),
                tankCorrections = TankLearning.tankCorrections(tanks, sinceMillis = calibratedSince, source = model.source),
                model = model,
                currentTankLiters = current.sumOf { it.fuelLiters },
                currentTankKm = current.sumOf { it.speedKm },
                currentTankStart = start,
            )
        }

        fun FillUpEntity.toModel() = FillUp(id, atMillis, liters, tripKm, full, totalPrice, odometerKm)

        fun DriveEntity.toSummary() =
            DriveSummary(startedAt, fuelLiters ?: 0.0, distanceKm ?: 0.0, fuelCorrection ?: 1.0, gpsKm, loadLiters, vcdsLiters)
    }
}
