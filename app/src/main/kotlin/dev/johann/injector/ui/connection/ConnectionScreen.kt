package dev.johann.injector.ui.connection

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.johann.injector.core.poll.PollStats
import dev.johann.injector.core.session.SessionState
import dev.johann.injector.connection.BluetoothLink
import dev.johann.injector.data.AppSettings
import dev.johann.injector.data.VehicleEntity
import dev.johann.injector.core.fuel.LoadVerdict
import dev.johann.injector.data.EconomyUnit
import dev.johann.injector.data.TransportKind
import dev.johann.injector.ui.Economy
import dev.johann.injector.ui.Readouts
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class BondedDevice(
    val name: String,
    val address: String,
    /** Connected right now for audio or calls (a car stereo shows up like this). */
    val connected: Boolean = false,
)

/** Background auto-start controls; the callbacks need an Activity, so MainActivity supplies them. */
data class AutoStartUi(
    val batteryUnrestricted: Boolean = false,
    val onPickCar: (BondedDevice) -> Unit = {},
    val onForgetCar: () -> Unit = {},
    val onBatteryUnrestricted: () -> Unit = {},
    val onRootAllowlist: () -> Unit = {},
)

@Composable
fun ConnectionScreen(
    settings: AppSettings,
    /** The active vehicle: per-car rows (protocol, car Bluetooth, calibration) read and write it. */
    vehicle: VehicleEntity = VehicleEntity(name = "My car"),
    bondedDevices: List<BondedDevice>?,
    state: SessionState,
    stats: List<PollStats>,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    modifier: Modifier = Modifier,
    onVehicleChange: ((VehicleEntity) -> VehicleEntity) -> Unit = {},
    onManageVehicles: () -> Unit = {},
    /** Opens the car picker straight away (screenshot tests). */
    carPickerOpen: Boolean = false,
    /** Asks for location permission; the callback says whether it was granted. */
    onRequestLocationPermission: (onResult: (Boolean) -> Unit) -> Unit = { it(true) },
    onExport: () -> Unit = {},
    autoStart: AutoStartUi = AutoStartUi(),
    onImportVcds: () -> Unit = {},
    onVcdsHowTo: () -> Unit = {},
    /** Recent connection/background events (DebugLog), newest last. */
    eventLog: List<String> = emptyList(),
    /** The adapter's Bluetooth link from the last connect (Settings → Debug). */
    adapterLink: BluetoothLink? = null,
    /** Readings not polled because they never change on this car. */
    skippedKeys: Set<String> = emptySet(),
    onCopyEventLog: () -> Unit = {},
    /** "Allow all the time" location: drives the car starts in the background only get GPS with it. */
    backgroundLocation: Boolean = true,
    onRequestBackgroundLocation: () -> Unit = {},
    /** Armed speed calibration's progress during a drive (0..1); null otherwise. */
    speedCalibrationProgress: Double? = null,
    now: () -> Long = System::currentTimeMillis,
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Vehicle", style = MaterialTheme.typography.titleSmall)
                Text(
                    vehicle.name + if (vehicle.title != vehicle.name) " · ${vehicle.title}" else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("Calibration, protocol and car Bluetooth below are for this vehicle.", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onManageVehicles) { Text("Vehicles") }
        }
        HorizontalDivider()
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            val kinds = listOf(TransportKind.BLUETOOTH to "Bluetooth", TransportKind.TCP to "Wi-Fi / TCP", TransportKind.DEMO to "Demo")
            kinds.forEachIndexed { i, (kind, label) ->
                SegmentedButton(
                    selected = settings.kind == kind,
                    onClick = { onSettingsChange { it.copy(kind = kind) } },
                    shape = SegmentedButtonDefaults.itemShape(i, kinds.size),
                ) { Text(label) }
            }
        }

        when (settings.kind) {
            TransportKind.BLUETOOTH -> BluetoothSection(settings, bondedDevices, onSettingsChange, onRequestBluetoothPermission)
            TransportKind.TCP -> TcpSection(settings, onSettingsChange)
            TransportKind.DEMO -> Text(
                "A simulated 1.9 TDI driving a loop. Readings are logged like a real drive.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        HorizontalDivider()
        AutoStartSection(settings, vehicle, bondedDevices, autoStart, onRequestBluetoothPermission, carPickerOpen)

        HorizontalDivider()
        FuelSection(settings, vehicle, onSettingsChange)
        VcdsSection(vehicle, onImportVcds, onVcdsHowTo)
        SpeedSection(
            settings, vehicle, backgroundLocation, speedCalibrationProgress, now,
            onSettingsChange, onVehicleChange, onRequestLocationPermission, onRequestBackgroundLocation,
        )

        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Record raw sessions", style = MaterialTheme.typography.titleSmall)
                Text("Saves every command and reply for replay tests", style = MaterialTheme.typography.bodySmall)
            }
            Switch(settings.recordSessions, onCheckedChange = { on -> onSettingsChange { it.copy(recordSessions = on) } })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Saved protocol", style = MaterialTheme.typography.titleSmall)
                Text(vehicle.savedProtocol?.let { "ATSP$it for ${vehicle.name} (skips auto-search)" } ?: "None yet: auto-detect on next connect",
                    style = MaterialTheme.typography.bodySmall)
            }
            if (vehicle.savedProtocol != null) {
                TextButton(onClick = { onVehicleChange { it.copy(savedProtocol = null) } }) { Text("Forget") }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Export data", style = MaterialTheme.typography.titleSmall)
                Text("Drives, fill-ups and every raw reading as CSV files in a zip", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onExport) { Text("Export") }
        }

        DebugSection(state, stats)
        adapterLink?.let { BluetoothLinkCard(it) }
        if (skippedKeys.isNotEmpty()) {
            Text(
                "Not polled, because they never change on this car: " + skippedKeys.joinToString { Readouts.of(it).label },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        EventLogSection(eventLog, onCopyEventLog)
    }
}

@Composable
private fun BluetoothSection(
    settings: AppSettings,
    devices: List<BondedDevice>?,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onRequestPermission: () -> Unit,
) {
    Text("Paired devices", style = MaterialTheme.typography.titleSmall)
    if (devices == null) {
        Text("Bluetooth permission is needed to list paired adapters.", style = MaterialTheme.typography.bodyMedium)
        Button(onClick = onRequestPermission) { Text("Allow Bluetooth") }
        return
    }
    if (devices.isEmpty()) {
        Text("Nothing paired. Pair the ELM327 in Android's Bluetooth settings first (PIN 1234 or 0000).",
            style = MaterialTheme.typography.bodyMedium)
        return
    }
    val selected = devices.firstOrNull { it.address == settings.bluetoothAddress }
    // Folded to the chosen adapter by default: phones collect a long list of paired devices.
    var expanded by remember { mutableStateOf(selected == null) }
    Card {
        if (!expanded && selected != null) {
            ListItem(
                headlineContent = { Text(selected.name) },
                supportingContent = { Text(selected.address, fontFamily = FontFamily.Monospace) },
                leadingContent = { RadioButton(selected = true, onClick = null) },
                trailingContent = { TextButton(onClick = { expanded = true }) { Text("Change") } },
            )
        } else {
            devices.forEach { device ->
                ListItem(
                    headlineContent = { Text(device.name) },
                    supportingContent = { Text(device.address, fontFamily = FontFamily.Monospace) },
                    leadingContent = {
                        RadioButton(selected = device.address == settings.bluetoothAddress, onClick = null)
                    },
                    modifier = Modifier.clickable {
                        onSettingsChange { it.copy(bluetoothAddress = device.address, bluetoothName = device.name) }
                        expanded = false
                    },
                )
            }
        }
    }
    if (expanded && selected != null) {
        TextButton(onClick = { expanded = false }) { Text("Show less") }
    }
}

@Composable
private fun TcpSection(settings: AppSettings, onSettingsChange: ((AppSettings) -> AppSettings) -> Unit) {
    Text("ELM327-emulator on the laptop, or a Wi-Fi adapter.", style = MaterialTheme.typography.bodyMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = settings.tcpHost,
            onValueChange = { v -> onSettingsChange { it.copy(tcpHost = v.trim()) } },
            label = { Text("Host") },
            singleLine = true,
            modifier = Modifier.weight(2f),
        )
        OutlinedTextField(
            value = settings.tcpPort.toString(),
            onValueChange = { v -> v.toIntOrNull()?.let { port -> onSettingsChange { it.copy(tcpPort = port) } } },
            label = { Text("Port") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun AutoStartSection(
    settings: AppSettings,
    vehicle: VehicleEntity,
    devices: List<BondedDevice>?,
    ui: AutoStartUi,
    onRequestBluetoothPermission: () -> Unit,
    pickerOpen: Boolean,
) {
    var picking by remember { mutableStateOf(pickerOpen) }
    Text("Start automatically", style = MaterialTheme.typography.titleSmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(vehicle.carBluetoothName?.let { "Car Bluetooth: $it" } ?: "Car Bluetooth: not set", style = MaterialTheme.typography.bodyMedium)
            Text("For ${vehicle.name}. When the phone connects to it, a drive starts logging in the background.", style = MaterialTheme.typography.bodySmall)
        }
        if (vehicle.carBluetoothAddress == null) {
            TextButton(onClick = { if (devices == null) onRequestBluetoothPermission() else picking = true }) { Text("Choose") }
        } else {
            TextButton(onClick = ui.onForgetCar) { Text("Forget") }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                if (ui.batteryUnrestricted) "Battery: unrestricted" else "Battery: optimised (Android may stop logging)",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (!ui.batteryUnrestricted) TextButton(onClick = ui.onBatteryUnrestricted) { Text("Allow") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Still being stopped? Root fallback", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        TextButton(onClick = ui.onRootAllowlist) { Text("Apply") }
    }

    if (picking && devices != null) {
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text("Which is the car?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Pick the car's Bluetooth (the stereo), not the OBD adapter. Sitting in the car with the radio on? It's the one marked connected.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    devices.filter { it.address != settings.bluetoothAddress }
                        .sortedByDescending { it.connected }
                        .forEach { device ->
                            ListItem(
                                headlineContent = { Text(device.name) },
                                supportingContent = { Text(device.address, fontFamily = FontFamily.Monospace) },
                                trailingContent = if (device.connected) {
                                    { ConnectedBadge() }
                                } else {
                                    null
                                },
                                modifier = Modifier.clickable { picking = false; ui.onPickCar(device) },
                            )
                        }
                }
            },
            confirmButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun VcdsSection(settings: VehicleEntity, onImport: () -> Unit, onHowTo: () -> Unit) {
    Column {
        Text("VCDS calibration (optional)", style = MaterialTheme.typography.titleSmall)
        Text(
            when {
                settings.vcdsModel != null -> "Model: ${settings.vcdsModelInfo ?: "trained"}. " +
                    if (settings.useVcds) "Shown, because it matches your tanks better." else "Logged next to load × RPM; fill-ups decide."
                settings.vcdsCalibratedAt != 0L -> "Load × RPM calibrated " + java.text.DateFormat.getDateInstance().format(java.util.Date(settings.vcdsCalibratedAt)) +
                    if (settings.mafCoef != null) " (load + air flow blend)" else ""
                settings.pidSet == null -> "Do one drive with Injector first, then log a drive in VCDS and import the CSV."
                else -> "Log one drive in VCDS on its own, then import the CSV. No splitter needed."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Row {
            TextButton(onClick = onHowTo) { Text("How to log in VCDS") }
            TextButton(onClick = onImport) { Text("Import log") }
        }
    }
}

@Composable
private fun ConnectedBadge() {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.BluetoothConnected, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Connected", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun SpeedSection(
    settings: AppSettings,
    vehicle: VehicleEntity,
    backgroundLocation: Boolean,
    progress: Double?,
    now: () -> Long,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onVehicleChange: ((VehicleEntity) -> VehicleEntity) -> Unit,
    onRequestLocationPermission: (onResult: (Boolean) -> Unit) -> Unit,
    onRequestBackgroundLocation: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("GPS", style = MaterialTheme.typography.titleSmall)
            Text("Records GPS speed during drives, for speed calibration. Runs only while a drive is live.",
                style = MaterialTheme.typography.bodySmall)
        }
        Switch(settings.useGps, onCheckedChange = { on ->
            if (!on) {
                onSettingsChange { it.copy(useGps = false) }
            } else {
                onRequestLocationPermission { granted -> if (granted) onSettingsChange { it.copy(useGps = true) } }
            }
        })
    }
    if (settings.useGps && !backgroundLocation) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Location is only allowed while Injector is open, so drives the car starts get no GPS.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRequestBackgroundLocation) { Text("Allow all the time") }
        }
    }

    val latest = vehicle.calibrations.lastOrNull()
    val armed = vehicle.speedCalibrationArmedAt != null
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Speed calibration", style = MaterialTheme.typography.titleSmall)
            val text = when {
                armed -> "Armed. Drive at a steady 70 km/h or more for about 5 minutes in total; it can be spread over drives." +
                    (progress?.let { " %.0f %% done.".format(it * 100) } ?: "")
                latest != null -> "Speedometer reads ${Economy.speedError(latest.factor)} " +
                    "(±%.1f %%), from %.1f min of highway on %s. Recalibrate after new tyres."
                        .format(latest.stdErr * 100, latest.seconds / 60, DATE.format(Instant.ofEpochMilli(latest.atMillis).atZone(ZoneId.systemDefault())))
                else -> "Not calibrated. Corrects distance, and so L/100km, from GPS speed on the highway."
            }
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
        if (armed) {
            TextButton(onClick = { onVehicleChange { it.copy(speedCalibrationArmedAt = null) } }) { Text("Cancel") }
        } else {
            TextButton(onClick = {
                val at = now()
                onRequestLocationPermission { granted ->
                    if (!granted) return@onRequestLocationPermission
                    onSettingsChange { it.copy(useGps = true) }
                    onVehicleChange { it.copy(speedCalibrationArmedAt = at) }
                    if (!backgroundLocation) onRequestBackgroundLocation()
                }
            }) { Text(if (latest == null) "Calibrate" else "Recalibrate") }
        }
    }
}

private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy")

@Composable
private fun FuelSection(settings: AppSettings, vehicle: VehicleEntity, onSettingsChange: ((AppSettings) -> AppSettings) -> Unit) {
    Text("Fuel economy unit", style = MaterialTheme.typography.titleSmall)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        val units = EconomyUnit.entries
        units.forEachIndexed { i, unit ->
            SegmentedButton(
                selected = settings.economyUnit == unit,
                onClick = { onSettingsChange { it.copy(economyUnit = unit) } },
                shape = SegmentedButtonDefaults.itemShape(i, units.size),
            ) { Text(Economy.unitLabel(unit)) }
        }
    }
    val source = if (vehicle.useVcds && vehicle.vcdsModel != null) "VCDS-trained model, fuel cut from engine load" else when (vehicle.verdict) {
        LoadVerdict.UNKNOWN -> "Engine load × RPM (load signal gets checked on the first drive)"
        LoadVerdict.OK -> "Engine load × RPM, capped by air flow"
        LoadVerdict.BROKEN -> "Air flow (the engine load signal looked wrong)"
    }
    Text("Estimate based on: $source", style = MaterialTheme.typography.bodySmall)
    Text(
        if (vehicle.fuelCorrection == 1.0) "Not calibrated yet: log a full tank to calibrate"
        else "Calibration factor ×%.3f from fill-ups".format(vehicle.fuelCorrection),
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun EventLogSection(lines: List<String>, onCopy: () -> Unit) {
    var showAll by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Event log", style = MaterialTheme.typography.titleSmall)
            Text("Connections, car Bluetooth and retries. Copy it to send when something goes wrong.", style = MaterialTheme.typography.bodySmall)
        }
        if (lines.isNotEmpty()) TextButton(onClick = onCopy) { Text("Copy") }
    }
    if (lines.isEmpty()) {
        Text("Nothing yet.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val shown = if (showAll) lines.asReversed() else lines.takeLast(15).asReversed()
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            shown.forEach { Text(it, style = mono) }
        }
    }
    if (lines.size > 15) {
        TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Show less" else "Show all ${lines.size}") }
    }
}

@Composable
private fun BluetoothLinkCard(link: BluetoothLink) {
    Text("Bluetooth link", style = MaterialTheme.typography.titleSmall)
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            link.rows.forEach { (label, value) ->
                Row {
                    Text(label, Modifier.weight(0.4f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, Modifier.weight(0.6f), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun DebugSection(state: SessionState, stats: List<PollStats>) {
    Text("Debug", style = MaterialTheme.typography.titleSmall)
    val setup = (state as? SessionState.Live)?.setup
    if (setup != null) {
        val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
        Text("${setup.adapterVersion} · protocol ${setup.protocol} · ATAT${setup.adaptiveTiming ?: "–"}", style = mono)
        setup.log.forEach { Text(it, style = mono) }
    }
    if (stats.isEmpty()) {
        Text("Refresh rates appear here while connected.", style = MaterialTheme.typography.bodySmall)
        return
    }
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row {
                Text("Reading", Modifier.weight(2f), style = MaterialTheme.typography.labelMedium)
                Text("Hz", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Text("ms", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            }
            stats.forEach { s ->
                val color = if (s.disabled) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface
                Row {
                    Text(Readouts.of(s.key).label + if (s.disabled) " (unsupported)" else "", Modifier.weight(2f),
                        style = MaterialTheme.typography.bodySmall, color = color)
                    Text("%.1f".format(s.hz), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = color)
                    Text("%.0f".format(s.avgLatencyMillis), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = color)
                }
            }
        }
    }
}
