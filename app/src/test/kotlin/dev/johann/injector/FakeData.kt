package dev.johann.injector

import dev.johann.injector.core.dtc.Dtc
import dev.johann.injector.core.dtc.DtcReport
import dev.johann.injector.core.dtc.FreezeFrame
import dev.johann.injector.core.dtc.FreezeFrameValue
import dev.johann.injector.core.dtc.Monitor
import dev.johann.injector.core.elm.ElmSetup
import dev.johann.injector.core.fuel.FuelEstimate
import dev.johann.injector.core.fuel.DriveSummary
import dev.johann.injector.core.fuel.FillUp
import dev.johann.injector.core.fuel.FuelSnapshot
import dev.johann.injector.fillups.FillUpOverview
import dev.johann.injector.fillups.FillUpRepository
import dev.johann.injector.data.DriveEntity
import dev.johann.injector.trips.TripLog
import dev.johann.injector.trips.TripRepository
import java.time.ZoneOffset
import dev.johann.injector.core.poll.PollStats
import dev.johann.injector.core.poll.Sample
import dev.johann.injector.core.session.SessionState
import kotlin.math.sin

/** Fixed, deterministic dashboard data for screenshot tests. */
object FakeData {
    val setup = ElmSetup(
        adapterVersion = "ELM327 v1.5",
        protocol = "3",
        protocolName = "ISO 9141-2",
        supportedPids = setOf(0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x33),
        singleResponseSuffix = true,
        adaptiveTiming = 1,
        log = listOf("Adapter: ELM327 v1.5", "ATAT2 not supported, continuing", "Supported PIDs: 04 05 0B 0C 0D 0F 10 11 33"),
    )

    private val base = mapOf(
        "est_lh" to 5.4,
        "boost" to 18.4,
        "speed" to 96.0, "rpm" to 2210.0, "load" to 41.0, "maf" to 38.6, "coolant" to 88.0,
        "battery" to 13.9, "iat" to 31.0, "map" to 152.0, "throttle" to 22.0, "baro" to 101.0,
    )
    private val fast = setOf("speed", "rpm", "load", "maf", "est_lh", "boost")

    val latest = base.mapValues { (k, v) -> Sample(k, v, 60_000) }

    val history: Map<String, List<Sample>> = base.mapValues { (k, v) ->
        (0..120).map { i ->
            val wobble = if (k in fast) 0.15 * sin(i / 9.0) + 0.05 * sin(i / 2.3) else 0.02 * i / 120
            Sample(k, v * (1 - 0.1 + wobble), i * 500L)
        }
    }

    val stats = base.keys.filterNot { it.startsWith("est_") || it == "boost" }.map { k ->
        if (k in fast) PollStats(k, 2.1, 105.0, false) else PollStats(k, 0.2, 110.0, false)
    } + PollStats("fuel_rate", 0.0, 95.0, true)

    val live = SessionState.Live(setup)

    val fuel = FuelSnapshot(
        atMillis = 60_000,
        estimate = FuelEstimate(loadBased = 5.4, mafBased = 6.9, shown = 5.4, fuelCut = false, capped = false),
        instantLPer100Km = 5.6,
        instantLPerHour = 5.4,
        tripLiters = 1.92,
        tripKm = 38.4,
        rawTripKm = 38.4,
    )

    val codesReport = DtcReport(
        milOn = true,
        stored = listOf(Dtc("P0401"), Dtc("P1556")),
        pending = listOf(Dtc("P0380")),
        freezeFrame = FreezeFrame(
            Dtc("P0401"),
            listOf(
                FreezeFrameValue("load", 38.0), FreezeFrameValue("coolant", 84.0), FreezeFrameValue("rpm", 1890.0),
                FreezeFrameValue("speed", 72.0), FreezeFrameValue("maf", 31.4),
            ),
        ),
        scannedAt = 1_793_635_200_000,
        readiness = listOf(Monitor("Misfire", true), Monitor("Boost pressure", true), Monitor("EGR / VVT", true)),
    )

    private const val DAY = 86_400_000L

    /** Three tanks: an early under-estimate, then the calibration catching up; one partial fill. */
    val fillUps: FillUpOverview = run {
        val t0 = 1_790_000_000_000L
        val fills = listOf(
            FillUp(1, t0, 52.0, 0.0, totalPrice = 88.40),
            FillUp(2, t0 + 12 * DAY, 46.8, 842.0, totalPrice = 81.43),
            FillUp(3, t0 + 20 * DAY, 20.0, 380.0, full = false, totalPrice = 35.20),
            FillUp(4, t0 + 27 * DAY, 25.3, 451.0, totalPrice = 44.28),
            FillUp(5, t0 + 40 * DAY, 47.5, 870.0, totalPrice = 82.18),
        )
        fun drives(from: Int, to: Int, km: Double, lPer100: Double, correction: Double) = (from until to).map { d ->
            DriveSummary(t0 + d * DAY + 1000, km / (to - from) * lPer100 / 100, km / (to - from), correction)
        }
        val drives = drives(0, 12, 700.0, 5.0, 1.0) + drives(12, 27, 650.0, 5.45, 1.112) + drives(27, 40, 800.0, 5.5, 1.07)
        FillUpRepository.compute(fills, drives + DriveSummary(t0 + 40 * DAY + 5000, 2.1, 38.0))
    }

    /** A few days of commutes, a motorway run and a short town hop; prices from two fill-ups. */
    val trips: TripLog = run {
        val t0 = 1_793_577_600_000L // 2026-11-02 00:00 UTC
        val h = 3_600_000L
        fun drive(id: Long, at: Long, minutes: Int, km: Double, lPer100: Double) =
            DriveEntity(id, startedAt = at, endedAt = at + minutes * 60_000L, transport = "BLUETOOTH", fuelLiters = km * lPer100 / 100, distanceKm = km)
        val drives = listOf(
            drive(1, t0 + 7 * h + 50 * 60_000, 26, 18.4, 5.3),
            drive(2, t0 + 17 * h + 10 * 60_000, 31, 18.9, 5.8),
            drive(3, t0 + DAY + 8 * h, 64, 96.2, 5.9),
            drive(4, t0 + DAY + 12 * h + 5 * 60_000, 9, 3.8, 8.1),
            drive(5, t0 + DAY + 18 * h, 70, 94.7, 6.1),
            drive(6, t0 + 2 * DAY + 7 * h + 45 * 60_000, 25, 18.2, 5.2),
        )
        val fills = listOf(FillUp(1, t0 - 3 * DAY, 48.2, 0.0, totalPrice = 81.46), FillUp(2, t0 + DAY + 17 * h, 22.0, 410.0, full = false, totalPrice = 38.06))
        TripRepository.build(drives, FillUpOverview(fills = fills), now = t0 + 3 * DAY, zone = ZoneOffset.UTC)
    }
}
