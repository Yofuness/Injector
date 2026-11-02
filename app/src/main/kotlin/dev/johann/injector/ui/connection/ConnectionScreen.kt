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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.johann.injector.core.poll.PollStats
import dev.johann.injector.core.session.SessionState
import dev.johann.injector.data.AppSettings
import dev.johann.injector.core.fuel.LoadVerdict
import dev.johann.injector.data.EconomyUnit
import dev.johann.injector.data.TransportKind
import dev.johann.injector.ui.Economy
import dev.johann.injector.ui.Readouts

data class BondedDevice(val name: String, val address: String)

@Composable
fun ConnectionScreen(
    settings: AppSettings,
    bondedDevices: List<BondedDevice>?,
    state: SessionState,
    stats: List<PollStats>,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onRequestBluetoothPermission: () -> Unit,
    modifier: Modifier = Modifier,
    /** Asks for location permission; the callback says whether it was granted. */
    onRequestLocationPermission: (onResult: (Boolean) -> Unit) -> Unit = { it(true) },
    onExport: () -> Unit = {},
) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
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
        FuelSection(settings, onSettingsChange)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("GPS distance", style = MaterialTheme.typography.titleSmall)
                Text("Learns speedometer and odometer error. GPS runs only while a drive is live.",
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
                Text(settings.savedProtocol?.let { "ATSP$it (skips auto-search)" } ?: "None yet: auto-detect on next connect",
                    style = MaterialTheme.typography.bodySmall)
            }
            if (settings.savedProtocol != null) {
                TextButton(onClick = { onSettingsChange { it.copy(savedProtocol = null) } }) { Text("Forget") }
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
    Card {
        devices.forEach { device ->
            ListItem(
                headlineContent = { Text(device.name) },
                supportingContent = { Text(device.address, fontFamily = FontFamily.Monospace) },
                leadingContent = {
                    RadioButton(selected = device.address == settings.bluetoothAddress, onClick = null)
                },
                modifier = Modifier.clickable {
                    onSettingsChange { it.copy(bluetoothAddress = device.address, bluetoothName = device.name, savedProtocol = null) }
                },
            )
        }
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
private fun FuelSection(settings: AppSettings, onSettingsChange: ((AppSettings) -> AppSettings) -> Unit) {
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
    val source = when (settings.loadVerdict) {
        LoadVerdict.UNKNOWN -> "Engine load × RPM (load signal gets checked on the first drive)"
        LoadVerdict.OK -> "Engine load × RPM, capped by air flow"
        LoadVerdict.BROKEN -> "Air flow (the engine load signal looked wrong)"
    }
    Text("Estimate based on: $source", style = MaterialTheme.typography.bodySmall)
    Text(
        if (settings.fuelCorrection == 1.0) "Not calibrated yet: log a full tank to calibrate"
        else "Calibration factor ×%.3f from fill-ups".format(settings.fuelCorrection),
        style = MaterialTheme.typography.bodySmall,
    )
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
