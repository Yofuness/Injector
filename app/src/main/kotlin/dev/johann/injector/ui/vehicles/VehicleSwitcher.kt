package dev.johann.injector.ui.vehicles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.johann.injector.data.VehicleEntity

/** Top-bar title that shows the active vehicle and switches between vehicles. */
@Composable
fun VehicleSwitcher(
    vehicles: List<VehicleEntity>,
    active: VehicleEntity?,
    onSelect: (Long) -> Unit,
    onDetails: () -> Unit,
    onManage: () -> Unit,
    initiallyOpen: Boolean = false,
) {
    var open by remember { mutableStateOf(initiallyOpen) }
    Box {
        Row(Modifier.clickable { open = true }, verticalAlignment = Alignment.CenterVertically) {
            Text(active?.name ?: "Injector")
            Icon(Icons.Default.ArrowDropDown, contentDescription = "Switch vehicle")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            vehicles.forEach { v ->
                DropdownMenuItem(
                    text = { Text(v.name) },
                    leadingIcon = { if (v.id == active?.id) Icon(Icons.Default.Check, contentDescription = "Active") },
                    onClick = { open = false; onSelect(v.id) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Vehicle details") }, onClick = { open = false; onDetails() })
            DropdownMenuItem(text = { Text("Manage vehicles") }, onClick = { open = false; onManage() })
        }
    }
}
