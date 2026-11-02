package dev.johann.injector.ui.driving

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.johann.injector.core.fuel.FuelSnapshot
import dev.johann.injector.core.poll.Sample
import dev.johann.injector.data.EconomyUnit
import dev.johann.injector.ui.Economy
import dev.johann.injector.ui.Readouts

/** Glanceable full-screen economy readout. Keeps the screen on while shown. */
@Composable
fun DrivingModeScreen(
    fuel: FuelSnapshot?,
    speed: Sample?,
    unit: EconomyUnit,
    onClose: () -> Unit,
) {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    BackHandler(onBack = onClose)

    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding().padding(24.dp)) {
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd)) {
                Icon(Icons.Default.Close, contentDescription = "Close driving mode")
            }
            val (value, valueUnit) = Economy.instant(fuel, unit)
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    value,
                    fontSize = 140.sp,
                    lineHeight = 140.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(valueUnit, style = MaterialTheme.typography.headlineMedium)
                if (fuel?.estimate?.fuelCut == true) {
                    Text("Fuel cut", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.tertiary)
                }
            }
            Row(
                Modifier.align(Alignment.BottomCenter),
                horizontalArrangement = Arrangement.spacedBy(48.dp),
            ) {
                BigStat("Trip avg", Economy.trip(fuel, unit), Economy.unitLabel(unit))
                BigStat("Speed", speed?.let { Readouts.of("speed").format(it.value) } ?: "–", "km/h")
            }
        }
    }
}

@Composable
private fun BigStat(label: String, value: String, unit: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 56.sp, lineHeight = 56.sp, fontWeight = FontWeight.Medium)
        Text(unit, style = MaterialTheme.typography.titleMedium)
    }
}
