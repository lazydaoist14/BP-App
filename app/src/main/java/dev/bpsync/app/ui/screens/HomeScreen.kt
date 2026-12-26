package dev.bpsync.app.ui.screens

import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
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
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.ReadingEntity
import dev.bpsync.app.data.Settings
import dev.bpsync.app.data.SettingsRepository
import dev.bpsync.app.stats.Average
import dev.bpsync.app.stats.BpStats
import dev.bpsync.app.stats.DayPoint
import dev.bpsync.app.sync.SyncManager
import dev.bpsync.app.sync.SyncState
import dev.bpsync.app.ui.components.BpCard
import dev.bpsync.app.ui.components.Eyebrow
import dev.bpsync.app.ui.components.FlagChip
import dev.bpsync.app.ui.components.PillButton
import dev.bpsync.app.ui.components.SlidingPills
import dev.bpsync.app.ui.components.Sparkline
import dev.bpsync.app.ui.components.SyncIsland
import dev.bpsync.app.ui.components.TrendChart
import dev.bpsync.app.ui.components.Dot
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.motion.RollingNumber
import dev.bpsync.app.ui.motion.TextReveal
import dev.bpsync.app.ui.motion.TickerNumber
import dev.bpsync.app.ui.motion.driftingGradient
import dev.bpsync.app.ui.motion.revealIn
import dev.bpsync.app.ui.theme.Bp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import javax.inject.Inject

data class HomeUi(
    val loaded: Boolean = false,
    val profiles: List<ProfileEntity> = emptyList(),
    val active: ProfileEntity? = null,
    val latest: ReadingEntity? = null,
    val avg7: Average? = null,
    val avg30: Average? = null,
    val spark7: List<Int> = emptyList(),
    val spark30: List<Int> = emptyList(),
    val days14: List<DayPoint> = emptyList(),
    val total: Int = 0,
    val settings: Settings = Settings(),
    /** Today's readings for the active person, newest first. */
    val today: List<ReadingEntity> = emptyList(),
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val activeProfile: ActiveProfile,
    private val settingsRepo: SettingsRepository,
    private val syncManager: SyncManager,
) : ViewModel() {
    val sync: StateFlow<SyncState> = syncManager.state

    val ui: StateFlow<HomeUi> = combine(
        activeProfile.profiles, activeProfile.active, activeProfile.readings, settingsRepo.settings,
    ) { ps, active, rs, s ->
        val now = LocalDateTime.now()
        val r7 = BpStats.since(rs, 7, now)
        val r30 = BpStats.since(rs, 30, now)
        HomeUi(
            loaded = true, profiles = ps, active = active,
            latest = rs.firstOrNull { !it.excluded },
            avg7 = BpStats.average(r7), avg30 = BpStats.average(r30),
            spark7 = BpStats.included(r7).reversed().map { it.systolic }.takeLast(20),
            spark30 = BpStats.daily(r30).map { it.sys.toInt() },
            days14 = BpStats.daily(BpStats.since(rs, 14, now)),
            total = rs.size, settings = s,
            today = rs.filter { it.measuredAt.toLocalDate() == now.toLocalDate() },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUi())

    fun select(p: ProfileEntity) = viewModelScope.launch { activeProfile.select(p.id) }
    fun syncNow() = syncManager.sync()
    fun islandTap() {
        when (sync.value) {
            is SyncState.Done, is SyncState.Failed, is SyncState.Paired -> syncManager.dismiss()
            SyncState.Idle -> syncManager.sync()
            else -> {}
        }
    }
    fun cancel() = syncManager.cancel()
    fun dismissLater() = viewModelScope.launch {
        delay(4_500)
        if (sync.value is SyncState.Done || sync.value is SyncState.Paired) syncManager.dismiss()
    }
}

private val tips = listOf(
    "Sit quietly for 5 minutes before measuring, back supported, feet flat.",
    "Rest your arm on a table so the cuff is at heart level.",
    "Take two readings a minute apart, morning and evening.",
    "Skip caffeine, exercise and smoking for 30 minutes before measuring.",
    "Use the same arm each time, and don't talk during the reading.",
)

@Composable
fun HomeScreen(
    contentPadding: PaddingValues,
    onOpenSettings: () -> Unit,
    onOpenInsights: () -> Unit,
    onPair: () -> Unit,
    vm: HomeViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    LaunchedEffect(sync) { if (sync is SyncState.Done || sync is SyncState.Paired) vm.dismissLater() }
    HomeContent(ui, sync, contentPadding, onOpenSettings, onOpenInsights, onPair, vm::select, vm::syncNow, vm::islandTap, vm::cancel)
}

@Composable
fun HomeContent(
    ui: HomeUi,
    sync: SyncState,
    contentPadding: PaddingValues,
    onOpenSettings: () -> Unit,
    onOpenInsights: () -> Unit,
    onPair: () -> Unit,
    onSelect: (ProfileEntity) -> Unit,
    onSync: () -> Unit,
    onIslandTap: () -> Unit,
    onCancel: () -> Unit,
) {
    val c = Bp.colors

    PullToRefreshBox(
        isRefreshing = false,
        onRefresh = { if (ui.settings.paired || ui.settings.demoMode) onSync() else onPair() },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "top") {
                Column(Modifier.statusBarsPadding().padding(top = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Eyebrow(LocalDateTime.now().format(Fmt.shortDay))
                            Text(greeting(), style = MaterialTheme.typography.headlineMedium)
                        }
                        IconButton(onClick = onOpenSettings) { Icon(Icons.Rounded.Settings, "Settings") }
                    }
                    if (ui.profiles.size > 1 && ui.active != null) {
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            SlidingPills(
                                options = ui.profiles, selected = ui.active!!, onSelect = onSelect, label = { it.name },
                                leading = { Dot(Color(it.color), 8.dp) },
                            )
                        }
                    }
                }
            }
            item(key = "island") {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val paired = ui.settings.paired || ui.settings.demoMode
                    SyncIsland(
                        state = sync,
                        idleText = if (paired) Fmt.syncedAgo(ui.settings.lastSyncAt).let { if (it == "Tap to sync") it else "$it · Sync" } else "Pair your monitor",
                        onClick = { if (paired) onIslandTap() else if (sync is SyncState.Idle) onPair() else onIslandTap() },
                        onCancel = onCancel,
                    )
                }
            }
            if (ui.loaded && ui.latest == null) {
                item(key = "empty") { EmptyHome(ui.settings.paired || ui.settings.demoMode, onPair, onSync) }
            }
            ui.latest?.let { latest ->
                item(key = "hero-${ui.active?.id}") { HeroCard(latest, ui.active, ui.settings, Modifier.revealIn(0)) }
                item(key = "today-${ui.active?.id}") { TodayCard(ui.today, ui.settings, Modifier.revealIn(1)) }
                item(key = "avgs-${ui.active?.id}") {
                    Row(Modifier.fillMaxWidth().revealIn(2), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        AverageCard("7 days", ui.avg7, ui.spark7, Modifier.weight(1f))
                        AverageCard("30 days", ui.avg30, ui.spark30, Modifier.weight(1f))
                    }
                }
                item(key = "trend-${ui.active?.id}") {
                    BpCard(Modifier.fillMaxWidth().revealIn(3), onClick = onOpenInsights) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Last 14 days", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            Text("Insights →", style = MaterialTheme.typography.labelLarge, color = c.muted)
                        }
                        TrendChart(
                            ui.days14, height = 150.dp, reference = ui.settings.guideline.chartLines,
                            target = ui.active?.let { p -> if (p.targetSys != null && p.targetDia != null) p.targetSys to p.targetDia else null },
                        )
                    }
                }
            }
            item(key = "tip") { TipCard(Modifier.revealIn(4)) }
            item(key = "disclaimer") {
                Text(
                    "BP Sync shows what your monitor recorded. It doesn't give medical advice. Talk to your doctor about your readings.",
                    style = MaterialTheme.typography.bodySmall, color = c.muted,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
        }
    }
}

private fun greeting(): String = when (LocalDateTime.now().hour) {
    in 4..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
private fun HeroCard(r: ReadingEntity, profile: ProfileEntity?, s: Settings, modifier: Modifier) {
    val c = Bp.colors
    val tint = profile?.let { Color(it.color) } ?: c.sys
    val bandIndex = s.guideline.classify(r.systolic, r.diastolic)
    val band = s.guideline.bands.getOrNull(bandIndex)
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .driftingGradient(listOf(tint.copy(alpha = 0.55f), c.dia.copy(alpha = 0.45f), c.pulse.copy(alpha = 0.4f)), c.card),
    ) {
        Column(Modifier.padding(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Eyebrow("Latest reading", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                Text(Fmt.ago(r.measuredAt), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                TickerNumber(r.systolic, style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.onSurface)
                Text("/", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f), modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp))
                TickerNumber(r.diastolic, style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(bottom = 4.dp))
                Spacer(Modifier.width(6.dp))
                Text("mmHg", maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Visible, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f), modifier = Modifier.padding(bottom = 14.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                BeatingHeart(r.pulse, c.sys)
                Spacer(Modifier.width(6.dp))
                TickerNumber(r.pulse, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold))
                Text(" bpm", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                if (band != null) FlagChip("${band.name} · ${s.guideline.label}", Color(band.color))
                if (r.irregularHeartbeat) FlagChip("Irregular heartbeat", c.warning)
                if (r.bodyMovement) FlagChip("Body movement", c.muted)
            }
        }
    }
}

/** A heart that beats at the reading's own pulse rate. */
@Composable
private fun BeatingHeart(bpm: Int, color: Color) {
    val period = (60_000 / bpm.coerceIn(30, 200))
    val t = rememberInfiniteTransition(label = "heart")
    val s by t.animateFloat(
        1f, 1f,
        infiniteRepeatable(keyframes {
            durationMillis = period
            1f at 0
            1.22f at (period * 0.12f).toInt() using Motion.SmoothOut
            0.96f at (period * 0.28f).toInt()
            1.12f at (period * 0.4f).toInt()
            1f at (period * 0.6f).toInt()
        }),
        label = "beat",
    )
    Icon(Icons.Rounded.Favorite, null, tint = color, modifier = Modifier.size(22.dp).graphicsLayer { scaleX = s; scaleY = s })
}

@Composable
private fun AverageCard(title: String, avg: Average?, spark: List<Int>, modifier: Modifier) {
    val c = Bp.colors
    BpCard(modifier) {
        Eyebrow(title)
        Spacer(Modifier.height(6.dp))
        if (avg == null) {
            Text("–", style = MaterialTheme.typography.displaySmall, color = c.muted)
            Text("No readings", style = MaterialTheme.typography.bodySmall, color = c.muted)
        } else {
            Row(verticalAlignment = Alignment.Bottom) {
                RollingNumber(avg.sys, style = MaterialTheme.typography.displaySmall)
                Text("/", style = MaterialTheme.typography.displaySmall, color = c.muted)
                RollingNumber(avg.dia, style = MaterialTheme.typography.displaySmall)
            }
            Text("${avg.count} readings · ${avg.pulse} bpm", style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
        Spacer(Modifier.height(10.dp))
        Sparkline(spark, c.sys, Modifier.fillMaxWidth().height(36.dp))
    }
}

@Composable
private fun TipCard(modifier: Modifier) {
    var i by remember { mutableIntStateOf(LocalDateTime.now().dayOfYear % tips.size) }
    LaunchedEffect(Unit) { while (true) { delay(9_000); i = (i + 1) % tips.size } }
    BpCard(modifier.fillMaxWidth(), onClick = { i = (i + 1) % tips.size }) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(12.dp)).background(Bp.colors.warning.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Lightbulb, null, tint = Bp.colors.warning, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Eyebrow("Measuring tip")
                Spacer(Modifier.height(4.dp))
                androidx.compose.runtime.key(i) {
                    TextReveal(tips[i], style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun EmptyHome(paired: Boolean, onPair: () -> Unit, onSync: () -> Unit) {
    BpCard(Modifier.fillMaxWidth().revealIn(0), padding = PaddingValues(24.dp)) {
        TextReveal(if (paired) "No readings yet" else "Let's connect your monitor", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        AnimatedVisibility(true, enter = fadeIn(tween(400, 300)) + slideInVertically(tween(400, 300)) { it / 3 }, exit = fadeOut()) {
            Column {
                Text(
                    if (paired) "Take a measurement, then tap the island to sync while the monitor is on. With Sync automatically on, it happens by itself."
                    else "Pairing takes about a minute. Hold the monitor's Bluetooth button until -P- blinks.",
                    style = MaterialTheme.typography.bodyMedium, color = Bp.colors.muted,
                )
                Spacer(Modifier.height(18.dp))
                PillButton(if (paired) "Sync now" else "Pair monitor", if (paired) onSync else onPair)
            }
        }
    }
}

@Suppress("unused")
private val linear = LinearEasing

/**
 * Today at a glance: one slot for the morning and one for the evening, each showing the
 * reading taken in that window or what's still to do. No judgement, just whether it's done.
 */
@Composable
private fun TodayCard(today: List<ReadingEntity>, s: Settings, modifier: Modifier = Modifier) {
    val now = LocalDateTime.now()
    val morning = today.filter { it.measuredAt.hour in s.morningStart until s.morningEnd }
    val evening = today.filter { it.measuredAt.hour in s.eveningStart until s.eveningEnd }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TodaySlot(
            Icons.Rounded.WbSunny, "Morning", morning,
            when { now.hour < s.morningStart -> "Later today"; now.hour < s.morningEnd -> "Not yet"; else -> "Missed" },
            Modifier.weight(1f),
        )
        TodaySlot(
            Icons.Rounded.Bedtime, "Evening", evening,
            if (now.hour < s.eveningStart) "From ${"%02d".format(s.eveningStart)}:00" else if (now.hour < s.eveningEnd) "Not yet" else "Missed",
            Modifier.weight(1f),
        )
    }
}

@Composable
private fun TodaySlot(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, list: List<ReadingEntity>, pending: String, modifier: Modifier) {
    val c = Bp.colors
    val done = list.isNotEmpty()
    BpCard(modifier, padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp), radius = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (done) c.success.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (done) Icons.Rounded.Check else icon, null, tint = if (done) c.success else c.muted, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(label, style = MaterialTheme.typography.labelMedium, color = c.muted)
                if (done) {
                    val avgSys = list.map { it.systolic }.average().toInt()
                    val avgDia = list.map { it.diastolic }.average().toInt()
                    Text(
                        "$avgSys/$avgDia" + if (list.size > 1) " ·${list.size}" else "",
                        style = MaterialTheme.typography.titleMedium,
                    )
                } else {
                    Text(pending, style = MaterialTheme.typography.titleSmall, color = c.muted)
                }
            }
        }
    }
}
