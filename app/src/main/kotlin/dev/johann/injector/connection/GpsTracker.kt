package dev.johann.injector.connection

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import dev.johann.injector.core.fuel.GpsDistance

/** GPS distance for one drive. Only runs while a drive is live and only with permission. */
class GpsTracker(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)
    private var distance: GpsDistance? = null
    private val listener = LocationListener { loc ->
        distance?.onFix(loc.latitude, loc.longitude, loc.accuracy.toDouble(), loc.time)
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
