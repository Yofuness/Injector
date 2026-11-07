package dev.johann.injector.ui.fillups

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.johann.injector.core.fuel.FillUp
import dev.johann.injector.core.fuel.FuelSource
import dev.johann.injector.core.fuel.Tank
import dev.johann.injector.data.DistanceUnit
import dev.johann.injector.data.EconomyUnit
import dev.johann.injector.data.FillUpEntity
import dev.johann.injector.data.VolumeUnit
import dev.johann.injector.fillups.FillUpOverview
import dev.johann.injector.ui.Economy
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun FillUpsScreen(
    overview: FillUpOverview,
    unit: EconomyUnit,
    onAdd: (FillUpEntity) -> Unit,
    onDelete: (Long) -> Unit,
    modifier: Modifier = Modifier,
    showAddDialog: Boolean = false,
    volumeUnit: VolumeUnit = VolumeUnit.LITERS,
    distanceUnit: DistanceUnit = DistanceUnit.KM,
    onEntryUnitsChange: (VolumeUnit, DistanceUnit) -> Unit = { _, _ -> },
) {
    var adding by remember { mutableStateOf(showAddDialog) }
    var deleting by remember { mutableStateOf<FillUp?>(null) }
    val tankByEnd = overview.tanks.associateBy { it.endMillis }

    Box(modifier.fillMaxSize()) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { LearningCard(overview, unit) }
            if (overview.fills.isEmpty()) {
                item {
                    Text(
                        "Fill up to the brim, reset the trip meter, and log it here. " +
                            "From the second full tank on, the app compares its estimate with what you really used.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            items(overview.fills.sortedByDescending { it.atMillis }, key = { it.id }) { fill ->
                FillCard(fill, tankByEnd[fill.atMillis]?.takeIf { fill.full }, unit, onDelete = { deleting = fill })
            }
        }
        ExtendedFloatingActionButton(
            onClick = { adding = true },
            icon = { Icon(Icons.Default.Add, null) },
            text = { Text("Add fill-up") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    if (adding) {
        AddFillUpDialog(
            onDismiss = { adding = false },
            onSave = { adding = false; onAdd(it) },
            volumeUnit = volumeUnit,
            distanceUnit = distanceUnit,
            onUnitsChange = onEntryUnitsChange,
        )
    }
    deleting?.let { fill ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this fill-up?") },
            text = { Text("${formatDate(fill.atMillis)}: %.1f L. Learning is recalculated without it.".format(fill.liters)) },
            confirmButton = {
                TextButton(onClick = { deleting = null; onDelete(fill.id) }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LearningCard(o: FillUpOverview, unit: EconomyUnit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Calibration", style = MaterialTheme.typography.titleMedium)
            val usable = o.tanks.size
            Text(
                when {
                    o.correction != null -> "Estimate ×%.3f, learned from %d tank%s".format(o.correction, usable, if (usable == 1) "" else "s")
                    o.fills.none { it.full } -> "Not calibrated: log a full fill-up to start the first tank"
                    else -> "Not calibrated yet: the next full fill-up completes the first tank"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            if (o.model.tanksCompared > 0 || o.model.source == FuelSource.VCDS) {
                Text(
                    when {
                        o.model.tanksCompared == 0 -> "Showing the VCDS model until a tank has run both estimates"
                        o.model.source == FuelSource.VCDS -> "VCDS model beats load × RPM over ${o.model.tanksCompared} tank${if (o.model.tanksCompared == 1) "" else "s"}"
                        else -> "Load × RPM beats the VCDS model over ${o.model.tanksCompared} tank${if (o.model.tanksCompared == 1) "" else "s"}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (o.factors.speedPid != 1.0 || o.factors.odometer != 1.0) {
                Text(
                    "Speedometer %+.1f%% · odometer %+.1f%% vs GPS".format((1 / o.factors.speedPid - 1) * 100, (1 / o.factors.odometer - 1) * 100),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (o.currentTankStart != null && o.currentTankKm > 0) {
                Text(
                    "This tank so far: ${Economy.format(Economy.economy(o.currentTankLiters / o.currentTankKm * 100, unit))} ${Economy.unitLabel(unit)} " +
                        "over %.0f km logged".format(o.currentTankKm),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun FillCard(fill: FillUp, tank: Tank?, unit: EconomyUnit, onDelete: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, top = 8.dp, end = 4.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(formatDate(fill.atMillis), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "%.1f L · %.0f km".format(fill.liters, fill.tripKm) + if (fill.full) "" else " · partial",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, contentDescription = "Delete fill-up") }
            }
            if (tank != null) {
                HorizontalDivider(Modifier.padding(top = 4.dp, bottom = 8.dp, end = 12.dp))
                Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text("Tank", style = MaterialTheme.typography.labelMedium)
                        Text(
                            "${Economy.format(tank.actualLPer100Km?.let { Economy.economy(it, unit) })} ${Economy.unitLabel(unit)}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        tank.estimateError?.let { err ->
                            val pct = (err * 100).roundToInt()
                            Text(
                                "App said ${Economy.format(tank.shownLPer100Km?.let { Economy.economy(it, unit) })} " +
                                    "(${if (pct > 0) "+" else ""}$pct%)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (abs(pct) <= 5) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.tertiary,
                            )
                        } ?: Text("Not enough logged driving to compare", style = MaterialTheme.typography.bodySmall)
                        tank.totalPrice?.let { price ->
                            Text(
                                String.format(Locale.getDefault(), "%.2f total · %.3f/L", price, price / tank.liters),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatDate(millis: Long) = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))
