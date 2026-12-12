package dev.bpsync.omron

import java.time.LocalDateTime

/** A reading decoded from one 16-byte EEPROM record. */
data class OmronRecord(
    val time: LocalDateTime,
    val systolic: Int,
    val diastolic: Int,
    val pulse: Int,
    val irregularHeartbeat: Boolean,
    val bodyMovement: Boolean,
    val raw: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is OmronRecord && time == other.time && systolic == other.systolic &&
            diastolic == other.diastolic && pulse == other.pulse &&
            irregularHeartbeat == other.irregularHeartbeat && bodyMovement == other.bodyMovement &&
            raw.contentEquals(other.raw)

    override fun hashCode(): Int = time.hashCode() * 31 + raw.contentHashCode()
}

/** An EEPROM range this app may write to. Anything else is refused (CLAUDE.md hard rule 1). */
data class WritableSection(val address: Int, val length: Int)

/**
 * Per-model EEPROM layout. Only the HEM-7361T is implemented; omblepy has profiles
 * for other Omron models that can be ported behind this interface.
 */
interface DeviceProfile {
    val modelName: String
    val userStarts: List<Int>
    val recordsPerUser: Int
    val recordSize: Int
    val transferBlock: Int
    val settingsRead: Int
    val settingsWrite: Int
    /** Offsets into the settings area. */
    val unreadSection: IntRange
    val timeSection: IntRange

    val writableSections: List<WritableSection>
        get() = listOf(
            WritableSection(settingsWrite + unreadSection.first, unreadSection.last - unreadSection.first),
            WritableSection(settingsWrite + timeSection.first, timeSection.last - timeSection.first),
        )

    fun parse(record: ByteArray): OmronRecord?
}
