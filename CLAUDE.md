# Injector

Android app (Kotlin, Compose, Material 3) that reads a cheap ELM327 Bluetooth clone. Johann's car: Mk4
Jetta 1.9 TDI **BEW** (PD), manual, Stage 4 tune, ISO 9141-2 K-line, no VIN over OBD (unconfirmed).
Main goal: fuel economy that learns from fill-ups. Full plan, progress and "Needs Johann" list:
`plan.md`. Parked ideas: `docs/ideas.md`. It works on the real car (connect, auto-start, codes, fuel).

## Layout

- `core/` — pure Kotlin/JVM, no Android. Everything protocol-level lives here so it tests on the JVM.
  - `transport/` — `Transport` interface; `StreamTransport` (pump thread → channel, since BT sockets have no read timeout), `TcpTransport`, `ReplayTransport`
  - `elm/` — `Elm327` (one command in flight, read until `>`), `ElmReply` (classifies `?`, `NO DATA`, `STOPPED`, bus errors), `ElmInitializer`, `SessionLog` (raw command/response recording format)
  - `obd/` — `ObdMessages` (hex lines → messages, CAN multi-frame join), `Pids` (J1979 decoders), `SupportedPids`
  - `dtc/` — `Dtc` (J2012 decode), `DtcParser` (K-line vs CAN told apart by message length parity), `DtcReader` (MIL, modes 03/07/02/04), `DtcDescriptions`
  - `poll/` — `PollScheduler` (FAST round-robin, SLOW every 5 s, drop after 3× NO DATA), `LivePoller` (ECU lost after 30 s)
  - `session/ObdSession` — connect → init → poll; exposes StateFlows
  - `sim/SimulatedEcuTransport` — fake TDI for Demo mode (K-line, codes, readiness, VIN)
  - `boost/BoostEstimator` — boost in psi; above PID 0B's 255 kPa cap (~22 psi) estimated from MAF/IAT/RPM via the gas law with learned volumetric efficiency
  - `vehicles/VehicleMatcher` — which vehicle a drive is (VIN → car Bluetooth hint → active); `obd/Vin` parses mode 09 (CAN + K-line) and decodes offline
  - `fuel/` — `FuelModel`, `FuelTracker`, `LoadSanityCheck`, `TankLearning`, `GpsDistance`, `SpeedCalibration` (speed PID vs GPS Doppler speed on steady highway, armed from Settings, dated per vehicle so new tyres get a new factor; also scales the trip meter)
  - `vcds/` — `VcdsLogParser` (one channel per field, timed by its group's STAMP), `VcdsCalibration` (Y-splitter path: clock alignment by RPM correlation), `VcdsModelFitter` + `VcdsModel` (VCDS-only path: injected quantity from air/boost/rpm, run on OBD units)
- `app/` — `ConnectionManager` (owns the live session, resolves the vehicle in `onSetup`, writes raw samples to Room; `liveSession()` connects on demand), `vehicles/VehicleRepository` (all per-car learning lives on `VehicleEntity`, not settings), `codes/CodesController` (scan/clear state for the Codes tab), `fillups/FillUpRepository` (relearns correction + distance factors onto the active vehicle), `trips/TripRepository` (Trips tab: each finished drive re-estimated with its own tank's correction, the current one outside finished tanks), `DebugLog` (tag `Injector` in logcat + Settings → Debug → Event log), `background/` (CompanionDeviceService → `DriveService` foreground drive), `export/CsvExporter`, `vcds/VcdsImporter` (picks splitter vs VCDS-only path, backfills past drives), `BluetoothSppTransport`, `data/` (Room, DataStore settings), `ui/` (stateless screens taking plain data).
- `app/carlink/` — `LiveDataService` (exported bound `Messenger` service, read-only, only `dev.cardash.companion` gets data) + `CarLink` contract: live values for the Car Dash Companion (`~/projects/car-dash`), which copies the keys. Only ever add keys. Binding never starts a drive.
- `tools/emulator.sh` — starts ELM327-emulator (venv in `tools/.venv`) on TCP 35000. `JETTA=1` runs `tools/jetta_emulator.py`: stored P0401+P0380, pending P0234, 50 ms reply delay (`ELM_DELAY`). Mode 04 clears codes until restart.

## Commands

- All tests: `./gradlew test`
- Emulator integration test: `JETTA=1 tools/emulator.sh` then `./gradlew :core:test -Delm.emulator=127.0.0.1:35000`
- Screenshots: `./gradlew :app:recordRoborazziDebug` → `app/src/test/screenshots/*.png` (read the PNGs to review UI)
- APK: `./gradlew :app:assembleDebug`
- Install on phone (adb is root/fixed port 5555): `adb connect <phone Tailscale IP>:5555` (see `CLAUDE.local.md`) or the hotspot gateway `$(ip route | awk '/default/{print $3}'):5555` when the laptop is on the phone's hotspot (much faster), then `adb -s <target> install -r --no-streaming app/build/outputs/apk/debug/app-debug.apk` with a long timeout (Tailscale relay ~1 MB/s). **First check no drive is running** (`adb shell dumpsys activity services dev.johann.injector/.background.DriveService` → no ServiceRecord): installing kills it. Phone unreachable: `sudo -n tailscale file cp <apk> <phone Tailscale name>:` (Taildrop)
- Live debugging in the car (only when Johann asks): `adb logcat -s Injector`; raw session logs: `adb shell run-as dev.johann.injector ls files/sessions/`; database: `adb exec-out run-as dev.johann.injector cat databases/injector.db` (+ `-wal`, `-shm`)
- Migration check on a pulled real DB: `./gradlew :app:testDebugUnitTest --tests '*RealDatabaseMigrationTest*' -Dinjector.realDb=/path/injector.db` (data stays out of the repo)
- Real-drive replay fixtures: `core/src/test/resources/sessions/` (from the session recorder); add new quirks there as regression tests

VCDS logging guide for Johann: `docs/vcds-logging.md`, mirrored in-app by `ui/vcds/VcdsHowTo.kt`. Keep both in step.

## Rules

- **Phone:** installing builds is fine (never mid-drive). Do NOT launch, drive or test the app on the phone unless Johann says so; he tests Bluetooth/on-car himself. Reading logs/DB over adb to debug is fine when he asks.
- Per-car state goes on `VehicleEntity` (Room v5), app-wide state on `AppSettings`. Schema changes need a migration and a `MigrationTest` update.
- **No Android emulator** — machine is short on RAM. Test with JVM unit tests, Robolectric, Roborazzi, and ELM327-emulator over TCP.
- Keep Gradle lean (`-Xmx3g`, 4 workers). Don't raise it.
- Store raw readings, never only estimates: models must be re-runnable over history.
- Clones answer `?` to AT commands they lack. Every optional AT command must tolerate that.
- Never send a bare `\r` to the ELM: it repeats the last command.
- No DI framework: wire dependencies by hand in `AppContainer`.
- Comments explain *why* (clone quirks, protocol facts), not what.
- Killing the emulator: `pkill -f "[j]etta_emulator"` (bracket trick, or pkill matches its own shell).

## Build gotchas

- AGP 9.5 / Gradle 9.8 / compileSdk 37: current AndroidX requires it. AGP 9 has built-in Kotlin (no `kotlin-android` plugin).
- Robolectric has no SDK 37 image: `app/src/test/resources/robolectric.properties` pins `sdk=36`.
- Robolectric on JDK 21 needs `--add-opens java.base/java.io` and `--add-exports java.base/jdk.internal.access` (set in `app/build.gradle.kts`).
- Dialogs need a full-screen capture: `createComposeRule()` + `captureScreenRoboImage()` (see `DialogScreenshotTest`); `captureRoboImage {}` only grabs the composable.
- Any text field inside a dialog never idles under Robolectric when screen qualifiers are set; capture those at default size (`TextFieldDialogScreenshotTest`).
- Clone robustness: `FlakyCloneTransport` + `CloneSoakTest` (core tests) on virtual time.
- Screenshot tests use `InjectorTheme(dynamicColor = false)` for deterministic colours.
- Robolectric's main looper runs on a fake clock: tests that wait on `Dispatchers.Main` delays must `idleFor(...)`, not `idle()` (see `DriveServiceTest`).
- Johann's clone prints `BUS INIT: . . .4100…` on one line (handled in `ElmReply`); PID 11 is stuck at 94.12 % on the BEW (auto-skipped as static).
