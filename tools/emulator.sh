#!/usr/bin/env bash
# Starts ELM327-emulator on TCP port 35000 (override with PORT=...).
# JETTA=1 adds stored DTCs and a K-line-like reply delay (see jetta_emulator.py).
# First run creates tools/.venv and installs the emulator into it.
set -euo pipefail
cd "$(dirname "$0")"
if [[ ! -x .venv/bin/elm ]]; then
    python3 -m venv .venv
    .venv/bin/pip install -q ELM327-emulator
fi
if [[ "${JETTA:-0}" == 1 ]]; then
    exec .venv/bin/python jetta_emulator.py -n "${PORT:-35000}" -s "${SCENARIO:-car}" "$@"
fi
exec .venv/bin/elm -n "${PORT:-35000}" -s "${SCENARIO:-car}" "$@"
