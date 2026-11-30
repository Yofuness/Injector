package dev.johann.injector.connection

import android.content.Context
import dev.johann.injector.DebugLog
import dev.johann.injector.core.boost.BoostEstimator
import dev.johann.injector.core.elm.ElmSetup
import dev.johann.injector.core.elm.SessionLog
import dev.johann.injector.core.obd.Vin
import dev.johann.injector.core.vehicles.VehicleMatch
import dev.johann.injector.core.vehicles.VehicleMatcher
import dev.johann.injector.data.VehicleEntity
import dev.johann.injector.vehicles.VehicleRepository
import dev.johann.injector.core.elm.SessionRecorder
import dev.johann.injector.core.fuel.FuelSnapshot
import dev.johann.injector.core.fuel.FuelTracker
import dev.johann.injector.core.fuel.LoadVerdict
import dev.johann.injector.core.fuel.SpeedCalibrations
import dev.johann.injector.core.fuel.SpeedCalibrator
import dev.johann.injector.core.poll.PollStats
import dev.johann.injector.core.poll.Sample
import dev.johann.injector.core.session.ObdSession
import dev.johann.injector.core.session.SessionState
import dev.johann.injector.core.sim.SimulatedEcuTransport
import dev.johann.injector.core.transport.TcpTransport
import dev.johann.injector.core.obd.Pids
import dev.johann.injector.core.obd.PollRate
import dev.johann.injector.core.transport.Transport
import dev.johann.injector.data.AppSettings
import dev.johann.injector.data.DriveDao
import dev.johann.injector.data.DriveEntity
import dev.johann.injector.data.SampleEntity
import dev.johann.injector.data.SettingsRepository
import dev.johann.injector.data.TransportKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Owns the one live connection: builds the transport from settings, runs an [ObdSession],
 * logs every raw sample to Room under a drive, and keeps short history for the dashboard.
 */
class ConnectionManager(
    private val context: Context,
    private val settings: SettingsRepository,
    private val dao: DriveDao,
    private val vehicles: VehicleRepository,
    private val scope: CoroutineScope,
    /** Shorter and briefer than both of these and the drive is discarded (code scans, false starts). */
    private val minDriveKm: Double = 0.5,
    private val minDriveMillis: Long = 5 * 60_000L,
    /** After a speed calibration lands: relearn fill-ups, whose distances it rescales. */
    private val onSpeedCalibrated: suspend (vehicleId: Long) -> Unit = {},
) : LiveDataSource {
    private val _state = MutableStateFlow<SessionState>(SessionState.Idle)
    override val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _latest = MutableStateFlow<Map<String, Sample>>(emptyMap())
    override val latest: StateFlow<Map<String, Sample>> = _latest.asStateFlow()

    private val _history = MutableStateFlow<Map<String, List<Sample>>>(emptyMap())
    override val history: StateFlow<Map<String, List<Sample>>> = _history.asStateFlow()

    private val _stats = MutableStateFlow<List<PollStats>>(emptyList())
    override val stats: StateFlow<List<PollStats>> = _stats.asStateFlow()

    private val _fuel = MutableStateFlow<FuelSnapshot?>(null)
    override val fuel: StateFlow<FuelSnapshot?> = _fuel.asStateFlow()

    private val _skipped = MutableStateFlow<Set<String>>(emptySet())

    /** Readings left out because they never change on this car (e.g. a diesel's "throttle"). */
    val skipped: StateFlow<Set<String>> = _skipped.asStateFlow()

    private val _speedCalibration = MutableStateFlow<Double?>(null)

    /** Progress (0..1) of the armed speed calibration during a drive; null when none is running. */
    val speedCalibration: StateFlow<Double?> = _speedCalibration.asStateFlow()

    private val _newVehicle = MutableStateFlow<VehicleEntity?>(null)

    /** A vehicle created for a VIN nobody had; the UI asks for a name, then clears it. */
    val newVehicle: StateFlow<VehicleEntity?> = _newVehicle.asStateFlow()

    fun dismissNewVehicle() {
        _newVehicle.value = null
    }

    private var job: Job? = null

    @Volatile
    private var session: ObdSession? = null

    override fun connect() = connect(carAddress = null)

    /** @param carAddress the car stereo whose presence started this drive, a hint for which car it is. */
    fun connect(carAddress: String?) {
        if (job?.isActive == true) {
            DebugLog.i("Connection", "connect ignored: a session is already running (${_state.value::class.simpleName})")
            return
        }
        // Set before launching so callers waiting on state never see the previous run's result.
        _state.value = SessionState.Connecting("")
        job = scope.launch { runSession(settings.current(), carAddress) }
    }

    /** The live session, connecting first if needed. Throws with a user-facing message on failure. */
    suspend fun liveSession(timeoutMillis: Long = 45_000): ObdSession {
        connect()
        val reached = withTimeoutOrNull(timeoutMillis) {
            state.first { it is SessionState.Live || it is SessionState.Failed || it is SessionState.Ended }
        }
        return when (reached) {
            is SessionState.Live -> session ?: error("Session ended")
            is SessionState.Failed -> error(reached.message)
            is SessionState.Ended -> error("The ECU stopped answering")
            else -> error("Timed out connecting to the adapter")
        }
    }

    override fun disconnect() {
        job?.cancel()
    }

    private suspend fun runSession(config: AppSettings, carAddress: String?) {
        // Best guess before talking to the ECU: the car whose stereo started the drive, else the
        // active one. Its saved protocol saves the slow search; the VIN may still correct it.
        val known = vehicles.list()
        val expected = carAddress?.let { a -> known.firstOrNull { it.carBluetoothAddress.equals(a, ignoreCase = true) } }
            ?: vehicles.current()
        val transport = try {
            transportFor(config)
        } catch (e: IllegalStateException) {
            DebugLog.w("Connection", "not configured: ${e.message}")
            _state.value = SessionState.Failed(e.message ?: "Not configured")
            return
        }
        DebugLog.i("Connection", "session starting: ${transport.description}, expecting ${expected.name}, saved protocol ${expected.savedProtocol ?: "none"}")
        val recorderFile = if (config.recordSessions) newSessionLogFile() else null
        val recorderWriter = recorderFile?.bufferedWriter()?.apply { appendLine(SessionLog.HEADER) }
        val recorder = recorderWriter?.let { w -> SessionRecorder { w.appendLine(SessionLog.format(it)) } }

        val skip = staticKeys(dao, transport.description, expected.id)
        _skipped.value = skip
        if (skip.isNotEmpty()) DebugLog.i("Connection", "not polling (never changes on this car): ${skip.joinToString()}")
        val session = ObdSession(transport, expected.savedProtocol, recorder, skipKeys = skip).also { session = it }
        val buffer = SampleBuffer(dao)
        val historyBuffer = mutableMapOf<String, ArrayDeque<Sample>>()
        _latest.value = emptyMap()
        _history.value = emptyMap()
        _fuel.value = null
        // Per-car state, set up once onSetup knows which vehicle this is.
        var vehicle = expected
        var fuel = FuelTracker(expected.fuelParams, speedFactor = expected.speedPidFactor)
        var boost = BoostEstimator(initialVe = expected.boostVe)
        val derived = mutableMapOf<String, Sample>()
        // Only while armed; replayed from earlier drives' samples, so the steady stretches can be spread out.
        var calibrator: SpeedCalibrator? = null
        val calibrationLock = Any()
        suspend fun calibrate(sample: Sample) {
            val result = synchronized(calibrationLock) {
                val c = calibrator ?: return
                c.onSample(sample)
                _speedCalibration.value = c.progress
                c.result(System.currentTimeMillis())?.also { calibrator = null }
            } ?: return
            vehicles.update(vehicle.id) {
                it.copy(
                    speedCalibrations = SpeedCalibrations.serialize(it.calibrations + result),
                    speedPidFactor = result.factor,
                    speedCalibrationArmedAt = null,
                )
            }
            fuel.speedFactor = result.factor
            _speedCalibration.value = null
            DebugLog.i("Speed", "calibrated: PID × %.4f (±%.4f) from %.0f s of steady driving".format(result.factor, result.stdErr, result.seconds))
            onSpeedCalibrated(vehicle.id)
        }
        val gps = if (config.useGps) {
            GpsTracker(context) { accuracy, speed ->
                scope.launch {
                    buffer.add(accuracy)
                    buffer.add(speed)
                    calibrate(accuracy)
                    calibrate(speed)
                }
            }
        } else {
            null
        }
        var verdictSaved = expected.verdict != LoadVerdict.UNKNOWN

        fun remember(sample: Sample) {
            synchronized(historyBuffer) {
                val q = historyBuffer.getOrPut(sample.key) { ArrayDeque() }
                q.addLast(sample)
                while (sample.atMillis - q.first().atMillis > LiveDataSource.HISTORY_MILLIS) q.removeFirst()
            }
        }

        val mirrors = scope.launch {
            launch {
                session.state.collect {
                    _state.value = it
                    when (it) {
                        is SessionState.Live -> DebugLog.i("Connection", "live: protocol ${it.setup.protocol}, ${it.setup.supportedPids.size} PIDs; " + it.setup.log.joinToString(" | "))
                        is SessionState.Failed -> DebugLog.w("Connection", "failed: ${it.message}")
                        is SessionState.Ended -> DebugLog.i("Connection", "ended: ${it.reason}")
                        else -> DebugLog.i("Connection", it.toString())
                    }
                }
            }
            launch { session.latest.collect { _latest.value = it + synchronized(derived) { derived.toMap() } } }
            launch { session.stats.collect { _stats.value = it } }
            launch {
                while (true) {
                    delay(500)
                    _history.value = synchronized(historyBuffer) { historyBuffer.mapValues { it.value.toList() } }
                    buffer.flush()
                }
            }
        }
        try {
            val end = session.run(
                onSetup = { setup ->
                    (transport as? BluetoothSppTransport)?.link?.let { link ->
                        settings.update { it.copy(adapterLink = link.serialize()) }
                    }
                    vehicle = resolveVehicle(setup.vin, carAddress, expected, setup)
                    fuel = FuelTracker(vehicle.fuelParams, speedFactor = vehicle.speedPidFactor)
                    boost = BoostEstimator(initialVe = vehicle.boostVe)
                    verdictSaved = vehicle.verdict != LoadVerdict.UNKNOWN
                    vehicle.speedCalibrationArmedAt?.let { since ->
                        val c = SpeedCalibrator()
                        dao.calibrationSamples(vehicle.id, since).forEach { c.onSample(Sample(it.key, it.value, it.atMillis)) }
                        synchronized(calibrationLock) { calibrator = c }
                        _speedCalibration.value = c.progress
                        DebugLog.i("Speed", "calibration armed: %.0f s of steady driving so far".format(c.seconds))
                    }
                    gps?.let { withContext(Dispatchers.Main) { it.start() } }
                    buffer.startedAt = System.currentTimeMillis()
                    buffer.driveId = dao.insertDrive(
                        DriveEntity(
                            vehicleId = vehicle.id,
                            startedAt = buffer.startedAt,
                            transport = transport.description,
                            protocol = setup.protocol,
                        ),
                    )
                },
                onSample = { sample ->
                    buffer.add(sample)
                    remember(sample)
                    if (sample.key == "speed") calibrate(sample)
                    boost.onSample(sample)?.let { b ->
                        val psi = Sample(LiveDataSource.BOOST_KEY, b.psi, b.atMillis)
                        val flag = Sample(LiveDataSource.BOOST_ESTIMATED_KEY, if (b.estimated) 1.0 else 0.0, b.atMillis)
                        synchronized(derived) {
                            derived[psi.key] = psi
                            derived[flag.key] = flag
                        }
                        _latest.update { it + (psi.key to psi) + (flag.key to flag) }
                        buffer.add(psi)
                        if (b.estimated) buffer.add(Sample("boost_est_kpa", b.absoluteKpa, b.atMillis))
                        remember(psi)
                    }
                    fuel.onSample(sample)?.let { snap ->
                        _fuel.value = snap
                        // Both estimates are logged next to the raw PIDs so models can be compared later.
                        val e = snap.estimate
                        e.loadBased?.let { buffer.add(Sample("est_load_lh", it, snap.atMillis)) }
                        e.mafBased?.let { buffer.add(Sample("est_maf_lh", it, snap.atMillis)) }
                        e.vcdsBased?.let { buffer.add(Sample("est_vcds_lh", it, snap.atMillis)) }
                        e.shown?.let {
                            val shown = Sample(LiveDataSource.FUEL_RATE_KEY, it, snap.atMillis)
                            buffer.add(shown)
                            remember(shown)
                        }
                    }
                    if (!verdictSaved && fuel.loadCheck.verdict != LoadVerdict.UNKNOWN) {
                        verdictSaved = true
                        val verdict = fuel.loadCheck.verdict
                        vehicles.update(vehicle.id) { it.copy(loadVerdict = verdict.name) }
                        fuel.params = fuel.params.copy(preferMaf = verdict == LoadVerdict.BROKEN)
                        DebugLog.i("Fuel", "engine load check: $verdict")
                    }
                },
            )
            DebugLog.i("Connection", "session finished: $end")
        } finally {
            withContext(NonCancellable) {
                this@ConnectionManager.session = null
                mirrors.cancel()
                buffer.flush()
                gps?.let { withContext(Dispatchers.Main) { it.stop() } }
                _speedCalibration.value = null
                if (boost.learnedVeSamples >= 10) {
                    val ve = boost.ve
                    vehicles.update(vehicle.id) { it.copy(boostVe = ve) }
                    DebugLog.i("Boost", "volumetric efficiency %.2f from %d full-load moments".format(ve, boost.learnedVeSamples))
                }
                buffer.driveId?.let {
                    val f = _fuel.value
                    val endedAt = System.currentTimeMillis()
                    // Duration matters too: on an ECU without the speed PID every drive reads 0 km.
                    if ((f?.rawTripKm ?: 0.0) < minDriveKm && endedAt - buffer.startedAt < minDriveMillis) {
                        dao.deleteDrive(it)
                        DebugLog.i("Connection", "discarded a %.2f km drive".format(f?.rawTripKm ?: 0.0))
                        return@let
                    }
                    dao.endDrive(
                        it, endedAt, endReason(session.state.value),
                        fuelLiters = f?.tripLiters, distanceKm = f?.rawTripKm,
                        correction = vehicle.fuelCorrection, gpsKm = gps?.km,
                        loadLiters = f?.rawLoadLiters, vcdsLiters = f?.rawVcdsLiters,
                    )
                }
                recorderWriter?.close()
                if (_state.value !is SessionState.Ended && _state.value !is SessionState.Failed) {
                    _state.value = SessionState.Idle
                }
            }
        }
    }

    /**
     * Which vehicle this drive belongs to (see [VehicleMatcher]); creates one for an unknown
     * VIN. Saves what this connect learned onto it and makes it the active vehicle.
     */
    private suspend fun resolveVehicle(vin: String?, carAddress: String?, expected: VehicleEntity, setup: ElmSetup): VehicleEntity {
        val id = when (val m = VehicleMatcher.match(vin, carAddress, expected.id, vehicles.known())) {
            is VehicleMatch.Existing -> {
                if (m.learnVin && vin != null) {
                    val info = Vin.decode(vin)
                    vehicles.update(m.id) {
                        it.copy(vin = vin, make = it.make ?: info.maker, model = it.model ?: info.modelName, modelYear = it.modelYear ?: info.modelYear)
                    }
                    DebugLog.i("Vehicles", "learned the VIN of vehicle ${m.id}: $vin")
                }
                m.id
            }
            is VehicleMatch.New -> {
                val created = vehicles.create(NEW_VEHICLE_NAME, m.vin)
                DebugLog.i("Vehicles", "new car (VIN ${m.vin}): created vehicle $created")
                created
            }
        }
        vehicles.update(id) {
            it.copy(
                savedProtocol = setup.protocol,
                obdPids = VehicleEntity.pidsToString(setup.supportedPids),
                lastSeenAt = System.currentTimeMillis(),
            )
        }
        vehicles.setActive(id)
        val resolved = checkNotNull(vehicles.get(id))
        if (resolved.name == NEW_VEHICLE_NAME) _newVehicle.value = resolved
        if (id != expected.id) DebugLog.i("Vehicles", "this is ${resolved.name}, not ${expected.name}")
        return resolved
    }

    private fun endReason(state: SessionState) = when (state) {
        is SessionState.Ended -> state.reason.name
        is SessionState.Failed -> "FAILED: ${state.message}"
        else -> "DISCONNECTED"
    }

    private fun transportFor(config: AppSettings): Transport = when (config.kind) {
        TransportKind.BLUETOOTH -> BluetoothSppTransport(
            context,
            checkNotNull(config.bluetoothAddress) { "Pick your ELM327 under Connection first" },
        )
        TransportKind.TCP -> TcpTransport(config.tcpHost, config.tcpPort)
        TransportKind.DEMO -> SimulatedEcuTransport()
    }

    private fun newSessionLogFile(): File {
        val dir = File(context.filesDir, "sessions").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return File(dir, "session-$stamp.log")
    }

    /** Batches sample inserts; the poll loop produces ~10 per second. */
    private class SampleBuffer(private val dao: DriveDao) {
        var driveId: Long? = null
        var startedAt = 0L
        private val mutex = Mutex()
        private val pending = mutableListOf<SampleEntity>()

        suspend fun add(sample: Sample) {
            val id = driveId ?: return
            val full = mutex.withLock {
                pending += SampleEntity(driveId = id, atMillis = sample.atMillis, key = sample.key, value = sample.value)
                pending.size >= 200
            }
            if (full) flush()
        }

        suspend fun flush() {
            val batch = mutex.withLock { pending.toList().also { pending.clear() } }
            if (batch.isNotEmpty()) dao.insertSamples(batch)
        }
    }

    companion object {
        /** Name given to a vehicle created for an unknown VIN, until it's renamed. */
        const val NEW_VEHICLE_NAME = "New vehicle"

        /**
         * Slow PIDs that reported one single value across at least 3 of the vehicle's last 5
         * drives on this adapter. One drive isn't enough: a warm engine's coolant can sit on 88 °C for a whole
         * trip. Other adapters (the demo car) don't count: their values say nothing about this car.
         */
        suspend fun staticKeys(dao: DriveDao, transport: String, vehicleId: Long): Set<String> {
            val candidates = Pids.all.filter { it.rate == PollRate.SLOW }.map { it.key }
            return dao.recentVariety(candidates, transport, vehicleId)
                .filter { it.distinctValues == 1 && it.drives >= 3 && it.samples >= 30 }
                .map { it.key }
                .toSet()
        }
    }
}
