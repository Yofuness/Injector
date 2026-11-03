package dev.johann.injector.ui.vehicles

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.johann.injector.core.fuel.LoadVerdict
import dev.johann.injector.core.obd.Pids
import dev.johann.injector.core.obd.Vin
import dev.johann.injector.data.EconomyUnit
import dev.johann.injector.data.VehicleDriveStats
import dev.johann.injector.data.VehicleEntity
import dev.johann.injector.fillups.FillUpOverview
import dev.johann.injector.ui.Economy
import dev.johann.injector.ui.Readouts
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** State of the "Look up online" button. */
sealed interface LookupState {
    data object Idle : LookupState
    data object Running : LookupState
    data class Failed(val message: String) : LookupState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VehicleDetailsScreen(
    vehicle: VehicleEntity,
    stats: VehicleDriveStats?,
    /** Tank figures; only known for the active vehicle. */
    fillUps: FillUpOverview?,
    isActive: Boolean,
    canDelete: Boolean,
    unit: EconomyUnit,
    lookup: LookupState,
    onLookup: () -> Unit,
    onSave: (VehicleEntity) -> Unit,
    onMakeActive: () -> Unit,
    onCopyVin: (String) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val vin = vehicle.vin?.let(Vin::decode)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(vehicle.name) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { IconButton(onClick = { editing = true }) { Icon(Icons.Default.Edit, contentDescription = "Edit details") } },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Header(vehicle, isActive, onMakeActive, onCopyVin) }
            item {
                Section("Identity") {
                    if (vehicle.vin == null) {
                        Text(
                            "No VIN yet. Injector reads it when the car offers it over OBD; many cars from before 2005 don't. " +
                                "Without it, this vehicle is recognised by its car Bluetooth.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    } else {
                        Line("Maker", vin?.maker)
                        Line("Built in", listOfNotNull(vin?.plant, vin?.country).firstOrNull())
                        Line("Model year", vin?.modelYear?.toString())
                        Line("Model code", vin?.modelCode?.let { code -> vin.modelName?.let { "$code · $it" } ?: code })
                        Line("Check digit", vin?.checkDigitOk?.let { if (it) "Valid" else "Doesn't match" })
                        Spacer(Modifier.height(8.dp))
                        when (lookup) {
                            LookupState.Running -> Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(12.dp))
                                Text("Looking up…", style = MaterialTheme.typography.bodyMedium)
                            }
                            else -> {
                                FilledTonalButton(onClick = onLookup) { Text(if (vehicle.detailsJson == null) "Look up online" else "Look up again") }
                                Text(
                                    (if (lookup is LookupState.Failed) lookup.message + ". " else "") +
                                        "Sends the VIN to NHTSA's free decoder (US government). Only when you tap it.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
            item {
                Section("Engine") {
                    Line("Engine", vehicle.engine)
                    Line("Displacement", vehicle.displacementCc?.let { "%,d cc".format(Locale.getDefault(), it) })
                    Line("Cylinders", vehicle.cylinders?.toString())
                    Line("Fuel", vehicle.fuelType)
                    if (vehicle.engine == null) {
                        TextButton(onClick = { editing = true }) { Text("Add engine details") }
                    }
                }
            }
            item {
                Section("Connection") {
                    Line("OBD protocol", vehicle.savedProtocol?.let { protocolName(it) } ?: "Not connected yet")
                    Line("Car Bluetooth", vehicle.carBluetoothName ?: "Not set (Settings → Start automatically)")
                    val pids = vehicle.pidSet
                    if (pids != null) {
                        Spacer(Modifier.height(4.dp))
                        Text("Readings this car sends", style = MaterialTheme.typography.labelLarge)
                        val named = Pids.all.filter { it.code in pids }.map { Readouts.of(it.key).label }
                        val other = pids.filter { p -> Pids.all.none { it.code == p } && p % 0x20 != 0 }
                        Text(
                            (named + other.sorted().map { "PID %02X".format(it) }).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            item {
                Section("Driving") {
                    Line("Drives logged", stats?.drives?.toString() ?: "0")
                    Line("Distance", stats?.km?.let { "%,.0f km".format(Locale.getDefault(), it) })
                    Line("Time", stats?.millis?.let { hours(it) })
                    val estimate = stats?.let { s -> if ((s.km ?: 0.0) >= 1) (s.liters ?: 0.0) / s.km!! * 100 else null }
                    Line("App estimate", estimate?.let { "${Economy.format(Economy.economy(it, unit))} ${Economy.unitLabel(unit)}" })
                    if (fillUps != null) {
                        val tanks = fillUps.tanks.mapNotNull { it.actualLPer100Km }
                        Line("Tanks", fillUps.tanks.size.toString())
                        Line("Real average", tanks.takeIf { it.isNotEmpty() }?.average()?.let { "${Economy.format(Economy.economy(it, unit))} ${Economy.unitLabel(unit)}" })
                        val cost = fillUps.fills.mapNotNull { it.totalPrice }.takeIf { it.isNotEmpty() }?.sum()
                        Line("Fuel spent", cost?.let { "%,.2f".format(Locale.getDefault(), it) })
                    } else {
                        Text("Make it the active vehicle to see its tanks.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            item {
                Section("Calibration") {
                    Line("Fill-up correction", if (vehicle.fuelCorrection == 1.0) "None yet" else "×%.3f".format(vehicle.fuelCorrection))
                    Line(
                        "Engine load signal",
                        when (vehicle.verdict) {
                            LoadVerdict.UNKNOWN -> "Not checked yet"
                            LoadVerdict.OK -> "OK"
                            LoadVerdict.BROKEN -> "Looked wrong (using air flow)"
                        },
                    )
                    Line("VCDS model", vehicle.vcdsModelInfo ?: "None")
                    Line("Shown estimate", if (vehicle.useVcds && vehicle.vcdsModel != null) "VCDS model" else "Load × RPM")
                    Line("Boost VE", "%.2f".format(vehicle.boostVe))
                    if (vehicle.speedPidFactor != 1.0 || vehicle.odometerFactor != 1.0) {
                        Line("Speedometer", "%+.1f %%".format((1 / vehicle.speedPidFactor - 1) * 100))
                        Line("Odometer", "%+.1f %%".format((1 / vehicle.odometerFactor - 1) * 100))
                    }
                }
            }
            if (canDelete) {
                item {
                    OutlinedButton(
                        onClick = { deleting = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Delete vehicle and its data") }
                }
            }
        }
    }

    if (editing) {
        EditDetailsDialog(vehicle, onDismiss = { editing = false }) { editing = false; onSave(it) }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete ${vehicle.name}?") },
            text = { Text("Its drives, readings, fill-ups and calibration are deleted too. This can't be undone; export first if you want a copy.") },
            confirmButton = { TextButton(onClick = { deleting = false; onDelete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Header(v: VehicleEntity, isActive: Boolean, onMakeActive: () -> Unit, onCopyVin: (String) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Icon(Icons.Default.DirectionsCar, contentDescription = null, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(8.dp))
            Text(v.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
            if (v.title != v.name) Text(v.name, style = MaterialTheme.typography.titleMedium)
            v.vin?.let { vin ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(vin, style = MaterialTheme.typography.bodyLarge, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onCopyVin(vin) }) { Icon(Icons.Default.ContentCopy, contentDescription = "Copy VIN") }
                }
            }
            Text(
                v.lastSeenAt?.let { "Last connected " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) }
                    ?: "Not connected yet",
                style = MaterialTheme.typography.bodySmall,
            )
            if (!isActive) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = onMakeActive) { Text("Make active") }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun Line(label: String, value: String?) {
    Row {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value ?: "–", style = MaterialTheme.typography.bodyMedium)
    }
}

private fun hours(millis: Long): String {
    val minutes = millis / 60_000
    return if (minutes < 60) "$minutes min" else "%d h %02d min".format(minutes / 60, minutes % 60)
}

private fun protocolName(p: String) = when (p) {
    "3" -> "ISO 9141-2 (K-line)"
    "4" -> "KWP2000 5-baud (K-line)"
    "5" -> "KWP2000 fast (K-line)"
    "6" -> "CAN 11-bit 500k"
    "7" -> "CAN 29-bit 500k"
    "8" -> "CAN 11-bit 250k"
    "9" -> "CAN 29-bit 250k"
    "1" -> "J1850 PWM"
    "2" -> "J1850 VPW"
    else -> "Protocol $p"
}
