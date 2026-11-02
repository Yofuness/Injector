package dev.johann.injector.ui.vcds

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import dev.johann.injector.core.vcds.VcdsModelFit

/** Result of a VCDS-only drive: a model the app can run on OBD signals. */
@Composable
fun VcdsModelDialog(fit: VcdsModelFit, onApply: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("VCDS fuel model") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "%.0f minutes, %d fuelling points%s.".format(fit.minutes, fit.points, fit.ecu?.let { " · ${it.substringBefore(',')}" } ?: ""),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "Predicts injected fuel from " + fit.model.features.joinToString(" and ") {
                        when (it.name) { "AIR" -> "air mass"; else -> "boost" }
                    } + " plus RPM.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    "On the part of the drive it didn't learn from: within %.2f L/h (R² %.2f).".format(fit.holdoutRmseLph, fit.holdoutR2),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (fit.skipped.isNotEmpty()) {
                    Text(
                        "Left out " + fit.skipped.joinToString { if (it.name == "AIR") "air mass" else "boost" } +
                            ": your ECU doesn't send it over OBD.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text(
                    "Applying runs it next to load × RPM on every drive (and re-runs past drives). Fill-ups decide which one is shown.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { TextButton(onClick = onApply) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
