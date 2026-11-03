# Ideas for later

Not planned yet. Written down 2026-11-03 so they don't get lost.

## Trip log and history

Every drive is already in the database with all its raw readings, so this is mostly screens.

- **Trips list:** each drive with date, time, km, minutes, L/100km, litres, and estimated cost (from the price per litre of recent fill-ups). Grouped by day or week, with totals.
- **Trip detail:** charts over the drive (speed, RPM, L/100km, boost), plus peaks (max boost, max load) and time spent idling.
- **Trends:** L/100km per week, month and tank; cold-start vs warm drives; how the calibration factor moved over time.
- **Browse raw history:** pick a drive, pick any readings, scrub through them on one chart.
- Charts: the Vico library (already in the backlog in `plan.md`).

## Google Timeline

Google has no way for other apps to write into Timeline. Since 2024 Timeline lives only on the phone, with no public API. Workable routes:

1. **Read Timeline in, rather than writing to it.** The phone can export Timeline data (Settings → Location → Timeline → Export). Injector imports that file and matches routes to drives by time, so each trip gets a map without the app tracking location itself.
2. **Record the route in Injector.** GPS already runs during drives when "GPS distance" is on; also keep the track points. That gives a map in each trip, plus a GPX/KML export you can open in Google Earth or My Maps. Works offline, no Google account, a bit more battery.
3. **Both:** Timeline import for old drives, own GPS from then on.

Maps inside the app: OpenStreetMap-based (MapLibre or osmdroid), since Google Maps needs an API key.

Open question: which matters more, trips with maps, or fuel economy history and charts?
