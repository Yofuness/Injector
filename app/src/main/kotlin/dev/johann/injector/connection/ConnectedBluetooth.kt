package dev.johann.injector.connection

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat

/**
 * Addresses of Bluetooth devices connected right now as audio (A2DP) or hands-free, which is
 * what a car stereo shows up as. Asked through the public profile proxies, refreshed whenever a
 * device connects or disconnects. Needs BLUETOOTH_CONNECT.
 */
class ConnectedBluetooth(private val context: Context, private val onChange: (Set<String>) -> Unit) {
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = refresh()
    }

    fun start() {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        refresh()
    }

    fun stop() {
        runCatching { context.unregisterReceiver(receiver) }
    }

    @SuppressLint("MissingPermission") // only started once BLUETOOTH_CONNECT is granted
    private fun refresh() {
        val adapter = adapter ?: return onChange(emptySet())
        val found = mutableSetOf<String>()
        var pending = PROFILES.size
        for (profile in PROFILES) {
            val asked = adapter.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                    runCatching { proxy.connectedDevices.mapTo(found) { it.address } }
                    adapter.closeProfileProxy(p, proxy)
                    if (--pending == 0) onChange(found.toSet())
                }

                override fun onServiceDisconnected(p: Int) = Unit
            }, profile)
            if (!asked && --pending == 0) onChange(found.toSet())
        }
    }

    private companion object {
        val PROFILES = listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)
    }
}
