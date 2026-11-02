package dev.johann.injector.background

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.johann.injector.InjectorApp
import dev.johann.injector.MainActivity
import dev.johann.injector.core.session.SessionState
import dev.johann.injector.ui.Economy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps a drive alive in the background with a persistent notification. Started when the car's
 * Bluetooth appears (or the Connect button is tapped); stops when the session ends.
 *
 * A car Bluetooth board comes up with the head unit, often before the ECU answers, so a failed
 * connect is retried while the car is still present.
 */
class DriveService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var drive: Job? = null
    private var carPresent = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as InjectorApp).container
        when (intent?.action) {
            ACTION_STOP, ACTION_CAR_GONE -> {
                carPresent = false
                container.connection.disconnect()
                stopSelfSoon()
                return START_NOT_STICKY
            }
            ACTION_CAR_PRESENT -> carPresent = true
        }
        startInForeground(notification("Connecting…", null))
        if (drive?.isActive != true) drive = scope.launch { runDrive() }
        return START_NOT_STICKY
    }

    private suspend fun runDrive() {
        val container = (application as InjectorApp).container
        val live = container.connection
        val notifier = scope.launch { updateNotification() }
        var attempt = 0
        while (true) {
            live.connect()
            val end = live.state.first { it is SessionState.Ended || it is SessionState.Failed || it is SessionState.Idle }
            val failedEarly = end is SessionState.Failed
            if (!failedEarly || !carPresent || ++attempt >= RetryPolicy.MAX_ATTEMPTS) break
            delay(RetryPolicy.delayMillis(attempt))
        }
        notifier.cancel()
        stopSelfSoon()
    }

    private suspend fun updateNotification() {
        val container = (application as InjectorApp).container
        val manager = getSystemService(NotificationManager::class.java)
        while (scope.isActive) {
            val unit = container.settings.current().economyUnit
            val text = when (val s = container.connection.state.value) {
                is SessionState.Live -> {
                    val fuel = container.connection.fuel.value
                    val (value, valueUnit) = Economy.instant(fuel, unit)
                    "$value $valueUnit · trip ${fuel?.let { "%.1f km".format(it.tripKm) } ?: "–"}"
                }
                is SessionState.Failed -> "Retrying: ${s.message}"
                else -> "Connecting…"
            }
            manager.notify(NOTIFICATION_ID, notification(text, container.connection.fuel.value?.let { Economy.trip(it, unit) }))
            delay(5_000)
        }
    }

    private fun stopSelfSoon() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startInForeground(notification: Notification) {
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        // GPS in the background needs the location type, which needs the permission up front.
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, types)
    }

    private fun notification(text: String, tripAvg: String?): Notification {
        ensureChannel(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, intent(this, ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("Injector · logging drive")
            .setContentText(text)
            .setSubText(tripAvg?.let { "trip avg $it" })
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_CAR_PRESENT = "dev.johann.injector.CAR_PRESENT"
        const val ACTION_CAR_GONE = "dev.johann.injector.CAR_GONE"
        const val ACTION_STOP = "dev.johann.injector.STOP"
        const val CHANNEL_ID = "drive"
        const val NOTIFICATION_ID = 1

        fun intent(context: Context, action: String? = null) = Intent(context, DriveService::class.java).setAction(action)

        fun start(context: Context, action: String? = null) {
            ContextCompat.startForegroundService(context, intent(context, action))
        }

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Drive logging", NotificationManager.IMPORTANCE_LOW))
            }
        }
    }
}

/** Retries while the car is present: the head unit's Bluetooth is up before the engine is. */
object RetryPolicy {
    const val MAX_ATTEMPTS = 8

    /** 10 s, 15 s, 20 s ... capped at 30 s: about 3 minutes in all. */
    fun delayMillis(attempt: Int): Long = minOf(30_000L, 5_000L + attempt * 5_000L)
}
