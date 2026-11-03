package dev.johann.injector.connection

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import dev.johann.injector.DebugLog
import androidx.annotation.RequiresPermission
import dev.johann.injector.core.transport.StreamTransport
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** Classic Bluetooth serial link to a paired ELM327 clone. */
class BluetoothSppTransport(
    private val context: Context,
    private val address: String,
) : StreamTransport() {
    private val adapter = context.getSystemService(BluetoothManager::class.java).adapter
    private var socket: BluetoothSocket? = null

    override val description = "Bluetooth $address"

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    override fun connectStreams(): Pair<InputStream, OutputStream> = try {
        connectBonded()
    } catch (e: SecurityException) {
        throw IOException("Bluetooth permission missing. Settings → Bluetooth → Allow Bluetooth, then connect again.", e)
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private fun connectBonded(): Pair<InputStream, OutputStream> {
        val device = adapter.getRemoteDevice(address)
        // A running discovery slows RFCOMM connects, but cancelling one needs BLUETOOTH_SCAN on
        // Android 12+, which this app doesn't ask for (it only uses bonded devices).
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) {
            runCatching { adapter.cancelDiscovery() }
        }
        var lastError: IOException? = null
        for ((name, open) in strategies(device)) {
            val s = try {
                open()
            } catch (e: Exception) {
                DebugLog.w("Bluetooth", "$name not available", e)
                continue // reflection path missing on this Android build
            }
            try {
                s.connect()
                socket = s
                connectedVia = name
                link = describe(device, s, name)
                DebugLog.i("Bluetooth", "connected to $address via $name; " + link!!.rows.joinToString(", ") { "${it.first}: ${it.second}" })
                return s.inputStream to s.outputStream
            } catch (e: IOException) {
                DebugLog.w("Bluetooth", "$name failed", e)
                runCatching { s.close() }
                lastError = e
            }
        }
        throw lastError ?: IOException("No way to open an RFCOMM socket to $address")
    }

    /** How the last connect succeeded, for the debug screen and session logs. */
    var connectedVia: String? = null
        private set

    /** Details of the last successful link, for Settings → Debug. */
    var link: BluetoothLink? = null
        private set

    @SuppressLint("MissingPermission", "DiscouragedPrivateApi")
    private fun describe(device: BluetoothDevice, socket: BluetoothSocket, method: String) = BluetoothLink.describe(
        name = runCatching { device.name }.getOrNull() ?: address,
        address = address,
        deviceType = runCatching { device.type }.getOrDefault(0),
        classOfDevice = runCatching { device.bluetoothClass?.deviceClass }.getOrNull(),
        method = method,
        // Not public API; fine to miss on builds that hide it.
        channel = runCatching {
            BluetoothSocket::class.java.getDeclaredField("mPort").apply { isAccessible = true }.getInt(socket).takeIf { it > 0 }
        }.getOrNull(),
        maxTxBytes = runCatching { socket.maxTransmitPacketSize }.getOrNull()?.takeIf { it > 0 },
        maxRxBytes = runCatching { socket.maxReceivePacketSize }.getOrNull()?.takeIf { it > 0 },
        services = runCatching { device.uuids?.map { it.uuid.toString() } }.getOrNull().orEmpty(),
        atMillis = System.currentTimeMillis(),
    )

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
