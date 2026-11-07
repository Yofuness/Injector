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
| 4 | Fill-up log + learning | **Done (JVM-tested; GPS untested on phone)** |
| 5 | VCDS calibration import (CSV) | **Done (synthetic logs; real VCDS log format unverified)** |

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
- [x] K-line clone quirks: done in Kotlin instead (the Python emulator only speaks CAN). `FlakyCloneTransport` (test) wraps the simulated TDI on ISO 9141-2 with `?` for ATAT/ATS0/suffix, 3.5 s bus init, random STOPPED / NO DATA / silence; `CloneSoakTest` runs 20 virtual minutes. It found and fixed a bug: intermittent NO DATA permanently dropped MAF; now only PIDs that never answered get dropped
- First real drive and Bluetooth: see "Needs Johann"

### Phase 2 — codes — done

- Codes tab: one Scan button; connects on demand if not already live, shares the adapter with the poll loop
- MIL status (PID 01), stored (mode 03) and pending (mode 07) codes, K-line and CAN reply formats
- Plain-English descriptions for ~85 generic codes weighted to the TDI; group fallback; P1xxx → "VW-specific, see VCDS"
- Freeze frame (mode 02 frame 0) shown under the code that triggered it
- Clear (mode 04) behind a confirm dialog explaining readiness monitors; handles "refused while engine running" (7F 04 22); rescans after clearing
- Demo mode has codes too (P0401, P0380 stored; P0234 pending) so the flow can be tried without the car
- Tests: 34 core (incl. emulator scan → clear → rescan), 10 app (incl. demo scan/clear pipeline, 5 Codes screenshots)

Totals now: 61 core tests (incl. emulator integration + clone soak), 27 app tests, 18 screenshots.

### Phase 2 — open items

- [ ] Verify on the car: K-line mode 03 format, freeze frame support, clear with ignition on / engine off
- [x] Readiness monitors (PID 01 bytes B–D, diesel and petrol tables) on the Codes summary; "Not ready yet: …" after a clear
- Mode 0A permanent codes: skipped, a Mk4 predates them (CAN-era, 2010+)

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

- [x] Tank average on the fuel tile (phase 4)

### Phase 4 — fill-ups + learning — done

- Fill-ups tab: add form (litres, trip km, optional total price + odometer, "not filled to full"), history with per-tank real L/100km, what the app said and its error, cost and price/L; delete with confirm
- Trip km convention: what the trip meter shows at the pump, reset after every fill (partials included); partial fills roll into the next full tank
- `core/fuel/TankLearning`: compares rates not litres; drives store the correction in force so the raw model output is recovered; first usable tank sets the correction, later ones blend in (weights 0.6^age); tanks with < 20 km logged or ratio outside 0.5–2 are ignored; everything recomputed from history on every change
- `DistanceCalibration` + `GpsDistance`: optional GPS (switch in Settings, runs only while a drive is live); learns speed-PID factor per drive and odometer factor from fully-covered tanks; both feed the learning and the live trip km
- Tank average on the dashboard fuel tile (finished drives since last full fill + current drive)
- Settings → Export: zip with drives.csv, fillups.csv, samples.csv (long format, paged)
- Room v3 (auto-migration 2→3); migration test covers v1→v3
- Tests: 51 core, 22 app (incl. repository relearn/undo, exporter, fill-up screenshots)

### Phase 5 — VCDS calibration — done

- Settings → VCDS calibration → Import: pick the VCDS CSV (log RPM + injected quantity mg/H while the app logs the same drive through a Y-splitter)
- `core/vcds/VcdsLogParser`: lenient; start time from the first line, columns found by name/unit (Engine Speed or /min; mg/H or "quantity", preferred over "Injection Start"), time from the group's STAMP column
- `VcdsCalibration`: finds the phone/laptop clock offset by correlating RPM traces (±2 min, 250 ms steps, needs r ≥ 0.8), converts mg/stroke to L/h (4 cyl, 2 injections/rev), fits load×RPM scale through the origin and a two-weight load + MAF blend; blend used only if ≥10 % and ≥0.1 L/h better
- Result dialog (points, clock offset, fit quality, which model) → Apply sets the base model, resets the fill-up correction to 1.0, and only tanks after that date train it again
- Tests: parser, offset + scale recovery, unrelated-drive refusal, blend choice, importer end-to-end with Room

### Phase 5b — VCDS-only calibration (no Y-splitter) — done (synthetic logs; real log unverified)

Johann has no Y-splitter, so VCDS logs a drive on its own and Injector learns from the file afterwards.
VCDS gives the truth (injected quantity); Injector fits a model that predicts it from signals **both**
tools read, then runs that model on OBD readings during normal drives.

| Signal | VCDS (measuring block) | OBD (clone) | Conversion |
| --- | --- | --- | --- |
| RPM | Engine speed /min | PID 0C | none |
| Air mass | Air Mass actual, mg/stroke | PID 10, g/s | g/s = mg/stroke × rpm × 2 / 60 / 1000 |
| Boost | Boost Pressure actual, mbar abs | PID 0B, kPa abs | kPa = mbar / 10 |
| Fuel (truth) | Injection Quantity, mg/stroke | not available | L/h = mg × rpm × 2 × 60 / 1e6 / 0.832 |

- **Instructions:** Settings → VCDS calibration → "How to log in VCDS" (15 numbered steps + troubleshooting); same text in `docs/vcds-logging.md`
- `VcdsLogParser.parseTable`: every column becomes a channel timed by its own group's STAMP; finders prefer "actual" over "specified" and skip duty cycles, limits and injection timing
- `VcdsModelFitter`: fuelling points only (IQ > 1 mg; overrun stays with OBD load ≈ 0); IQ = c0 + c·rpm/1000 + Σ c·feature over every subset of {air, boost} the ECU reports over OBD (`obdPids` saved on each connect); every 5th point held out; fewest features within 5 % of the best held-out error wins; refuses R² < 0.6
- Import picks the path: app samples overlapping the log → splitter calibration (Phase 5); otherwise → standalone model
- Apply: model saved; every past drive replayed through it (`vcdsLiters` backfill, boost held up to 6 s for old slow-polled drives); new drives log `est_vcds_lh` and per-drive `loadLiters` / `vcdsLiters` (Room v4); boost is polled fast when the model uses it
- Fill-ups decide (`TankLearning.chooseModel`): on tanks where both ran, the model whose actual ÷ estimate ratio varies least wins (a steady offset is what the correction fixes); one tank → closer to 1; none → the VCDS model (it's measured). Each model has its own correction
- Settings and Fill-ups show which estimate is shown and why
- Tests: 68 core (channel finding, fit + OBD-unit prediction, feature skipping, model choice), 30 app (VCDS-only import → apply → backfill vs integrated truth), screenshots of the how-to and result dialog

## Needs Johann

Things that can't be verified without the car, the clone or the phone. Everything else is built and JVM-tested.

- [x] Pair the clone and connect over Bluetooth: works (2026-11-02, after the BLUETOOTH_SCAN fix). First 3-min town drive read 6.9 L/100km, plausible for this car
- [ ] First drive with "Record raw sessions" on → send the session log from `files/sessions/` so it becomes replay tests
- [ ] Real refresh rate on K-line (Settings → Debug table); `ATST` tuning if slow (send the session log)
- [ ] Load sanity verdict after first drive (Settings → "Estimate based on")
- [ ] Code scan on the real ECU: K-line mode 03 format, freeze frame support; clear with ignition on / engine off
- [ ] Two full fill-ups to get the first calibration
- [ ] GPS distance: turn it on, grant location, check a drive's gps_km in the CSV export
- [ ] VCDS-only drive: follow Settings → VCDS calibration → "How to log in VCDS" (or `docs/vcds-logging.md`), import, Apply; send the CSV if the import complains
- [x] Auto-start: works (2026-11-02). Car Bluetooth XFW-BT → live in ~6 s on the saved protocol. Found on the way: the clone prints `BUS INIT: . . .4100…` on one line, which broke every saved-protocol connect (fixed, replay tests in `core/src/test/resources/sessions/`). ECU supports 01 04 05 0B 0C 0D 0F 10 11 1C 1D 20 21 24 40 4F (MAF and MAP both there for the VCDS model)
- [ ] Battery → Allow; if Android still kills logging, try the root fallback button
- [ ] Vehicles: after the update, open the app once; Settings → Vehicles should show "My car" with your calibration. Event log on the next drive says whether the BEW offers a VIN ("VIN: …" or "VIN: not offered")
- [ ] Notification shows live L/100km; Stop action works
- [ ] Fuel stop with the radio on: notification should say "Engine off. Waiting for it to start…" and a new drive should start when the engine does
- [ ] With GPS on, auto-start still works (if Android refuses location in the background, the drive logs without GPS)

## Background tracking & auto-connect — done (untested on phone)

- Settings → Start automatically: pick the car's Bluetooth from bonded devices → CompanionDeviceManager association (system confirm dialog) → presence observing
- `CarPresenceService` (CompanionDeviceService): car appears → `DriveService` with ACTION_CAR_PRESENT; car gone → ACTION_CAR_GONE (only if running)
- `DriveService`: `connectedDevice` foreground service (+ `location` type when permission granted, falling back to plain connectedDevice if Android refuses it from the background), persistent notification with live L/100km and trip, Stop action
- `DrivePolicy`: while the car Bluetooth is present, a failed connect retries (10 s → 30 s) and an ended drive (engine off, radio on) re-checks every 30 s, so a fuel stop starts a new drive; a manual drive or Stop/Disconnect ends it
- Car Bluetooth gone: 20 s grace before the drive ends, cancelled if it comes back (calls, head-unit hiccups)
- Dashboard Connect also goes through the service, so manual drives survive screen-off
- Battery optimisation status + "Allow" (system dialog); root fallback button (`su`: deviceidle whitelist + appops RUN_ANY_IN_BACKGROUND)
- Trip ends on car Bluetooth gone (after the grace) or 30 s ECU silence
- Bluetooth: tries secure SPP, insecure SPP, then reflection channel 1, since clones differ
- Tests: Robolectric service tests (car present → live → car gone → stopped after grace; short dropout keeps the drive), drive policy, root commands
- Watch out: a clone left plugged in drains the battery while parked

## Vehicles — done (2026-11-03)

- Each vehicle keeps its own drives, fill-ups and everything learned (saved protocol, supported PIDs, fill-up correction, load verdict, VCDS model, boost VE, speedometer/odometer factors, dashboard layout). App settings keep only the adapter, units, GPS and the active vehicle
- Room v5: `vehicles` table; `drives`/`fillups` get `vehicleId` (default 1). Existing data and the old per-car settings move onto vehicle 1 ("My car") on first start. Checked on a copy of Johann's real database: 7 drives and 51,595 readings, all on vehicle 1
- On connect: VIN from mode 09 PID 02 if the ECU offers it (CAN and K-line formats). `VehicleMatcher`: VIN match → that car; unknown VIN → the expected car learns it if it had none, otherwise a new vehicle is created and the app asks for a name; no VIN → the car whose Bluetooth started the drive; else the active vehicle. The resolved car becomes active
- Car Bluetooth for auto-start is per vehicle; presence events pass the stereo's address to the drive
- UI: vehicle switcher in the Dashboard and Fill-ups title; Vehicles list; details screen (VIN decode offline: maker, plant, model year, VW model code; "Look up online" via NHTSA vPIC only on tap; engine, connection, driving stats, calibration; edit; delete with data)
- CSV export adds `vehicles.csv` and `vehicle_id` columns

## Findings from real drives (2026-11-02)

- Polling on K-line: ~4 requests/s; each fast PID ~0.7 Hz. Boost (PID 0B) now polled fast, like load/RPM/MAF/speed
- PID 11 "throttle" reads 94.12 % on every sample: the BEW doesn't report the pedal. PIDs with one single value across 3+ drives on the same adapter are no longer polled (Settings → Debug lists them)
- Load-model average 5.97 L/100km on a 12.7 km mixed drive vs 6.25–6.5 per tank: ~5 % low before any fill-up calibration
- Full load at 2243 rpm / 101 km/h: model 13.9 L/h, physics (240 Nm, ~215 g/kWh) ~14.5 L/h, MAF gives AFR ~21:1: the "only ~15 L/100km flooring it on the motorway" reading is right
- ECU reports 21.6 % load at idle (model: 1.2 L/h; real BEW idle ~0.6–0.8). An idle-corrected model made totals worse (4.4 L/100km), so not adopted
- PID 0B (MAP) is one byte of kPa: it pins at 255 kPa abs ≈ 22.3 psi boost (7 samples at exactly 255 after a jump from 223 on the 2026-11-02 evening drive; Car Scanner hits the same wall). Idle MAP ≈ 96–100 kPa, so the ECU sends plain kPa (PID 4F's wider scale isn't in use; now queried and logged at connect)
- Boost above the cap: gas-law estimate from MAF, IAT and RPM with volumetric efficiency learned from full-load pulls below the cap (median 0.92, scatter 0.71–1.23 from sample timing). Clipped moments estimate to 24–29 psi, matching "spikes to 30 psi". Single estimates ±4–5 psi
- VCDS "No response from controller" from a Win11 VM: probably USB passthrough latency breaking K-line timing, not the cable

Ideas not yet planned (trip log, history, Google Timeline): [docs/ideas.md](docs/ideas.md).

## Backlog (from the 2026-11-02 review)

Not started. Ranked within each group.

**Worth doing soon**
- [ ] Database growth: est_* rows are written on every fast sample (~8–10 MB/hour, ~3 GB/year at an hour a day). Store estimates at 1 Hz; they can be recomputed from raw anyway (~20 min)
- [ ] Fill-ups: date/time field and edit. A fill-up logged later is stamped "now", which can land after the next drive started and break that tank (~45 min)
- [ ] Session recorder: flush every few seconds; a killed process loses the buffered tail (~5 min)
- [x] Fill-up entry in US pump units: `L | gal` and `km | mi` toggles in the add dialog (last choice remembered in settings), "= 37.85 L" under the field; converted on save, so fill-ups stay litres/km and tank learning is untouched. Price stays the pump total
- [ ] Display units beyond economy: fill-up cards (L, km, /L), Trips and dashboard km, notification still metric (~2 h)
- [ ] Currency: prices have none, so $ and € fill-ups mix in cost/L and trip costs (~30 min). Parked by Johann 2026-11-07
- [x] Short drives discarded: under 0.5 km **and** under 5 min (so an ECU without the speed PID still keeps real drives); samples go with them

**From the original plan, not built**
- [x] Rearrangeable dashboard tiles: pencil in the top bar → arrows move, style button cycles number / gauge / graph, eye hides (hidden tiles listed below, tap to show). Saved per key in settings, keys the car lacks are kept for later; tiles show offline once the ECU's PIDs are known. Fuel tile stays pinned at the top
- [x] Trips tab: finished drives grouped by day (km, minutes, litres, L/100km, cost from the fill-up before the drive), day totals, last-30-days card. Fuel re-estimated with the correction of the tank each drive was in (its own pump litres; unusable tanks fall back to the tanks before them; the current correction before the first tank and in the one being driven), km with the current distance factors
- [ ] Vico charts: trip detail (speed, RPM, L/100km, boost over the drive) and trends per week/month/tank (~1–2 h)

**Nice to have**
- [x] App icon: PD unit injector (spring, body, side solenoid + connector, nozzle), white on #00658E, adaptive with a monochrome layer for themed icons; same art as the drive notification's status-bar icon. Sources and options in `docs/icon/`
- [ ] "Check again" for the engine-load sanity verdict (~10 min)
- [ ] Weekly auto-export to a chosen folder (~30 min)

## Decisions

- Manual gearbox → engine ECU only
- L/100km and km/h default, mpg toggle
- Local storage only; backups deferred (CSV export exists)
- Separate highway/city corrections deferred

## Testing constraints

- No Android emulator (low RAM). JVM tests, Robolectric, Roborazzi, ELM327-emulator over TCP.
- Phone (Pixel 8 Pro, rooted) is for installs only; Johann does on-device and Bluetooth testing.
