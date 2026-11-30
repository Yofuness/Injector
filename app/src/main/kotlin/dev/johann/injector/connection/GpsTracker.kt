package dev.johann.injector.connection

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import dev.johann.injector.core.fuel.GpsDistance
import dev.johann.injector.core.fuel.SpeedCalibrator
import dev.johann.injector.core.poll.Sample

/**
 * GPS for one drive: distance, plus Doppler speed as raw samples for speed calibration. Only runs
 * while a drive is live and only with permission.
 */
class GpsTracker(
    private val context: Context,
    /** Accuracy, then speed, both km/h, timed on the same clock as the PID samples. */
    private val onSpeed: (accuracy: Sample, speed: Sample) -> Unit = { _, _ -> },
) {
    private val manager = context.getSystemService(LocationManager::class.java)
    private var distance: GpsDistance? = null
    private val listener = LocationListener { loc ->
        distance?.onFix(loc.latitude, loc.longitude, loc.accuracy.toDouble(), loc.time)
        // loc.time is GNSS time; the PIDs are stamped with the phone clock, and pairing needs one clock.
        if (loc.hasSpeed() && loc.hasSpeedAccuracy()) {
            val now = System.currentTimeMillis()
            onSpeed(
                Sample(SpeedCalibrator.GPS_SPEED_ACCURACY_KEY, loc.speedAccuracyMetersPerSecond * 3.6, now),
                Sample(SpeedCalibrator.GPS_SPEED_KEY, loc.speed * 3.6, now),
            )
        }
    }

    val km: Double? get() = distance?.km

    fun start(): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return false
        if (manager?.isProviderEnabled(LocationManager.GPS_PROVIDER) != true) return false
        distance = GpsDistance()
        manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, listener, Looper.getMainLooper())
        return true
    }

    fun stop() {
        manager?.removeUpdates(listener)
    }
}
