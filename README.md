# Injector

[![CI](https://github.com/Yofuness/Injector/actions/workflows/ci.yml/badge.svg)](https://github.com/Yofuness/Injector/actions/workflows/ci.yml)

An Android app that reads your car through a cheap ELM327 Bluetooth OBD-II adapter and works out
fuel economy, learning from your fill-ups to get more accurate over time.

> **Tailored to one car.** This app is built for my 2005 Volkswagen Jetta 1.9 TDI with the **BEW**
> engine (Pumpe Düse, ISO 9141-2 K-line), read through a clone adapter. Everything is tested on that
> car only. The **fuel economy numbers especially** are modelled on the BEW: on any other engine
> expect them to be off until several fill-ups have corrected them, and on a petrol car they won't
> mean much at all. Live data and trouble codes are standard OBD-II and should work on most cars.

<p>
  <img src="app/src/test/screenshots/dashboard_live.png" width="200" alt="Live dashboard">
  <img src="app/src/test/screenshots/driving_mode.png" width="200" alt="Driving mode">
  <img src="app/src/test/screenshots/trips.png" width="200" alt="Trips">
  <img src="app/src/test/screenshots/codes_result.png" width="200" alt="Trouble codes">
</p>

## Features

- **Live dashboard:** RPM, speed, boost, coolant, MAF, load and more. Tiles can be rearranged and shown
  as numbers, gauges or graphs. Boost above the 255 kPa sensor cap is estimated.
- **Fuel economy:** instant and trip L/100 km or MPG, estimated from airflow and corrected by every
  fill-up you log, so it learns your car's real consumption.
- **Trips:** every drive logged automatically, with distance, time, fuel and cost per day.
- **Trouble codes:** read stored and pending codes with descriptions, see readiness monitors, and clear
  codes (turns the check-engine light off).
- **Auto-start:** connects in the background when your phone joins the car's Bluetooth.
- **Multiple vehicles:** each car keeps its own learned fuel and speed corrections.
- **VCDS import (optional):** calibrate the fuel model from a VCDS measuring-block log.
- **Demo mode:** a simulated TDI, so you can try the app without a car.

All raw readings are stored, so improved models can be re-run over past drives. Drives can be exported
as CSV.

## Requirements

- Android 12 or newer
- An ELM327 Bluetooth (classic SPP) adapter. Cheap clones work; the app tolerates their quirks.

## Install

Download `injector-<version>.apk` from the [latest release](https://github.com/Yofuness/Injector/releases/latest)
and open it on your phone (allow installing from your browser or file manager when Android asks).

Release APKs and self-built debug APKs are signed with different keys, so one can't update the other:
uninstall first to switch, which deletes the app's data.

To build it yourself:

```bash
./gradlew :app:assembleDebug
```

Then install `app/build/outputs/apk/debug/app-debug.apk`.

### Signing a release build

Release builds are signed only when a gitignored `keystore.properties` exists in the project root:

```properties
storeFile=/path/to/release.jks
storePassword=…
keyAlias=…
keyPassword=…
```

Without it, `./gradlew :app:assembleRelease` produces an unsigned APK.

## Project layout

- `core/` — pure Kotlin/JVM, no Android: transports (Bluetooth stream, TCP, replay, simulated ECU),
  ELM327 command channel, init, PID decoders, trouble codes, poll scheduler, fuel model and learning,
  VCDS log parsing. Everything protocol-level is tested on the JVM.
- `app/` — Compose (Material 3) UI, Bluetooth transport, background drive service, Room database,
  DataStore settings.
- `tools/` — ELM327-emulator setup and a Jetta emulator profile for integration tests.

## Development

| What | Command |
| --- | --- |
| Unit tests (core + app, headless) | `./gradlew test` |
| Integration test vs ELM327-emulator | `JETTA=1 tools/emulator.sh` in one terminal, then `./gradlew :core:test -Delm.emulator=127.0.0.1:35000` |
| Re-render screenshots | `./gradlew :app:recordRoborazziDebug` → `app/src/test/screenshots/` |
| Check UI against screenshots | `./gradlew :app:verifyRoborazziDebug` |
| Debug APK | `./gradlew :app:assembleDebug` |

Needs JDK 21. UI is tested with Robolectric and Roborazzi screenshots; no Android emulator required.

## Disclaimer

Fuel figures are estimates. Clearing trouble codes does not fix the underlying fault. Don't use the
app while driving in a way that distracts you. Use at your own risk.

## License

MIT — see [LICENSE](LICENSE).
