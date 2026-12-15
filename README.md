# Injector

ELM327 OBD-II app for a Mk4 Jetta TDI. Phases 1–2 of 5 done: live data, code scan/clear. See plan.md.

## Modules

- `core/` — pure Kotlin/JVM: transports (TCP, replay, simulated ECU), ELM327 command channel,
  init sequence, PID decoders, poll scheduler, session. No Android needed to test.
- `app/` — Compose UI, Bluetooth SPP transport, Room (drives + raw samples), DataStore settings.

## Commands

| What | Command |
| --- | --- |
| Unit tests (core + app, headless) | `./gradlew test` |
| Integration test vs ELM327-emulator | `JETTA=1 tools/emulator.sh` in one terminal, then `./gradlew :core:test -Delm.emulator=127.0.0.1:35000` |
| Re-render screenshots | `./gradlew :app:recordRoborazziDebug` → `app/src/test/screenshots/` |
| Check UI against screenshots | `./gradlew :app:verifyRoborazziDebug` |
| Debug APK | `./gradlew :app:assembleDebug` |

## License

MIT — see [LICENSE](LICENSE).
