package dev.johann.injector

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Connection and background events, to logcat (tag `Injector`, filter with
 * `adb logcat -s Injector`) and to a short in-memory list shown under Settings → Debug,
 * for when there's no laptop in the car.
 */
object DebugLog {
    private const val TAG = "Injector"
    private const val KEEP = 300
    private val time = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    fun i(source: String, message: String) = add(source, message, null, Log.INFO)

    fun w(source: String, message: String, error: Throwable? = null) = add(source, message, error, Log.WARN)

    private fun add(source: String, message: String, error: Throwable?, level: Int) {
        val text = "[$source] $message" + (error?.let { ": ${it::class.simpleName}: ${it.message}" } ?: "")
        // Robolectric and the JVM have no real logcat; the in-app list still works there.
        runCatching { if (level == Log.WARN) Log.w(TAG, text, error) else Log.i(TAG, text) }
        val line = "${synchronized(time) { time.format(Date()) }} $text"
        _lines.update { (it + line).takeLast(KEEP) }
    }
}
