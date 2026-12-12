package dev.bpsync.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.Settings
import dev.bpsync.app.data.SettingsRepository
import dev.bpsync.app.stats.BpStats
import dev.bpsync.app.stats.DayPoint
import dev.bpsync.app.stats.Summary
import dev.bpsync.app.ui.components.BpCard
import dev.bpsync.app.ui.components.CompareBars
import dev.bpsync.app.ui.components.DistributionBar
import dev.bpsync.app.ui.components.Eyebrow
import dev.bpsync.app.ui.components.HourStrip
import dev.bpsync.app.ui.components.SlidingPills
import dev.bpsync.app.ui.components.TrendChart
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.motion.RollingNumber
import dev.bpsync.app.ui.motion.revealIn
import dev.bpsync.app.ui.theme.Bp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDateTime
import javax.inject.Inject
import kotlin.math.abs

enum class InsightRange(val label: String, val days: Long?) { W("7D", 7), M("30D", 30), Q("90D", 90), Y("1Y", 365), ALL("All", null) }

data class InsightsUi(
    val range: InsightRange = InsightRange.M,
    val summary: Summary? = null,
    val days: List<DayPoint> = emptyList(),
    val settings: Settings = Settings(),
    val profile: ProfileEntity? = null,
)

@HiltViewModel
class InsightsViewModel @Inject constructor(active: ActiveProfile, settingsRepo: SettingsRepository) : ViewModel() {
    private val range = MutableStateFlow(InsightRange.M)
    val ui: StateFlow<InsightsUi> = combine(active.readings, active.active, range, settingsRepo.settings) { rs, p, r, s ->
        val sel = r.days?.let { BpStats.since(rs, it, LocalDateTime.now()) } ?: rs
        InsightsUi(r, BpStats.summary(sel, s.guideline, s.morningStart, s.morningEnd, s.eveningStart, s.eveningEnd), BpStats.daily(sel), s, p)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InsightsUi())

    fun setRange(r: InsightRange) { range.value = r }
}

@Composable
fun InsightsScreen(contentPadding: PaddingValues, onReport: () -> Unit, vm: InsightsViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    InsightsContent(ui, contentPadding, onReport, vm::setRange)
}

@Composable
fun InsightsContent(ui: InsightsUi, contentPadding: PaddingValues, onReport: () -> Unit, onRange: (InsightRange) -> Unit) {
    val c = Bp.colors
    var showPulse by remember { mutableStateOf(false) }
    val s = ui.summary

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "head") {
            Column(Modifier.statusBarsPadding().padding(top = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Insights", style = MaterialTheme.typography.headlineMedium)
                        Text(ui.profile?.name ?: "", style = MaterialTheme.typography.bodyMedium, color = c.muted)
                    }
                    IconButton(onClick = onReport) { Icon(Icons.Rounded.PictureAsPdf, "PDF report") }
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    SlidingPills(InsightRange.entries, ui.range, onRange, { it.label })
                }
            }
        }
        if (s == null || s.count == 0) {
            item(key = "empty") {
                Text("No readings in this period.", color = c.muted, modifier = Modifier.padding(vertical = 40.dp))
            }
            return@LazyColumn
        }
        item(key = "avg") {
            BpCard(Modifier.fillMaxWidth().revealIn(0)) {
                Eyebrow("Average · ${s.count} readings over ${s.days} days")
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    RollingNumber(s.avg!!.sys, style = MaterialTheme.typography.displayMedium, color = c.sys)
                    Text("/", style = MaterialTheme.typography.displayMedium, color = c.muted)
                    RollingNumber(s.avg.dia, style = MaterialTheme.typography.displayMedium, color = c.dia)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.padding(bottom = 8.dp)) {
                        Row { RollingNumber(s.avg.pulse, style = MaterialTheme.typography.titleMedium, color = c.pulse); Text(" bpm", style = MaterialTheme.typography.bodySmall, color = c.muted) }
                        Text("pulse", style = MaterialTheme.typography.bodySmall, color = c.muted)
                    }
                }
                Spacer(Modifier.height(8.dp))
                TrendRow(s)
            }
        }
        item(key = "chart") {
            BpCard(Modifier.fillMaxWidth().revealIn(1)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Daily averages", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    FilterChip(showPulse, { showPulse = !showPulse }, label = { Text("Pulse") }, shape = RoundedCornerShape(50))
                }
                AnimatedContent(ui.range, transitionSpec = {
                    (fadeIn(tween(Motion.FAST, 60)) + scaleIn(tween(Motion.FAST, easing = Motion.SmoothOut), initialScale = Motion.ScaleSmall)) togetherWith fadeOut(tween(Motion.MICRO))
                }, label = "chart") { _ ->
                    TrendChart(
                        ui.days, height = 220.dp, reference = ui.settings.guideline.chartLines, showPulse = showPulse,
                        target = ui.profile?.let { p -> if (p.targetSys != null && p.targetDia != null) p.targetSys to p.targetDia else null },
                    )
                }
                Text("Drag across the chart to see each day. Dashed lines: ${ui.settings.guideline.chartLines?.let { "${it.first}/${it.second} reference" } ?: "none"}.", style = MaterialTheme.typography.bodySmall, color = c.muted)
            }
        }
        item(key = "me") {
            BpCard(Modifier.fillMaxWidth().revealIn(2)) {
                Text("Morning vs evening", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Morning %02d–%02d h · evening %02d–%02d h (change in Settings)".format(ui.settings.morningStart, ui.settings.morningEnd, ui.settings.eveningStart, ui.settings.eveningEnd),
                    style = MaterialTheme.typography.bodySmall, color = c.muted,
                )
                Spacer(Modifier.height(14.dp))
                CompareBars(listOf(
                    Triple("Morning · ${s.morning?.count ?: 0}", s.morning?.sys, s.morning?.dia),
                    Triple("Evening · ${s.evening?.count ?: 0}", s.evening?.sys, s.evening?.dia),
                ))
            }
        }
        if (ui.settings.guideline.bands.isNotEmpty()) {
            item(key = "dist") {
                BpCard(Modifier.fillMaxWidth().revealIn(3)) {
                    Text("By reference band", style = MaterialTheme.typography.titleMedium)
                    Text("${ui.settings.guideline.label} categories, for comparison only", style = MaterialTheme.typography.bodySmall, color = c.muted)
                    Spacer(Modifier.height(14.dp))
                    DistributionBar(ui.settings.guideline.bands, s.bandCounts)
                }
            }
        }
        item(key = "hours") {
            BpCard(Modifier.fillMaxWidth().revealIn(4)) {
                Text("Time of day", style = MaterialTheme.typography.titleMedium)
                Text("Average systolic by the hour you measured", style = MaterialTheme.typography.bodySmall, color = c.muted)
                Spacer(Modifier.height(14.dp))
                HourStrip(s.hourly, c.sys)
            }
        }
        item(key = "grid") {
            Column(Modifier.revealIn(5), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile("Highest", s.highest?.let { "${it.systolic}/${it.diastolic}" } ?: "–", s.highest?.measuredAt?.format(Fmt.shortDay) ?: "", Modifier.weight(1f))
                    StatTile("Lowest", s.lowest?.let { "${it.systolic}/${it.diastolic}" } ?: "–", s.lowest?.measuredAt?.format(Fmt.shortDay) ?: "", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile("Variability", "±%.0f/%.0f".format(s.sdSys, s.sdDia), "standard deviation", Modifier.weight(1f))
                    StatTile("Pulse pressure", "${s.pulsePressure ?: "–"}", "mmHg average", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatTile("Irregular heartbeat", "${s.irregular}", "flagged readings", Modifier.weight(1f), if (s.irregular > 0) c.warning else null)
                    StatTile("Body movement", "${s.movement}", "flagged readings", Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun TrendRow(s: Summary) {
    val c = Bp.colors
    val slope = s.sysSlopePerWeek
    val (icon, color, text) = when {
        slope == null -> Triple(Icons.AutoMirrored.Rounded.TrendingFlat, c.muted, "Trend appears after a few days of readings")
        abs(slope) < 0.5 -> Triple(Icons.AutoMirrored.Rounded.TrendingFlat, c.muted, "Systolic steady")
        slope < 0 -> Triple(Icons.AutoMirrored.Rounded.TrendingDown, c.success, "Systolic down %.1f mmHg a week".format(abs(slope)))
        else -> Triple(Icons.AutoMirrored.Rounded.TrendingUp, c.warning, "Systolic up %.1f mmHg a week".format(slope))
    }
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@Composable
private fun StatTile(label: String, value: String, sub: String, modifier: Modifier, accent: Color? = null) {
    BpCard(modifier, padding = PaddingValues(16.dp), radius = 20.dp) {
        Eyebrow(label)
        Spacer(Modifier.height(4.dp))
        Text(value, style = MaterialTheme.typography.headlineSmall, color = accent ?: MaterialTheme.colorScheme.onSurface)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = Bp.colors.muted)
    }
}

