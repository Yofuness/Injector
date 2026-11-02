package dev.johann.injector.fillups

import dev.johann.injector.core.fuel.DistanceCalibration
import dev.johann.injector.core.fuel.DistanceFactors
import dev.johann.injector.core.fuel.DriveSummary
import dev.johann.injector.core.fuel.FillUp
import dev.johann.injector.core.fuel.FuelSource
import dev.johann.injector.core.fuel.ModelChoice
import dev.johann.injector.core.fuel.Tank
import dev.johann.injector.core.fuel.TankLearning
import dev.johann.injector.data.DriveDao
import dev.johann.injector.data.DriveEntity
import dev.johann.injector.data.FillUpDao
import dev.johann.injector.data.FillUpEntity
import dev.johann.injector.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn

/** Everything the Fill-ups tab and the tank average need, derived from fill-ups + logged drives. */
data class FillUpOverview(
    val fills: List<FillUp> = emptyList(),
    /** Complete tanks, newest first. */
    val tanks: List<Tank> = emptyList(),
    val factors: DistanceFactors = DistanceFactors(),
    val correction: Double? = null,
    /** Which estimate is shown (load × RPM or the VCDS model) and the evidence for it. */
    val model: ModelChoice = ModelChoice(FuelSource.LOAD, 0),
    /** Finished drives in the tank being driven now (for the tank average). */
    val currentTankLiters: Double = 0.0,
    val currentTankKm: Double = 0.0,
    val currentTankStart: Long? = null,
)

class FillUpRepository(
    private val fillDao: FillUpDao,
    private val driveDao: DriveDao,
    private val settings: SettingsRepository,
    scope: CoroutineScope,
) {
    val overview: StateFlow<FillUpOverview> = combine(fillDao.all(), driveDao.estimatedDrives(), settings.settings) { fills, drives, s ->
        compute(fills.map { it.toModel() }, drives.map { it.toSummary() }, s.vcdsCalibratedAt, s.vcdsModel != null)
    }.stateIn(scope, SharingStarted.Eagerly, FillUpOverview())

    suspend fun add(fill: FillUpEntity) {
        fillDao.insert(fill)
        relearn()
    }

    suspend fun delete(id: Long) {
        fillDao.delete(id)
        relearn()
    }

    /** Push freshly learned factors into settings, where the next drive picks them up. */
    suspend fun relearn() {
        val s = settings.current()
        val o = compute(
            fillDao.all().first().map { it.toModel() },
            driveDao.estimatedDrives().first().map { it.toSummary() },
            s.vcdsCalibratedAt,
            s.vcdsModel != null,
        )
        settings.update {
            it.copy(
                fuelCorrection = o.correction ?: 1.0,
                useVcds = o.model.source == FuelSource.VCDS,
                speedPidFactor = o.factors.speedPid,
                odometerFactor = o.factors.odometer,
            )
        }
    }

    companion object {
        fun compute(fills: List<FillUp>, drives: List<DriveSummary>, calibratedSince: Long = 0, hasVcdsModel: Boolean = false): FillUpOverview {
            val tanks = TankLearning.tanks(fills, drives)
            val factors = DistanceCalibration.factors(tanks, drives)
            val model = TankLearning.chooseModel(tanks, factors, hasVcdsModel)
            val start = TankLearning.currentTankStart(fills)
            val current = if (start != null) drives.filter { it.startedAt >= start } else emptyList()
            return FillUpOverview(
                fills = fills,
                tanks = tanks.reversed(),
                factors = factors,
                correction = TankLearning.correction(tanks, factors, calibratedSince, model.source),
                model = model,
                currentTankLiters = current.sumOf { it.fuelLiters },
                currentTankKm = current.sumOf { it.speedKm } * factors.speedPid,
                currentTankStart = start,
            )
        }

        fun FillUpEntity.toModel() = FillUp(id, atMillis, liters, tripKm, full, totalPrice, odometerKm)

        fun DriveEntity.toSummary() =
            DriveSummary(startedAt, fuelLiters ?: 0.0, distanceKm ?: 0.0, fuelCorrection ?: 1.0, gpsKm, loadLiters, vcdsLiters)
    }
}
