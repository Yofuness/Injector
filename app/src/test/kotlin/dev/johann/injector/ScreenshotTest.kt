package dev.johann.injector

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import com.github.takahirom.roborazzi.captureRoboImage
import dev.johann.injector.codes.CodesState
import dev.johann.injector.core.session.SessionState
import dev.johann.injector.data.AppSettings
import dev.johann.injector.core.dtc.Monitor
import dev.johann.injector.core.fuel.LoadVerdict
import dev.johann.injector.data.EconomyUnit
import dev.johann.injector.data.TransportKind
import dev.johann.injector.fillups.FillUpOverview
import dev.johann.injector.ui.driving.DrivingModeScreen
import dev.johann.injector.ui.vcds.VcdsHowToScreen
import dev.johann.injector.ui.fillups.FillUpsScreen
import dev.johann.injector.ui.codes.CodesScreen
import dev.johann.injector.ui.connection.BondedDevice
import dev.johann.injector.ui.connection.ConnectionScreen
import dev.johann.injector.ui.dashboard.DashboardLayout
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
        DashboardScreen(FakeData.live, FakeData.latest, FakeData.history, FakeData.stats, FakeData.fuel, EconomyUnit.L_PER_100KM, 5.3, {}, {}, {})
    }

    @Test fun dashboardLiveDark() = capture("dashboard_live_dark", dark = true) {
        DashboardScreen(FakeData.live, FakeData.latest, FakeData.history, FakeData.stats, FakeData.fuel, EconomyUnit.L_PER_100KM, 5.3, {}, {}, {})
    }

    @Test fun dashboardFailed() = capture("dashboard_failed") {
        DashboardScreen(SessionState.Failed("No ECU answered 0100. Is the ignition on?"), emptyMap(), emptyMap(), emptyList(), null, EconomyUnit.L_PER_100KM, null, {}, {}, {})
    }

    @Test @Config(qualifiers = "w412dp-h2400dp-xxhdpi")
    fun connectionBluetooth() = capture("connection_bluetooth") {
        ConnectionScreen(
            settings = AppSettings(kind = TransportKind.BLUETOOTH, bluetoothAddress = "00:1D:A5:68:98:8B", savedProtocol = "3"),
            bondedDevices = listOf(BondedDevice("OBDII", "00:1D:A5:68:98:8B"), BondedDevice("CAR-BT", "41:42:43:44:45:46")),
            state = FakeData.live,
            stats = FakeData.stats,
            onSettingsChange = {},
            onRequestBluetoothPermission = {},
            eventLog = listOf(
                "17:02:11 [Car] car Bluetooth appeared (presence event 2)",
                "17:02:11 [Service] start: CAR_PRESENT (drive running: false)",
                "17:02:11 [Service] connecting (car present: true, failures so far: 0)",
                "17:02:11 [Connection] session starting: Bluetooth 00:1D:A5:68:98:8B, saved protocol 3",
                "17:02:13 [Bluetooth] connected to 00:1D:A5:68:98:8B via secure SPP",
                "17:02:18 [Connection] failed: No ECU answered 0100. Is the ignition on?",
                "17:02:18 [Service] session ended: failed: No ECU answered 0100. Is the ignition on? → RetryAfter(millis=10000)",
            ),
        )
    }

    @Test fun codesIdle() = capture("codes_idle") {
        CodesScreen(CodesState.Idle, {}, {})
    }

    @Test fun codesResult() = capture("codes_result") {
        CodesScreen(CodesState.Result(FakeData.codesReport), {}, {})
    }

    @Test fun codesClean() = capture("codes_clean") {
        CodesScreen(CodesState.Result(
            FakeData.codesReport.copy(
                milOn = false, stored = emptyList(), pending = emptyList(), freezeFrame = null,
                readiness = listOf(Monitor("Misfire", true), Monitor("Boost pressure", false), Monitor("EGR / VVT", false)),
            ),
            "Codes cleared",
        ), {}, {})
    }

    @Test fun drivingMode() = capture("driving_mode") {
        DrivingModeScreen(FakeData.fuel, FakeData.latest["speed"], EconomyUnit.L_PER_100KM, onClose = {})
    }

    @Test fun drivingModeMpgDark() = capture("driving_mode_mpg_dark", dark = true) {
        DrivingModeScreen(FakeData.fuel, FakeData.latest["speed"], EconomyUnit.MPG_US, onClose = {})
    }

    @Test fun drivingModeStopped() = capture("driving_mode_stopped") {
        DrivingModeScreen(FakeData.fuel.copy(instantLPer100Km = null, instantLPerHour = 0.8), null, EconomyUnit.L_PER_100KM, onClose = {})
    }

    @Test @Config(qualifiers = "w412dp-h1700dp-xxhdpi")
    fun settingsDemo() = capture("settings_demo") {
        ConnectionScreen(
            settings = AppSettings(
                kind = TransportKind.DEMO, loadVerdict = LoadVerdict.OK, fuelCorrection = 1.042, carName = "MDI BT", carAddress = "41:42:43:44:45:46",
                obdPids = setOf(0x04, 0x0C), vcdsModel = "AIR|-3.1|0.4|0.041", vcdsModelInfo = "air + rpm from 26 min · ±0.31 L/h",
            ),
            bondedDevices = emptyList(),
            state = SessionState.Idle,
            stats = emptyList(),
            onSettingsChange = {},
            onRequestBluetoothPermission = {},
        )
    }

    @Test fun fillUps() = capture("fillups") {
        FillUpsScreen(FakeData.fillUps, EconomyUnit.L_PER_100KM, {}, {})
    }

    @Test fun fillUpsEmpty() = capture("fillups_empty") {
        FillUpsScreen(FillUpOverview(), EconomyUnit.L_PER_100KM, {}, {})
    }

    @Test @Config(qualifiers = "w412dp-h1900dp-xxhdpi")
    fun vcdsHowTo() = capture("vcds_howto") {
        VcdsHowToScreen(onClose = {})
    }

    @Test fun dashboardTileStyles() = capture("dashboard_tile_styles") {
        DashboardScreen(
            FakeData.live, FakeData.latest, FakeData.history, FakeData.stats, FakeData.fuel, EconomyUnit.L_PER_100KM, 5.3, {}, {}, {},
            tiles = DashboardLayout.parse("rpm:GAUGE,speed:GAUGE,load:NUMBER,maf:GRAPH,coolant:GAUGE,battery:NUMBER,iat:GRAPH"),
        )
    }

    @Test fun dashboardEditing() = capture("dashboard_editing") {
        DashboardScreen(
            FakeData.live, FakeData.latest, FakeData.history, FakeData.stats, FakeData.fuel, EconomyUnit.L_PER_100KM, 5.3, {}, {}, {},
            tiles = DashboardLayout.parse("rpm:GAUGE,speed:NUMBER,load:GRAPH,maf:GRAPH,coolant:GAUGE:hidden,battery:NUMBER:hidden"),
            editing = true,
        )
    }

    @Test fun dashboardBoostEstimated() = capture("dashboard_boost_estimated") {
        val latest = FakeData.latest + mapOf(
            "boost" to dev.johann.injector.core.poll.Sample("boost", 28.3, 60_000),
            "boost_est" to dev.johann.injector.core.poll.Sample("boost_est", 1.0, 60_000),
            "map" to dev.johann.injector.core.poll.Sample("map", 255.0, 60_000),
        )
        DashboardScreen(
            FakeData.live, latest, FakeData.history, FakeData.stats, FakeData.fuel, EconomyUnit.L_PER_100KM, 5.3, {}, {}, {},
            tiles = DashboardLayout.parse("boost:GAUGE,rpm:GAUGE,map:NUMBER,maf:GRAPH"),
        )
    }
}
