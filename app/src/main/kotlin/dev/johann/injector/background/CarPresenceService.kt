package dev.johann.injector.background

import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Woken by the system when the associated car Bluetooth board comes into or out of range.
 * Companion presence is one of the few triggers allowed to start a foreground service from the
 * background on Android 12+, which a plain Bluetooth broadcast receiver is not.
 */
class CarPresenceService : CompanionDeviceService() {
    @Deprecated("Android 12 path")
    override fun onDeviceAppeared(address: String) = carAppeared()

    @Deprecated("Android 12 path")
    override fun onDeviceDisappeared(address: String) = carGone()

    @Deprecated("Android 13-15 path")
    override fun onDeviceAppeared(associationInfo: AssociationInfo) = carAppeared()

    @Deprecated("Android 13-15 path")
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) = carGone()

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        when (event.event) {
            DevicePresenceEvent.EVENT_BT_CONNECTED, DevicePresenceEvent.EVENT_BLE_APPEARED -> carAppeared()
            DevicePresenceEvent.EVENT_BT_DISCONNECTED, DevicePresenceEvent.EVENT_BLE_DISAPPEARED -> carGone()
        }
    }

    private fun carAppeared() = DriveService.start(this, DriveService.ACTION_CAR_PRESENT)

    private fun carGone() {
        // Only tell a running drive; never start the service just to stop it. If no drive is
        // running the app may be in the background, where startService throws.
        runCatching { startService(DriveService.intent(this, DriveService.ACTION_CAR_GONE)) }
    }
}
