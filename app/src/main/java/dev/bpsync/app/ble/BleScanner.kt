package dev.bpsync.app.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject
import javax.inject.Singleton

data class ScanHit(val device: BluetoothDevice, val name: String?, val rssi: Int, val looksLikeMonitor: Boolean) {
    val address: String get() = device.address
}

@Singleton
class BleScanner @Inject constructor(@ApplicationContext private val context: Context) {
    private val manager get() = context.getSystemService(BluetoothManager::class.java)

    val isBluetoothOn: Boolean get() = manager?.adapter?.isEnabled == true

    fun hasPermissions(): Boolean = requiredPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    fun remoteDevice(address: String): BluetoothDevice? = manager?.adapter?.getRemoteDevice(address)

    /**
     * Emits matching devices as they advertise. The monitor advertises for 30–60 s after a press of
     * its Bluetooth button. Name filters can't express prefixes, so filtering happens here.
     *
     * With [address] (a paired monitor) the scan is filtered by the system instead. Android pauses
     * unfiltered scans while the screen is off, which would stall a background sync.
     */
    @SuppressLint("MissingPermission")
    fun scan(showAll: Boolean = false, address: String? = null): Flow<ScanHit> = callbackFlow {
        val scanner = manager?.adapter?.bluetoothLeScanner
        if (scanner == null) {
            close(IllegalStateException("Bluetooth is off"))
            return@callbackFlow
        }
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull()
                val hasService = result.scanRecord?.serviceUuids?.contains(ParcelUuid(OmronUuids.SERVICE)) == true
                val looks = hasService || MONITOR_PREFIXES.any { name?.startsWith(it, ignoreCase = true) == true }
                if (address != null || looks || (showAll && name != null)) trySend(ScanHit(result.device, name, result.rssi, looks))
            }

            override fun onScanFailed(errorCode: Int) {
                close(IllegalStateException("Bluetooth scan failed ($errorCode)"))
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        val filters = address?.let { listOf(ScanFilter.Builder().setDeviceAddress(it.uppercase()).build()) }
        scanner.startScan(filters, settings, cb)
        awaitClose { runCatching { scanner.stopScan(cb) } }
    }

    companion object {
        val MONITOR_PREFIXES = listOf("BLESmart", "HEM", "M7")

        fun requiredPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }
}
