package dev.bpsync.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant
import java.time.LocalDateTime

@Entity(
    tableName = "readings",
    indices = [
        Index(value = ["deviceId", "userSlot", "measuredAt"], unique = true),
        Index(value = ["profileId", "measuredAt"]),
    ],
)
data class ReadingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Monitor address for BLE readings, "manual" or "import" otherwise. */
    val deviceId: String,
    /** 1 or 2 on the monitor, 0 for manual entries. */
    val userSlot: Int,
    val profileId: Long,
    /** The monitor's local wall-clock time. */
    val measuredAt: LocalDateTime,
    /** The phone's zone when the reading was synced. */
    val zoneId: String,
    val systolic: Int,
    val diastolic: Int,
    val pulse: Int,
    val irregularHeartbeat: Boolean,
    val bodyMovement: Boolean,
    /** The 16 raw EEPROM bytes, kept so unknown flags can be decoded later. */
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val raw: ByteArray?,
    /** "ble" | "manual" | "import" */
    val source: String,
    val note: String? = null,
    /** Comma-separated, e.g. "after coffee,left arm". */
    val tags: String? = null,
    /** Hidden from averages and charts, kept in the history. */
    val excluded: Boolean = false,
    val syncedAt: Instant,
    /**
     * Deleted by the user. The row stays, hidden everywhere, so the next sync sees the reading
     * is already known and doesn't add it back while the monitor still holds it.
     */
    @ColumnInfo(defaultValue = "0") val deleted: Boolean = false,
) {
    val tagList: List<String> get() = tags?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()

    override fun equals(other: Any?): Boolean = other is ReadingEntity && id == other.id &&
        measuredAt == other.measuredAt && systolic == other.systolic && diastolic == other.diastolic &&
        pulse == other.pulse && note == other.note && tags == other.tags && excluded == other.excluded &&
        deleted == other.deleted && profileId == other.profileId

    override fun hashCode(): Int = (id * 31 + measuredAt.hashCode()).toInt()

    /** "left" or "right": the reading's own arm tag wins, else the person's [usual] arm. */
    fun arm(usual: String?): String? = when {
        ARM_LEFT in tagList -> "left"
        ARM_RIGHT in tagList -> "right"
        else -> usual
    }

    companion object {
        const val ARM_LEFT = "left arm"
        const val ARM_RIGHT = "right arm"
    }
}

@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** ARGB colour used for this person across the app. */
    val color: Int,
    /** Monitor user slot (1 or 2) whose readings belong to this person, or null. */
    val userSlot: Int?,
    val birthYear: Int? = null,
    /** Personal targets the user sets (e.g. agreed with their doctor). Shown as a line, never as advice. */
    val targetSys: Int? = null,
    val targetDia: Int? = null,
    /** "left" or "right": the arm this person usually measures on, used when a reading has no arm tag. */
    val usualArm: String? = null,
)
