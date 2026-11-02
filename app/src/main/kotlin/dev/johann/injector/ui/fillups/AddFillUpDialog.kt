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
import dev.johann.injector.data.FillUpEntity

/** Parses "41,5" as well as "41.5": the keyboard's decimal key depends on locale. */
internal fun parseNumber(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()

@Composable
fun AddFillUpDialog(
    onDismiss: () -> Unit,
    onSave: (FillUpEntity) -> Unit,
    now: () -> Long = System::currentTimeMillis,
) {
    var liters by remember { mutableStateOf("") }
    var tripKm by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var odometer by remember { mutableStateOf("") }
    var partial by remember { mutableStateOf(false) }

    val litersValue = parseNumber(liters)?.takeIf { it > 0 }
    val tripValue = parseNumber(tripKm)?.takeIf { it >= 0 }
    val priceValue = parseNumber(price)
    val odometerValue = parseNumber(odometer)
    val valid = litersValue != null && tripValue != null &&
        (price.isBlank() || priceValue != null) && (odometer.isBlank() || odometerValue != null)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add fill-up") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // One field per row: side-by-side outlined fields inside AlertDialog's intrinsic
                // measurement never settled at phone width (layout loop in tests).
                NumberField(liters, { liters = it }, "Litres")
                NumberField(tripKm, { tripKm = it }, "Trip km")
                NumberField(price, { price = it }, "Total price", optional = true)
                NumberField(odometer, { odometer = it }, "Odometer km", optional = true)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(checked = partial, onCheckedChange = { partial = it })
                    Text("Not filled to full")
                }
                Text(
                    "Trip km: what the trip meter shows now. Reset it after filling.",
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
private fun NumberField(value: String, onChange: (String) -> Unit, label: String, optional: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(if (optional) "$label (optional)" else label) },
        singleLine = true,
        isError = value.isNotBlank() && parseNumber(value) == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}
