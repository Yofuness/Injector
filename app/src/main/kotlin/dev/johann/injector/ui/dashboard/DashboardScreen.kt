package dev.johann.injector.ui.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.johann.injector.connection.LiveDataSource
import dev.johann.injector.core.fuel.FuelSnapshot
import dev.johann.injector.core.poll.PollStats
import dev.johann.injector.core.poll.Sample
import dev.johann.injector.core.session.SessionState
import dev.johann.injector.data.EconomyUnit
import dev.johann.injector.ui.Economy
import dev.johann.injector.ui.Readouts

@Composable
fun DashboardScreen(
    state: SessionState,
    latest: Map<String, Sample>,
    history: Map<String, List<Sample>>,
    stats: List<PollStats>,
    fuel: FuelSnapshot?,
    unit: EconomyUnit,
    /** Since the last full fill-up, including this drive; null before the first fill-up. */
    tankLPer100Km: Double?,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onDrivingMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Auto-setup: once live, tiles are whatever the ECU actually supports.
    val keys = Readouts.sorted(stats.filterNot { it.disabled }.map { it.key }.ifEmpty { latest.keys.toList() })
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 160.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            StatusCard(state, stats, onConnect, onDisconnect)
        }
        if (state is SessionState.Live || fuel != null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "fuel") {
                FuelTile(fuel, unit, tankLPer100Km, history[LiveDataSource.FUEL_RATE_KEY].orEmpty(), onDrivingMode)
            }
        }
        items(keys, key = { it }) { key ->
            ReadingTile(key, latest[key], history[key].orEmpty())
        }
    }
}

@Composable
private fun StatusCard(state: SessionState, stats: List<PollStats>, onConnect: () -> Unit, onDisconnect: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(statusTitle(state), style = MaterialTheme.typography.titleMedium)
                statusDetail(state, stats)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.width(12.dp))
            when (state) {
                is SessionState.Connecting, SessionState.Initializing -> {
                    CircularProgressIndicator(Modifier.padding(end = 12.dp).width(24.dp).height(24.dp), strokeWidth = 3.dp)
                    FilledTonalButton(onClick = onDisconnect) { Text("Cancel") }
                }
                is SessionState.Live -> FilledTonalButton(onClick = onDisconnect) { Text("Disconnect") }
                else -> Button(onClick = onConnect) { Text("Connect") }
            }
        }
    }
}

private fun statusTitle(state: SessionState) = when (state) {
    SessionState.Idle -> "Not connected"
    is SessionState.Connecting -> "Connecting…"
    SessionState.Initializing -> "Talking to the ECU…"
    is SessionState.Live -> "Live"
    is SessionState.Ended -> "Trip ended"
    is SessionState.Failed -> "Connection failed"
}

private fun statusDetail(state: SessionState, stats: List<PollStats>): String? = when (state) {
    is SessionState.Connecting -> state.target.ifEmpty { null }
    SessionState.Initializing -> "First connect on K-line can take ~10 s"
    is SessionState.Live -> {
        val hz = stats.sumOf { it.hz }
        "${state.setup.protocolName ?: "Protocol ${state.setup.protocol}"} · %.1f readings/s".format(hz)
    }
    is SessionState.Ended -> "ECU stopped answering"
    is SessionState.Failed -> state.message
    SessionState.Idle -> null
}

@Composable
private fun FuelTile(fuel: FuelSnapshot?, unit: EconomyUnit, tankLPer100Km: Double?, rateHistory: List<Sample>, onDrivingMode: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (fuel?.estimate?.fuelCut == true) "Fuel economy · fuel cut" else "Fuel economy",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(onClick = onDrivingMode) { Text("Driving mode") }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                val (value, valueUnit) = Economy.instant(fuel, unit)
                Text(value, style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(6.dp))
                Text(valueUnit, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 10.dp))
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(bottom = 8.dp)) {
                    Text("Trip avg", style = MaterialTheme.typography.labelMedium)
                    Text("${Economy.trip(fuel, unit)} ${Economy.unitLabel(unit)}", style = MaterialTheme.typography.titleMedium)
                    fuel?.let {
                        Text(
                            "%.1f L · %.1f km".format(it.tripLiters, it.tripKm),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    tankLPer100Km?.let {
                        Text("Tank avg", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                        Text("${Economy.format(Economy.economy(it, unit))} ${Economy.unitLabel(unit)}", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Sparkline(rateHistory, Modifier.fillMaxWidth().height(40.dp))
        }
    }
}

@Composable
private fun ReadingTile(key: String, sample: Sample?, history: List<Sample>) {
    val readout = Readouts.of(key)
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp)) {
            Text(readout.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    sample?.let { readout.format(it.value) } ?: "–",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(4.dp))
                Text(readout.unit, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 6.dp))
            }
            Spacer(Modifier.height(8.dp))
            Sparkline(history, Modifier.fillMaxWidth().height(32.dp))
        }
    }
}

@Composable
private fun Sparkline(samples: List<Sample>, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        if (samples.size < 2) return@Canvas
        val t0 = samples.first().atMillis
        val span = (samples.last().atMillis - t0).coerceAtLeast(1).toFloat()
        val lo = samples.minOf { it.value }
        val range = (samples.maxOf { it.value } - lo).takeIf { it > 1e-9 } ?: 1.0
        val path = Path()
        samples.forEachIndexed { i, s ->
            val p = Offset(
                (s.atMillis - t0) / span * size.width,
                size.height - ((s.value - lo) / range).toFloat() * size.height,
            )
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}
