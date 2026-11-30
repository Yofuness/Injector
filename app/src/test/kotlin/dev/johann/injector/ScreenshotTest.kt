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
import dev.johann.injector.data.VehicleDriveStats
import dev.johann.injector.data.VehicleEntity
import dev.johann.injector.ui.vehicles.LookupState
import dev.johann.injector.ui.vehicles.VehicleDetailsScreen
import dev.johann.injector.ui.vehicles.VehiclesScreen
import dev.johann.injector.fillups.FillUpOverview
import dev.johann.injector.ui.driving.DrivingModeScreen
import dev.johann.injector.ui.vcds.VcdsHowToScreen
import dev.johann.injector.ui.fillups.FillUpsScreen
import dev.johann.injector.trips.TripLog
import dev.johann.injector.ui.trips.TripsScreen
import java.time.ZoneOffset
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

    @Test @Config(qualifiers = "w412dp-h2800dp-xxhdpi")
    fun connectionBluetooth() = capture("connection_bluetooth") {
        ConnectionScreen(
            settings = AppSettings(kind = TransportKind.BLUETOOTH, bluetoothAddress = "00:1D:A5:68:98:8B", useGps = true),
            vehicle = VehicleEntity(
                id = 1, name = "My Jetta", make = "Volkswagen", model = "Jetta (Mk4)", modelYear = 2004, savedProtocol = "3",
                speedCalibrationArmedAt = 1_793_659_000_000,
            ),
            backgroundLocation = false,
            speedCalibrationProgress = 0.4,
            bondedDevices = listOf(BondedDevice("OBDII", "00:1D:A5:68:98:8B"), BondedDevice("CAR-BT", "41:42:43:44:45:46")),
            state = FakeData.live,
            stats = FakeData.stats,
            onSettingsChange = {},
            onRequestBluetoothPermission = {},
            adapterLink = dev.johann.injector.connection.BluetoothLink.describe(
                name = "OBDII", address = "01:23:45:67:89:BA", deviceType = 1, classOfDevice = 0x1F00, method = "secure SPP",
                channel = 2, maxTxBytes = 990, maxRxBytes = 990, services = listOf("00001101-0000-1000-8000-00805f9b34fb"),
                atMillis = 1_793_659_000_000,
            ),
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
            settings = AppSettings(kind = TransportKind.DEMO),
            vehicle = VehicleEntity(
                id = 1, name = "My Jetta", loadVerdict = LoadVerdict.OK.name, fuelCorrection = 1.042,
                carBluetoothName = "MDI BT", carBluetoothAddress = "41:42:43:44:45:46",
                obdPids = "4,12", vcdsModel = "AIR|-3.1|0.4|0.041", vcdsModelInfo = "air + rpm from 26 min · ±0.31 L/h",
                speedCalibrations = "1793659000000,0.9871,326.0,0.0014",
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

    @Test @Config(qualifiers = "w412dp-h1200dp-xxhdpi")
    fun trips() = capture("trips") {
        TripsScreen(FakeData.trips, EconomyUnit.L_PER_100KM, zone = ZoneOffset.UTC)
    }

    @Test fun tripsEmpty() = capture("trips_empty") {
        TripsScreen(TripLog(), EconomyUnit.L_PER_100KM, zone = ZoneOffset.UTC)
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

    private val jetta = VehicleEntity(
        id = 1, name = "My Jetta", vin = "3VWSE69M74M000001", make = "Volkswagen", model = "Jetta", modelYear = 2004,
        engine = "BEW 1.9 L diesel turbo", displacementCc = 1896, cylinders = 4, fuelType = "Diesel", detailsJson = "{}",
        savedProtocol = "3", obdPids = "1,4,5,11,12,13,15,16,17,28,29,32,33,36,64,79", fuelCorrection = 1.042,
        loadVerdict = "OK", boostVe = 0.92, carBluetoothName = "XFW-BT", lastSeenAt = 1_793_659_000_000,
    )

    @Test fun vehicles() = capture("vehicles") {
        VehiclesScreen(
            listOf(jetta, VehicleEntity(id = 2, name = "Mum's Golf", make = "Volkswagen", model = "Golf (Mk5)", modelYear = 2007)),
            activeId = 1, onOpen = {}, onAdd = {}, onClose = {},
        )
    }

    @Test @Config(qualifiers = "w412dp-h2200dp-xxhdpi")
    fun vehicleDetails() = capture("vehicle_details") {
        VehicleDetailsScreen(
            vehicle = jetta,
            stats = VehicleDriveStats(drives = 14, km = 412.0, millis = 6 * 3_600_000L + 25 * 60_000L, liters = 25.1),
            fillUps = FakeData.fillUps,
            isActive = true, canDelete = true, unit = EconomyUnit.L_PER_100KM, lookup = LookupState.Idle,
            onLookup = {}, onSave = {}, onMakeActive = {}, onCopyVin = {}, onDelete = {}, onClose = {},
        )
    }

    @Test fun vehicleDetailsNoVin() = capture("vehicle_details_no_vin") {
        VehicleDetailsScreen(
            vehicle = VehicleEntity(id = 2, name = "New vehicle", savedProtocol = "6"),
            stats = VehicleDriveStats(drives = 0, km = null, millis = null, liters = null),
            fillUps = null, isActive = false, canDelete = true, unit = EconomyUnit.L_PER_100KM, lookup = LookupState.Idle,
            onLookup = {}, onSave = {}, onMakeActive = {}, onCopyVin = {}, onDelete = {}, onClose = {},
        )
    }
}
