package dev.bpsync.omron

import kotlinx.coroutines.flow.Flow

/** One notification from an RX channel (0..3). */
class RxChunk(val channel: Int, val bytes: ByteArray)

/**
 * The BLE link to the monitor. The Android GATT implementation lives in the app;
 * tests use [FakeOmronDevice]. Every call must complete (callback received) before returning,
 * so only one GATT operation is ever in flight.
 */
interface BleTransport {
    /** Write a chunk to TX channel 0..3, with response. */
    suspend fun writeTx(channel: Int, bytes: ByteArray)

    /** Hot stream of RX notifications. Subscribers only see chunks emitted after they subscribe. */
    val rx: Flow<RxChunk>

    /**
     * Write to the unlock characteristic (with response) and return the notification that answers it.
     * Throws [OmronException.Timeout] if no notification arrives.
     */
    suspend fun writeUnlock(bytes: ByteArray): ByteArray

    suspend fun setUnlockNotifications(enabled: Boolean)

    suspend fun setRxNotifications(channels: IntRange, enabled: Boolean)

    /**
     * Ask the OS to bond, if it isn't already, and wait for it. Real phones usually start bonding
     * by themselves when RX ch0 notifications are enabled (the monitor sends an SMP security request).
     */
    suspend fun ensureBonded() {}
}

/** Receives one line per protocol event, for the debug log. Never sees the full pairing key. */
fun interface OmronLog {
    fun log(line: String)

    companion object {
        val None = OmronLog { }
    }
}

sealed class OmronException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** The monitor stopped answering (left transfer mode, out of range, or another app holds it). */
    class Timeout(message: String = "The monitor stopped answering") : OmronException(message)

    /** Unlock was refused: the monitor holds a different key. Pair again. */
    class WrongKey : OmronException("The monitor rejected the key. Pair again (hold the Bluetooth button until -P- blinks).")

    /** Key programming mode was refused: the monitor isn't showing -P-. */
    class NotInPairingMode : OmronException("The monitor didn't enter pairing mode. Hold its Bluetooth button until -P- blinks.")

    class BadReply(message: String) : OmronException(message)

    /** An EEPROM write was attempted outside the sections this app is allowed to touch. */
    class ForbiddenWrite(address: Int, length: Int) :
        OmronException("Refusing to write %d bytes at 0x%04x".format(length, address))

    class Link(message: String, cause: Throwable? = null) : OmronException(message, cause)
}
