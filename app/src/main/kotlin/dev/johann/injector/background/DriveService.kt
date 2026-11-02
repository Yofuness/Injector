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
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.johann.injector.InjectorApp
import dev.johann.injector.MainActivity
import dev.johann.injector.R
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
 * While the car's Bluetooth is present the service keeps trying: the head unit comes up before
 * the ECU answers, and a fuel stop with the radio left on goes quiet without the Bluetooth ever
 * dropping. See [DrivePolicy].
 */
class DriveService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var drive: Job? = null
    private var carGone: Job? = null
    private var carPresent = false
    private var waitingForEngine = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as InjectorApp).container
        when (intent?.action) {
            ACTION_STOP -> {
                carPresent = false
                container.connection.disconnect()
                stopSelfSoon()
                return START_NOT_STICKY
            }
            ACTION_CAR_GONE -> {
                if (drive?.isActive != true) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                // A call or a head-unit hiccup can drop the car Bluetooth for a moment; only end
                // the drive if it stays gone.
                carGone?.cancel()
                carGone = scope.launch {
                    delay(carGoneGraceMillis)
                    carPresent = false
                    container.connection.disconnect()
                    stopSelfSoon()
                }
                return START_NOT_STICKY
            }
            ACTION_CAR_PRESENT -> {
                carGone?.cancel()
                carPresent = true
            }
        }
        if (!startInForeground(notification("Connecting…", null))) return START_NOT_STICKY
        if (drive?.isActive != true) drive = scope.launch { runDrive() }
        return START_NOT_STICKY
    }

    private suspend fun runDrive() {
        val container = (application as InjectorApp).container
        val live = container.connection
        val notifier = scope.launch { updateNotification() }
        var failures = 0
        while (true) {
            waitingForEngine = false
            live.connect()
            val end = live.state.first { it is SessionState.Ended || it is SessionState.Failed || it is SessionState.Idle }
            failures = if (end is SessionState.Failed) failures + 1 else 0
            val next = DrivePolicy.afterSession(end, carPresent, failures)
            if (next !is DrivePolicy.Next.RetryAfter) break
            waitingForEngine = end is SessionState.Ended
            delay(next.millis)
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
                else -> if (waitingForEngine) "Engine off. Waiting for it to start…" else "Connecting…"
            }
            manager.notify(NOTIFICATION_ID, notification(text, container.connection.fuel.value?.let { Economy.trip(it, unit) }))
            delay(5_000)
        }
    }

    private fun stopSelfSoon() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** False if Android refused even the plain connected-device service; the service then stops. */
    private fun startInForeground(notification: Notification): Boolean {
        val base = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        // GPS needs the location type. Started from the background (car presence), Android 14+
        // may refuse it even with the permission granted; then log the drive without GPS.
        val wantLocation = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (wantLocation) {
            try {
                ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, base or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
                return true
            } catch (e: Exception) {
                Log.w(TAG, "Location foreground type refused, continuing without GPS", e)
            }
        }
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, base)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Foreground service refused", e)
            stopSelf()
            false
        }
    }

    private fun notification(text: String, tripAvg: String?): Notification {
        ensureChannel(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, intent(this, ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_injector)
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
        private const val TAG = "DriveService"

        /** How long the car Bluetooth may be gone before the drive ends. Tests shorten it. */
        @VisibleForTesting
        var carGoneGraceMillis = DrivePolicy.CAR_GONE_GRACE_MILLIS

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

/** What the drive service does after a session ends. Pure, so it's tested on the JVM. */
object DrivePolicy {
    const val CAR_GONE_GRACE_MILLIS = 20_000L

    /** Engine off with the radio on: how often to check whether it has started again. */
    const val ENGINE_POLL_MILLIS = 30_000L

    sealed interface Next {
        data object Stop : Next
        data class RetryAfter(val millis: Long) : Next
    }

    fun afterSession(end: SessionState, carPresent: Boolean, failures: Int): Next = when {
        end is SessionState.Idle -> Next.Stop // Stop or Disconnect tapped
        !carPresent -> Next.Stop // manual drive: one go
        end is SessionState.Ended -> Next.RetryAfter(ENGINE_POLL_MILLIS) // fuel stop, radio still on
        end is SessionState.Failed -> Next.RetryAfter(minOf(ENGINE_POLL_MILLIS, 5_000L + failures * 5_000L))
        else -> Next.Stop
    }
}
