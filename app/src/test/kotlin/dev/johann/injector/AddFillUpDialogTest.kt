package dev.johann.injector

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureScreenRoboImage
import dev.johann.injector.data.DistanceUnit
import dev.johann.injector.data.FillUpEntity
import dev.johann.injector.data.SettingsRepository
import dev.johann.injector.data.VolumeUnit
import dev.johann.injector.ui.fillups.AddFillUpDialog
import dev.johann.injector.ui.theme.InjectorTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Default screen size: text fields in dialogs never idle under screen qualifiers (see TextFieldDialogScreenshotTest). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AddFillUpDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `US pump units are saved as litres and km`() {
        var saved: FillUpEntity? = null
        var units: Pair<VolumeUnit, DistanceUnit>? = null
        compose.setContent {
            InjectorTheme(dynamicColor = false) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    AddFillUpDialog(
                        onDismiss = {}, onSave = { saved = it },
                        onUnitsChange = { v, d -> units = v to d }, now = { 1_000L },
                    )
                }
            }
        }
        compose.onNodeWithText("gal").performClick()
        compose.onNodeWithText("mi").performClick()
        assertEquals(VolumeUnit.US_GALLONS to DistanceUnit.MILES, units)

        compose.onNodeWithText("US gallons").performTextInput("10")
        compose.onNodeWithText("Trip miles").performTextInput("300")
        compose.onNodeWithText("Total price (optional)").performTextInput("38.90")
        compose.onNodeWithText("Odometer miles (optional)").performTextInput("150000")
        compose.onNodeWithText("= 37.85 L").assertExists()
        compose.onNodeWithText("= 482.8 km").assertExists()
        captureScreenRoboImage("src/test/screenshots/fillups_add_dialog_gallons.png")

        compose.onNodeWithText("Save").performClick()
        val fill = saved
        assertNotNull(fill)
        fill!!
        assertEquals(37.85411784, fill.liters, 1e-9)
        assertEquals(482.8032, fill.tripKm, 1e-9)
        assertEquals(241_401.6, fill.odometerKm!!, 1e-6)
        assertEquals("price is the pump's total, never converted", 38.90, fill.totalPrice!!, 0.0)
    }

    @Test fun `entry units are remembered`() = runBlocking {
        val settings = SettingsRepository(ApplicationProvider.getApplicationContext<Context>())
        settings.update { it.copy(fillUpVolume = VolumeUnit.US_GALLONS, fillUpDistance = DistanceUnit.MILES) }
        val read = settings.current()
        assertEquals(VolumeUnit.US_GALLONS, read.fillUpVolume)
        assertEquals(DistanceUnit.MILES, read.fillUpDistance)
    }
}
