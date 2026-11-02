package dev.johann.injector

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.johann.injector.background.DriveService
import dev.johann.injector.background.RetryPolicy
import dev.johann.injector.background.RootAllowlist
import dev.johann.injector.core.session.SessionState
import dev.johann.injector.data.TransportKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
    }

    @Test fun `car present starts a foreground drive, car gone ends it`() {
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

    @Test fun `retry spacing covers a few minutes of engine-off radio time`() {
        val total = (1 until RetryPolicy.MAX_ATTEMPTS).sumOf { RetryPolicy.delayMillis(it) }
        assertEquals(10_000L, RetryPolicy.delayMillis(1))
        assertTrue(total in 120_000L..240_000L)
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
