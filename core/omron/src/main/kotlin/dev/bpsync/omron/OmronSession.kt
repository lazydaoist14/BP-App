package dev.bpsync.omron

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime

/** Timing from PROTOCOL.md §3 and §5. Tests run on virtual time, so they can keep the real values. */
data class OmronTiming(
    val replyTimeoutMs: Long = 1_500,
    val commandAttempts: Int = 5,
    val gattRetries: Int = 6,
    val gattRetryDelayMs: Long = 1_000,
    val keyModeAttempts: Int = 10,
    val keyModeDelayMs: Long = 1_000,
)

/**
 * Speaks the Omron protocol over a [BleTransport]. One command in flight at a time.
 * Use [OmronSession.open] so the RX collector lives exactly as long as the session.
 */
class OmronSession private constructor(
    private val transport: BleTransport,
    val profile: DeviceProfile,
    private val log: OmronLog,
    private val timing: OmronTiming,
) {
    private val assembler = PacketAssembler()
    private val replies = Channel<ByteArray>(Channel.UNLIMITED)

    companion object {
        suspend fun <T> open(
            transport: BleTransport,
            profile: DeviceProfile = Hem7361t,
            log: OmronLog = OmronLog.None,
            timing: OmronTiming = OmronTiming(),
            block: suspend OmronSession.() -> T,
        ): T = coroutineScope {
            val session = OmronSession(transport, profile, log, timing)
            // UNDISPATCHED: the collector subscribes before the block sends anything.
            val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                transport.rx.collect { session.onRx(it) }
            }
            try {
                session.block()
            } finally {
                collector.cancel()
            }
        }
    }

    private fun onRx(chunk: RxChunk) {
        val packet = assembler.accept(chunk.channel, chunk.bytes) ?: return
        if (OmronPacket.xor(packet) != 0) {
            log.log("rx crc error ${packet.toHex()}")
            return
        }
        replies.trySend(packet)
    }

    /** Retries a GATT setup call that can fail while bonding is still running. */
    private suspend fun <T> gattRetry(what: String, block: suspend () -> T): T {
        var last: Throwable? = null
        repeat(timing.gattRetries) { attempt ->
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                log.log("$what retry ${attempt + 1}: ${e.message}")
                delay(timing.gattRetryDelayMs)
            }
        }
        throw OmronException.Link("$what failed", last)
    }

    /** Sends one packet and waits for a CRC-valid reply, resending on timeout (§3 Timing). */
    suspend fun command(packet: ByteArray): OmronPacket.Reply {
        repeat(timing.commandAttempts) { attempt ->
            while (replies.tryReceive().isSuccess) { /* drop stale replies */ }
            assembler.reset()
            log.log("> ${packet.toHex()}")
            OmronPacket.chunks(packet).forEachIndexed { ch, chunk -> transport.writeTx(ch, chunk) }
            val reply = withTimeoutOrNull(timing.replyTimeoutMs) { replies.receive() }
            if (reply != null) {
                log.log("< ${reply.toHex()}")
                return OmronPacket.parse(reply)
            }
            log.log("timeout, retry ${attempt + 1}")
        }
        throw OmronException.Timeout()
    }

    // ---- unlock characteristic (§4) ----

    /** Sync path: unlock with the stored key. */
    suspend fun unlock(key: ByteArray) {
        require(key.size == 16) { "key must be 16 bytes" }
        gattRetry("notify unlock") { transport.setUnlockNotifications(true) }
        log.log("unlock with key ${key.toHex().take(4)}…")
        val r = transport.writeUnlock(byteArrayOf(0x01) + key)
        if (!(r.size >= 2 && r[0] == 0x81.toByte() && r[1] == 0.toByte())) throw OmronException.WrongKey()
        runCatching { transport.setUnlockNotifications(false) }
    }

    /** Pairing path (§5.1 steps 2–6). The monitor must show -P-. */
    suspend fun programKey(key: ByteArray) {
        require(key.size == 16) { "key must be 16 bytes" }
        gattRetry("notify rx0") { transport.setRxNotifications(0..0, true) }
        gattRetry("bond") { transport.ensureBonded() }
        gattRetry("notify unlock") { transport.setUnlockNotifications(true) }
        var inKeyMode = false
        for (i in 0 until timing.keyModeAttempts) {
            val r = try {
                transport.writeUnlock(ByteArray(17).also { it[0] = 0x02 })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.log("key mode: ${e.message}"); null
            }
            if (r != null && r.size >= 2 && r[0] == 0x82.toByte() && r[1] == 0.toByte()) {
                inKeyMode = true; break
            }
            delay(timing.keyModeDelayMs)
        }
        if (!inKeyMode) throw OmronException.NotInPairingMode()
        log.log("program key ${key.toHex().take(4)}…")
        val r = transport.writeUnlock(byteArrayOf(0x00) + key)
        if (!(r.size >= 2 && r[0] == 0x80.toByte() && r[1] == 0.toByte())) {
            throw OmronException.BadReply("Monitor refused the new key")
        }
        runCatching { transport.setUnlockNotifications(false) }
        runCatching { transport.setRxNotifications(0..0, false) }
    }

    suspend fun enableAllRx() = gattRetry("notify rx") { transport.setRxNotifications(0..3, true) }

    // ---- transmission ----

    suspend fun start() {
        val r = command(OmronPacket.START)
        if (r.type != OmronPacket.REPLY_START) throw OmronException.BadReply("Bad start reply: $r")
    }

    /** Returns the status byte; 0 is OK. */
    suspend fun end(): Int {
        val r = command(OmronPacket.END)
        if (r.type != OmronPacket.REPLY_END) throw OmronException.BadReply("Bad end reply: $r")
        val status = r.payload.firstOrNull()?.toInt()?.and(0xFF) ?: 0
        if (status != 0) log.log("end status $status")
        return status
    }

    suspend fun readBlock(address: Int, count: Int): ByteArray {
        repeat(timing.commandAttempts) {
            val r = command(OmronPacket.read(address, count))
            if (r.type == OmronPacket.REPLY_READ && r.address == address) return r.payload
            log.log("unexpected read reply $r")
        }
        throw OmronException.BadReply("Bad read reply at 0x%04x".format(address))
    }

    suspend fun read(address: Int, length: Int, onBlock: () -> Unit = {}): ByteArray {
        val out = ByteArray(length)
        var at = 0
        while (at < length) {
            val n = minOf(profile.transferBlock, length - at)
            val block = readBlock(address + at, n)
            block.copyInto(out, at, 0, minOf(n, block.size))
            at += n
            onBlock()
        }
        return out
    }

    /** Writes one block. Refuses anything outside [DeviceProfile.writableSections]. */
    suspend fun write(address: Int, data: ByteArray) {
        if (profile.writableSections.none { it.address == address && it.length == data.size }) {
            throw OmronException.ForbiddenWrite(address, data.size)
        }
        val r = command(OmronPacket.write(address, data))
        if (r.type != OmronPacket.REPLY_WRITE || r.address != address) {
            throw OmronException.BadReply("Bad write reply at 0x%04x".format(address))
        }
    }

    /** Best-effort End transmission for cleanup paths. Never throws. */
    suspend fun endQuietly() {
        withContext(NonCancellable) {
            runCatching { end() }.onFailure { log.log("end (cleanup) failed: ${it.message}") }
        }
    }
}

/** Options for one sync. */
data class SyncOptions(
    /** Set the monitor's clock to this time, or null to leave it alone. */
    val setClockTo: LocalDateTime? = null,
    /** Reset the monitor's "new readings" counter so its indicator clears. */
    val resetUnreadCounter: Boolean = true,
)

data class SyncResult(
    /** Index 0 = User 1, index 1 = User 2. All non-empty slots, oldest-first is not guaranteed. */
    val users: List<List<OmronRecord>>,
    /** The monitor's clock before any time sync. */
    val monitorClock: LocalDateTime?,
    /** New-record counts reported by the monitor, per user. */
    val unread: List<Int>,
    val clockSet: Boolean,
    val endStatus: Int,
)

/** Sync progress, 0f..1f, with a short label. */
fun interface SyncProgress {
    fun onProgress(fraction: Float, stage: String)
}

/** The two high-level flows of PROTOCOL.md §5. */
object OmronFlows {

    /** §5.1 first-time pairing. */
    suspend fun pair(
        transport: BleTransport,
        key: ByteArray,
        profile: DeviceProfile = Hem7361t,
        log: OmronLog = OmronLog.None,
        timing: OmronTiming = OmronTiming(),
    ) = OmronSession.open(transport, profile, log, timing) {
        programKey(key)
        enableAllRx()
        start()
        end()
        Unit
    }

    /** §5.2 normal sync. Reads all slots for every user. Always tries End before returning or throwing. */
    suspend fun sync(
        transport: BleTransport,
        key: ByteArray,
        options: SyncOptions = SyncOptions(),
        profile: DeviceProfile = Hem7361t,
        log: OmronLog = OmronLog.None,
        timing: OmronTiming = OmronTiming(),
        progress: SyncProgress = SyncProgress { _, _ -> },
    ): SyncResult = OmronSession.open(transport, profile, log, timing) {
        progress.onProgress(0f, "Unlocking")
        unlock(key)
        enableAllRx()
        var ended = false
        try {
            start()
            val sectionLen = { r: IntRange -> r.last - r.first }
            val unreadBytes = read(profile.settingsRead + profile.unreadSection.first, sectionLen(profile.unreadSection))
            val unread = profile.userStarts.indices.map {
                if (profile is Hem7361t) Hem7361t.unreadInfo(unreadBytes, it).unread.coerceAtMost(profile.recordsPerUser) else 0
            }

            val blocksPerUser = profile.recordsPerUser * profile.recordSize / profile.transferBlock
            val total = (blocksPerUser * profile.userStarts.size).toFloat()
            var done = 0
            val users = profile.userStarts.mapIndexed { u, start ->
                progress.onProgress(done / total, "Reading User ${u + 1}")
                val bytes = read(start, profile.recordsPerUser * profile.recordSize) {
                    done++
                    progress.onProgress(done / total, "Reading User ${u + 1}")
                }
                (0 until profile.recordsPerUser).mapNotNull { i ->
                    profile.parse(bytes.copyOfRange(i * profile.recordSize, (i + 1) * profile.recordSize))
                }
            }

            val timeLen = sectionLen(profile.timeSection)
            val timeBytes = read(profile.settingsRead + profile.timeSection.first, timeLen)
            val monitorClock = Hem7361t.monitorClock(timeBytes)
            var clockSet = false
            options.setClockTo?.let { now ->
                progress.onProgress(1f, "Setting the clock")
                write(profile.settingsWrite + profile.timeSection.first, Hem7361t.timeSection(timeBytes, now))
                clockSet = true
            }
            if (options.resetUnreadCounter && unread.any { it > 0 }) {
                write(profile.settingsWrite + profile.unreadSection.first, Hem7361t.unreadReset(unreadBytes))
            }
            progress.onProgress(1f, "Finishing")
            val status = end()
            ended = true
            SyncResult(users, monitorClock, unread, clockSet, status)
        } finally {
            if (!ended) endQuietly()
        }
    }
}
