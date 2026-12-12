package dev.bpsync.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bpsync.app.data.ReadingEntity
import dev.bpsync.app.data.ReadingRepository
import dev.bpsync.app.data.Settings
import dev.bpsync.app.data.SettingsRepository
import dev.bpsync.app.ui.components.BpCard
import dev.bpsync.app.ui.components.Dot
import dev.bpsync.app.ui.components.Eyebrow
import dev.bpsync.app.ui.components.FlagChip
import dev.bpsync.app.ui.components.PillButton
import dev.bpsync.app.ui.components.SlidingPills
import dev.bpsync.app.ui.components.TagChip
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.motion.pressScale
import dev.bpsync.app.ui.motion.revealIn
import dev.bpsync.app.ui.motion.shake
import dev.bpsync.app.ui.theme.Bp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import javax.inject.Inject

enum class HistoryFilter(val label: String) { ALL("All"), MORNING("Morning"), EVENING("Evening"), FLAGGED("Flagged"), NOTES("Notes") }

data class HistoryUi(
    val days: List<Pair<LocalDate, List<ReadingEntity>>> = emptyList(),
    val filter: HistoryFilter = HistoryFilter.ALL,
    val settings: Settings = Settings(),
    val activeProfileId: Long? = null,
    val count: Int = 0,
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val active: ActiveProfile,
    private val repo: ReadingRepository,
    settingsRepo: SettingsRepository,
) : ViewModel() {
    private val filter = MutableStateFlow(HistoryFilter.ALL)

    val ui: StateFlow<HistoryUi> = combine(active.readings, active.active, filter, settingsRepo.settings) { rs, p, f, s ->
        val filtered = rs.filter {
            when (f) {
                HistoryFilter.ALL -> true
                HistoryFilter.MORNING -> it.measuredAt.hour in s.morningStart until s.morningEnd
                HistoryFilter.EVENING -> it.measuredAt.hour in s.eveningStart until s.eveningEnd
                HistoryFilter.FLAGGED -> it.irregularHeartbeat || it.bodyMovement
                HistoryFilter.NOTES -> !it.note.isNullOrBlank() || !it.tags.isNullOrBlank()
            }
        }
        HistoryUi(filtered.groupBy { it.measuredAt.toLocalDate() }.toList(), f, s, p?.id, filtered.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUi())

    fun setFilter(f: HistoryFilter) { filter.value = f }
    fun save(r: ReadingEntity) = viewModelScope.launch { repo.update(r) }
    fun delete(r: ReadingEntity) = viewModelScope.launch { repo.delete(r) }
    fun addManual(time: LocalDateTime, sys: Int, dia: Int, pulse: Int, note: String?) = viewModelScope.launch {
        ui.value.activeProfileId?.let { repo.addManual(it, time, sys, dia, pulse, note) }
    }
}

val SUGGESTED_TAGS = listOf("after coffee", "after exercise", "stressed", "relaxed", "left arm", "right arm", "missed meds", "after meds", "poor sleep", "travel")

@Composable
fun HistoryScreen(contentPadding: PaddingValues, vm: HistoryViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    HistoryContent(ui, contentPadding, vm::setFilter, vm::save, vm::delete, vm::addManual)
}

@Composable
fun HistoryContent(
    ui: HistoryUi,
    contentPadding: PaddingValues,
    onFilter: (HistoryFilter) -> Unit,
    onSave: (ReadingEntity) -> Unit,
    onDelete: (ReadingEntity) -> Unit,
    onAdd: (LocalDateTime, Int, Int, Int, String?) -> Unit,
) {
    var open by remember { mutableStateOf<ReadingEntity?>(null) }
    var adding by remember { mutableStateOf(false) }
    val c = Bp.colors

    val order = remember(ui.days) { ui.days.flatMap { it.second }.withIndex().associate { it.value.id to it.index } }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 96.dp),
        ) {
            item(key = "head") {
                Column(Modifier.statusBarsPadding().padding(top = 16.dp, bottom = 12.dp)) {
                    Text("History", style = MaterialTheme.typography.headlineMedium)
                    Text("${ui.count} readings", style = MaterialTheme.typography.bodyMedium, color = c.muted)
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        SlidingPills(HistoryFilter.entries, ui.filter, onFilter, { it.label })
                    }
                }
            }
            if (ui.days.isEmpty()) {
                item(key = "empty") {
                    Text(
                        if (ui.filter == HistoryFilter.ALL) "Nothing here yet. Sync your monitor, or add a reading with +." else "No readings match this filter.",
                        color = c.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 40.dp),
                    )
                }
            }
            ui.days.forEach { (day, list) ->
                stickyHeader(key = "d-$day") {
                    Row(
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(Fmt.dayLabel(day), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        val incl = list.filter { !it.excluded }
                        if (incl.size > 1) {
                            Text(
                                "avg ${incl.map { it.systolic }.average().toInt()}/${incl.map { it.diastolic }.average().toInt()}",
                                style = MaterialTheme.typography.labelMedium, color = c.muted,
                            )
                        }
                    }
                }
                items(list, key = { it.id }) { r ->
                    val i = order[r.id] ?: 0
                    ReadingRow(r, ui.settings, Modifier.animateItem().revealIn(i, duration = 500, stagger = 30)) { open = r }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        // Add button
        val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp)
                .pressScale(interaction, Motion.PressSmall)
                .size(58.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.primary)
                .clickable(interaction, null) { adding = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Add, "Add reading", tint = MaterialTheme.colorScheme.onPrimary) }
    }

    open?.let { r -> ReadingSheet(r, ui.settings, onDismiss = { open = null }, onSave = { onSave(it); open = null }, onDelete = { onDelete(it); open = null }) }
    if (adding) AddReadingSheet(onDismiss = { adding = false }) { t, s, d, p, n -> onAdd(t, s, d, p, n); adding = false }
}

@Composable
private fun ReadingRow(r: ReadingEntity, s: Settings, modifier: Modifier, onClick: () -> Unit) {
    val c = Bp.colors
    val band = s.guideline.bands.getOrNull(s.guideline.classify(r.systolic, r.diastolic))
    BpCard(modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp), radius = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(56.dp)) {
                Text(r.measuredAt.format(Fmt.time), style = MaterialTheme.typography.titleSmall)
                Text(
                    when (r.measuredAt.hour) { in s.morningStart until s.morningEnd -> "morning"; in s.eveningStart until s.eveningEnd -> "evening"; else -> "day" },
                    style = MaterialTheme.typography.labelSmall, color = c.muted,
                )
            }
            if (band != null) { Dot(Color(band.color), 10.dp); Spacer(Modifier.width(10.dp)) }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                Text("${r.systolic}/${r.diastolic}", style = MaterialTheme.typography.headlineSmall, color = if (r.excluded) c.muted else MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.width(6.dp))
                Text("${r.pulse} bpm", style = MaterialTheme.typography.bodySmall, color = c.muted, modifier = Modifier.padding(bottom = 3.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (r.irregularHeartbeat) Dot(c.warning, 8.dp)
                if (r.bodyMovement) Dot(c.muted, 8.dp)
                if (!r.note.isNullOrBlank() || !r.tags.isNullOrBlank()) Icon(Icons.Rounded.EditNote, null, tint = c.muted, modifier = Modifier.size(18.dp))
                if (r.excluded) Icon(Icons.Rounded.VisibilityOff, null, tint = c.muted, modifier = Modifier.size(16.dp))
            }
        }
        val extra = listOfNotNull(r.note?.takeIf { it.isNotBlank() }, r.tagList.takeIf { it.isNotEmpty() }?.joinToString(" · "))
        if (extra.isNotEmpty()) {
            Text(extra.joinToString(" — "), style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 56.dp, top = 4.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadingSheet(r: ReadingEntity, s: Settings, onDismiss: () -> Unit, onSave: (ReadingEntity) -> Unit, onDelete: (ReadingEntity) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var note by remember { mutableStateOf(r.note ?: "") }
    var tags by remember { mutableStateOf(r.tagList.toSet()) }
    var excluded by remember { mutableStateOf(r.excluded) }
    var confirmDelete by remember { mutableStateOf(false) }
    val c = Bp.colors
    val band = s.guideline.bands.getOrNull(s.guideline.classify(r.systolic, r.diastolic))

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
            Eyebrow(r.measuredAt.format(Fmt.dateTime))
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.revealIn(0)) {
                Text("${r.systolic}", style = MaterialTheme.typography.displayMedium, color = c.sys)
                Text("/", style = MaterialTheme.typography.displayMedium, color = c.muted)
                Text("${r.diastolic}", style = MaterialTheme.typography.displayMedium, color = c.dia)
                Spacer(Modifier.width(8.dp))
                Text("mmHg · ${r.pulse} bpm", style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.padding(bottom = 10.dp))
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.revealIn(1)) {
                if (band != null) FlagChip(band.name, Color(band.color))
                if (r.irregularHeartbeat) FlagChip("Irregular heartbeat", c.warning)
                if (r.bodyMovement) FlagChip("Body movement", c.muted)
                FlagChip(
                    when (r.source) { "ble" -> "From monitor · User ${r.userSlot}"; "manual" -> "Entered by hand"; else -> "Imported" },
                    MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().revealIn(2), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniStat("Pulse pressure", "${r.systolic - r.diastolic}", Modifier.weight(1f))
                MiniStat("Mean arterial", "${(r.systolic + 2 * r.diastolic) / 3}", Modifier.weight(1f))
            }
            Spacer(Modifier.height(18.dp))
            OutlinedTextField(
                note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth().revealIn(3),
                shape = RoundedCornerShape(16.dp), minLines = 2,
            )
            Spacer(Modifier.height(14.dp))
            Eyebrow("Tags")
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.revealIn(4)) {
                (SUGGESTED_TAGS + tags.filter { it !in SUGGESTED_TAGS }).forEach { t ->
                    TagChip(t, selected = t in tags, color = MaterialTheme.colorScheme.secondary) {
                        tags = if (t in tags) tags - t else tags + t
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Leave out of averages", style = MaterialTheme.typography.bodyLarge)
                    Text("For readings you know were off (cuff slipped, just climbed stairs)", style = MaterialTheme.typography.bodySmall, color = c.muted)
                }
                Switch(excluded, { excluded = it })
            }
            if (r.raw != null) {
                Spacer(Modifier.height(10.dp))
                Text("Raw record ${r.raw.joinToString("") { "%02x".format(it) }}", style = MaterialTheme.typography.labelSmall, color = c.muted.copy(alpha = 0.7f))
            }
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (r.source != "ble") {
                    TextButton(onClick = { if (confirmDelete) onDelete(r) else confirmDelete = true }, modifier = Modifier.shake(if (confirmDelete) true else null)) {
                        Icon(Icons.Rounded.DeleteOutline, null, tint = c.danger)
                        Spacer(Modifier.width(6.dp))
                        Text(if (confirmDelete) "Tap again to delete" else "Delete", color = c.danger)
                    }
                }
                Spacer(Modifier.weight(1f))
                PillButton("Save", onClick = {
                    onSave(r.copy(note = note.trim().ifEmpty { null }, tags = tags.joinToString(",").ifEmpty { null }, excluded = excluded))
                })
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Bp.colors.card).padding(14.dp)) {
        Eyebrow(label)
        Text(value, style = MaterialTheme.typography.titleLarge)
        Text("mmHg", style = MaterialTheme.typography.bodySmall, color = Bp.colors.muted)
    }
}

@Composable
private fun AddReadingSheet(onDismiss: () -> Unit, onAdd: (LocalDateTime, Int, Int, Int, String?) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var sys by remember { mutableStateOf("") }
    var dia by remember { mutableStateOf("") }
    var pulse by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var time by remember { mutableStateOf(LocalTime.now().withSecond(0).withNano(0)) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorKey by remember { mutableStateOf(0) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
            Text("Add a reading", style = MaterialTheme.typography.headlineSmall)
            Text("For a reading from another device or a clinic.", style = MaterialTheme.typography.bodyMedium, color = Bp.colors.muted)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.shake(if (error != null) errorKey else null)) {
                listOf(Triple("SYS", sys) { v: String -> sys = v }, Triple("DIA", dia) { v: String -> dia = v }, Triple("Pulse", pulse) { v: String -> pulse = v })
                    .forEach { (label, value, set) ->
                        OutlinedTextField(
                            value, { set(it.filter(Char::isDigit).take(3)); error = null }, label = { Text(label) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f), singleLine = true, shape = RoundedCornerShape(16.dp),
                            textStyle = MaterialTheme.typography.titleLarge,
                        )
                    }
            }
            AnimatedVisibility(error != null, enter = fadeIn(tween(Motion.QUICK)) + scaleIn(initialScale = 0.96f), exit = fadeOut(tween(Motion.MICRO)) + scaleOut(targetScale = 0.96f)) {
                Text(error ?: "", color = Bp.colors.danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TagChip(date.format(Fmt.shortDay), onClick = { pickDate = true })
                TagChip(time.format(Fmt.time), onClick = { pickTime = true })
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
            Spacer(Modifier.height(20.dp))
            PillButton("Add reading", modifier = Modifier.fillMaxWidth(), onClick = {
                val s = sys.toIntOrNull(); val d = dia.toIntOrNull(); val p = pulse.toIntOrNull() ?: 0
                error = when {
                    s == null || d == null -> "Enter systolic and diastolic."
                    s !in 60..260 || d !in 30..200 -> "Those values look out of range."
                    d >= s -> "Diastolic should be lower than systolic."
                    else -> null
                }
                if (error != null) errorKey++ else onAdd(LocalDateTime.of(date, time), s!!, d!!, p, note)
            })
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
    if (pickTime) {
        val st = rememberTimePickerState(time.hour, time.minute, is24Hour = true)
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = { TextButton(onClick = { time = LocalTime.of(st.hour, st.minute); pickTime = false }) { Text("OK") } },
            text = { TimePicker(st) },
        )
    }
}
