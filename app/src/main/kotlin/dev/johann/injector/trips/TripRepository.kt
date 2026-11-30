package dev.johann.injector.trips

import dev.johann.injector.data.DriveDao
import dev.johann.injector.data.DriveEntity
import dev.johann.injector.fillups.FillUpOverview
import dev.johann.injector.fillups.FillUpRepository
import dev.johann.injector.fillups.FillUpRepository.Companion.toSummary
import dev.johann.injector.vehicles.VehicleRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class Trip(
    val id: Long,
    val startedAt: Long,
    val endedAt: Long,
    val km: Double?,
    val liters: Double?,
    /** Price per litre of the fill-up that fuelled it; null when no fill-up has a price. */
    val pricePerLiter: Double?,
) {
    val minutes: Long get() = (endedAt - startedAt) / 60_000
    val lPer100Km: Double? get() = if (km != null && liters != null && km >= 0.1) liters / km * 100 else null
    val cost: Double? get() = if (liters != null && pricePerLiter != null) liters * pricePerLiter else null
}

data class TripTotals(val count: Int, val km: Double, val liters: Double, val cost: Double?) {
    val lPer100Km: Double? get() = if (km >= 0.1) liters / km * 100 else null

    companion object {
        fun of(trips: List<Trip>): TripTotals {
            val costs = trips.mapNotNull { it.cost }
            return TripTotals(trips.size, trips.sumOf { it.km ?: 0.0 }, trips.sumOf { it.liters ?: 0.0 }, costs.takeIf { it.isNotEmpty() }?.sum())
        }
    }
}

data class TripDay(val date: LocalDate, val trips: List<Trip>) {
    val totals: TripTotals get() = TripTotals.of(trips)
}

data class TripLog(val days: List<TripDay> = emptyList(), val last30Days: TripTotals = TripTotals(0, 0.0, 0.0, null))

/** The active vehicle's finished drives as trips, re-estimated with the calibration of the tank each was driven in. */
class TripRepository(driveDao: DriveDao, vehicles: VehicleRepository, fillUps: FillUpRepository, scope: CoroutineScope) {
    @OptIn(ExperimentalCoroutinesApi::class)
    val log: StateFlow<TripLog> = vehicles.active.filterNotNull()
        .distinctUntilChangedBy { it.id }
        .flatMapLatest { v -> combine(driveDao.finishedDrives(v.id), fillUps.overview) { drives, o -> build(drives, o) } }
        .stateIn(scope, SharingStarted.Eagerly, TripLog())

    companion object {
        private const val DAY = 86_400_000L

        fun build(drives: List<DriveEntity>, o: FillUpOverview, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): TripLog {
            val priced = o.fills.filter { it.totalPrice != null && it.liters > 0 }.sortedBy { it.atMillis }
            val trips = drives.sortedByDescending { it.startedAt }.map { d ->
                val summary = d.toSummary()
                // The chosen model's raw litres × the correction of the tank the drive was in, so a
                // finished tank's trips agree with its pump litres and stay put as later tanks are
                // learned. Before the first tank and in the one being driven: the current correction.
                // A drive without that model's litres (VCDS model applied after it) keeps what was shown.
                val correction = o.tankCorrections.firstOrNull { d.startedAt >= it.startMillis && d.startedAt < it.endMillis }?.correction
                    ?: o.correction ?: 1.0
                val liters = d.fuelLiters?.let { shown -> summary.litersFor(o.model.source)?.times(correction) ?: shown }
                // Not GPS: on Johann's phone it misses most short drives and reads 5–17 % low on long
                // ones, while the speed PID matches the trip odometer within 1 %.
                val km = d.distanceKm?.times(o.kmFactorAt(d.startedAt))
                // The fuel in the tank came from the last fill-up before the drive.
                val fill = priced.lastOrNull { it.atMillis <= d.startedAt } ?: priced.firstOrNull()
                Trip(d.id, d.startedAt, d.endedAt ?: d.startedAt, km, liters, fill?.let { it.totalPrice!! / it.liters })
            }
            val days = trips.groupBy { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() }
                .map { (date, list) -> TripDay(date, list) }
            return TripLog(days, TripTotals.of(trips.filter { it.startedAt >= now - 30 * DAY }))
        }
    }
}
