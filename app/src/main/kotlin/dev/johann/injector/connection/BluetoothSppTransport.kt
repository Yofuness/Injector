package dev.johann.injector.connection

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import androidx.annotation.RequiresPermission
import dev.johann.injector.core.transport.StreamTransport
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
        val s = device.createRfcommSocketToServiceRecord(SPP_UUID)
        s.connect()
        socket = s
        return s.inputStream to s.outputStream
    }

    override fun disconnect() {
        socket?.close()
        socket = null
    }

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}
