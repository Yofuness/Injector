package dev.johann.injector.background

/**
 * Fallback for when Android still kills the drive service: whitelist the app from Doze and allow
 * background running via `su`. Only runs when Johann taps it in Settings.
 */
object RootAllowlist {
    fun commands(packageName: String) = listOf(
        "dumpsys deviceidle whitelist +$packageName",
        "cmd appops set $packageName RUN_ANY_IN_BACKGROUND allow",
        "cmd appops set $packageName RUN_IN_BACKGROUND allow",
    )

    /** Runs the commands through su; returns their combined output, or the failure. */
    fun apply(packageName: String): Result<String> = runCatching {
        val process = ProcessBuilder("su", "-c", commands(packageName).joinToString(" && "))
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText().trim()
        check(process.waitFor() == 0) { output.ifEmpty { "su refused" } }
        output.ifEmpty { "Done" }
    }
}
