package dev.johann.injector

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.johann.injector.codes.CodesState
import dev.johann.injector.core.session.SessionState
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import dev.johann.injector.data.AppSettings
import dev.johann.injector.data.VehicleEntity
import dev.johann.injector.ui.vehicles.VehicleSwitcher
import dev.johann.injector.ui.connection.BondedDevice
import dev.johann.injector.ui.connection.ConnectionScreen
import dev.johann.injector.core.vcds.FitQuality
import dev.johann.injector.core.vcds.VcdsCalibrationResult
import dev.johann.injector.core.vcds.VcdsFeature
import dev.johann.injector.core.vcds.VcdsModel
import dev.johann.injector.core.vcds.VcdsModelFit
import dev.johann.injector.ui.vcds.VcdsModelDialog
import dev.johann.injector.ui.vcds.VcdsResultDialog
import dev.johann.injector.data.EconomyUnit
import dev.johann.injector.ui.fillups.FillUpsScreen
import dev.johann.injector.ui.codes.CodesScreen
import dev.johann.injector.ui.theme.InjectorTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Dialogs live in their own window, so these capture the whole screen instead of one composable. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h892dp-xxhdpi")
class DialogScreenshotTest {
    @get:Rule val compose = createComposeRule()

    @Test fun codesClearDialog() {
        compose.setContent {
            InjectorTheme(dynamicColor = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    CodesScreen(CodesState.Result(FakeData.codesReport), {}, {}, showClearDialog = true)
                }
            }
        }
        captureScreenRoboImage("src/test/screenshots/codes_clear_dialog.png")
    }

    @Test fun vcdsResultDialog() {
        compose.setContent {
            InjectorTheme(dynamicColor = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    VcdsResultDialog(
                        VcdsCalibrationResult(
                            points = 1_412, clockOffsetMillis = 7_250, rpmCorrelation = 0.97,
                            loadRpmScale = 0.00671, loadOnly = FitQuality(0.42, 0.93),
                            blendLoadCoef = 0.0051, blendMafCoef = 0.021, blend = FitQuality(0.31, 0.96),
                        ),
                        onApply = {}, onDismiss = {},
                    )
                }
            }
        }
        captureScreenRoboImage("src/test/screenshots/vcds_result_dialog.png")
    }

    @Test fun carPicker() {
        val devices = listOf(
            BondedDevice("OBDII", "00:1D:A5:68:98:8B"),
            BondedDevice("Pixel Buds Pro", "F4:12:FA:11:22:33"),
            BondedDevice("JBL Flip 5", "B8:69:C2:44:55:66"),
            BondedDevice("MDI BT", "41:42:43:44:45:46", connected = true),
            BondedDevice("Galaxy Watch", "9C:5C:F9:77:88:99"),
            BondedDevice("Mum's Corolla", "00:0E:9F:AA:BB:CC"),
            BondedDevice("Work headset", "70:BF:92:DD:EE:FF"),
        )
        compose.setContent {
            InjectorTheme(dynamicColor = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    ConnectionScreen(
                        settings = AppSettings(bluetoothAddress = "00:1D:A5:68:98:8B", bluetoothName = "OBDII"),
                        bondedDevices = devices,
                        state = SessionState.Idle,
                        stats = emptyList(),
                        onSettingsChange = {},
                        onRequestBluetoothPermission = {},
                        carPickerOpen = true,
                    )
                }
            }
        }
        captureScreenRoboImage("src/test/screenshots/car_picker.png")
    }

    @Test fun vehicleSwitcher() {
        compose.setContent {
            InjectorTheme(dynamicColor = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(16.dp)) {
                        VehicleSwitcher(
                            vehicles = listOf(VehicleEntity(id = 1, name = "My Jetta"), VehicleEntity(id = 2, name = "Mum's Golf")),
                            active = VehicleEntity(id = 1, name = "My Jetta"),
                            onSelect = {}, onDetails = {}, onManage = {}, initiallyOpen = true,
                        )
                    }
                }
            }
        }
        captureScreenRoboImage("src/test/screenshots/vehicle_switcher.png")
    }

    @Test fun vcdsModelDialog() {
        compose.setContent {
            InjectorTheme(dynamicColor = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    VcdsModelDialog(
                        VcdsModelFit(
                            model = VcdsModel(listOf(VcdsFeature.AIR), -3.1, listOf(0.041), 0.4),
                            points = 1_318, holdoutRmseMg = 1.4, holdoutR2 = 0.91, holdoutRmseLph = 0.31,
                            skipped = listOf(VcdsFeature.BOOST), ecu = "038 906 018 GN,ADVMB,1.9l R4 EDC", minutes = 26.0,
                        ),
                        onApply = {}, onDismiss = {},
                    )
                }
            }
        }
        captureScreenRoboImage("src/test/screenshots/vcds_model_dialog.png")
    }
}

/**
 * Any text field inside a dialog never goes idle under Robolectric once screen qualifiers are set
 * (even a bare TextField), so this one renders at Robolectric's default screen size.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextFieldDialogScreenshotTest {
    @get:Rule val compose = createComposeRule()

    @Test fun addFillUpDialog() {
        compose.setContent {
            InjectorTheme(dynamicColor = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    FillUpsScreen(FakeData.fillUps, EconomyUnit.L_PER_100KM, {}, {}, showAddDialog = true)
                }
            }
        }
        captureScreenRoboImage("src/test/screenshots/fillups_add_dialog.png")
    }
}
