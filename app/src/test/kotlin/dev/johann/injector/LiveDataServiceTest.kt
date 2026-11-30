package dev.johann.injector

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import dev.johann.injector.carlink.CarLink
import dev.johann.injector.carlink.LiveDataService
import dev.johann.injector.connection.LiveDataSource
import dev.johann.injector.core.fuel.FuelEstimate
import dev.johann.injector.core.fuel.FuelSnapshot
import dev.johann.injector.core.poll.Sample
import dev.johann.injector.core.session.SessionState
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class LiveDataServiceTest {
    private val now = 1_000_000L

    private fun live(): SessionState = SessionState.Live(FakeData.setup)

    @Test fun snapshotMapsUnitsAndDropsStaleValues() {
        val latest = mapOf(
            "coolant" to Sample("coolant", 88.0, now - 1_000),
            LiveDataSource.BOOST_KEY to Sample(LiveDataSource.BOOST_KEY, 21.5, now - 100),
            LiveDataSource.BOOST_ESTIMATED_KEY to Sample(LiveDataSource.BOOST_ESTIMATED_KEY, 1.0, now - 100),
            "oil" to Sample("oil", 95.0, now - CarLink.MAX_AGE_MILLIS - 1),
            "map" to Sample("map", 250.0, now),
        )
        val fuel = FuelSnapshot(now - 200, FuelEstimate(loadBased = 0.7, mafBased = 0.8, shown = 0.7, fuelCut = false, capped = false), instantLPer100Km = null, instantLPerHour = 0.7, tripLiters = 1.2, tripKm = 20.0, rawTripKm = 20.0)
        val s = CarLink.snapshot(live(), latest, fuel, now)
        assertEquals(true, s[CarLink.KEY_LIVE])
        assertEquals(88.0, s["coolantC"])
        assertEquals(21.5, s["boostPsi"])
        assertEquals(true, s["boostEstimated"])
        assertNull("stale oil left out", s["oilC"])
        assertNull("only mapped keys", s["map"])
        assertNull("stationary: no instant L/100km", s["fuelLPer100km"])
        assertEquals(0.7, s["fuelLPerHour"])
        assertEquals(6.0, s["tripLPer100km"] as Double, 1e-9)
    }

    @Test fun notLiveMeansNoValues() {
        val s = CarLink.snapshot(SessionState.Idle, mapOf("coolant" to Sample("coolant", 88.0, now)), null, now)
        assertEquals(setOf(CarLink.KEY_VERSION, CarLink.KEY_LIVE, CarLink.KEY_AT_MILLIS), s.keys)
        assertEquals(false, s[CarLink.KEY_LIVE])
    }

    private fun subscribe(uid: Int, pkg: String): List<Message> {
        val app = ApplicationProvider.getApplicationContext<InjectorApp>()
        // In-process sends may carry our own uid instead of the one set below: map both.
        shadowOf(app.packageManager).setPackagesForUid(uid, pkg)
        shadowOf(app.packageManager).setPackagesForUid(Process.myUid(), pkg)
        val controller = Robolectric.buildService(LiveDataService::class.java).create()
        val service = Messenger(controller.get().onBind(Intent()))
        val got = mutableListOf<Message>()
        val client = Messenger(Handler(Looper.getMainLooper()) { got += Message.obtain(it); true })
        service.send(Message.obtain(null, CarLink.MSG_SUBSCRIBE).apply { replyTo = client; sendingUid = uid })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(LiveDataService.PERIOD_MILLIS * 3))
        controller.get().onUnbind(Intent())
        controller.destroy()
        return got
    }

    @Test fun companionGetsSnapshots() {
        val got = subscribe(10_123, "dev.cardash.companion")
        assertTrue("several snapshots, got ${got.size}", got.size >= 2)
        assertEquals(CarLink.MSG_SNAPSHOT, got.first().what)
        assertEquals(CarLink.VERSION, got.first().data.getInt(CarLink.KEY_VERSION))
        assertFalse(got.first().data.getBoolean(CarLink.KEY_LIVE))
    }

    @Test fun otherAppsAreRefused() {
        assertTrue(subscribe(10_456, "com.example.nosy").isEmpty())
    }
}
