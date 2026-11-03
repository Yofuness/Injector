package dev.johann.injector.ui.vehicles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.johann.injector.data.VehicleEntity

@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, message: String? = null, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(name.trim()) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Everything a person can type in about a car; online lookup fills most of it. */
@Composable
fun EditDetailsDialog(vehicle: VehicleEntity, onDismiss: () -> Unit, onSave: (VehicleEntity) -> Unit) {
    var name by remember { mutableStateOf(vehicle.name) }
    var make by remember { mutableStateOf(vehicle.make.orEmpty()) }
    var model by remember { mutableStateOf(vehicle.model.orEmpty()) }
    var year by remember { mutableStateOf(vehicle.modelYear?.toString().orEmpty()) }
    var engine by remember { mutableStateOf(vehicle.engine.orEmpty()) }
    var cc by remember { mutableStateOf(vehicle.displacementCc?.toString().orEmpty()) }
    var cylinders by remember { mutableStateOf(vehicle.cylinders?.toString().orEmpty()) }
    var fuel by remember { mutableStateOf(vehicle.fuelType.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit details") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(name, { name = it }, "Name")
                Field(make, { make = it }, "Make")
                Field(model, { model = it }, "Model")
                Field(year, { year = it }, "Model year", number = true)
                Field(engine, { engine = it }, "Engine (e.g. BEW 1.9 TDI)")
                Field(cc, { cc = it }, "Displacement (cc)", number = true)
                Field(cylinders, { cylinders = it }, "Cylinders", number = true)
                Field(fuel, { fuel = it }, "Fuel type")
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onSave(
                    vehicle.copy(
                        name = name.trim(),
                        make = make.trim().ifBlank { null },
                        model = model.trim().ifBlank { null },
                        modelYear = year.trim().toIntOrNull(),
                        engine = engine.trim().ifBlank { null },
                        displacementCc = cc.trim().toIntOrNull(),
                        cylinders = cylinders.trim().toIntOrNull(),
                        fuelType = fuel.trim().ifBlank { null },
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, number: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        modifier = Modifier.fillMaxWidth(),
    )
}
