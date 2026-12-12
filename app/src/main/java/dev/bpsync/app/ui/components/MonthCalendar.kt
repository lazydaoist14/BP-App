package dev.bpsync.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.bpsync.app.data.ReadingEntity
import dev.bpsync.app.data.Settings
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.motion.pressScale
import dev.bpsync.app.ui.theme.Bp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * Month grid (after affectUI's calendar). Each day shows two small marks: morning on the left,
 * evening on the right, coloured by the reference band of that part of the day's average, or a
 * faint ring when nothing was measured. Months slide side by side (transitions.dev, 250 ms).
 */
@Composable
fun MonthCalendar(
    month: YearMonth,
    days: Map<LocalDate, List<ReadingEntity>>,
    settings: Settings,
    selected: LocalDate?,
    onSelect: (LocalDate) -> Unit,
    onMonth: (YearMonth) -> Unit,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
) {
    val c = Bp.colors
    val measured = (1..month.lengthOfMonth()).count { days[month.atDay(it)]?.isNotEmpty() == true }
    val elapsed = when {
        month.isAfter(YearMonth.from(today)) -> 0
        month == YearMonth.from(today) -> today.dayOfMonth
        else -> month.lengthOfMonth()
    }

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), style = MaterialTheme.typography.titleMedium)
                Text(
                    if (elapsed == 0) "No days yet" else "Measured on $measured of $elapsed days",
                    style = MaterialTheme.typography.bodySmall, color = c.muted,
                )
            }
            IconButton(onClick = { onMonth(month.minusMonths(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month") }
            IconButton(onClick = { onMonth(month.plusMonths(1)) }, enabled = month.isBefore(YearMonth.from(today))) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month")
            }
        }
        Spacer(Modifier.height(8.dp))

        val firstDow = WeekFields.of(Locale.getDefault()).firstDayOfWeek
        val dows = remember(firstDow) { (0..6).map { firstDow.plus(it.toLong()) } }
        Row {
            dows.forEach { d ->
                Text(
                    d.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall, color = c.muted, textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(6.dp))

        AnimatedContent(
            month,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(Motion.FAST, easing = Motion.SmoothOut)) { dir * it / 8 } + fadeIn(tween(Motion.FAST, 40, Motion.SmoothOut))) togetherWith
                    (slideOutHorizontally(tween(Motion.FAST, easing = Motion.SmoothOut)) { -dir * it / 8 } + fadeOut(tween(Motion.QUICK)))
            },
            label = "month",
        ) { m ->
            val lead = ((m.atDay(1).dayOfWeek.value - firstDow.value) + 7) % 7
            val cells = lead + m.lengthOfMonth()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (row in 0 until (cells + 6) / 7) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (col in 0..6) {
                            val n = row * 7 + col - lead + 1
                            if (n < 1 || n > m.lengthOfMonth()) {
                                Spacer(Modifier.weight(1f).aspectRatio(0.86f))
                            } else {
                                val date = m.atDay(n)
                                DayCell(date, days[date].orEmpty(), settings, date == selected, date == today, date.isAfter(today), Modifier.weight(1f)) { onSelect(date) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    readings: List<ReadingEntity>,
    s: Settings,
    selected: Boolean,
    isToday: Boolean,
    future: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val c = Bp.colors
    val interaction = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, Motion.smooth(Motion.FAST), label = "bg")
    val fg by animateColorAsState(
        when { selected -> MaterialTheme.colorScheme.onPrimary; future -> c.muted.copy(alpha = 0.4f); else -> MaterialTheme.colorScheme.onSurface },
        Motion.smooth(Motion.FAST), label = "fg",
    )
    val included = readings.filter { !it.excluded }
    val morning = included.filter { it.measuredAt.hour in s.morningStart until s.morningEnd }
    val evening = included.filter { it.measuredAt.hour in s.eveningStart until s.eveningEnd }
    val other = included - morning.toSet() - evening.toSet()

    fun markColor(list: List<ReadingEntity>): Color? {
        if (list.isEmpty()) return null
        val sys = list.map { it.systolic }.average().toInt()
        val dia = list.map { it.diastolic }.average().toInt()
        return s.guideline.bands.getOrNull(s.guideline.classify(sys, dia))?.let { Color(it.color) } ?: c.sys
    }

    Column(
        modifier
            .aspectRatio(0.86f)
            .pressScale(interaction, Motion.PressSmall)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .then(if (isToday && !selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp)) else Modifier)
            .clickable(interaction, null, enabled = !future, onClick = onClick)
            .semantics { contentDescription = "${date.dayOfMonth}, ${readings.size} readings" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("${date.dayOfMonth}", style = MaterialTheme.typography.titleSmall, color = fg)
        Spacer(Modifier.height(5.dp))
        if (!future) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                // Midday readings count towards the morning mark when there's no morning reading.
                Mark(markColor(morning.ifEmpty { other }), selected)
                Mark(markColor(evening), selected)
            }
        } else Spacer(Modifier.height(7.dp))
    }
}

@Composable
private fun Mark(color: Color?, onPrimary: Boolean) {
    val ring = if (onPrimary) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.45f) else Bp.colors.border
    Box(
        Modifier.size(7.dp).clip(CircleShape)
            .then(if (color != null) Modifier.background(color) else Modifier.border(1.dp, ring, CircleShape)),
    )
}
