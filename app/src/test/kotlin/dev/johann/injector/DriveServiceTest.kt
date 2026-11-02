package dev.johann.injector

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.johann.injector.background.DriveService
import dev.johann.injector.background.DrivePolicy
import dev.johann.injector.background.RootAllowlist
import dev.johann.injector.core.poll.StopReason
import dev.johann.injector.core.session.SessionState
import dev.johann.injector.data.TransportKind
import kotlinx.coroutines.runBlocking
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class DriveServiceTest {
    private val app = ApplicationProvider.getApplicationContext<InjectorApp>()

    private fun waitFor(timeoutMillis: Long = 15_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            // The main looper runs on Robolectric's fake clock: advance it, or delayed work never fires.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(50)
        }
    }

    @After fun resetGrace() {
        DriveService.carGoneGraceMillis = DrivePolicy.CAR_GONE_GRACE_MILLIS
    }

    @Test fun `car present starts a foreground drive, car gone ends it after the grace period`() {
        DriveService.carGoneGraceMillis = 300
        runBlocking { app.container.settings.update { it.copy(kind = TransportKind.DEMO) } }
        val controller = Robolectric.buildService(DriveService::class.java, DriveService.intent(app, DriveService.ACTION_CAR_PRESENT))
        val service = controller.create().startCommand(0, 1).get()

        val shadow = shadowOf(service)
        assertNotNull("runs in the foreground", shadow.lastForegroundNotification)
        waitFor { app.container.connection.state.value is SessionState.Live }

        controller.withIntent(DriveService.intent(app, DriveService.ACTION_CAR_GONE)).startCommand(0, 2)
        waitFor { shadow.isStoppedBySelf }
        waitFor { app.container.connection.state.value !is SessionState.Live }
    }

    @Test fun `a short Bluetooth dropout does not end the drive`() {
        DriveService.carGoneGraceMillis = 2_000
        runBlocking { app.container.settings.update { it.copy(kind = TransportKind.DEMO) } }
        val controller = Robolectric.buildService(DriveService::class.java, DriveService.intent(app, DriveService.ACTION_CAR_PRESENT))
        val service = controller.create().startCommand(0, 1).get()
        waitFor { app.container.connection.state.value is SessionState.Live }

        controller.withIntent(DriveService.intent(app, DriveService.ACTION_CAR_GONE)).startCommand(0, 2)
        Thread.sleep(500)
        controller.withIntent(DriveService.intent(app, DriveService.ACTION_CAR_PRESENT)).startCommand(0, 3)
        // 2.5 s on the service's clock: past the 2 s grace, which the reconnect must have cancelled.
        repeat(50) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(20)
        }
        assertFalse(shadowOf(service).isStoppedBySelf)
        assertTrue(app.container.connection.state.value is SessionState.Live)
        controller.withIntent(DriveService.intent(app, DriveService.ACTION_STOP)).startCommand(0, 4)
        waitFor { shadowOf(service).isStoppedBySelf }
    }

    @Test fun `drive policy`() {
        val ended = SessionState.Ended(StopReason.ECU_LOST)
        val failed = SessionState.Failed("No ECU answered 0100")
        assertEquals("tapped Stop", DrivePolicy.Next.Stop, DrivePolicy.afterSession(SessionState.Idle, carPresent = true, failures = 0))
        assertEquals("manual drive ends", DrivePolicy.Next.Stop, DrivePolicy.afterSession(ended, carPresent = false, failures = 0))
        assertEquals(
            "fuel stop with the radio on: keep checking",
            DrivePolicy.Next.RetryAfter(DrivePolicy.ENGINE_POLL_MILLIS),
            DrivePolicy.afterSession(ended, carPresent = true, failures = 0),
        )
        assertEquals(DrivePolicy.Next.RetryAfter(10_000), DrivePolicy.afterSession(failed, carPresent = true, failures = 1))
        assertEquals(DrivePolicy.Next.RetryAfter(30_000), DrivePolicy.afterSession(failed, carPresent = true, failures = 20))
    }

    @Test fun `root allowlist commands`() {
        assertEquals(
            listOf(
                "dumpsys deviceidle whitelist +dev.johann.injector",
                "cmd appops set dev.johann.injector RUN_ANY_IN_BACKGROUND allow",
                "cmd appops set dev.johann.injector RUN_IN_BACKGROUND allow",
            ),
            RootAllowlist.commands("dev.johann.injector"),
        )
    }
}
