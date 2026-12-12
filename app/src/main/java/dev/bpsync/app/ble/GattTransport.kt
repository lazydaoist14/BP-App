package dev.bpsync.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import dev.bpsync.omron.BleTransport
import dev.bpsync.omron.OmronException
import dev.bpsync.omron.OmronLog
import dev.bpsync.omron.RxChunk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

object OmronUuids {
    val SERVICE: UUID = UUID.fromString("ecbe3980-c9a2-11e1-b1bd-0002a5d5c51b")
    val UNLOCK: UUID = UUID.fromString("b305b680-aee7-11e1-a730-0002a5d5c51b")
    val TX = listOf(
        "db5b55e0-aee7-11e1-965e-0002a5d5c51b", "e0b8a060-aee7-11e1-92f4-0002a5d5c51b",
        "0ae12b00-aee8-11e1-a192-0002a5d5c51b", "10e1ba60-aee8-11e1-89e5-0002a5d5c51b",
    ).map(UUID::fromString)
    val RX = listOf(
        "49123040-aee8-11e1-a74d-0002a5d5c51b", "4d0bf320-aee8-11e1-a0d9-0002a5d5c51b",
        "5128ce60-aee8-11e1-b84b-0002a5d5c51b", "560f1420-aee8-11e1-8184-0002a5d5c51b",
    ).map(UUID::fromString)
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
}

/**
 * [BleTransport] over Android's BluetoothGatt. Every GATT call goes through [op], which holds a
 * mutex and waits for the matching callback, so exactly one operation is ever in flight.
 */
@SuppressLint("MissingPermission")
class GattTransport(
    private val context: Context,
    private val device: BluetoothDevice,
    private val log: OmronLog,
) : BleTransport {

    private var gatt: BluetoothGatt? = null
    private val lock = Mutex()
    @Volatile private var pending: CompletableDeferred<Int>? = null
    private var connectWaiter: CompletableDeferred<Int>? = null
    @Volatile var connected = false; private set

    private val rxFlow = MutableSharedFlow<RxChunk>(extraBufferCapacity = 64)
    override val rx: Flow<RxChunk> = rxFlow
    private val unlockReplies = Channel<ByteArray>(Channel.UNLIMITED)

    private lateinit var tx: List<BluetoothGattCharacteristic>
    private lateinit var rxChars: List<BluetoothGattCharacteristic>
    private lateinit var unlockChar: BluetoothGattCharacteristic

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            log.log("gatt state=$newState status=$status")
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connected = true
                connectWaiter?.complete(status)
            } else {
                connected = false
                connectWaiter?.complete(if (status == BluetoothGatt.GATT_SUCCESS) -1 else status)
                pending?.completeExceptionally(OmronException.Link("Disconnected (status $status)"))
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) { pending?.complete(status) }
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) { pending?.complete(status) }
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) { pending?.complete(status) }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) = onNotify(c.uuid, value)

        @Deprecated("Called on Android 12 and lower")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            onNotify(c.uuid, c.value ?: ByteArray(0))
        }
    }

    private fun onNotify(uuid: UUID, value: ByteArray) {
        val ch = OmronUuids.RX.indexOf(uuid)
        when {
            ch >= 0 -> rxFlow.tryEmit(RxChunk(ch, value.copyOf()))
            uuid == OmronUuids.UNLOCK -> unlockReplies.trySend(value.copyOf())
        }
    }

    /** Runs one GATT operation and waits for its callback status. */
    private suspend fun op(name: String, timeoutMs: Long = 5_000, start: (BluetoothGatt) -> Boolean): Int = lock.withLock {
        val g = gatt ?: throw OmronException.Link("Not connected")
        val d = CompletableDeferred<Int>()
        pending = d
        try {
            if (!start(g)) throw OmronException.Link("$name could not start (GATT busy)")
            val status = withTimeoutOrNull(timeoutMs) { d.await() } ?: throw OmronException.Link("$name timed out")
            if (status != BluetoothGatt.GATT_SUCCESS) throw OmronException.Link("$name failed (status $status)")
            status
        } finally {
            pending = null
        }
    }

    /** Connects with up to 3 attempts, closing the old client between tries (statuses 133, 8, 19, 22…). */
    suspend fun connect() {
        var lastStatus = 0
        for (attempt in 1..3) {
            close()
            val waiter = CompletableDeferred<Int>()
            connectWaiter = waiter
            log.log("connect attempt $attempt to ${device.address}")
            gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            val status = withTimeoutOrNull(15_000) { waiter.await() } ?: -2
            if (status == BluetoothGatt.GATT_SUCCESS) {
                delay(500) // some phones need a pause before discovery
                op("discover", 10_000) { it.discoverServices() }
                val svc = gatt?.getService(OmronUuids.SERVICE)
                    ?: throw OmronException.Link("This device doesn't have the monitor's data service. Is it the right device?")
                tx = OmronUuids.TX.map { svc.getCharacteristic(it) ?: throw OmronException.Link("missing TX characteristic") }
                rxChars = OmronUuids.RX.map { svc.getCharacteristic(it) ?: throw OmronException.Link("missing RX characteristic") }
                unlockChar = svc.getCharacteristic(OmronUuids.UNLOCK) ?: throw OmronException.Link("missing unlock characteristic")
                gatt?.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                return
            }
            lastStatus = status
            delay(800L * attempt)
        }
        close()
        throw OmronException.Link(
            if (lastStatus == -2) "Couldn't reach the monitor. Press its Bluetooth button and keep the phone close."
            else "Connection failed (status $lastStatus). Another app (like the official one) may be holding the monitor.",
        )
    }

    private suspend fun write(c: BluetoothGattCharacteristic, bytes: ByteArray, name: String) {
        op(name) { g ->
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(c, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == 0
            } else {
                @Suppress("DEPRECATION")
                run {
                    c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    c.value = bytes
                    g.writeCharacteristic(c)
                }
            }
        }
    }

    private suspend fun setNotify(c: BluetoothGattCharacteristic, enabled: Boolean) {
        val g = gatt ?: throw OmronException.Link("Not connected")
        if (!g.setCharacteristicNotification(c, enabled)) throw OmronException.Link("setCharacteristicNotification failed")
        val d = c.getDescriptor(OmronUuids.CCCD) ?: return
        val value = if (enabled) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
        op("cccd") { gg ->
            if (Build.VERSION.SDK_INT >= 33) {
                gg.writeDescriptor(d, value) == 0
            } else {
                @Suppress("DEPRECATION")
                run { d.value = value; gg.writeDescriptor(d) }
            }
        }
    }

    override suspend fun writeTx(channel: Int, bytes: ByteArray) = write(tx[channel], bytes, "tx$channel")

    override suspend fun writeUnlock(bytes: ByteArray): ByteArray {
        while (unlockReplies.tryReceive().isSuccess) { /* drain */ }
        write(unlockChar, bytes, "unlock")
        return withTimeoutOrNull(5_000) { unlockReplies.receive() } ?: throw OmronException.Timeout("No answer from the monitor")
    }

    override suspend fun setUnlockNotifications(enabled: Boolean) = setNotify(unlockChar, enabled)

    override suspend fun setRxNotifications(channels: IntRange, enabled: Boolean) {
        for (c in channels) setNotify(rxChars[c], enabled)
    }

    /** Waits for OS bonding. The monitor usually triggers it itself when RX ch0 notifications are on. */
    override suspend fun ensureBonded() {
        if (device.bondState == BluetoothDevice.BOND_BONDED) return
        val done = CompletableDeferred<Int>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                @Suppress("DEPRECATION")
                val d: BluetoothDevice? = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                if (d?.address != device.address) return
                val state = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                if (state == BluetoothDevice.BOND_BONDED || state == BluetoothDevice.BOND_NONE) done.complete(state)
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED,
        )
        try {
            if (device.bondState == BluetoothDevice.BOND_NONE) {
                log.log("requesting bond")
                device.createBond()
            }
            val state = withTimeout(45_000) { done.await() }
            if (state != BluetoothDevice.BOND_BONDED) throw OmronException.Link("Bluetooth pairing was cancelled or failed")
            delay(1_000)
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    fun close() {
        connected = false
        gatt?.let {
            runCatching { it.disconnect() }
            runCatching { it.close() }
        }
        gatt = null
    }
}
