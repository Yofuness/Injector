"""ELM327-emulator with test conditions for the Jetta: stored/pending DTCs and an ECU reply delay.

Run through tools/emulator.sh (JETTA=1). Env vars:
  ELM_DELAY  seconds between request and ECU reply (default 0.05, roughly K-line speed)
"""
import os
import sys

from elm import elm as elm_core
from elm import obd_message

# Mode 03/07 answers come from these module-level lists; mode 04 clears them.
obd_message.DTC_STORED[:] = ["0401", "0380"]   # P0401 EGR flow insufficient, P0380 glow plug circuit
obd_message.DTC_PENDING[:] = ["0234"]          # P0234 turbo overboost

_set_defaults = elm_core.Elm.set_defaults


def _set_defaults_with_delay(self):
    _set_defaults(self)
    self.delay = float(os.environ.get("ELM_DELAY", "0.05"))


elm_core.Elm.set_defaults = _set_defaults_with_delay

from elm.interpreter import main  # noqa: E402  (after patching)

sys.exit(main())
