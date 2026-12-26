package dev.bpsync.app.ui.screens

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.bpsync.app.data.MedicationChange
import dev.bpsync.app.data.MedicationHistory
import dev.bpsync.app.data.Medicine
import dev.bpsync.app.ui.components.BpCard
import dev.bpsync.app.ui.components.Eyebrow
import dev.bpsync.app.ui.components.PillButton
import dev.bpsync.app.ui.components.TagChip
import dev.bpsync.app.ui.theme.Bp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Under the person's name in the Log: what they take now. Tap to log or change it. */
@Composable
fun MedicationCard(name: String?, history: MedicationHistory, onClick: () -> Unit, modifier: Modifier = Modifier, today: LocalDate = LocalDate.now()) {
    val c = Bp.colors
    val cur = history.on(today)
    BpCard(modifier.fillMaxWidth(), onClick = onClick, padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp), radius = 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Medication, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Eyebrow(listOfNotNull(name, "Medication").joinToString(" · "))
                Text(
                    cur?.summary ?: "Tap to log medicines",
                    style = MaterialTheme.typography.bodyMedium, fontWeight = if (cur != null) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (cur != null) MaterialTheme.colorScheme.onSurface else c.muted,
                )
                cur?.let {
                    val changes = history.changes.size - 1
                    Text(
                        "since ${it.startedOn.format(MedicationHistory.DAY)}" + if (changes > 0) " · $changes earlier ${if (changes == 1) "entry" else "entries"}" else "",
                        style = MaterialTheme.typography.labelSmall, color = c.muted,
                    )
                }
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = c.muted)
        }
    }
}

/** A line in the Log where the medication changed: "From 21 Dec 2026: B 10 mg · was A 5 mg". */
@Composable
fun MedicationMarker(change: MedicationChange, was: MedicationChange?, modifier: Modifier = Modifier) {
    val c = Bp.colors
    Row(
        modifier.fillMaxWidth().padding(vertical = 6.dp)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Medication, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text("Medication from ${change.startedOn.format(MedicationHistory.DAY)}", style = MaterialTheme.typography.labelMedium, color = c.muted)
            Text(change.summary, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            was?.let { Text("was ${it.summary}", style = MaterialTheme.typography.labelSmall, color = c.muted) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedicationSheet(
    name: String?,
    history: MedicationHistory,
    onSave: (List<Medicine>, LocalDate) -> Unit,
    onDelete: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface) {
        MedicationEditor(name, history, onSave, onDelete)
    }
}

/**
 * Today's medicines, pre-filled from the current entry so a change is just an edit. Saving with a
 * new date logs a change and keeps the old entry in the history; saving with the same date corrects it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MedicationEditor(
    name: String?,
    history: MedicationHistory,
    onSave: (List<Medicine>, LocalDate) -> Unit,
    onDelete: (Long) -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
) {
    val c = Bp.colors
    val cur = history.on(today)
    val rows = remember(cur?.id) {
        mutableStateListOf<Medicine>().apply { addAll(cur?.list?.ifEmpty { null } ?: listOf(Medicine("", timing = "1-0-0"))) }
    }
    var date by remember(cur?.id) { mutableStateOf(today) }
    var pickDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Long?>(null) }

    val meds = rows.filter { it.name.isNotBlank() }.map { Medicine(it.name.trim(), it.dose.trim(), dev.bpsync.app.data.Dosing.format(dev.bpsync.app.data.Dosing.parse(it.timing))) }
    // Same list as now: nothing to log, whatever the date.
    val unchanged = cur != null && meds == cur.list.map { it.copy(timing = dev.bpsync.app.data.Dosing.format(dev.bpsync.app.data.Dosing.parse(it.timing))) }
    val replacing = history.changes.any { it.startedOn == date }

    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(listOfNotNull("Medication", name?.let { "for $it" }).joinToString(" "), style = MaterialTheme.typography.titleLarge)
        Text(
            if (cur == null) "Add what's being taken now. When it changes, edit it here and pick the day it changed. The old list is kept."
            else "Edit the list and pick the day it changed. The previous list is kept in the history.",
            style = MaterialTheme.typography.bodySmall, color = c.muted,
        )

        rows.forEachIndexed { i, m ->
            BpCard(Modifier.fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 10.dp), radius = 16.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(m.name, { rows[i] = m.copy(name = it) }, label = { Text("Medicine") }, singleLine = true, modifier = Modifier.weight(1f))
                    IconButton(onClick = { rows.removeAt(i); if (rows.isEmpty() && cur == null) rows.add(Medicine("", timing = "1-0-0")) }) {
                        Icon(Icons.Rounded.Close, "Remove medicine", tint = c.muted)
                    }
                }
                val dose: @Composable (Modifier) -> Unit = { mod ->
                    OutlinedTextField(m.dose, { rows[i] = m.copy(dose = it) }, label = { Text("Dose") }, placeholder = { Text("5 mg") }, singleLine = true, modifier = mod)
                }
                val slots: @Composable () -> Unit = { DosingSlots(m.timing) { rows[i] = m.copy(timing = it) } }
                BoxWithConstraints(Modifier.padding(end = 8.dp, top = 4.dp)) {
                    // Beside the three slots (174 dp) the dose needs room for "12.5 mg" at the phone's text size.
                    if (maxWidth - 182.dp >= 100.dp * LocalDensity.current.fontScale) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { dose(Modifier.weight(1f)); slots() }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { dose(Modifier.fillMaxWidth()); slots() }
                    }
                }
            }
        }
        TextButton(onClick = { rows.add(Medicine("", timing = "1-0-0")) }) {
            Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("Add medicine")
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (cur == null) "Taking since" else "Changed on", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TagChip(Fmt.dayLabel(date, today), selected = true, color = MaterialTheme.colorScheme.secondary, onClick = { pickDate = true })
        }
        if (cur != null && meds.isEmpty()) {
            Text("Saving an empty list records \"No medication\" from this day.", style = MaterialTheme.typography.labelSmall, color = c.muted)
        }
        PillButton(
            when {
                replacing -> "Save"
                cur == null -> "Save medication"
                else -> "Save change"
            },
            onClick = { onSave(meds, date) },
            enabled = !unchanged && (meds.isNotEmpty() || cur != null),
            modifier = Modifier.fillMaxWidth(),
        )

        if (history.changes.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Eyebrow("History")
            val newestFirst = history.changes.reversed()
            newestFirst.forEachIndexed { i, ch ->
                val until = newestFirst.getOrNull(i - 1)?.startedOn?.minusDays(1)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                        Text(
                            ch.startedOn.format(MedicationHistory.DAY) + " – " + (until?.format(MedicationHistory.DAY) ?: "now"),
                            style = MaterialTheme.typography.labelMedium, color = c.muted,
                        )
                        Text(ch.summary, style = MaterialTheme.typography.bodyMedium)
                    }
                    TextButton(onClick = { if (confirmDelete == ch.id) { onDelete(ch.id); confirmDelete = null } else confirmDelete = ch.id }) {
                        Text(if (confirmDelete == ch.id) "Tap again" else "Delete", color = c.danger)
                    }
                }
            }
            Text("Delete only fixes mistakes. To record a change, edit the list above.", style = MaterialTheme.typography.labelSmall, color = c.muted)
        }
    }

    if (pickDate) {
        val st = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    st.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickDate = false
                }) { Text("OK") }
            },
        ) { DatePicker(st) }
    }
}

/**
 * Morning, afternoon and night amounts as three tap targets; each tap steps 0 → 1 → ½ → 2.
 * Shown together as "1-0-1", the way prescriptions write it.
 */
@Composable
fun DosingSlots(timing: String, onChange: (String) -> Unit) {
    val c = Bp.colors
    val slots = dev.bpsync.app.data.Dosing.parse(timing)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        slots.forEachIndexed { k, v ->
            val on = v != "0"
            val shape = RoundedCornerShape(12.dp)
            Column(
                Modifier.width(54.dp)
                    .border(1.dp, if (on) MaterialTheme.colorScheme.primary else c.borderStrong, shape)
                    .background(if (on) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else androidx.compose.ui.graphics.Color.Transparent, shape)
                    .clickable(onClickLabel = "Change ${dev.bpsync.app.data.Dosing.SLOTS[k].lowercase()} dose") {
                        onChange(dev.bpsync.app.data.Dosing.format(slots.toMutableList().also { it[k] = dev.bpsync.app.data.Dosing.next(v) }))
                    }
                    .padding(vertical = 6.dp)
                    .semantics { contentDescription = "${dev.bpsync.app.data.Dosing.SLOTS[k]} $v" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(v, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = if (on) MaterialTheme.colorScheme.primary else c.muted)
                Text(listOf("Morn", "Noon", "Night")[k], style = MaterialTheme.typography.labelSmall, color = c.muted, maxLines = 1)
            }
        }
    }
}
