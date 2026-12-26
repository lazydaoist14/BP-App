package dev.bpsync.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import dev.bpsync.app.ui.components.MonthCalendar
import dev.bpsync.app.ui.components.Toaster
import dev.bpsync.app.ui.components.WheelPicker
import java.time.YearMonth
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.LaunchedEffect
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
import dev.bpsync.app.ui.components.ArmPill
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
    /** Newest reading of the active person regardless of filter; seeds the add sheet. */
    val latest: ReadingEntity? = null,
    /** The active person's usual arm, shown on readings without an arm tag. */
    val usualArm: String? = null,
    val profileName: String? = null,
    val medication: List<dev.bpsync.app.data.MedicationChange> = emptyList(),
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val active: ActiveProfile,
    private val repo: ReadingRepository,
    settingsRepo: SettingsRepository,
    private val toaster: Toaster,
) : ViewModel() {
    private val filter = MutableStateFlow(HistoryFilter.ALL)

    val ui: StateFlow<HistoryUi> = combine(active.readings, active.active, filter, settingsRepo.settings, active.medication) { rs, p, f, s, meds ->
        val filtered = rs.filter {
            when (f) {
                HistoryFilter.ALL -> true
                HistoryFilter.MORNING -> it.measuredAt.hour in s.morningStart until s.morningEnd
                HistoryFilter.EVENING -> it.measuredAt.hour in s.eveningStart until s.eveningEnd
                HistoryFilter.FLAGGED -> it.irregularHeartbeat || it.bodyMovement
                HistoryFilter.NOTES -> !it.note.isNullOrBlank() || !it.tags.isNullOrBlank()
            }
        }
        HistoryUi(filtered.groupBy { it.measuredAt.toLocalDate() }.toList(), f, s, p?.id, filtered.size, rs.firstOrNull(), p?.usualArm, p?.name, meds)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUi())

    fun setFilter(f: HistoryFilter) { filter.value = f }

    fun logMedication(meds: List<dev.bpsync.app.data.Medicine>, from: LocalDate) = viewModelScope.launch {
        val id = ui.value.activeProfileId ?: return@launch
        val replacing = ui.value.medication.any { it.startedOn == from }
        repo.logMedication(dev.bpsync.app.data.MedicationChange(profileId = id, startedOn = from, medicines = dev.bpsync.app.data.MedicationChange.encode(meds)))
        toaster.success(if (replacing || ui.value.medication.isEmpty()) "Medication saved" else "Medication change saved")
    }

    fun deleteMedication(id: Long) = viewModelScope.launch { repo.deleteMedication(id); toaster.show("Entry deleted") }
    fun save(r: ReadingEntity) = viewModelScope.launch { repo.update(r); toaster.success("Saved") }

    fun delete(r: ReadingEntity) = viewModelScope.launch {
        repo.delete(r)
        toaster.show("Reading ${r.systolic}/${r.diastolic} deleted", action = "Undo") {
            viewModelScope.launch { repo.restore(r) }
        }
    }

    /** Keeps the reading in the log but out of averages, charts and the report. */
    fun toggleExcluded(r: ReadingEntity) = viewModelScope.launch {
        repo.update(r.copy(excluded = !r.excluded))
        toaster.show(if (r.excluded) "Back in averages" else "Left out of averages", action = "Undo") {
            viewModelScope.launch { repo.update(r) }
        }
    }

    fun addManual(time: LocalDateTime, sys: Int, dia: Int, pulse: Int, note: String?) = viewModelScope.launch {
        val id = ui.value.activeProfileId ?: return@launch
        if (repo.addManual(id, time, sys, dia, pulse, note)) toaster.success("Added $sys/$dia")
        else toaster.error("There's already a reading at that minute")
    }
}

/**
 * Symbols the HEM-7361T shows whose bits in the record are not decoded yet (PROTOCOL.md §9).
 * Tagging readings with them, then exporting the CSV (it carries the raw bytes), is how the bits
 * get found.
 */
val MONITOR_SYMBOL_TAGS = listOf("monitor showed AFib", "monitor showed cuff OK", "monitor showed cuff loose")

/** [r] with the sheet's edits applied, or null when nothing changed. */
fun editedReading(r: ReadingEntity, note: String, tags: Set<String>, excluded: Boolean): ReadingEntity? {
    val e = r.copy(note = note.trim().ifEmpty { null }, tags = tags.joinToString(",").ifEmpty { null }, excluded = excluded)
    val same = e.note == r.note && e.tagList.toSet() == r.tagList.toSet() && e.excluded == r.excluded
    return if (same) null else e
}

/** Toggles [t]; left and right arm exclude each other. */
fun Set<String>.toggleTag(t: String): Set<String> = when {
    t in this -> this - t
    t == ReadingEntity.ARM_LEFT -> this - ReadingEntity.ARM_RIGHT + t
    t == ReadingEntity.ARM_RIGHT -> this - ReadingEntity.ARM_LEFT + t
    else -> this + t
}

val SUGGESTED_TAGS = listOf("after coffee", "after exercise", "stressed", "relaxed", "left arm", "right arm", "missed meds", "after meds", "poor sleep", "travel")

@Composable
fun HistoryScreen(contentPadding: PaddingValues, vm: HistoryViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    HistoryContent(
        ui, contentPadding, vm::setFilter, vm::save, vm::delete, vm::toggleExcluded, vm::addManual,
        onLogMedication = { m, d -> vm.logMedication(m, d) }, onDeleteMedication = { vm.deleteMedication(it) },
    )
}

enum class HistoryMode(val label: String) { LIST("List"), MONTH("Month") }

@Composable
fun HistoryContent(
    ui: HistoryUi,
    contentPadding: PaddingValues,
    onFilter: (HistoryFilter) -> Unit,
    onSave: (ReadingEntity) -> Unit,
    onDelete: (ReadingEntity) -> Unit,
    onToggleExcluded: (ReadingEntity) -> Unit,
    onAdd: (LocalDateTime, Int, Int, Int, String?) -> Unit,
    initialMode: HistoryMode = HistoryMode.LIST,
    onLogMedication: (List<dev.bpsync.app.data.Medicine>, LocalDate) -> Unit = { _, _ -> },
    onDeleteMedication: (Long) -> Unit = {},
) {
    var open by remember { mutableStateOf<ReadingEntity?>(null) }
    var editMeds by remember { mutableStateOf(false) }
    val meds = remember(ui.medication) { dev.bpsync.app.data.MedicationHistory(ui.medication) }
    var adding by remember { mutableStateOf(false) }
    var mode by rememberSaveable { mutableStateOf(initialMode) }
    var month by rememberSaveable { mutableStateOf(YearMonth.now()) }
    var selectedDay by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val c = Bp.colors

    val byDay = remember(ui.days) { ui.days.toMap() }
    val order = remember(ui.days) { ui.days.flatMap { it.second }.withIndex().associate { it.value.id to it.index } }
    // In month view, default to the newest day with readings in the shown month.
    val day = selectedDay?.takeIf { YearMonth.from(it) == month }
        ?: ui.days.firstOrNull { YearMonth.from(it.first) == month }?.first

    @Composable
    fun Row(r: ReadingEntity) {
        SwipeReading(
            r, r.arm(ui.usualArm), ui.settings, Modifier.revealIn(order[r.id] ?: 0, duration = 500, stagger = 30),
            onOpen = { open = r }, onDelete = onDelete, onToggleExcluded = onToggleExcluded,
        )
    }

    Box(Modifier.fillMaxSize()) {
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        // The + button steps aside while scrolling down through readings, so it never sits on one;
        // it comes back on scrolling up, and at the top or end of the list (where there's room for it).
        var scrollingDown by remember { mutableStateOf(false) }
        LaunchedEffect(listState) {
            var prev = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            androidx.compose.runtime.snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }.collect { cur ->
                if (cur.first > prev.first || (cur.first == prev.first && cur.second > prev.second + 6)) scrollingDown = true
                else if (cur.first < prev.first || (cur.first == prev.first && cur.second < prev.second - 6)) scrollingDown = false
                prev = cur
            }
        }
        val showAdd = !scrollingDown || !listState.canScrollForward || !listState.canScrollBackward
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 96.dp),
        ) {
            item(key = "head") {
                Column(Modifier.statusBarsPadding().padding(top = 16.dp, bottom = 12.dp)) {
                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("History", style = MaterialTheme.typography.headlineMedium)
                            Text("${ui.count} readings", style = MaterialTheme.typography.bodyMedium, color = c.muted)
                        }
                        SlidingPills(HistoryMode.entries, mode, { mode = it }, { it.label })
                    }
                    Spacer(Modifier.height(12.dp))
                    MedicationCard(ui.profileName, meds, onClick = { editMeds = true })
                    Spacer(Modifier.height(14.dp))
                    androidx.compose.foundation.layout.Row(Modifier.horizontalScroll(rememberScrollState())) {
                        SlidingPills(HistoryFilter.entries, ui.filter, onFilter, { it.label })
                    }
                }
            }
            if (mode == HistoryMode.MONTH) {
                item(key = "calendar") {
                    BpCard(Modifier.fillMaxWidth().animateItem().revealIn(0), padding = PaddingValues(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 14.dp)) {
                        MonthCalendar(month, byDay, ui.settings, day, { selectedDay = it }, { month = it; selectedDay = null }, Modifier.padding(end = 8.dp))
                        Spacer(Modifier.height(10.dp))
                        CalendarLegend()
                    }
                }
                item(key = "day-head") {
                    DayHeader(day ?: month.atDay(1), day?.let { byDay[it] }.orEmpty(), Modifier.animateItem().padding(top = 8.dp), showAvg = day != null)
                }
                val list = day?.let { byDay[it] }.orEmpty()
                if (list.isEmpty()) {
                    item(key = "day-empty") {
                        EmptyState(
                            if (day == null) "No readings this month" else "Nothing on this day",
                            if (ui.filter == HistoryFilter.ALL) "Tap + to add one by hand." else "Try a different filter.",
                            Modifier.animateItem(),
                        )
                    }
                }
                items(list, key = { it.id }) { r ->
                    Column(Modifier.animateItem()) { Row(r); Spacer(Modifier.height(8.dp)) }
                }
            } else {
                if (ui.days.isEmpty()) {
                    item(key = "empty") {
                        if (ui.filter == HistoryFilter.ALL) EmptyState("Nothing here yet", "Sync your monitor from Home, or add a reading with +.")
                        else EmptyState("No readings match", "Try a different filter.")
                    }
                }
                // A line where the medication changed, below the readings of its first day. "was …" only
                // when the shown readings go back to days the previous medication was taken.
                val markers = ui.days.lastOrNull()?.first?.let { oldest -> meds.changesIn(oldest, LocalDate.now()) }.orEmpty()
                    .sortedByDescending { it.first.startedOn }.toMutableList()
                fun emitMarkers(until: (LocalDate) -> Boolean) {
                    while (markers.isNotEmpty() && until(markers.first().first.startedOn)) {
                        val (ch, was) = markers.removeAt(0)
                        item(key = "med-${ch.id}") { MedicationMarker(ch, was, Modifier.animateItem()) }
                    }
                }
                ui.days.forEach { (d, list) ->
                    emitMarkers { it.isAfter(d) }
                    stickyHeader(key = "d-$d") { DayHeader(d, list, Modifier.background(MaterialTheme.colorScheme.background)) }
                    items(list, key = { it.id }) { r ->
                        Column(Modifier.animateItem()) { Row(r); Spacer(Modifier.height(8.dp)) }
                    }
                }
                emitMarkers { true }
            }
        }

        // Add button
        val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        androidx.compose.animation.AnimatedVisibility(
            showAdd,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
            enter = androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(Motion.FAST, easing = Motion.SmoothOut)) + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.scaleOut(androidx.compose.animation.core.tween(Motion.QUICK, easing = Motion.SmoothOut)) + androidx.compose.animation.fadeOut(),
        ) {
        Box(
            Modifier
                .pressScale(interaction, Motion.PressSmall)
                .size(58.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.primary)
                .clickable(interaction, null) { adding = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Add, "Add reading", tint = MaterialTheme.colorScheme.onPrimary) }
        }
    }

    open?.let { r ->
        ReadingSheet(
            r, ui.settings, onDismiss = { open = null }, onSave = { onSave(it); open = null },
            onDelete = { onDelete(it); open = null },
        )
    }
    if (editMeds) {
        MedicationSheet(
            ui.profileName, meds,
            onSave = { m, d -> onLogMedication(m, d); editMeds = false },
            onDelete = onDeleteMedication,
            onDismiss = { editMeds = false },
        )
    }
    if (adding) {
        AddReadingSheet(ui.latest, ui.settings, initialDate = if (mode == HistoryMode.MONTH) day else null, onDismiss = { adding = false }) { t, s, d, p, n ->
            onAdd(t, s, d, p, n); adding = false
        }
    }
}

@Composable
private fun DayHeader(day: LocalDate, list: List<ReadingEntity>, modifier: Modifier = Modifier, showAvg: Boolean = true) {
    androidx.compose.foundation.layout.Row(modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(Fmt.dayLabel(day), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        val incl = list.filter { !it.excluded }
        if (showAvg && incl.size > 1) {
            Text(
                "avg ${incl.map { it.systolic }.average().toInt()}/${incl.map { it.diastolic }.average().toInt()}",
                style = MaterialTheme.typography.labelMedium, color = Bp.colors.muted,
            )
        }
    }
}

@Composable
private fun CalendarLegend() {
    val c = Bp.colors
    androidx.compose.foundation.layout.Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(c.muted, 7.dp); Spacer(Modifier.width(4.dp))
        Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).border(1.dp, c.border, androidx.compose.foundation.shape.CircleShape))
        Spacer(Modifier.width(8.dp))
        Text("Morning, evening · colour = reference band · ring = none", style = MaterialTheme.typography.labelSmall, color = c.muted)
    }
}

/**
 * A reading row with one swipe action (end to start). Hand-entered readings delete with
 * transitions.dev's "smoky dissolve" (blur up, drift, fade) and can be undone from the toast.
 * Monitor readings would come back on the next sync, so for them the swipe toggles
 * "leave out of averages".
 */
@Composable
private fun SwipeReading(
    r: ReadingEntity,
    arm: String?,
    s: Settings,
    modifier: Modifier,
    onOpen: () -> Unit,
    onDelete: (ReadingEntity) -> Unit,
    onToggleExcluded: (ReadingEntity) -> Unit,
) {
    val c = Bp.colors
    val manual = r.source != "ble"
    val scope = rememberCoroutineScope()
    val dissolve = remember { Animatable(0f) }
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            if (v == SwipeToDismissBoxValue.EndToStart) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (manual) scope.launch {
                    dissolve.animateTo(1f, tween(Motion.SLOW, easing = Motion.SmoothOut))
                    onDelete(r)
                } else onToggleExcluded(r)
            }
            false
        },
        positionalThreshold = { it * 0.4f },
    )
    val actionColor = if (manual) c.danger else c.muted
    SwipeToDismissBox(
        state,
        modifier = modifier.graphicsLayer {
            val p = dissolve.value
            alpha = 1f - p
            scaleX = 1f + 0.04f * p; scaleY = scaleX
            translationY = -with(density) { Motion.DistanceSmall.toPx() } * p
            val b = with(density) { Motion.BlurLarge.toPx() } * p
            renderEffect = if (b > 0.5f && android.os.Build.VERSION.SDK_INT >= 31) androidx.compose.ui.graphics.BlurEffect(b, b, androidx.compose.ui.graphics.TileMode.Decal) else null
        },
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            val shown = state.dismissDirection == SwipeToDismissBoxValue.EndToStart
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp))
                    .background(if (shown) actionColor.copy(alpha = 0.14f) else Color.Transparent)
                    .padding(horizontal = 22.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                if (shown) androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when { manual -> "Delete"; r.excluded -> "Include"; else -> "Leave out" },
                        color = actionColor, style = MaterialTheme.typography.labelLarge,
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        when { manual -> Icons.Rounded.DeleteOutline; r.excluded -> Icons.Rounded.Visibility; else -> Icons.Rounded.VisibilityOff },
                        null, tint = actionColor,
                    )
                }
            }
        },
    ) { ReadingRow(r, arm, s, Modifier, onOpen) }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(Bp.colors.card),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.AutoMirrored.Rounded.EventNote, null, tint = Bp.colors.muted) }
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Bp.colors.muted, textAlign = TextAlign.Center)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ReadingRow(r: ReadingEntity, arm: String?, s: Settings, modifier: Modifier, onClick: () -> Unit) {
    val c = Bp.colors
    // The arm has its own pill, so its tag isn't repeated with the notes.
    val otherTags = r.tagList.filter { it != ReadingEntity.ARM_LEFT && it != ReadingEntity.ARM_RIGHT }
    val band = s.guideline.bands.getOrNull(s.guideline.classify(r.systolic, r.diastolic))
    BpCard(modifier.fillMaxWidth(), onClick = onClick, padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp), radius = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Grows with the phone's font size instead of breaking "morning" over two lines.
            Column(Modifier.widthIn(min = 56.dp).padding(end = 6.dp)) {
                Text(r.measuredAt.format(Fmt.time), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                Text(
                    when (r.measuredAt.hour) { in s.morningStart until s.morningEnd -> "morning"; in s.eveningStart until s.eveningEnd -> "evening"; else -> "day" },
                    style = MaterialTheme.typography.labelSmall, color = c.muted, maxLines = 1, softWrap = false,
                )
            }
            if (band != null) { Dot(Color(band.color), 10.dp); Spacer(Modifier.width(10.dp)) }
            Column(Modifier.weight(1f)) {
                // The pulse drops below the values when a narrow screen or large text leaves no room beside them.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${r.systolic}/${r.diastolic}", style = MaterialTheme.typography.headlineSmall, maxLines = 1, softWrap = false, color = if (r.excluded) c.muted else MaterialTheme.colorScheme.onSurface)
                    Text("${r.pulse} bpm", style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false, color = c.muted, modifier = Modifier.align(Alignment.Bottom).padding(bottom = 3.dp))
                }
                if (arm != null) ArmPill(arm, Modifier.padding(top = 4.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (r.irregularHeartbeat) Icon(Icons.Rounded.MonitorHeart, "Irregular heartbeat", tint = c.warning, modifier = Modifier.size(18.dp))
                if (r.bodyMovement) Icon(Icons.AutoMirrored.Rounded.DirectionsWalk, "Body movement", tint = c.muted, modifier = Modifier.size(18.dp))
                if (!r.note.isNullOrBlank() || otherTags.isNotEmpty()) Icon(Icons.Rounded.EditNote, null, tint = c.muted, modifier = Modifier.size(18.dp))
                if (r.excluded) Icon(Icons.Rounded.VisibilityOff, null, tint = c.muted, modifier = Modifier.size(16.dp))
            }
        }
        val extra = listOfNotNull(r.note?.takeIf { it.isNotBlank() }, otherTags.takeIf { it.isNotEmpty() }?.joinToString(" · "))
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

    // Closing the sheet any way (Back, swipe down, tap outside) keeps the changes, like Save.
    fun close() { editedReading(r, note, tags, excluded)?.let(onSave) ?: onDismiss() }

    ModalBottomSheet(onDismissRequest = ::close, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface) {
        ReadingDetails(r, s, note, { note = it }, tags, { tags = it }, excluded, { excluded = it }, ::close, onDelete)
    }
}

/** The reading sheet's content. Scrolls, so Save and Delete stay reachable on short screens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReadingDetails(
    r: ReadingEntity,
    s: Settings,
    note: String,
    onNote: (String) -> Unit,
    tags: Set<String>,
    onTags: (Set<String>) -> Unit,
    excluded: Boolean,
    onExcluded: (Boolean) -> Unit,
    onClose: () -> Unit,
    onDelete: (ReadingEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    val c = Bp.colors
    val band = s.guideline.bands.getOrNull(s.guideline.classify(r.systolic, r.diastolic))
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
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
            note, onNote, label = { Text("Note") }, modifier = Modifier.fillMaxWidth().revealIn(3),
            shape = RoundedCornerShape(16.dp), minLines = 2,
        )
        Spacer(Modifier.height(14.dp))
        Eyebrow("Tags")
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.revealIn(4)) {
            (SUGGESTED_TAGS + tags.filter { it !in SUGGESTED_TAGS && it !in MONITOR_SYMBOL_TAGS }).forEach { t ->
                TagChip(t, selected = t in tags, color = MaterialTheme.colorScheme.secondary) {
                    onTags(tags.toggleTag(t))
                }
            }
        }
        if (r.source == "ble") {
            Spacer(Modifier.height(14.dp))
            Eyebrow("On the monitor's screen")
            Text(
                "Tick the symbols the monitor showed. The app can't read them yet; your ticks help decode them.",
                style = MaterialTheme.typography.bodySmall, color = c.muted,
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MONITOR_SYMBOL_TAGS.forEach { t ->
                    TagChip(t.removePrefix("monitor showed "), selected = t in tags, color = MaterialTheme.colorScheme.tertiary) {
                        onTags(tags.toggleTag(t))
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("Leave out of averages", style = MaterialTheme.typography.bodyLarge)
                Text("For readings you know were off (cuff slipped, just climbed stairs)", style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
            Switch(excluded, onExcluded)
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
            PillButton("Save", onClick = onClose)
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
private fun AddReadingSheet(
    last: ReadingEntity?,
    settings: Settings,
    initialDate: LocalDate?,
    onDismiss: () -> Unit,
    onAdd: (LocalDateTime, Int, Int, Int, String?) -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) { AddReadingForm(last, settings, initialDate, onAdd) }
}

/** The add-a-reading form: three wheels, band preview, date, time and note. */
@Composable
fun AddReadingForm(
    last: ReadingEntity?,
    settings: Settings,
    initialDate: LocalDate?,
    onAdd: (LocalDateTime, Int, Int, Int, String?) -> Unit,
) {
    val c = Bp.colors
    // Start the wheels at the last reading so a typical entry is a few flicks.
    var sys by remember { mutableIntStateOf(last?.systolic ?: 120) }
    var dia by remember { mutableIntStateOf(last?.diastolic ?: 80) }
    var pulse by remember { mutableIntStateOf(last?.pulse?.takeIf { it > 0 } ?: 70) }
    var note by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(initialDate ?: LocalDate.now()) }
    var time by remember { mutableStateOf(LocalTime.now().withSecond(0).withNano(0)) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorKey by remember { mutableIntStateOf(0) }
    val band = settings.guideline.bands.getOrNull(settings.guideline.classify(sys, dia))

    run {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
            Text("Add a reading", style = MaterialTheme.typography.headlineSmall)
            Text("From another device or a clinic visit.", style = MaterialTheme.typography.bodyMedium, color = c.muted)
            Spacer(Modifier.height(16.dp))
            androidx.compose.foundation.layout.Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.shake(if (error != null) errorKey else null),
            ) {
                WheelColumn("SYS", "mmHg", 60..260, sys, c.sys, Modifier.weight(1f)) { sys = it; error = null }
                WheelColumn("DIA", "mmHg", 30..200, dia, c.dia, Modifier.weight(1f)) { dia = it; error = null }
                WheelColumn("PULSE", "bpm", 30..220, pulse, c.pulse, Modifier.weight(1f)) { pulse = it }
            }
            Spacer(Modifier.height(10.dp))
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.animation.AnimatedContent(
                    band, contentKey = { it?.name },
                    transitionSpec = { fadeIn(tween(Motion.QUICK)) togetherWith fadeOut(tween(Motion.MICRO)) }, label = "band",
                ) { b -> if (b != null) FlagChip(b.name, Color(b.color)) else Spacer(Modifier.height(1.dp)) }
                Spacer(Modifier.weight(1f))
                AnimatedVisibility(error != null, enter = fadeIn(tween(Motion.QUICK)) + scaleIn(initialScale = 0.96f), exit = fadeOut(tween(Motion.MICRO)) + scaleOut(targetScale = 0.96f)) {
                    Text(error ?: "", color = c.danger, style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(14.dp))
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TagChip(date.format(Fmt.shortDay), onClick = { pickDate = true })
                TagChip(time.format(Fmt.time), onClick = { pickTime = true })
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(note, { note = it }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), singleLine = true)
            Spacer(Modifier.height(20.dp))
            PillButton("Add $sys/$dia", modifier = Modifier.fillMaxWidth(), onClick = {
                error = when {
                    dia >= sys -> "Diastolic should be lower than systolic"
                    LocalDateTime.of(date, time).isAfter(LocalDateTime.now().plusMinutes(1)) -> "That time is in the future"
                    else -> null
                }
                if (error != null) errorKey++ else onAdd(LocalDateTime.of(date, time), sys, dia, pulse, note.trim().ifEmpty { null })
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

@Composable
private fun WheelColumn(label: String, unit: String, range: IntRange, value: Int, color: Color, modifier: Modifier, onValue: (Int) -> Unit) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Eyebrow(label, color = color)
        Spacer(Modifier.height(4.dp))
        WheelPicker(range, value, onValue, Modifier.fillMaxWidth(), label = label, color = color)
        Text(unit, style = MaterialTheme.typography.labelSmall, color = Bp.colors.muted)
    }
}
