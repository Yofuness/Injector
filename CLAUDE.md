# Injector

Android app (Kotlin, Compose, Material 3) that reads an ELM327 Bluetooth clone on a Mk4 Jetta 1.9 TDI
(manual gearbox, likely K-line). Main goal: fuel economy that learns from fill-ups. Full plan and
progress: `plan.md`.

## Layout

- `core/` — pure Kotlin/JVM, no Android. Everything protocol-level lives here so it tests on the JVM.
  - `transport/` — `Transport` interface; `StreamTransport` (pump thread → channel, since BT sockets have no read timeout), `TcpTransport`, `ReplayTransport`
  - `elm/` — `Elm327` (one command in flight, read until `>`), `ElmReply` (classifies `?`, `NO DATA`, `STOPPED`, bus errors), `ElmInitializer`, `SessionLog` (raw command/response recording format)
  - `obd/` — `ObdMessages` (hex lines → messages, CAN multi-frame join), `Pids` (J1979 decoders), `SupportedPids`
  - `dtc/` — `Dtc` (J2012 decode), `DtcParser` (K-line vs CAN told apart by message length parity), `DtcReader` (MIL, modes 03/07/02/04), `DtcDescriptions`
  - `poll/` — `PollScheduler` (FAST round-robin, SLOW every 5 s, drop after 3× NO DATA), `LivePoller` (ECU lost after 30 s)
  - `session/ObdSession` — connect → init → poll; exposes StateFlows
  - `sim/SimulatedEcuTransport` — fake TDI for Demo mode (K-line, codes, readiness)
  - `fuel/` — `FuelModel`, `FuelTracker`, `LoadSanityCheck`, `TankLearning`, `DistanceCalibration`, `GpsDistance`
  - `vcds/` — `VcdsLogParser` (one channel per field, timed by its group's STAMP), `VcdsCalibration` (Y-splitter path: clock alignment by RPM correlation), `VcdsModelFitter` + `VcdsModel` (VCDS-only path: injected quantity from air/boost/rpm, run on OBD units)
- `app/` — `ConnectionManager` (owns the live session, writes raw samples to Room; `liveSession()` connects on demand), `codes/CodesController` (scan/clear state for the Codes tab), `fillups/FillUpRepository` (relearns correction + distance factors into settings), `background/` (CompanionDeviceService → `DriveService` foreground drive), `export/CsvExporter`, `vcds/VcdsImporter` (picks splitter vs VCDS-only path, backfills past drives), `BluetoothSppTransport`, `data/` (Room, DataStore settings), `ui/` (stateless screens taking plain data).
- `tools/emulator.sh` — starts ELM327-emulator (venv in `tools/.venv`) on TCP 35000. `JETTA=1` runs `tools/jetta_emulator.py`: stored P0401+P0380, pending P0234, 50 ms reply delay (`ELM_DELAY`). Mode 04 clears codes until restart.

## Commands

- All tests: `./gradlew test`
- Emulator integration test: `JETTA=1 tools/emulator.sh` then `./gradlew :core:test -Delm.emulator=127.0.0.1:35000`
- Screenshots: `./gradlew :app:recordRoborazziDebug` → `app/src/test/screenshots/*.png` (read the PNGs to review UI)
- APK: `./gradlew :app:assembleDebug`
- Install on phone: `adb -s <phone Tailscale IP>:39643 install -r app/build/outputs/apk/debug/app-debug.apk` (wireless; port changes between sessions, check `adb devices`)

VCDS logging guide for Johann: `docs/vcds-logging.md`, mirrored in-app by `ui/vcds/VcdsHowTo.kt`. Keep both in step.

## Rules

- **Phone:** installing builds is fine. Do NOT launch, drive or test the app on the phone unless Johann says so; he tests Bluetooth/on-car himself.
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
