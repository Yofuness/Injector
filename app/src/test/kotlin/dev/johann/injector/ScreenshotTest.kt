package dev.johann.injector

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import com.github.takahirom.roborazzi.captureRoboImage
import dev.johann.injector.codes.CodesState
import dev.johann.injector.core.session.SessionState
import dev.johann.injector.data.ConnectionSettings
import dev.johann.injector.data.TransportKind
import dev.johann.injector.ui.codes.CodesScreen
import dev.johann.injector.ui.connection.BondedDevice
import dev.johann.injector.ui.connection.ConnectionScreen
import dev.johann.injector.ui.dashboard.DashboardScreen
import dev.johann.injector.ui.theme.InjectorTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders screens to PNGs under src/test/screenshots without a device.
 * Record: ./gradlew :app:recordRoborazziDebug   Verify: ./gradlew :app:verifyRoborazziDebug
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h892dp-xxhdpi")
class ScreenshotTest {
    private fun capture(name: String, dark: Boolean = false, content: @Composable () -> Unit) =
        captureRoboImage("src/test/screenshots/$name.png") {
            InjectorTheme(darkTheme = dark, dynamicColor = false) {
                Surface(color = MaterialTheme.colorScheme.background) { content() }
            }
        }

    @Test fun dashboardLive() = capture("dashboard_live") {
        DashboardScreen(FakeData.live, FakeData.latest, FakeData.history, FakeData.stats, {}, {})
    }

    @Test fun dashboardLiveDark() = capture("dashboard_live_dark", dark = true) {
        DashboardScreen(FakeData.live, FakeData.latest, FakeData.history, FakeData.stats, {}, {})
    }

    @Test fun dashboardFailed() = capture("dashboard_failed") {
        DashboardScreen(SessionState.Failed("No ECU answered 0100. Is the ignition on?"), emptyMap(), emptyMap(), emptyList(), {}, {})
    }

    @Test fun connectionBluetooth() = capture("connection_bluetooth") {
        ConnectionScreen(
            settings = ConnectionSettings(kind = TransportKind.BLUETOOTH, bluetoothAddress = "00:1D:A5:68:98:8B", savedProtocol = "3"),
            bondedDevices = listOf(BondedDevice("OBDII", "00:1D:A5:68:98:8B"), BondedDevice("CAR-BT", "41:42:43:44:45:46")),
            state = FakeData.live,
            stats = FakeData.stats,
            onSettingsChange = {},
            onRequestBluetoothPermission = {},
        )
    }

    @Test fun codesIdle() = capture("codes_idle") {
        CodesScreen(CodesState.Idle, {}, {})
    }

    @Test fun codesResult() = capture("codes_result") {
        CodesScreen(CodesState.Result(FakeData.codesReport), {}, {})
    }

    @Test fun codesClean() = capture("codes_clean") {
        CodesScreen(CodesState.Result(FakeData.codesReport.copy(milOn = false, stored = emptyList(), pending = emptyList(), freezeFrame = null), "Codes cleared"), {}, {})
    }
}
