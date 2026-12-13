package dev.bpsync.presence

import android.annotation.SuppressLint
import android.companion.AssociationInfo
import android.companion.CompanionDeviceManager
import android.companion.CompanionDeviceService
import android.companion.DevicePresenceEvent
import android.companion.ObservingDevicePresenceRequest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Bound by Android while the linked monitor is advertising. All it does is start the app's
 * foreground sync service (named by [ACTION_APPEARED] through the manifest), which may outlive
 * this binding: the monitor stops advertising as soon as the phone connects.
 *
 * Android 12 calls the String overload, 13–15 the AssociationInfo overload, and 16 calls
 * [onDevicePresenceEvent] for watches started with [observe]. Starting the sync twice is harmless.
 */
@RequiresApi(Build.VERSION_CODES.S)
class MonitorPresenceService : CompanionDeviceService() {
    @Deprecated("Android 12 entry point")
    override fun onDeviceAppeared(address: String) = appeared()

    @Deprecated("Android 13–15 entry point")
    @RequiresApi(33)
    override fun onDeviceAppeared(associationInfo: AssociationInfo) = appeared()

    @RequiresApi(36)
    override fun onDevicePresenceEvent(event: DevicePresenceEvent) {
        if (event.event == DevicePresenceEvent.EVENT_BLE_APPEARED || event.event == DevicePresenceEvent.EVENT_BT_CONNECTED) appeared()
    }

    private fun appeared() {
        val target = Intent(ACTION_APPEARED).setPackage(packageName)
        val service = packageManager.queryIntentServices(target, 0).firstOrNull()?.serviceInfo ?: return
        runCatching { startForegroundService(target.setComponent(ComponentName(service.packageName, service.name))) }
    }

    companion object {
        /** The app's sync service declares an intent filter for this action. */
        const val ACTION_APPEARED = "dev.bpsync.action.MONITOR_APPEARED"

        /**
         * Starts presence watching: the Android 16 request form when an association id is known,
         * the address form otherwise. Throws if Android refuses.
         */
        @SuppressLint("MissingPermission")
        @Suppress("DEPRECATION")
        @RequiresApi(Build.VERSION_CODES.S)
        fun observe(context: Context, address: String, associationId: Int?) {
            val cdm = context.getSystemService(CompanionDeviceManager::class.java)
            if (Build.VERSION.SDK_INT >= 36 && associationId != null) {
                cdm.startObservingDevicePresence(ObservingDevicePresenceRequest.Builder().setAssociationId(associationId).build())
            } else {
                cdm.startObservingDevicePresence(address)
            }
        }

        @SuppressLint("MissingPermission")
        @Suppress("DEPRECATION")
        @RequiresApi(Build.VERSION_CODES.S)
        fun stopObserving(context: Context, address: String, associationId: Int?) {
            val cdm = context.getSystemService(CompanionDeviceManager::class.java)
            if (Build.VERSION.SDK_INT >= 36 && associationId != null) {
                runCatching { cdm.stopObservingDevicePresence(ObservingDevicePresenceRequest.Builder().setAssociationId(associationId).build()) }
            }
            runCatching { cdm.stopObservingDevicePresence(address) }
        }
    }
}
