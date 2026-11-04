package dev.johann.injector

import dev.johann.injector.core.fuel.DistanceFactors
import dev.johann.injector.core.fuel.FillUp
import dev.johann.injector.core.fuel.FuelSource
import dev.johann.injector.core.fuel.ModelChoice
import dev.johann.injector.data.DriveEntity
import dev.johann.injector.fillups.FillUpOverview
import dev.johann.injector.trips.TripRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class TripRepositoryTest {
    private val t0 = LocalDate.of(2026, 11, 2).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    private val hour = 3_600_000L
    private val day = 24 * hour

    private fun drive(id: Long, at: Long, liters: Double?, km: Double?, correction: Double = 1.0, gpsKm: Double? = null, vcds: Double? = null) =
        DriveEntity(
            id = id, startedAt = at, endedAt = at + 20 * 60_000, transport = "BLUETOOTH",
            fuelLiters = liters, distanceKm = km, fuelCorrection = correction, gpsKm = gpsKm,
            loadLiters = liters?.div(correction), vcdsLiters = vcds,
        )

    private fun build(drives: List<DriveEntity>, o: FillUpOverview = FillUpOverview()) =
        TripRepository.build(drives, o, now = t0 + 2 * day, zone = ZoneOffset.UTC)

    @Test fun `past trips use the current correction and distance factor`() {
        // Logged before any fill-up (×1.0); the app has since learned ×1.1 and a 2 % slow speedometer.
        val o = FillUpOverview(correction = 1.1, factors = DistanceFactors(speedPid = 1.02))
        val trip = build(listOf(drive(1, t0, 2.0, 30.0)), o).days.single().trips.single()
        assertEquals(2.2, trip.liters!!, 1e-9)
        assertEquals(30.6, trip.km!!, 1e-9)
        assertEquals(2.2 / 30.6 * 100, trip.lPer100Km!!, 1e-9)
        assertEquals(20, trip.minutes)
    }

    @Test fun `GPS distance wins over the speed PID`() {
        val o = FillUpOverview(factors = DistanceFactors(speedPid = 1.02))
        assertEquals(31.5, build(listOf(drive(1, t0, 2.0, 30.0, gpsKm = 31.5)), o).days.single().trips.single().km!!, 1e-9)
    }

    @Test fun `VCDS model without litres for an old drive keeps what was shown`() {
        val o = FillUpOverview(correction = 0.9, model = ModelChoice(FuelSource.VCDS, 2))
        val trips = build(listOf(drive(1, t0, 2.0, 30.0, correction = 1.05), drive(2, t0 + hour, 2.0, 30.0, vcds = 2.5)), o).days.single().trips
        assertEquals(2.25, trips.first { it.id == 2L }.liters!!, 1e-9)
        assertEquals(2.0, trips.first { it.id == 1L }.liters!!, 1e-9)
    }

    @Test fun `cost comes from the fill-up before the drive, or the first priced one`() {
        val o = FillUpOverview(
            fills = listOf(
                FillUp(1, t0 + hour, 40.0, 0.0, totalPrice = 60.0), // 1.50/L
                FillUp(2, t0 + day, 20.0, 300.0, full = false), // no price: skipped
                FillUp(3, t0 + day + hour, 40.0, 400.0, totalPrice = 70.0), // 1.75/L
            ),
        )
        val trips = build(listOf(drive(1, t0, 2.0, 30.0), drive(2, t0 + 2 * hour, 2.0, 30.0), drive(3, t0 + day + 2 * hour, 2.0, 30.0)), o)
            .days.flatMap { it.trips }.associateBy { it.id }
        assertEquals(3.0, trips[1]!!.cost!!, 1e-9)
        assertEquals(3.0, trips[2]!!.cost!!, 1e-9)
        assertEquals(3.5, trips[3]!!.cost!!, 1e-9)
    }

    @Test fun `no prices means no cost`() {
        val trip = build(listOf(drive(1, t0, 2.0, 30.0))).days.single().trips.single()
        assertNull(trip.cost)
        assertNull(build(listOf(drive(1, t0, 2.0, 30.0))).last30Days.cost)
    }

    @Test fun `grouped by day, newest first, with totals and a 30-day window`() {
        val log = build(
            listOf(
                drive(1, t0 - 40 * day, 3.0, 50.0), // outside the 30 days
                drive(2, t0 + 8 * hour, 1.0, 20.0),
                drive(3, t0 + 17 * hour, 2.0, 30.0),
                drive(4, t0 + day + 9 * hour, null, null), // no readings
            ),
        )
        assertEquals(listOf(LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 2), LocalDate.of(2026, 9, 23)), log.days.map { it.date })
        assertEquals(listOf(3L, 2L), log.days[1].trips.map { it.id })
        val totals = log.days[1].totals
        assertEquals(50.0, totals.km, 1e-9)
        assertEquals(6.0, totals.lPer100Km!!, 1e-9)
        assertNull(log.days[0].trips.single().lPer100Km)
        assertEquals(3, log.last30Days.count)
        assertEquals(50.0, log.last30Days.km, 1e-9)
    }
}
