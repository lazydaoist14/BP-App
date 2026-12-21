package dev.bpsync.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * One medicine, e.g. "Amlodipine", "5 mg", "1-0-1". [timing] is normally a morning-afternoon-night
 * pattern like "1-0-1"; free text from older entries (e.g. "morning") is kept as typed.
 */
data class Medicine(val name: String, val dose: String = "", val timing: String = "") {
    /** "Amlodipine 5 mg 1-0-1", or "Amlodipine 5 mg (morning)" for free-text timing. */
    val label: String get() = (listOf(name, dose) + listOfNotNull(timing.takeIf { Dosing.isPattern(it) }))
        .filter { it.isNotBlank() }.joinToString(" ") +
        (if (timing.isNotBlank() && !Dosing.isPattern(timing)) " ($timing)" else "")
}

/** Morning-afternoon-night dosing, written the usual way: "1-0-1", "½-0-1". */
object Dosing {
    /** What one tap on a slot steps through. */
    val STEPS = listOf("0", "1", "½", "2")
    val SLOTS = listOf("Morning", "Afternoon", "Night")
    private val PATTERN = Regex("^\\s*([0-9½.]+)\\s*-\\s*([0-9½.]+)\\s*-\\s*([0-9½.]+)\\s*$")

    fun isPattern(t: String) = PATTERN.matches(t)

    /** The three slot amounts; free text is read as best it can be ("morning and night" → 1-0-1). */
    fun parse(t: String): List<String> {
        PATTERN.matchEntire(t)?.let { m -> return m.groupValues.drop(1) }
        val l = t.lowercase()
        val parts = listOf(
            if ("morning" in l || "breakfast" in l) "1" else "0",
            if ("afternoon" in l || "noon" in l || "lunch" in l) "1" else "0",
            if ("night" in l || "evening" in l || "dinner" in l || "bed" in l) "1" else "0",
        )
        return if (parts.all { it == "0" }) listOf("1", "0", "0") else parts
    }

    fun format(slots: List<String>) = slots.joinToString("-")

    /** The next amount after [v] for a tap. */
    fun next(v: String) = STEPS[(STEPS.indexOf(v).coerceAtLeast(0) + 1) % STEPS.size]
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
