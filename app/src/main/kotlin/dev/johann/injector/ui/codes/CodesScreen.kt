package dev.johann.injector.ui.codes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.johann.injector.codes.CodesState
import dev.johann.injector.core.dtc.Dtc
import dev.johann.injector.core.dtc.DtcDescriptions
import dev.johann.injector.core.dtc.DtcReport
import dev.johann.injector.core.dtc.FreezeFrame
import dev.johann.injector.ui.Readouts
import java.text.DateFormat
import java.util.Date

@Composable
fun CodesScreen(
    state: CodesState,
    onScan: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    showClearDialog: Boolean = false,
) {
    var confirmClear by remember { mutableStateOf(showClearDialog) }
    when (state) {
        CodesState.Idle -> Centered(modifier) {
            Text("Reads the engine computer's trouble codes.", style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            ScanButton(onScan)
        }
        is CodesState.Working -> Centered(modifier) {
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text(state.step + "…", style = MaterialTheme.typography.titleMedium)
        }
        is CodesState.Error -> Centered(modifier) {
            Text("Couldn't read codes", style = MaterialTheme.typography.titleMedium)
            Text(state.message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
            ScanButton(onScan)
        }
        is CodesState.Result -> ResultList(state, onScan, onClearRequest = { confirmClear = true }, modifier)
    }

    val report = (state as? CodesState.Result)?.report
    if (confirmClear && report != null) {
        val count = report.stored.size + report.pending.size
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(if (count == 1) "Clear 1 code?" else "Clear $count codes?") },
            text = {
                Text(
                    "This turns off the check-engine light and resets the readiness monitors. " +
                        "The car may fail an emissions inspection until they've re-run over a few drives. " +
                        "If the fault is still there, the code comes back.",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; onClear() }) {
                    Text("Clear codes", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Centered(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

@Composable
private fun ScanButton(onScan: () -> Unit) {
    Button(onClick = onScan, modifier = Modifier.size(width = 200.dp, height = 72.dp)) {
        Text("Scan", style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun ResultList(state: CodesState.Result, onScan: () -> Unit, onClearRequest: () -> Unit, modifier: Modifier) {
    val report = state.report
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.message?.let { msg -> item { Text(msg, style = MaterialTheme.typography.bodyMedium) } }
        item { SummaryCard(report) }
        if (report.stored.isNotEmpty()) {
            item { SectionTitle("Stored codes") }
            items(report.stored, key = { "s" + it.code }) { dtc ->
                CodeCard(dtc, report.freezeFrame?.takeIf { it.dtc == dtc })
            }
        }
        if (report.pending.isNotEmpty()) {
            item { SectionTitle("Pending codes", "Seen once; stored if the fault repeats") }
            items(report.pending, key = { "p" + it.code }) { CodeCard(it, null) }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                Button(onClick = onScan) { Text("Scan again") }
                if (report.stored.isNotEmpty() || report.pending.isNotEmpty() || report.milOn == true) {
                    OutlinedButton(
                        onClick = onClearRequest,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("Clear codes") }
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(report: DtcReport) {
    val problem = report.milOn == true || report.stored.isNotEmpty()
    val colors = if (problem) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer)
    } else {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer)
    }
    Card(colors = colors, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (problem) Icons.Default.Warning else Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                val light = when (report.milOn) {
                    true -> "Check-engine light ON"
                    false -> "Check-engine light off"
                    null -> "Engine computer"
                }
                Text(light, style = MaterialTheme.typography.titleMedium)
                val stored = report.stored.size
                Text(
                    when (stored) {
                        0 -> "No stored codes"
                        1 -> "1 stored code"
                        else -> "$stored stored codes"
                    } + if (report.pending.isNotEmpty()) " · ${report.pending.size} pending" else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (report.readiness.isNotEmpty()) {
                    val notReady = report.readiness.filterNot { it.complete }
                    Text(
                        if (notReady.isEmpty()) "Readiness: all ${report.readiness.size} monitors complete"
                        else "Not ready yet: " + notReady.joinToString { it.name },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Text(
                    "Scanned " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(report.scannedAt)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String? = null) {
    Column(Modifier.padding(top = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun CodeCard(dtc: Dtc, freezeFrame: FreezeFrame?) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(dtc.code, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            Text(DtcDescriptions.describe(dtc), style = MaterialTheme.typography.bodyLarge)
            if (freezeFrame != null && freezeFrame.values.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Text("When it was stored", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                freezeFrame.values.forEach { v ->
                    val readout = Readouts.of(v.key)
                    Row {
                        Text(readout.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text("${readout.format(v.value)} ${readout.unit}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
