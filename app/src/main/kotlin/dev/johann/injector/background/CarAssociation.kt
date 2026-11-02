package dev.johann.injector.background

import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.os.Build
import java.util.concurrent.Executor

/** Links the car's Bluetooth board to the app so the system reports when it comes and goes. */
object CarAssociation {
    /**
     * Asks the system to associate [address] (a bonded device the user picked). The system shows
     * its own confirmation; [onConfirm] gets the IntentSender to launch for that.
     */
    fun request(context: Context, address: String, onConfirm: (IntentSender) -> Unit, onError: (String) -> Unit) {
        val cdm = context.getSystemService(CompanionDeviceManager::class.java)
        val filter = BluetoothDeviceFilter.Builder().setAddress(address).build()
        val request = AssociationRequest.Builder().addDeviceFilter(filter).setSingleDevice(true).build()
        val callback = object : CompanionDeviceManager.Callback() {
            override fun onAssociationPending(intentSender: IntentSender) = onConfirm(intentSender)

            @Deprecated("Android 12 path")
            override fun onDeviceFound(intentSender: IntentSender) = onConfirm(intentSender)

            override fun onFailure(error: CharSequence?) = onError(error?.toString() ?: "Association failed")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            cdm.associate(request, Executor { it.run() }, callback)
        } else {
            @Suppress("DEPRECATION")
            cdm.associate(request, callback, null)
        }
    }

    /** After the user confirmed: start presence callbacks for [address]. */
    @Suppress("DEPRECATION") // the String overload still works on 36 and covers 31-35 too
    fun observe(context: Context, address: String) {
        context.getSystemService(CompanionDeviceManager::class.java).startObservingDevicePresence(address)
    }

    @Suppress("DEPRECATION")
    fun forget(context: Context, address: String) {
        val cdm = context.getSystemService(CompanionDeviceManager::class.java)
        runCatching { cdm.stopObservingDevicePresence(address) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            cdm.myAssociations.filter { it.deviceMacAddress?.toString().equals(address, ignoreCase = true) }
                .forEach { cdm.disassociate(it.id) }
        } else {
            runCatching { cdm.disassociate(address) }
        }
    }

}
