package dev.bpsync.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** One medicine as the user typed it, e.g. "Amlodipine", "5 mg", "morning". */
data class Medicine(val name: String, val dose: String = "", val timing: String = "") {
    /** "Amlodipine 5 mg (morning)" */
    val label: String get() = listOf(name, dose).filter { it.isNotBlank() }.joinToString(" ") +
        (if (timing.isNotBlank()) " ($timing)" else "")
}

/**
 * A person's medicines from [startedOn] until the next change. Logging a change adds a new row,
 * so the history is kept. An empty list means "no medication" from that day.
 */
@Entity(tableName = "medication_changes", indices = [Index(value = ["profileId", "startedOn"], unique = true)])
data class MedicationChange(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long,
    val startedOn: LocalDate,
    /** One medicine per line: name, dose and timing separated by tabs. */
    val medicines: String,
    val note: String? = null,
) {
    val list: List<Medicine>
        get() = medicines.lines().filter { it.isNotBlank() }.map {
            val p = it.split('\t')
            Medicine(p[0].trim(), p.getOrElse(1) { "" }.trim(), p.getOrElse(2) { "" }.trim())
        }

    /** "Amlodipine 5 mg (morning), Telmisartan 40 mg" or "No medication". */
    val summary: String get() = list.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.label } ?: "No medication"

    companion object {
        fun encode(meds: List<Medicine>) = meds.filter { it.name.isNotBlank() }
            .joinToString("\n") { m -> listOf(m.name, m.dose, m.timing).joinToString("\t") { it.replace('\t', ' ').replace('\n', ' ').trim() } }
    }
}

/** A person's medication history, oldest first. */
class MedicationHistory(changes: List<MedicationChange>) {
    val changes: List<MedicationChange> = changes.sortedBy { it.startedOn }

    /** What was being taken on [date], or null if nothing was logged by then. */
    fun on(date: LocalDate): MedicationChange? = changes.lastOrNull { !it.startedOn.isAfter(date) }

    /** The change before [c], to show "was …". */
    fun before(c: MedicationChange): MedicationChange? = changes.lastOrNull { it.startedOn.isBefore(c.startedOn) }

    /**
     * Changes that start inside [from]..[to], each paired with the medication before it only when
     * the range covers days that one was taken (so "was …" never refers to dates outside the view).
     */
    fun changesIn(from: LocalDate, to: LocalDate): List<Pair<MedicationChange, MedicationChange?>> =
        between(from, to).map { c -> c to before(c)?.takeIf { from.isBefore(c.startedOn) } }

    /** Changes that start inside [from]..[to]. */
    fun between(from: LocalDate, to: LocalDate) = changes.filter { !it.startedOn.isBefore(from) && !it.startedOn.isAfter(to) }

    companion object {
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")
    }
}
