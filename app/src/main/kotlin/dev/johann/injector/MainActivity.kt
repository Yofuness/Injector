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
import androidx.compose.material.icons.filled.Route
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.johann.injector.background.CarAssociation
import dev.johann.injector.connection.BluetoothLink
import dev.johann.injector.connection.ConnectedBluetooth
import dev.johann.injector.connection.LiveDataSource
import dev.johann.injector.background.DriveService
import dev.johann.injector.background.RootAllowlist
import dev.johann.injector.data.AppSettings
import dev.johann.injector.data.VehicleEntity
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
import dev.johann.injector.ui.trips.TripsScreen
import dev.johann.injector.ui.theme.InjectorTheme
import dev.johann.injector.ui.vcds.VcdsHowToScreen
import dev.johann.injector.ui.vehicles.LookupState
import dev.johann.injector.ui.vehicles.NameDialog
import dev.johann.injector.ui.vehicles.VehicleDetailsScreen
import dev.johann.injector.ui.vehicles.VehicleSwitcher
import dev.johann.injector.ui.vehicles.VehiclesScreen
import dev.johann.injector.vehicles.VehicleRepository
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
    val trips by container.trips.log.collectAsStateWithLifecycle()
    val vehicles by container.vehicles.vehicles.collectAsStateWithLifecycle()
    val activeVehicle by container.vehicles.active.collectAsStateWithLifecycle()
    val newVehicle by container.connection.newVehicle.collectAsStateWithLifecycle()
    val speedCalibration by container.connection.speedCalibration.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var drivingMode by rememberSaveable { mutableStateOf(false) }
    var editingTiles by rememberSaveable { mutableStateOf(false) }
    var showVehicles by rememberSaveable { mutableStateOf(false) }
    var detailsId by rememberSaveable { mutableStateOf<Long?>(null) }
    var lookup by remember { mutableStateOf<LookupState>(LookupState.Idle) }
    fun updateActive(change: (VehicleEntity) -> VehicleEntity) {
        activeVehicle?.let { v -> scope.launch { container.vehicles.update(v.id, change) } }
    }
    val savedTiles = DashboardLayout.parse(activeVehicle?.dashboardLayout)
    // Parked: fall back to the PIDs seen on the last connect, so tiles can be arranged offline.
    val available = availableKeys(stats, latest).ifEmpty {
        activeVehicle?.pidSet?.let { pids ->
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
    if (hasBtPermission && tab == 4) {
        DisposableEffect(Unit) {
            val watcher = ConnectedBluetooth(context) { connectedAddresses = it }
            watcher.start()
            onDispose { watcher.stop() }
        }
    }
    fun backgroundLocationGranted() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
    var hasBackgroundLocation by remember { mutableStateOf(backgroundLocationGranted()) }
    // Android grants it on its own settings page, so look again on coming back.
    LifecycleResumeEffect(Unit) {
        hasBackgroundLocation = backgroundLocationGranted()
        onPauseOrDispose {}
    }
    val backgroundLocationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasBackgroundLocation = it }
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
            updateActive { it.copy(carBluetoothAddress = car.address, carBluetoothName = car.name) }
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
            activeVehicle?.carBluetoothAddress?.let { CarAssociation.forget(context, it) }
            updateActive { it.copy(carBluetoothAddress = null, carBluetoothName = null) }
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

    newVehicle?.let { v ->
        NameDialog(
            title = "New car",
            initial = "",
            confirm = "Save",
            message = "Injector connected to a car it hasn't seen before" + (v.vin?.let { " (VIN $it)" } ?: "") +
                ". Its drives and fill-ups are kept separate. What should it be called?",
            onDismiss = container.connection::dismissNewVehicle,
        ) { name ->
            container.connection.dismissNewVehicle()
            scope.launch { container.vehicles.update(v.id) { it.copy(name = name) } }
        }
    }
    if (vcdsHowTo) {
        VcdsHowToScreen(onClose = { vcdsHowTo = false })
        return
    }
    detailsId?.let { id ->
        val v = vehicles.firstOrNull { it.id == id }
        if (v == null) {
            detailsId = null
        } else {
            val stats by remember(id) { container.vehicles.stats(id) }.collectAsStateWithLifecycle(null)
            VehicleDetailsScreen(
                vehicle = v,
                stats = stats,
                fillUps = if (id == activeVehicle?.id) fillUps else null,
                isActive = id == activeVehicle?.id,
                canDelete = vehicles.size > 1,
                unit = settings.economyUnit,
                lookup = lookup,
                onLookup = {
                    val vin = v.vin ?: return@VehicleDetailsScreen
                    lookup = LookupState.Running
                    scope.launch {
                        runCatching { container.vinLookup.lookup(vin) }
                            .onSuccess { d ->
                                container.vehicles.update(id) {
                                    it.copy(
                                        make = d.make ?: it.make, model = d.model ?: it.model, modelYear = d.modelYear ?: it.modelYear,
                                        engine = it.engine ?: d.engine, displacementCc = d.displacementCc ?: it.displacementCc,
                                        cylinders = d.cylinders ?: it.cylinders, fuelType = d.fuelType ?: it.fuelType, detailsJson = d.raw,
                                    )
                                }
                                lookup = LookupState.Idle
                            }
                            .onFailure { lookup = LookupState.Failed(it.message ?: "Lookup failed") }
                    }
                },
                onSave = { updated -> scope.launch { container.vehicles.update(id) { updated } } },
                onMakeActive = { scope.launch { container.vehicles.setActive(id) } },
                onCopyVin = { vin ->
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("VIN", vin))
                },
                onDelete = {
                    v.carBluetoothAddress?.let { CarAssociation.forget(context, it) }
                    detailsId = null
                    scope.launch { container.vehicles.delete(id) }
                },
                onClose = { detailsId = null; lookup = LookupState.Idle },
            )
            return
        }
    }
    if (showVehicles) {
        VehiclesScreen(
            vehicles = vehicles,
            activeId = activeVehicle?.id,
            onOpen = { detailsId = it },
            onAdd = { name -> scope.launch { container.vehicles.create(name) } },
            onClose = { showVehicles = false },
        )
        return
    }
    if (drivingMode) {
        DrivingModeScreen(fuel, latest["speed"], settings.economyUnit, onClose = { drivingMode = false })
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    when {
                        tab == 0 && editingTiles -> Text("Edit tiles")
                        // Data on these tabs is per vehicle, so the title says (and switches) which one.
                        tab <= 2 -> VehicleSwitcher(
                            vehicles = vehicles,
                            active = activeVehicle,
                            onSelect = { id -> scope.launch { container.vehicles.setActive(id) } },
                            onDetails = { detailsId = activeVehicle?.id },
                            onManage = { showVehicles = true },
                        )
                        else -> Text(listOf("Injector", "Trips", "Fill-ups", "Codes", "Settings")[tab])
                    }
                },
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
                NavigationBarItem(tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Default.Route, null) }, label = { Text("Trips") })
                NavigationBarItem(tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Default.LocalGasStation, null) }, label = { Text("Fill-ups") })
                NavigationBarItem(tab == 3, onClick = { tab = 3 }, icon = { Icon(Icons.Default.Build, null) }, label = { Text("Codes") })
                NavigationBarItem(tab == 4, onClick = { tab = 4 }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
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
                    updateActive { v ->
                        v.copy(dashboardLayout = DashboardLayout.serialize(DashboardLayout.merge(DashboardLayout.parse(v.dashboardLayout), updated)))
                    }
                },
            )
            1 -> TripsScreen(trips, settings.economyUnit, modifier)
            2 -> FillUpsScreen(
                fillUps, settings.economyUnit,
                onAdd = { scope.launch { container.fillUps.add(it) } },
                onDelete = { scope.launch { container.fillUps.delete(it) } },
                modifier = modifier,
                volumeUnit = settings.fillUpVolume,
                distanceUnit = settings.fillUpDistance,
                onEntryUnitsChange = { volume, distance ->
                    scope.launch { container.settings.update { it.copy(fillUpVolume = volume, fillUpDistance = distance) } }
                },
            )
            3 -> CodesScreen(codesState, container.codes::scan, container.codes::clear, modifier)
            else -> ConnectionScreen(
                settings = settings,
                vehicle = activeVehicle ?: VehicleEntity(name = VehicleRepository.FIRST_NAME),
                onVehicleChange = ::updateActive,
                onManageVehicles = { showVehicles = true },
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
                adapterLink = BluetoothLink.parse(settings.adapterLink),
                skippedKeys = skipped,
                onCopyEventLog = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard.setPrimaryClip(ClipData.newPlainText("Injector event log", eventLog.joinToString("\n")))
                },
                onRequestLocationPermission = { callback ->
                    onLocationResult = callback
                    locationLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                },
                backgroundLocation = hasBackgroundLocation,
                onRequestBackgroundLocation = { backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) },
                speedCalibrationProgress = speedCalibration,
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
