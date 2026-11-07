package dev.johann.injector.ui.fillups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.johann.injector.data.DistanceUnit
import dev.johann.injector.data.FillUpEntity
import dev.johann.injector.data.VolumeUnit
import dev.johann.injector.ui.PumpUnits
import java.util.Locale

/** Parses "41,5" as well as "41.5": the keyboard's decimal key depends on locale. */
internal fun parseNumber(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()

@Composable
fun AddFillUpDialog(
    onDismiss: () -> Unit,
    onSave: (FillUpEntity) -> Unit,
    volumeUnit: VolumeUnit = VolumeUnit.LITERS,
    distanceUnit: DistanceUnit = DistanceUnit.KM,
    /** Called on every toggle so the next fill-up opens in the same units. */
    onUnitsChange: (VolumeUnit, DistanceUnit) -> Unit = { _, _ -> },
    now: () -> Long = System::currentTimeMillis,
) {
    var volume by remember { mutableStateOf(volumeUnit) }
    var distance by remember { mutableStateOf(distanceUnit) }
    var liters by remember { mutableStateOf("") }
    var tripKm by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var odometer by remember { mutableStateOf("") }
    var partial by remember { mutableStateOf(false) }

    val litersValue = parseNumber(liters)?.takeIf { it > 0 }?.let { PumpUnits.liters(it, volume) }
    val tripValue = parseNumber(tripKm)?.takeIf { it >= 0 }?.let { PumpUnits.km(it, distance) }
    val priceValue = parseNumber(price)
    val odometerValue = parseNumber(odometer)?.let { PumpUnits.km(it, distance) }
    val valid = litersValue != null && tripValue != null &&
        (price.isBlank() || priceValue != null) && (odometer.isBlank() || odometerValue != null)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add fill-up") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // One field per row: side-by-side outlined fields inside AlertDialog's intrinsic
                // measurement never settled at phone width (layout loop in tests).
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    UnitToggle(VolumeUnit.entries, volume, PumpUnits::label, Modifier.weight(1f)) {
                        volume = it
                        onUnitsChange(volume, distance)
                    }
                    UnitToggle(DistanceUnit.entries, distance, PumpUnits::label, Modifier.weight(1f)) {
                        distance = it
                        onUnitsChange(volume, distance)
                    }
                }
                val gallons = volume == VolumeUnit.US_GALLONS
                val miles = distance == DistanceUnit.MILES
                NumberField(
                    liters, { liters = it }, if (gallons) "US gallons" else "Litres",
                    converted = litersValue?.takeIf { gallons }?.let { "= %.2f L".format(Locale.getDefault(), it) },
                )
                NumberField(
                    tripKm, { tripKm = it }, if (miles) "Trip miles" else "Trip km",
                    converted = tripValue?.takeIf { miles }?.let { "= %.1f km".format(Locale.getDefault(), it) },
                )
                NumberField(price, { price = it }, "Total price", optional = true)
                NumberField(
                    odometer, { odometer = it }, if (miles) "Odometer miles" else "Odometer km", optional = true,
                    converted = odometerValue?.takeIf { miles }?.let { "= %.0f km".format(Locale.getDefault(), it) },
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(checked = partial, onCheckedChange = { partial = it })
                    Text("Not filled to full")
                }
                Text(
                    "Trip: what the trip meter shows now. Reset it after filling.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(
                    FillUpEntity(
                        atMillis = now(),
                        liters = litersValue!!,
                        tripKm = tripValue!!,
                        full = !partial,
                        totalPrice = priceValue,
                        odometerKm = odometerValue,
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun <U> UnitToggle(units: List<U>, selected: U, label: (U) -> String, modifier: Modifier, onSelect: (U) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier) {
        units.forEachIndexed { i, unit ->
            SegmentedButton(
                selected = unit == selected,
                onClick = { onSelect(unit) },
                shape = SegmentedButtonDefaults.itemShape(i, units.size),
                icon = {},
            ) { Text(label(unit)) }
        }
    }
}

@Composable
private fun NumberField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    optional: Boolean = false,
    /** The value in litres or km, shown under the field when typed in pump units. */
    converted: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(if (optional) "$label (optional)" else label) },
        supportingText = converted?.let { { Text(it) } },
        singleLine = true,
        isError = value.isNotBlank() && parseNumber(value) == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}
