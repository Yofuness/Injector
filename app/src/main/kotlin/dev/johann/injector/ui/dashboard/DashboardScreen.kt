package dev.johann.injector.ui.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import dev.johann.injector.ui.Readout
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
    /** Tiles for the keys this ECU delivers, in order (see [DashboardLayout.resolve]). */
    tiles: List<TileConfig> = availableKeys(stats, latest).map { TileConfig(it, DashboardLayout.defaultStyle(it)) },
    editing: Boolean = false,
    onTilesChange: (List<TileConfig>) -> Unit = {},
) {
    val visible = tiles.filterNot { it.hidden }
    val hidden = tiles.filter { it.hidden }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 160.dp),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!editing) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                StatusCard(state, stats, onConnect, onDisconnect)
            }
        } else {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "Arrows move a tile, the style button switches number / gauge / graph, the eye hides it.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (state is SessionState.Live || fuel != null) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "fuel") {
                FuelTile(fuel, unit, tankLPer100Km, history[LiveDataSource.FUEL_RATE_KEY].orEmpty(), onDrivingMode)
            }
        }
        items(visible, key = { it.key }) { tile ->
            Column {
                val estimated = tile.key == LiveDataSource.BOOST_KEY && (latest[LiveDataSource.BOOST_ESTIMATED_KEY]?.value ?: 0.0) > 0.5
                ReadingTile(tile, latest[tile.key], history[tile.key].orEmpty(), estimated)
                if (editing) {
                    TileControls(
                        tile,
                        first = tile == visible.first(),
                        last = tile == visible.last(),
                        onMove = { delta -> onTilesChange(DashboardLayout.move(tiles, tile.key, delta)) },
                        onStyle = { onTilesChange(DashboardLayout.cycleStyle(tiles, tile.key)) },
                        onHide = { onTilesChange(DashboardLayout.setHidden(tiles, tile.key, true)) },
                    )
                }
            }
        }
        if (editing && hidden.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("Hidden", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            }
            items(hidden, key = { "hidden-" + it.key }) { tile ->
                OutlinedButton(onClick = { onTilesChange(DashboardLayout.setHidden(tiles, tile.key, false)) }) {
                    Icon(Icons.Default.Visibility, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(Readouts.of(tile.key).label)
                }
            }
        }
    }
}

/** Keys the ECU delivers: what's being polled, or whatever has arrived. */
fun availableKeys(stats: List<PollStats>, latest: Map<String, Sample>): List<String> {
    val polled = stats.filterNot { it.disabled }.map { it.key }.ifEmpty { latest.keys.filterNot { it == LiveDataSource.BOOST_ESTIMATED_KEY } }
    // Boost is derived from intake pressure, so it's available wherever MAP is.
    return Readouts.sorted(if ("map" in polled) (polled + LiveDataSource.BOOST_KEY).distinct() else polled)
}

@Composable
private fun TileControls(
    tile: TileConfig,
    first: Boolean,
    last: Boolean,
    onMove: (Int) -> Unit,
    onStyle: () -> Unit,
    onHide: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onMove(-1) }, enabled = !first) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Move ${tile.key} earlier")
            }
            IconButton(onClick = { onMove(1) }, enabled = !last) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Move ${tile.key} later")
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onHide) { Icon(Icons.Default.VisibilityOff, contentDescription = "Hide ${tile.key}") }
        }
        // Full width of its own: a 160 dp tile can't fit the label next to three icons.
        OutlinedButton(onClick = onStyle, modifier = Modifier.fillMaxWidth()) {
            Text("Style: " + tile.style.name.lowercase().replaceFirstChar { it.uppercase() }, maxLines = 1)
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
private fun ReadingTile(tile: TileConfig, sample: Sample?, history: List<Sample>, estimated: Boolean = false) {
    val readout = Readouts.of(tile.key)
    // "~" and "(est.)": above the OBD cap the value comes from air flow, not the sensor.
    val value = sample?.let { (if (estimated) "~" else "") + readout.format(it.value) } ?: "–"
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp).height(TILE_CONTENT_HEIGHT)) {
            Text(
                readout.label + if (estimated) " (est.)" else "",
                style = MaterialTheme.typography.labelLarge,
                color = if (estimated) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (tile.style) {
                TileStyle.GAUGE -> Gauge(sample?.value, readout, value, Modifier.fillMaxWidth().weight(1f))
                TileStyle.NUMBER -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.CenterStart) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(value, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.width(4.dp))
                        Text(readout.unit, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
                    }
                }
                TileStyle.GRAPH -> {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(value, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.width(4.dp))
                        Text(readout.unit, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Sparkline(history, Modifier.fillMaxWidth().weight(1f))
                }
            }
        }
    }
}

/** Equal tile heights keep the grid rows tidy whatever mix of styles is chosen. */
private val TILE_CONTENT_HEIGHT = 112.dp

/** 240° arc gauge: track, filled part up to the value, reading in the middle. */
@Composable
private fun Gauge(value: Double?, readout: Readout, text: String, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fill = MaterialTheme.colorScheme.primary
    val fraction = value?.let { ((it - readout.min) / (readout.max - readout.min)).coerceIn(0.0, 1.0).toFloat() } ?: 0f
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxHeight().aspectRatio(1f).padding(4.dp)) {
            val stroke = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
            drawArc(track, startAngle = 150f, sweepAngle = 240f, useCenter = false, style = stroke)
            if (fraction > 0f) drawArc(fill, startAngle = 150f, sweepAngle = 240f * fraction, useCenter = false, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
            Text(readout.unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
