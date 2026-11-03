package dev.johann.injector.background

import android.annotation.SuppressLint
import android.companion.AssociationInfo
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.os.Build
import androidx.annotation.RequiresApi
import dev.johann.injector.DebugLog

/**
 * Woken by the system when the associated car Bluetooth board comes into or out of range.
 * Companion presence is one of the few triggers allowed to start a foreground service from the
 * background on Android 12+, which a plain Bluetooth broadcast receiver is not.
 */
class CarPresenceService : CompanionDeviceService() {
    @Deprecated("Android 12 path")
    override fun onDeviceAppeared(address: String) = carAppeared("onDeviceAppeared(address)", address)

    @Deprecated("Android 12 path")
    override fun onDeviceDisappeared(address: String) = carGone("onDeviceDisappeared(address)")

    // Android 16 delivers every event twice: here and to onDevicePresenceEvent. Only use these before it.
    @Deprecated("Android 13-15 path")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) carAppeared("onDeviceAppeared(association)", associationInfo.deviceMacAddress?.toString())
    }

    @Deprecated("Android 13-15 path")
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) carGone("onDeviceDisappeared(association)")
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        when (event.event) {
            DevicePresenceEvent.EVENT_BT_CONNECTED, DevicePresenceEvent.EVENT_BLE_APPEARED ->
                carAppeared("presence event ${event.event}", addressOf(event.associationId))
            DevicePresenceEvent.EVENT_BT_DISCONNECTED, DevicePresenceEvent.EVENT_BLE_DISAPPEARED -> carGone("presence event ${event.event}")
            else -> DebugLog.i("Car", "presence event ${event.event} ignored")
        }
    }

    @SuppressLint("MissingPermission")
    private fun addressOf(associationId: Int): String? = runCatching {
        getSystemService(CompanionDeviceManager::class.java).myAssociations.firstOrNull { it.id == associationId }?.deviceMacAddress?.toString()
    }.getOrNull()

    private fun carAppeared(via: String, address: String?) {
        DebugLog.i("Car", "car Bluetooth appeared ($via, ${address ?: "address unknown"})")
        runCatching { DriveService.start(this, DriveService.ACTION_CAR_PRESENT, address) }
            .onFailure { DebugLog.w("Car", "couldn't start the drive service", it) }
    }

    private fun carGone(via: String) {
        DebugLog.i("Car", "car Bluetooth gone ($via)")
        // Only tell a running drive; never start the service just to stop it. If no drive is
        // running the app may be in the background, where startService throws.
        runCatching { startService(DriveService.intent(this, DriveService.ACTION_CAR_GONE)) }
    }
}
