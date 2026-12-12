package dev.bpsync.omron

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.time.LocalDateTime

/**
 * An in-memory HEM-7361T that answers like the real monitor. Used by unit tests and by the
 * app's demo mode. Fault injection knobs let tests exercise timeouts, CRC errors and reordering.
 */
class FakeOmronDevice(
    var key: ByteArray = hex("deadbeaf12341234deadbeaf12341234"),
    var pairingMode: Boolean = false,
    /** Simulated latency per reply, in ms (virtual time in tests). */
    var replyDelayMs: Long = 0,
) : BleTransport {
    val eeprom = ByteArray(0x1000) { 0xFF.toByte() }

    // ---- fault injection ----
    /** Swallow this many command replies (the phone sees a timeout). */
    var dropReplies = 0
    /** Corrupt the CRC of this many command replies. */
    var corruptReplies = 0
    /** Emit RX chunks highest channel first. */
    var reverseChunks = false
    /** Answer key-mode requests with garbage this many times (bonding still in progress). */
    var keyModeRefusals = 0
    /** Fail this many setRxNotifications calls (as during bonding). */
    var notifyFailures = 0

    // ---- observation ----
    val writes = mutableListOf<Pair<Int, ByteArray>>()
    var started = false; private set
    var endCount = 0; private set
    var unlocked = false; private set
    var rxEnabled = BooleanArray(4); private set
    var bonded = false; private set

    private val _rx = MutableSharedFlow<RxChunk>(extraBufferCapacity = 64)
    override val rx: SharedFlow<RxChunk> = _rx
    private val txBuf = arrayOfNulls<ByteArray>(4)
    private var unlockNotify = false
    private var keyMode = false

    init {
        // Settings defaults: unread counter section and a plausible clock.
        val settings = Hem7361t.settingsRead
        hex("0000000000800080" + "0000000000000000").copyInto(eeprom, settings)
        Hem7361t.timeSection(ByteArray(16), LocalDateTime.of(2026, 1, 1, 0, 0, 0)).copyInto(eeprom, settings + 0x2C)
    }

    /** Store a record in a user's ring buffer slot and bump that user's unread counter. */
    fun putRecord(user: Int, slot: Int, record: ByteArray) {
        require(record.size == 16)
        record.copyInto(eeprom, Hem7361t.userStarts[user] + slot * 16)
        val s = Hem7361t.settingsRead
        eeprom[s + 2 * user] = (slot + 1).toByte()
        val unread = (eeprom[s + 2 * user + 4].toInt() and 0xFF)
        eeprom[s + 2 * user + 4] = (if (eeprom[s + 2 * user + 5] == 0x80.toByte()) 1 else unread + 1).toByte()
        eeprom[s + 2 * user + 5] = 0
    }

    override suspend fun setUnlockNotifications(enabled: Boolean) { unlockNotify = enabled }

    override suspend fun setRxNotifications(channels: IntRange, enabled: Boolean) {
        if (notifyFailures > 0) { notifyFailures--; throw IllegalStateException("GATT busy (bonding)") }
        for (c in channels) rxEnabled[c] = enabled
        if (enabled && 0 in channels) bonded = true
    }

    override suspend fun ensureBonded() { bonded = true }

    override suspend fun writeUnlock(bytes: ByteArray): ByteArray {
        if (!unlockNotify) throw OmronException.Timeout("unlock notifications are off")
        if (replyDelayMs > 0) delay(replyDelayMs)
        return when (bytes[0].toInt()) {
            0x02 -> when {
                !pairingMode -> byteArrayOf(0x82.toByte(), 0x01)
                keyModeRefusals > 0 -> { keyModeRefusals--; byteArrayOf(0x00, 0x00) }
                else -> { keyMode = true; byteArrayOf(0x82.toByte(), 0x00) }
            }
            0x00 -> if (keyMode) {
                key = bytes.copyOfRange(1, 17); keyMode = false; pairingMode = false
                byteArrayOf(0x80.toByte(), 0x00)
            } else byteArrayOf(0x80.toByte(), 0x01)
            0x01 -> if (bytes.copyOfRange(1, 17).contentEquals(key)) {
                unlocked = true; byteArrayOf(0x81.toByte(), 0x00)
            } else byteArrayOf(0x81.toByte(), 0x01)
            else -> byteArrayOf(0x7F, 0x7F)
        }
    }

    override suspend fun writeTx(channel: Int, bytes: ByteArray) {
        txBuf[channel] = bytes.copyOf()
        val first = txBuf[0] ?: return
        val len = first[0].toInt() and 0xFF
        val need = (len + 15) / 16
        for (i in 0 until need) if (txBuf[i] == null) return
        val packet = (0 until need).fold(ByteArray(0)) { acc, i -> acc + txBuf[i]!! }.copyOf(len)
        txBuf.fill(null)
        handle(packet)
    }

    private suspend fun handle(packet: ByteArray) {
        if (!OmronPacket.isValid(packet)) return
        val type = ((packet[1].toInt() and 0xFF) shl 8) or (packet[2].toInt() and 0xFF)
        val addr = ((packet[3].toInt() and 0xFF) shl 8) or (packet[4].toInt() and 0xFF)
        val n = packet[5].toInt() and 0xFF
        val reply = when (type) {
            OmronPacket.TYPE_START -> { started = true; OmronPacket.build(OmronPacket.REPLY_START, 0, 0) }
            OmronPacket.TYPE_END -> { endCount++; started = false; OmronPacket.build(OmronPacket.REPLY_END, 0, 1, byteArrayOf(0)) }
            OmronPacket.TYPE_READ -> {
                if (!started) return
                OmronPacket.build(OmronPacket.REPLY_READ, addr, n, eeprom.copyOfRange(addr, addr + n))
            }
            OmronPacket.TYPE_WRITE -> {
                if (!started) return
                val data = packet.copyOfRange(6, 6 + n)
                writes += addr to data
                // Writes land at the write base but are read back from the read base.
                val readAddr = addr - Hem7361t.settingsWrite + Hem7361t.settingsRead
                data.copyInto(eeprom, readAddr)
                OmronPacket.build(OmronPacket.REPLY_WRITE, addr, n)
            }
            else -> return
        }
        if (dropReplies > 0) { dropReplies--; return }
        if (corruptReplies > 0) { corruptReplies--; reply[reply.size - 1] = (reply.last().toInt() xor 0x55).toByte() }
        if (replyDelayMs > 0) delay(replyDelayMs)
        val chunks = OmronPacket.chunks(reply).mapIndexed { i, c -> RxChunk(i, c) }
        (if (reverseChunks) chunks.reversed() else chunks).forEach {
            if (rxEnabled[it.channel]) _rx.emit(it)
        }
    }

    companion object {
        /** Encodes a reading into the 16-byte record layout (inverse of [Hem7361t.parse]). */
        fun encodeRecord(
            time: LocalDateTime, sys: Int, dia: Int, pulse: Int,
            ihb: Boolean = false, mov: Boolean = false,
        ): ByteArray {
            val b = IntArray(16)
            b[0] = sys - 25
            b[1] = dia
            b[2] = pulse
            b[3] = (time.year - 2000) and 0x3F
            b[4] = (time.hour and 0x1F) or ((time.dayOfMonth and 0x07) shl 5)
            b[5] = ((time.dayOfMonth shr 3) and 0x03) or ((time.monthValue and 0x0F) shl 2) or
                ((if (ihb) 1 else 0) shl 6) or ((if (mov) 1 else 0) shl 7)
            b[6] = (time.second and 0x3F) or ((time.minute and 0x03) shl 6)
            b[7] = (time.minute shr 2) and 0x0F
            return ByteArray(16) { b[it].toByte() }
        }
    }
}
