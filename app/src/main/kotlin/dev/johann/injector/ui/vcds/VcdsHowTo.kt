package dev.johann.injector.ui.vcds

/** The "How to log in VCDS" steps. Mirrored in docs/vcds-logging.md; keep both in step. */
object VcdsHowTo {
    data class Section(val title: String, val steps: List<String>, val numbered: Boolean = true)

    val sections = listOf(
        Section(
            "Before you start",
            listOf(
                "Do one normal drive with Injector connected first. It learns which signals your ECU sends, so the model only uses ones the app can read later.",
                "You need: the VCDS cable, the laptop with VCDS, and 20–30 minutes of driving. Someone else to watch the laptop helps.",
                "Worth doing once: log 1 minute at idle and import it. If the import says the drive is too short or the fit is too loose, it found the right fields and you're set for the real drive. If it says \"No injected quantity\", fix the groups first.",
            ),
            numbered = false,
        ),
        Section(
            "Set up VCDS",
            listOf(
                "Unplug the Injector OBD adapter. Plug the VCDS cable into the same port under the dash and into the laptop.",
                "Start the engine. Open VCDS → Select → 01 - Engine.",
                "Click \"Meas. Blocks - 08\".",
                "Type a group number into each of the three boxes and press Go! next to each. Start with 001, 003 and 011 (ALH and BEW alike).",
                "Check the field names. You need: Injection Quantity (mg/H), Air Mass actual (mg/H) and Boost Pressure actual (mbar). 003 and 011 should show air mass and boost. If 001 has no injection quantity (possible on a BEW), try other low groups (000–020) until one shows it. Skip fields called requested, specified or limit: those aren't what was injected.",
                "Sanity check at idle: engine speed about 900 /min, injection quantity about 3–6 mg/H, numbers changing.",
            ),
        ),
        Section(
            "Log the drive",
            listOf(
                "Click \"Log\", then \"Start\".",
                "Drive 20–30 minutes with a mix: town stop-and-go, a motorway stretch, a few firm accelerations through the gears, and some coasting downhill in gear.",
                "Don't touch the laptop while driving. Let a passenger handle it, or leave it logging on the seat.",
                "Park, click \"Stop\", then \"Done, Close\".",
            ),
        ),
        Section(
            "Import it",
            listOf(
                "Find the newest CSV in the VCDS Logs folder (usually C:\\Ross-Tech\\VCDS\\Logs, named like LOG-01-001-003-011.CSV).",
                "Copy it to the phone: USB, Google Drive, or email it to yourself.",
                "Injector → Settings → VCDS calibration → Import, and pick the file.",
                "Check the result (it shows how accurate the model is on part of the drive it didn't learn from) and tap Apply.",
                "Plug the Injector adapter back in and keep logging fill-ups. Injector runs both estimates on every drive and shows the one that matches your tanks better.",
            ),
        ),
        Section(
            "If the import complains",
            listOf(
                "\"No injected quantity\": a group is wrong. Check the field names in step 5.",
                "\"Only … usable points\": the drive was too short. Log longer.",
                "\"The fit is too loose\": the drive was too samey. Add town, motorway and hills.",
                "\"The ECU doesn't report …\": that signal isn't available over OBD on your car, so log a group with the other one (air mass or boost).",
                "\"No columns found\" or anything else odd: send the CSV, your VCDS version may name things differently.",
            ),
            numbered = false,
        ),
    )
}
