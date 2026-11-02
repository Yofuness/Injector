package dev.johann.injector

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.johann.injector.data.ConnectionSettings
import dev.johann.injector.ui.codes.CodesScreen
import dev.johann.injector.ui.connection.BondedDevice
import dev.johann.injector.ui.connection.ConnectionScreen
import dev.johann.injector.ui.dashboard.DashboardScreen
import dev.johann.injector.ui.theme.InjectorTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as InjectorApp).container
        setContent {
            InjectorTheme { InjectorRoot(container) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InjectorRoot(container: AppContainer) {
    val live = container.connection
    val state by live.state.collectAsStateWithLifecycle()
    val latest by live.latest.collectAsStateWithLifecycle()
    val history by live.history.collectAsStateWithLifecycle()
    val stats by live.stats.collectAsStateWithLifecycle()
    val settings by container.settings.settings.collectAsStateWithLifecycle(ConnectionSettings())
    val scope = rememberCoroutineScope()
    val codesState by container.codes.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    val context = LocalContext.current
    var hasBtPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasBtPermission = it }

    Scaffold(
        topBar = { TopAppBar(title = { Text(listOf("Injector", "Codes", "Connection")[tab]) }) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Default.Speed, null) }, label = { Text("Dashboard") })
                NavigationBarItem(tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Default.Build, null) }, label = { Text("Codes") })
                NavigationBarItem(tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Default.Bluetooth, null) }, label = { Text("Connection") })
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (tab) {
            0 -> DashboardScreen(state, latest, history, stats, live::connect, live::disconnect, modifier)
            1 -> CodesScreen(codesState, container.codes::scan, container.codes::clear, modifier)
            else -> ConnectionScreen(
                settings = settings,
                bondedDevices = if (hasBtPermission) bondedDevices(context) else null,
                state = state,
                stats = stats,
                onSettingsChange = { change -> scope.launch { container.settings.update(change) } },
                onRequestBluetoothPermission = { permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) },
                modifier = modifier,
            )
        }
    }
}

@SuppressLint("MissingPermission") // only called once BLUETOOTH_CONNECT is granted
private fun bondedDevices(context: android.content.Context): List<BondedDevice> {
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
    return adapter.bondedDevices.orEmpty()
        .map { BondedDevice(it.name ?: it.address, it.address) }
        .sortedWith(compareByDescending<BondedDevice> { "OBD" in it.name.uppercase() || "ELM" in it.name.uppercase() }.thenBy { it.name })
}
