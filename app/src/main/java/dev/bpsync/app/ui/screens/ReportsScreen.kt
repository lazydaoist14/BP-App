package dev.bpsync.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.ReadingEntity
import dev.bpsync.app.data.ReadingRepository
import dev.bpsync.app.data.Settings
import dev.bpsync.app.data.SettingsRepository
import dev.bpsync.app.export.CsvCodec
import dev.bpsync.app.export.PdfReport
import dev.bpsync.app.export.ReportLayout
import dev.bpsync.app.export.ReportOptions
import dev.bpsync.app.stats.BpStats
import dev.bpsync.app.ui.components.BpCard
import dev.bpsync.app.ui.components.Dot
import dev.bpsync.app.ui.components.Eyebrow
import dev.bpsync.app.ui.components.PillButton
import dev.bpsync.app.ui.components.SlidingPills
import dev.bpsync.app.ui.components.SwitchRow
import dev.bpsync.app.ui.components.TagChip
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.motion.RollingNumber
import dev.bpsync.app.ui.motion.SuccessCheck
import dev.bpsync.app.ui.motion.revealIn
import dev.bpsync.app.ui.theme.Bp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import javax.inject.Inject

enum class Period(val label: String) { D7("7 days"), D14("14 days"), D30("30 days"), D90("90 days"), MONTH("This month"), ALL("All time"), CUSTOM("Custom") }

data class ReportForm(
    val period: Period = Period.D30,
    val customFrom: LocalDate = LocalDate.now().minusDays(30),
    val customTo: LocalDate = LocalDate.now(),
    val layout: ReportLayout = ReportLayout.SUMMARY_THEN_READINGS,
    val includeWeekly: Boolean = true,
    val includeExcluded: Boolean = false,
    val includeFlags: Boolean = true,
)

sealed interface ReportState {
    data object Idle : ReportState
    data object Working : ReportState
    data class Ready(val name: String, val bytes: ByteArray, val pages: String) : ReportState
    data class Error(val message: String) : ReportState
}

data class ReportsUi(
    val profiles: List<ProfileEntity> = emptyList(),
    val profile: ProfileEntity? = null,
    val form: ReportForm = ReportForm(),
    val range: Pair<LocalDate, LocalDate> = LocalDate.now().minusDays(29) to LocalDate.now(),
    val inRange: List<ReadingEntity> = emptyList(),
    val settings: Settings = Settings(),
    val state: ReportState = ReportState.Idle,
)

@HiltViewModel
class ReportsViewModel @Inject constructor(
    private val active: ActiveProfile,
    private val repo: ReadingRepository,
    settingsRepo: SettingsRepository,
) : ViewModel() {
    private val form = MutableStateFlow(ReportForm())
    private val state = MutableStateFlow<ReportState>(ReportState.Idle)

    private fun rangeOf(f: ReportForm, rs: List<ReadingEntity>): Pair<LocalDate, LocalDate> {
        val today = LocalDate.now()
        return when (f.period) {
            Period.D7 -> today.minusDays(6) to today
            Period.D14 -> today.minusDays(13) to today
            Period.D30 -> today.minusDays(29) to today
            Period.D90 -> today.minusDays(89) to today
            Period.MONTH -> today.withDayOfMonth(1) to today
            Period.ALL -> (rs.minOfOrNull { it.measuredAt.toLocalDate() } ?: today) to today
            Period.CUSTOM -> f.customFrom to f.customTo
        }
    }

    val ui: StateFlow<ReportsUi> = combine(
        combine(active.profiles, active.active, active.readings) { ps, p, rs -> Triple(ps, p, rs) },
        form, state, settingsRepo.settings,
    ) { (ps, p, rs), f, st, s ->
        val range = rangeOf(f, rs)
        ReportsUi(ps, p, f, range, BpStats.between(rs, range.first, range.second).filter { f.includeExcluded || !it.excluded }, s, st)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReportsUi())

    fun edit(t: (ReportForm) -> ReportForm) { form.update(t); state.value = ReportState.Idle }
    fun select(p: ProfileEntity) = viewModelScope.launch { active.select(p.id); state.value = ReportState.Idle }

    fun generate() {
        val u = ui.value
        val p = u.profile ?: return
        state.value = ReportState.Working
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.Default) {
                    val s = u.settings
                    val opts = ReportOptions(
                        from = u.range.first, to = u.range.second,
                        layout = u.form.layout, includeWeekly = u.form.includeWeekly, includeExcluded = u.form.includeExcluded, includeFlags = u.form.includeFlags,
                        morningStart = s.morningStart, morningEnd = s.morningEnd, eveningStart = s.eveningStart, eveningEnd = s.eveningEnd,
                        guideline = s.guideline,
                    )
                    val out = ByteArrayOutputStream()
                    PdfReport(p, repo.listFor(p.id), opts, repo.medicationHistory(p.id)).write(out)
                    val pages = out.size().let { "%.0f KB".format(it / 1024.0) }
                    ReportState.Ready(PdfReport.suggestedName(p, opts), out.toByteArray(), pages)
                }
            }.onSuccess { state.value = it }
                .onFailure { state.value = ReportState.Error(it.message ?: "Couldn't create the report") }
        }
    }

    suspend fun csv(): Pair<String, ByteArray> {
        val u = ui.value
        val name = "bp-readings-${u.profile?.name?.lowercase()?.replace(Regex("[^a-z0-9]+"), "-") ?: "all"}-${u.range.first}-to-${u.range.second}.csv"
        return name to CsvCodec.export(u.inRange, u.profiles, repo.allMedication()).toByteArray()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportsScreen(contentPadding: PaddingValues, vm: ReportsViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    ReportsContent(ui, contentPadding, vm::edit, vm::select, vm::generate, vm::csv)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportsContent(
    ui: ReportsUi,
    contentPadding: PaddingValues,
    onEdit: ((ReportForm) -> ReportForm) -> Unit,
    onSelect: (ProfileEntity) -> Unit,
    onGenerate: () -> Unit,
    onCsv: suspend () -> Pair<String, ByteArray>,
) {
    val c = Bp.colors
    val context = LocalContext.current
    var pickRange by remember { mutableStateOf(false) }
    val toaster = dev.bpsync.app.ui.components.LocalToaster.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val st = ui.state
        if (uri != null && st is ReportState.Ready) {
            runCatching { Files.write(context, uri, st.bytes) }
                .onSuccess { toaster?.success("PDF saved") }
                .onFailure { toaster?.error(it.message ?: "Couldn't save the PDF") }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp)
            .statusBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.padding(top = 16.dp)) {
            Text("Reports", style = MaterialTheme.typography.headlineMedium)
            Text("A PDF of your statistics to share with your doctor", style = MaterialTheme.typography.bodyMedium, color = c.muted)
        }

        if (ui.profiles.size > 1 && ui.profile != null) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                SlidingPills(ui.profiles, ui.profile!!, onSelect, { it.name }, leading = { Dot(Color(it.color), 8.dp) })
            }
        }

        BpCard(Modifier.fillMaxWidth().revealIn(0)) {
            Eyebrow("Period")
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Period.entries.forEach { p ->
                    TagChip(p.label, selected = ui.form.period == p, color = MaterialTheme.colorScheme.secondary) {
                        if (p == Period.CUSTOM) pickRange = true else onEdit { it.copy(period = p) }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("${ui.range.first.format(Fmt.medium)} – ${ui.range.second.format(Fmt.medium)}", style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.Bottom) {
                RollingNumber(ui.inRange.size, style = MaterialTheme.typography.displaySmall)
                Text(" readings", style = MaterialTheme.typography.bodyMedium, color = c.muted, modifier = Modifier.padding(bottom = 6.dp))
                Spacer(Modifier.weight(1f))
                BpStats.average(ui.inRange)?.let {
                    Text("avg ${it.sys}/${it.dia}", style = MaterialTheme.typography.titleMedium, color = c.muted, modifier = Modifier.padding(bottom = 6.dp))
                }
            }
        }

        BpCard(Modifier.fillMaxWidth().revealIn(1)) {
            Eyebrow("Contents")
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ReportLayout.entries.forEach { l ->
                    TagChip(l.label, selected = ui.form.layout == l, color = MaterialTheme.colorScheme.secondary) { onEdit { it.copy(layout = l) } }
                }
            }
        }

        BpCard(Modifier.fillMaxWidth().revealIn(1), padding = PaddingValues(6.dp)) {
            if (ui.form.layout.summary) {
                SwitchRow(Icons.Rounded.TableChart, "Weekly averages", "Morning and evening per week", ui.form.includeWeekly) { v -> onEdit { it.copy(includeWeekly = v) } }
            }
            SwitchRow(
                Icons.Rounded.Flag, "Flags",
                if (ui.form.layout.readings) "IHB and movement counts, flags column, monitor symbols" else "Irregular-heartbeat and movement counts",
                ui.form.includeFlags,
            ) { v -> onEdit { it.copy(includeFlags = v) } }
            SwitchRow(Icons.Rounded.VisibilityOff, "Include left-out readings", "Readings you excluded from averages", ui.form.includeExcluded) { v -> onEdit { it.copy(includeExcluded = v) } }
        }

        BpCard(Modifier.fillMaxWidth().revealIn(2)) {
            Text("The report includes", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            val summary = listOf(
                "Averages, morning vs evening, highest and lowest",
                "Variability, pulse pressure and the weekly trend",
                if (ui.settings.guideline == dev.bpsync.app.stats.Guideline.NONE) "Daily chart with highs and lows" else "Daily chart with ${ui.settings.guideline.label} reference lines",
                if (ui.form.includeFlags) "Time-of-day pattern, irregular-heartbeat and movement counts" else "Time-of-day pattern",
            )
            val table = "Every reading, one line each: date, time, SYS/DIA, pulse, arm (when known), medication changes, " +
                (if (ui.form.includeFlags) "flags and notes" else "notes")
            val l = ui.form.layout
            (when {
                !l.summary -> listOf("Patient, current medication and period on the first page", table)
                !l.readings -> summary
                l.readingsFirst -> listOf(table) + summary
                else -> summary + table
            }).forEach { Text("•  $it", style = MaterialTheme.typography.bodyMedium, color = c.muted) }
        }

        AnimatedContent(
            ui.state,
            contentKey = { it::class },
            transitionSpec = {
                (fadeIn(tween(180, 50, Motion.EaseOut)) + slideInVertically(tween(Motion.MEDIUM, easing = Motion.SmoothOut)) { it / 4 } +
                    scaleIn(tween(Motion.MEDIUM, easing = Motion.SmoothOut), initialScale = Motion.ScaleMedium)) togetherWith
                    fadeOut(tween(Motion.MICRO))
            },
            label = "report",
        ) { st ->
            when (st) {
                ReportState.Idle, is ReportState.Error -> Column {
                    PillButton("Create PDF report", onGenerate, Modifier.fillMaxWidth(), icon = Icons.Rounded.PictureAsPdf, enabled = ui.inRange.isNotEmpty())
                    if (st is ReportState.Error) Text(st.message, color = c.danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    if (ui.inRange.isEmpty()) Text("No readings in this period.", color = c.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
                ReportState.Working -> Row(
                    Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Drawing your report…", style = MaterialTheme.typography.labelLarge)
                }
                is ReportState.Ready -> BpCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SuccessCheck(color = c.success, size = 44.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Report ready", style = MaterialTheme.typography.titleMedium)
                            Text("${st.name} · ${st.pages}", style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 2)
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Share", { Files.shareFile(context, st.name, st.bytes, "application/pdf", "Share report") }, Modifier.weight(1f), icon = Icons.Rounded.Share)
                        PillButton(
                            "Save", { savePdf.launch(st.name) }, Modifier.weight(1f), icon = Icons.Rounded.Download,
                            container = MaterialTheme.colorScheme.surfaceContainerHigh, content = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    TextButton(onClick = { Files.openFile(context, st.name, st.bytes, "application/pdf") }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open")
                    }
                }
            }
        }

        TextButton(onClick = {
            scope.launch {
                val (name, bytes) = onCsv()
                Files.shareFile(context, name, bytes, "text/csv", "Export CSV")
            }
        }, enabled = ui.inRange.isNotEmpty()) {
            Text("Export this period as CSV instead")
        }
        Box(Modifier.height(8.dp))
    }

    if (pickRange) {
        val st = rememberDateRangePickerState(
            initialSelectedStartDateMillis = ui.form.customFrom.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
            initialSelectedEndDateMillis = ui.form.customTo.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickRange = false },
            confirmButton = {
                TextButton(onClick = {
                    val s = st.selectedStartDateMillis; val e = st.selectedEndDateMillis ?: s
                    if (s != null && e != null) {
                        val from = Instant.ofEpochMilli(s).atZone(ZoneOffset.UTC).toLocalDate()
                        val to = Instant.ofEpochMilli(e).atZone(ZoneOffset.UTC).toLocalDate()
                        onEdit { it.copy(period = Period.CUSTOM, customFrom = from, customTo = to) }
                    }
                    pickRange = false
                }) { Text("OK") }
            },
        ) { DateRangePicker(st, modifier = Modifier.height(500.dp)) }
    }
}
