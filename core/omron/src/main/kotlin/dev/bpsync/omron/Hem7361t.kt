package dev.bpsync.omron

import java.time.LocalDateTime

/** Omron HEM-7361T (M7 Intelli IT / M500 Intelli IT). EEPROM map from PROTOCOL.md §6. */
object Hem7361t : DeviceProfile {
    override val modelName = "HEM-7361T"
    override val userStarts = listOf(0x0098, 0x06D8)
    override val recordsPerUser = 100
    override val recordSize = 0x10
    override val transferBlock = 0x10
    override val settingsRead = 0x0010
    override val settingsWrite = 0x0054
    /** Ranges are [first, last) offsets, as in omblepy: 16 bytes each. */
    override val unreadSection = 0x00..0x10
    override val timeSection = 0x2C..0x3C

    /** PROTOCOL.md §8, plain byte operations (verified against omblepy's bit-field definition). */
    override fun parse(record: ByteArray): OmronRecord? {
        if (record.size != 16) return null
        if (record.all { it == 0xFF.toByte() }) return null
        val b = IntArray(16) { record[it].toInt() and 0xFF }
        val month = (b[5] shr 2) and 0x0F
        val day = ((b[5] and 0x03) shl 3) or (b[4] shr 5)
        val hour = b[4] and 0x1F
        val minute = ((b[7] and 0x0F) shl 2) or (b[6] shr 6)
        val second = minOf(b[6] and 0x3F, 59)
        if (month !in 1..12 || day !in 1..31 || hour > 23 || minute > 59) return null
        val time = runCatching {
            LocalDateTime.of((b[3] and 0x3F) + 2000, month, day, hour, minute, second)
        }.getOrNull() ?: return null
        return OmronRecord(
            time = time,
            systolic = b[0] + 25,
            diastolic = b[1],
            pulse = b[2],
            irregularHeartbeat = (b[5] shr 6) and 1 == 1,
            bodyMovement = b[5] shr 7 == 1,
            raw = record.copyOf(),
        )
    }

    /** Builds the 16-byte time-sync section (§7.2) from the bytes read back and the phone's clock. */
    fun timeSection(current: ByteArray, now: LocalDateTime): ByteArray {
        require(current.size == 16) { "time section is 16 bytes" }
        val out = current.copyOf()
        out[8] = (now.year - 2000).toByte()
        out[9] = now.monthValue.toByte()
        out[10] = now.dayOfMonth.toByte()
        out[11] = now.hour.toByte()
        out[12] = now.minute.toByte()
        out[13] = now.second.toByte()
        var sum = 0
        for (i in 0..13) sum += out[i].toInt() and 0xFF
        out[14] = (sum and 0xFF).toByte()
        out[15] = 0
        return out
    }

    /** The monitor's clock as stored in bytes 8..13 of the time section, or null if invalid. */
    fun monitorClock(section: ByteArray): LocalDateTime? {
        if (section.size < 14) return null
        val v = IntArray(6) { section[8 + it].toInt() and 0xFF }
        return runCatching { LocalDateTime.of(2000 + v[0], v[1], v[2], v[3], v[4], v[5]) }.getOrNull()
    }

    /** Unread counter per user, from the 16-byte section at settings offset 0 (§7.1). */
    fun unreadInfo(section: ByteArray, user: Int): UnreadInfo {
        val last = section[2 * user].toInt() and 0xFF
        val unread = section[2 * user + 4].toInt() and 0xFF
        return UnreadInfo(last, unread)
    }

    /** Bytes 4..7 = 00 80 00 80 ("no new records" for both users). Everything else unchanged. */
    fun unreadReset(section: ByteArray): ByteArray {
        require(section.size == 16) { "unread section is 16 bytes" }
        return section.copyOf().also {
            it[4] = 0x00; it[5] = 0x80.toByte(); it[6] = 0x00; it[7] = 0x80.toByte()
        }
    }

    /**
     * Where the unread records sit in the ring buffer, as (byte address, byte length) ranges (§7.1).
     * Used only for the "anything new?" hint; a sync still reads all 200 slots.
     */
    fun unreadRanges(user: Int, info: UnreadInfo): List<Pair<Int, Int>> {
        val start = userStarts[user]
        val rec = recordSize
        val (last, unread) = info
        if (unread == 0 || unread > recordsPerUser) return emptyList()
        return if (last >= unread) {
            listOf(start + rec * (last - unread) to rec * unread)
        } else {
            listOfNotNull(
                (start to rec * last).takeIf { last > 0 },
                start + rec * (recordsPerUser + last - unread) to rec * (unread - last),
            )
        }
    }

    data class UnreadInfo(val lastWrittenSlot: Int, val unread: Int)
}
