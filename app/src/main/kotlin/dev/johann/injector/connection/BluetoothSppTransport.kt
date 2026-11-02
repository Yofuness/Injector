package dev.johann.injector.connection

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import androidx.annotation.RequiresPermission
import dev.johann.injector.core.transport.StreamTransport
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** Classic Bluetooth serial link to a paired ELM327 clone. */
class BluetoothSppTransport(
    context: Context,
    private val address: String,
) : StreamTransport() {
    private val adapter = context.getSystemService(BluetoothManager::class.java).adapter
    private var socket: BluetoothSocket? = null

    override val description = "Bluetooth $address"

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    override fun connectStreams(): Pair<InputStream, OutputStream> {
        val device = adapter.getRemoteDevice(address)
        // Discovery slows RFCOMM connects down a lot; we only use bonded devices anyway.
        adapter.cancelDiscovery()
        var lastError: IOException? = null
        for ((name, open) in strategies(device)) {
            val s = try {
                open()
            } catch (e: Exception) {
                continue // reflection path missing on this Android build
            }
            try {
                s.connect()
                socket = s
                connectedVia = name
                return s.inputStream to s.outputStream
            } catch (e: IOException) {
                runCatching { s.close() }
                lastError = e
            }
        }
        throw lastError ?: IOException("No way to open an RFCOMM socket to $address")
    }

    /** How the last connect succeeded, for the debug screen and session logs. */
    var connectedVia: String? = null
        private set

    /**
     * Cheap clones vary in what their Bluetooth stack accepts: secure SPP works on most, some
     * only take an insecure link, and a few ignore SDP entirely and need channel 1 directly.
     */
    @SuppressLint("MissingPermission", "DiscouragedPrivateApi")
    private fun strategies(device: BluetoothDevice): List<Pair<String, () -> BluetoothSocket>> = listOf(
        "secure SPP" to { device.createRfcommSocketToServiceRecord(SPP_UUID) },
        "insecure SPP" to { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) },
        "channel 1" to {
            device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType).invoke(device, 1) as BluetoothSocket
        },
    )

    override fun disconnect() {
        socket?.close()
        socket = null
    }

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}
