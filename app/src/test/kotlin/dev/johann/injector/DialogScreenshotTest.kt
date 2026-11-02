package dev.johann.injector

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.johann.injector.codes.CodesState
import dev.johann.injector.core.vcds.FitQuality
import dev.johann.injector.core.vcds.VcdsCalibrationResult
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
