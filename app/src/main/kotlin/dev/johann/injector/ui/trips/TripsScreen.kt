package dev.johann.injector.ui.trips

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.johann.injector.data.EconomyUnit
import dev.johann.injector.trips.Trip
import dev.johann.injector.trips.TripDay
import dev.johann.injector.trips.TripLog
import dev.johann.injector.trips.TripTotals
import dev.johann.injector.ui.Economy
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable
fun TripsScreen(log: TripLog, unit: EconomyUnit, modifier: Modifier = Modifier, zone: ZoneId = ZoneId.systemDefault()) {
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SummaryCard(log.last30Days, unit) }
        if (log.days.isEmpty()) {
            item {
                Text(
                    "Every drive shows up here once it ends, with its distance, fuel and cost.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        items(log.days, key = { it.date.toEpochDay() }) { day -> DayCard(day, unit, zone) }
    }
}

@Composable
private fun SummaryCard(t: TripTotals, unit: EconomyUnit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Last 30 days", style = MaterialTheme.typography.titleMedium)
            if (t.count == 0) {
                Text("No drives yet", style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(
                    "${economy(t.lPer100Km, unit)} · ${t.count} trip${if (t.count == 1) "" else "s"}",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Medium,
                )
                Text(totalsLine(t), style = MaterialTheme.typography.bodyMedium)
            }
            Text("Fuel uses the current calibration, so past trips update as fill-ups are logged.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun DayCard(day: TripDay, unit: EconomyUnit, zone: ZoneId) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            val totals = day.totals
            Row(verticalAlignment = Alignment.Bottom) {
                Text(formatDay(day.date), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (day.trips.size > 1) Text(economy(totals.lPer100Km, unit), style = MaterialTheme.typography.labelLarge)
            }
            if (day.trips.size > 1) {
                Text(totalsLine(totals), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            day.trips.forEach { trip ->
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                TripRow(trip, unit, zone)
            }
        }
    }
}

@Composable
private fun TripRow(trip: Trip, unit: EconomyUnit, zone: ZoneId) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                "${timeFormat.format(Instant.ofEpochMilli(trip.startedAt).atZone(zone))} · ${trip.minutes} min",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                listOfNotNull(
                    trip.km?.let { "%.1f km".format(Locale.getDefault(), it) },
                    trip.liters?.let { "%.2f L".format(Locale.getDefault(), it) },
                    trip.cost?.let { "%.2f".format(Locale.getDefault(), it) },
                ).joinToString(" · ").ifEmpty { "No readings" },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(economy(trip.lPer100Km, unit), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
    }
}

private fun economy(lPer100Km: Double?, unit: EconomyUnit) =
    "${Economy.format(lPer100Km?.let { Economy.economy(it, unit) })} ${Economy.unitLabel(unit)}"

private fun totalsLine(t: TripTotals) =
    listOfNotNull(
        "%.0f km".format(Locale.getDefault(), t.km),
        "%.1f L".format(Locale.getDefault(), t.liters),
        t.cost?.let { "%.2f".format(Locale.getDefault(), it) },
    ).joinToString(" · ")

private fun formatDay(d: LocalDate) = weekdayFormat.format(d) + ", " + dateFormat.format(d)

private val weekdayFormat = DateTimeFormatter.ofPattern("EEE")
private val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
private val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
