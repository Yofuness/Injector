package dev.johann.injector.ui.vcds

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import dev.johann.injector.core.fuel.FuelModelParams
import dev.johann.injector.core.vcds.VcdsCalibrationResult

@Composable
fun VcdsResultDialog(result: VcdsCalibrationResult, onApply: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("VCDS calibration") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "${result.points} matching points · clocks %+.1f s apart (RPM match %.2f)"
                        .format(result.clockOffsetMillis / 1000.0, result.rpmCorrelation),
                    style = MaterialTheme.typography.bodyMedium,
                )
                val change = result.loadRpmScale / FuelModelParams.DEFAULT_LOAD_RPM_SCALE - 1
                Text(
                    "Load × RPM fits within %.2f L/h (R² %.2f); the default model read %.0f%% too %s."
                        .format(result.loadOnly.rmse, result.loadOnly.r2, kotlin.math.abs(change) * 100, if (change > 0) "low" else "high"),
                    style = MaterialTheme.typography.bodyMedium,
                )
                result.blend?.let { blend ->
                    Text(
                        if (result.useBlend) {
                            "Adding air flow improves it to %.2f L/h, so the blend will be used.".format(blend.rmse)
                        } else {
                            "Adding air flow: %.2f L/h, not enough better to be worth it.".format(blend.rmse)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Text(
                    "Applying resets the fill-up correction to ×1.000; tanks from now on refine it again.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { TextButton(onClick = onApply) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
