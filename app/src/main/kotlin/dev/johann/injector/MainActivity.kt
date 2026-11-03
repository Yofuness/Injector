package dev.johann.injector

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.result.IntentSenderRequest
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import dev.johann.injector.background.CarAssociation
import dev.johann.injector.connection.ConnectedBluetooth
import dev.johann.injector.connection.LiveDataSource
import dev.johann.injector.background.DriveService
import dev.johann.injector.background.RootAllowlist
import dev.johann.injector.data.AppSettings
import dev.johann.injector.ui.codes.CodesScreen
import dev.johann.injector.ui.connection.AutoStartUi
import dev.johann.injector.ui.connection.BondedDevice
import dev.johann.injector.ui.connection.ConnectionScreen
import dev.johann.injector.core.obd.Pids
import dev.johann.injector.core.poll.PollItem
import dev.johann.injector.ui.Readouts
import dev.johann.injector.ui.dashboard.DashboardLayout
import dev.johann.injector.ui.dashboard.DashboardScreen
import dev.johann.injector.ui.dashboard.availableKeys
import dev.johann.injector.ui.driving.DrivingModeScreen
import dev.johann.injector.ui.fillups.FillUpsScreen
import dev.johann.injector.ui.theme.InjectorTheme
import dev.johann.injector.ui.vcds.VcdsHowToScreen
import dev.johann.injector.ui.vcds.VcdsModelDialog
import dev.johann.injector.ui.vcds.VcdsResultDialog
import dev.johann.injector.vcds.VcdsImport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val settings by container.settings.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    val codesState by container.codes.state.collectAsStateWithLifecycle()
    val fuel by live.fuel.collectAsStateWithLifecycle()
    val eventLog by DebugLog.lines.collectAsStateWithLifecycle()
    val skipped by container.connection.skipped.collectAsStateWithLifecycle()
    val fillUps by container.fillUps.overview.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var drivingMode by rememberSaveable { mutableStateOf(false) }
    var editingTiles by rememberSaveable { mutableStateOf(false) }
    val savedTiles = DashboardLayout.parse(settings.dashboardLayout)
    // Parked: fall back to the PIDs seen on the last connect, so tiles can be arranged offline.
    val available = availableKeys(stats, latest).ifEmpty {
        settings.obdPids?.let { pids ->
            val keys = Pids.all.filter { it.code in pids && it.key !in skipped }.map { it.key }
            keys + (if ("map" in keys) listOf(LiveDataSource.BOOST_KEY) else emptyList()) + PollItem.BATTERY.key
        }.orEmpty()
    }
    val tiles = DashboardLayout.resolve(savedTiles, available, Readouts::sorted)

    val context = LocalContext.current
    var hasBtPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasBtPermission = it }
    var connectedAddresses by remember { mutableStateOf(emptySet<String>()) }
    // Only while the Settings tab is open: that's the one place that shows connection markers.
    if (hasBtPermission && tab == 3) {
        DisposableEffect(Unit) {
            val watcher = ConnectedBluetooth(context) { connectedAddresses = it }
            watcher.start()
            onDispose { watcher.stop() }
        }
    }
    var onLocationResult by remember { mutableStateOf<(Boolean) -> Unit>({}) }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        onLocationResult(result[Manifest.permission.ACCESS_FINE_LOCATION] == true)
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)!!.use { container.exporter.writeZip(it) } }.isSuccess
            }
            Toast.makeText(context, if (ok) "Exported" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }
    val power = context.getSystemService(PowerManager::class.java)
    var batteryUnrestricted by remember { mutableStateOf(power.isIgnoringBatteryOptimizations(context.packageName)) }
    val batteryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        batteryUnrestricted = power.isIgnoringBatteryOptimizations(context.packageName)
    }
    var pendingCar by remember { mutableStateOf<BondedDevice?>(null) }
    val associateLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val car = pendingCar ?: return@rememberLauncherForActivityResult
        pendingCar = null
        if (result.resultCode == Activity.RESULT_OK) {
            CarAssociation.observe(context, car.address)
            scope.launch { container.settings.update { it.copy(carAddress = car.address, carName = car.name) } }
        }
    }
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val autoStart = AutoStartUi(
        batteryUnrestricted = batteryUnrestricted,
        onPickCar = { car ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            pendingCar = car
            CarAssociation.request(
                context, car.address,
                onConfirm = { associateLauncher.launch(IntentSenderRequest.Builder(it).build()) },
                onError = { Toast.makeText(context, it, Toast.LENGTH_LONG).show() },
            )
        },
        onForgetCar = {
            settings.carAddress?.let { CarAssociation.forget(context, it) }
            scope.launch { container.settings.update { it.copy(carAddress = null, carName = null) } }
        },
        onBatteryUnrestricted = {
            @SuppressLint("BatteryLife") // personal app; staying alive during drives is the point
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
            batteryLauncher.launch(intent)
        },
        onRootAllowlist = {
            scope.launch {
                val result = withContext(Dispatchers.IO) { RootAllowlist.apply(context.packageName) }
                Toast.makeText(context, result.fold({ "Root allowlist applied" }, { "Root: ${it.message}" }), Toast.LENGTH_LONG).show()
            }
        },
    )
    var vcdsResult by remember { mutableStateOf<VcdsImport?>(null) }
    var vcdsHowTo by rememberSaveable { mutableStateOf(false) }
    val vcdsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.ISO_8859_1) }
                    container.vcds.analyse(text)
                }
            }
            outcome.onSuccess { vcdsResult = it }
                .onFailure { Toast.makeText(context, it.message ?: "Couldn't read the log", Toast.LENGTH_LONG).show() }
        }
    }
    vcdsResult?.let { import ->
        val apply = {
            vcdsResult = null
            scope.launch {
                withContext(Dispatchers.IO) { container.vcds.apply(import) }
                Toast.makeText(context, "VCDS calibration applied", Toast.LENGTH_SHORT).show()
            }
            Unit
        }
        when (import) {
            is VcdsImport.SameDrive -> VcdsResultDialog(import.result, onApply = apply, onDismiss = { vcdsResult = null })
            is VcdsImport.Standalone -> VcdsModelDialog(import.fit, onApply = apply, onDismiss = { vcdsResult = null })
        }
    }
    val tankLPer100Km = fillUps.currentTankStart?.let {
        val liters = fillUps.currentTankLiters + (fuel?.tripLiters ?: 0.0)
        val km = fillUps.currentTankKm + (fuel?.tripKm ?: 0.0)
        if (km >= 1) liters / km * 100 else null
    }

    if (vcdsHowTo) {
        VcdsHowToScreen(onClose = { vcdsHowTo = false })
        return
    }
    if (drivingMode) {
        DrivingModeScreen(fuel, latest["speed"], settings.economyUnit, onClose = { drivingMode = false })
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (tab == 0 && editingTiles) "Edit tiles" else listOf("Injector", "Fill-ups", "Codes", "Settings")[tab]) },
                actions = {
                    if (tab == 0 && tiles.isNotEmpty()) {
                        IconButton(onClick = { editingTiles = !editingTiles }) {
                            Icon(if (editingTiles) Icons.Default.Check else Icons.Default.Edit, contentDescription = if (editingTiles) "Done" else "Edit tiles")
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Default.Speed, null) }, label = { Text("Dashboard") })
                NavigationBarItem(tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Default.LocalGasStation, null) }, label = { Text("Fill-ups") })
                NavigationBarItem(tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Default.Build, null) }, label = { Text("Codes") })
                NavigationBarItem(tab == 3, onClick = { tab = 3 }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
            }
        },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (tab) {
            0 -> DashboardScreen(
                state, latest, history, stats, fuel, settings.economyUnit, tankLPer100Km,
                // Through the service so the drive keeps logging with the screen off.
                onConnect = { DriveService.start(context) },
                onDisconnect = live::disconnect,
                onDrivingMode = { drivingMode = true },
                modifier = modifier,
                tiles = tiles,
                editing = editingTiles,
                onTilesChange = { updated ->
                    scope.launch {
                        container.settings.update { s ->
                            s.copy(dashboardLayout = DashboardLayout.serialize(DashboardLayout.merge(DashboardLayout.parse(s.dashboardLayout), updated)))
                        }
                    }
                },
            )
            1 -> FillUpsScreen(
                fillUps, settings.economyUnit,
                onAdd = { scope.launch { container.fillUps.add(it) } },
                onDelete = { scope.launch { container.fillUps.delete(it) } },
                modifier = modifier,
            )
            2 -> CodesScreen(codesState, container.codes::scan, container.codes::clear, modifier)
            else -> ConnectionScreen(
                settings = settings,
                bondedDevices = if (hasBtPermission) bondedDevices(context, connectedAddresses) else null,
                state = state,
                stats = stats,
                onSettingsChange = { change -> scope.launch { container.settings.update(change) } },
                onRequestBluetoothPermission = { permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) },
                modifier = modifier,
                onExport = { exportLauncher.launch("injector-export.zip") },
                autoStart = autoStart,
                // VCDS writes CSV in Windows-1252; mime types from file managers vary, so accept anything.
                onImportVcds = { vcdsLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
                onVcdsHowTo = { vcdsHowTo = true },
                eventLog = eventLog,
                skippedKeys = skipped,
                onCopyEventLog = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard.setPrimaryClip(ClipData.newPlainText("Injector event log", eventLog.joinToString("\n")))
                },
                onRequestLocationPermission = { callback ->
                    onLocationResult = callback
                    locationLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                },
            )
        }
    }
}

@SuppressLint("MissingPermission") // only called once BLUETOOTH_CONNECT is granted
private fun bondedDevices(context: android.content.Context, connected: Set<String>): List<BondedDevice> {
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
    return adapter.bondedDevices.orEmpty()
        .map { BondedDevice(it.name ?: it.address, it.address, connected = it.address in connected) }
        .sortedWith(compareByDescending<BondedDevice> { "OBD" in it.name.uppercase() || "ELM" in it.name.uppercase() }.thenBy { it.name })
}
