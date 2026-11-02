# Injector — plan and progress

Material You Android app for a cheap ELM327 clone on a Mk4 Jetta TDI: live data, fuel economy that
gets smarter over time, painless code scan/clear. Package `dev.johann.injector`.

## Reality check

An ELM327 only reaches emissions modules over standard OBD-II. Manual gearbox → only the engine ECU.
ABS/airbag/comfort need VW protocols (VCDS territory).

## Build order

| # | Phase | Status |
| --- | --- | --- |
| 1 | Connect, init, live data on the dashboard | **Done (JVM-tested; Bluetooth untested on car)** |
| 2 | Code scan and clear | **Done (JVM-tested; untested on car)** |
| 3 | Base fuel estimate + driving mode | **Done (JVM-tested; model uncalibrated until real drives)** |
| 4 | Fill-up log + learning | Next |
| 5 | VCDS calibration import (CSV) | |

Each phase is usable on its own.

### Phase 1 — done

- Transports: TCP, replay, simulated ECU (Demo), Bluetooth SPP
- ELM init: ATZ/ATI fallback, `?`-tolerant AT setup, ATAT2→ATAT1, saved protocol (`ATSPn`) with auto-search fallback, supported-PID discovery, response-count suffix (`010C1`) probe
- Priority poll scheduler, per-PID refresh rate + latency in debug table
- Room: drives + raw samples from day 1; optional raw session recorder (`filesDir/sessions/*.log`)
- Dashboard tiles (auto-setup: only supported PIDs) with mini graphs; Connection screen
- Tests: 23 core (incl. emulator integration), 5 app (Robolectric pipeline + 4 Roborazzi screenshots)

### Phase 1 — open items

- [x] Emulator stored DTCs + reply delay (`JETTA=1 tools/emulator.sh`, see `tools/jetta_emulator.py`)
- [ ] Rest of the Jetta emulator scenario: diesel PID set, K-line protocol, clone quirks (`?`, `STOPPED`)
- [ ] First real drive with session recording on → turn the log into `ReplayTransport` regression tests
- [ ] Verify Bluetooth connect to the clone (Johann, on car)
- [ ] Optional `ATST` tuning once real latencies are known

### Phase 2 — codes — done

- Codes tab: one Scan button; connects on demand if not already live, shares the adapter with the poll loop
- MIL status (PID 01), stored (mode 03) and pending (mode 07) codes, K-line and CAN reply formats
- Plain-English descriptions for ~85 generic codes weighted to the TDI; group fallback; P1xxx → "VW-specific, see VCDS"
- Freeze frame (mode 02 frame 0) shown under the code that triggered it
- Clear (mode 04) behind a confirm dialog explaining readiness monitors; handles "refused while engine running" (7F 04 22); rescans after clearing
- Demo mode has codes too (P0401, P0380 stored; P0234 pending) so the flow can be tried without the car
- Tests: 34 core (incl. emulator scan → clear → rescan), 10 app (incl. demo scan/clear pipeline, 5 Codes screenshots)

### Phase 2 — open items

- [ ] Verify on the car: K-line mode 03 format, freeze frame support, clear with ignition on / engine off
- [ ] Readiness monitor status (PID 01 bytes B–D) if useful
- [ ] Mode 0A permanent codes (unlikely on a Mk4; CAN-era feature)

### Phase 3 — fuel estimate + driving mode — done

- `core/fuel/FuelModel`: L/h = 0.0062 × load fraction × RPM (≈45 mg/stroke full load), × fill-up correction
- Overrun fuel cut (load ≤ 3 % above 1100 rpm → 0); MAF ÷ 17 AFR caps the estimate; MAF ÷ 22 logged as the MAF-only estimate
- `LoadSanityCheck` on the first drive: load must drop on overrun and actually vary; BROKEN switches the main estimate to MAF (saved in settings)
- `FuelTracker`: integrates per fast sample, 4 s smoothing, gaps > 5 s skipped; trip litres/km/average
- Logged per step next to raw PIDs: `est_load_lh`, `est_maf_lh`, `est_lh`; drive row gets fuelLiters + distanceKm (Room v2, migration tested)
- Dashboard fuel tile (instant, trip avg, sparkline); driving mode (huge readout, keeps screen on, L/h when stopped)
- Units: L/100km default, mpg (US) and mpg (UK); Connection tab renamed Settings
- Tests: 42 core, 17 app (incl. migration, mpg conversion, 3 driving-mode screenshots)

### Phase 3 — open items

- [ ] Tank average on the fuel tile (needs fill-ups: phase 4)

### Phase 4 — fill-ups + learning

- Form: litres + trip km (Johann resets the trip every tank), optional price and odometer, "not filled to full" checkbox
- Learning compares rates (estimated vs actual L/100km), not total litres
- First full tank sets the scale factor; later tanks update a weighted rolling average (recent tanks count most)
- Partial fills roll into the next full tank
- Distance correction: GPS km vs speed-PID km vs trip odometer, learned per tank
- CSV export of drives + fill-ups

### Phase 5 — VCDS calibration

- Import VCDS CSV (injection quantity mg/stroke + RPM) logged at the same time via an OBD Y-splitter
- Fit load → fuel; once available, fit a weighted MAF + load blend

## Background tracking & auto-connect (after phase 3)

- Trigger: phone connects to the car's Bluetooth audio board
- Primary: CompanionDeviceManager presence callbacks → `connectedDevice` foreground service; battery optimisation Unrestricted
- Root fallback: `su` to add device-idle allowlist + appops
- Trip ends on car Bluetooth disconnect or ~30 s ECU silence (latter implemented)
- Watch out: clone left plugged in drains the battery while parked

## Decisions

- Manual gearbox → engine ECU only
- L/100km and km/h default, mpg toggle
- Local storage only; backups deferred (CSV export exists)
- Separate highway/city corrections deferred

## Testing constraints

- No Android emulator (low RAM). JVM tests, Robolectric, Roborazzi, ELM327-emulator over TCP.
- Phone (Pixel 8 Pro, rooted) is for installs only; Johann does on-device and Bluetooth testing.
