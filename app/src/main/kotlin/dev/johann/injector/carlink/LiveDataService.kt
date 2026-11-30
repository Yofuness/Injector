package dev.johann.injector.carlink

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import dev.johann.injector.DebugLog
import dev.johann.injector.InjectorApp

/**
 * Read-only feed of live values for the Car Dash Companion on the same phone. A bound
 * [Messenger] service: the client sends [CarLink.MSG_SUBSCRIBE] with `replyTo`, then gets a
 * [CarLink.MSG_SNAPSHOT] every [PERIOD_MILLIS] until it unbinds.
 *
 * Binding never starts, stops or changes a drive: drives still come from car presence or the
 * Connection screen. While nothing is live, snapshots only say `live = false`.
 */
class LiveDataService : Service() {
    private val handler = Handler(Looper.getMainLooper()) { msg -> onMessage(msg); true }
    private val messenger = Messenger(handler)
    private val subscribers = mutableListOf<Messenger>()

    private val tick = object : Runnable {
        override fun run() {
            push()
            if (subscribers.isNotEmpty()) handler.postDelayed(this, PERIOD_MILLIS)
        }
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onUnbind(intent: Intent?): Boolean {
        subscribers.clear()
        handler.removeCallbacks(tick)
        return false
    }

    private fun onMessage(msg: Message) {
        when (msg.what) {
            CarLink.MSG_SUBSCRIBE -> {
                val client = msg.replyTo ?: return
                // Exported so another app can bind; only listed packages get data. Binding makes
                // the client visible to us, so the uid → package lookup works on Android 11+.
                val packages = packageManager.getPackagesForUid(msg.sendingUid).orEmpty()
                if (packages.none { it in allowedPackages }) {
                    DebugLog.w("CarLink", "refused subscriber uid ${msg.sendingUid} (${packages.joinToString()})")
                    return
                }
                if (subscribers.none { it.binder == client.binder }) subscribers += client
                DebugLog.i("CarLink", "subscriber: ${packages.joinToString()}")
                handler.removeCallbacks(tick)
                handler.post(tick)
            }
            CarLink.MSG_UNSUBSCRIBE -> msg.replyTo?.let { c -> subscribers.removeAll { it.binder == c.binder } }
        }
    }

    private fun push() {
        val connection = (application as InjectorApp).container.connection
        val values = CarLink.snapshot(
            connection.state.value,
            connection.latest.value,
            connection.fuel.value,
            System.currentTimeMillis(),
        )
        val bundle = Bundle().apply {
            for ((k, v) in values) {
                when (v) {
                    is Double -> putDouble(k, v)
                    is Boolean -> putBoolean(k, v)
                    is Int -> putInt(k, v)
                    is Long -> putLong(k, v)
                }
            }
        }
        for (client in subscribers.toList()) {
            try {
                client.send(Message.obtain(null, CarLink.MSG_SNAPSHOT).apply { data = bundle })
            } catch (_: RemoteException) {
                subscribers.remove(client) // client process died
            }
        }
    }

    companion object {
        const val PERIOD_MILLIS = 200L

        /** Release and debug builds share the id. Tests add their own package. */
        var allowedPackages = setOf("dev.cardash.companion")
    }
}
