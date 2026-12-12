package dev.bpsync.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bpsync.app.stats.Band
import dev.bpsync.app.stats.DayPoint
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.theme.Bp
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM")
private val axisFmt = DateTimeFormatter.ofPattern("d MMM")

/** Smooth path through points (monotone-ish cubic, tension 0.2). */
private fun smoothPath(pts: List<Offset>): Path = Path().apply {
    if (pts.isEmpty()) return@apply
    moveTo(pts[0].x, pts[0].y)
    for (i in 1 until pts.size) {
        val p0 = pts[(i - 2).coerceAtLeast(0)]; val p1 = pts[i - 1]; val p2 = pts[i]; val p3 = pts[(i + 1).coerceAtMost(pts.size - 1)]
        val t = 0.2f
        cubicTo(
            p1.x + (p2.x - p0.x) * t, p1.y + (p2.y - p0.y) * t,
            p2.x - (p3.x - p1.x) * t, p2.y - (p3.y - p1.y) * t,
            p2.x, p2.y,
        )
    }
}

/**
 * Daily averages for systolic and diastolic with a soft band between them, optional reference
 * lines, a draw-in animation (900 ms, smooth-out) and a scrubber with haptic ticks.
 */
@Composable
fun TrendChart(
    days: List<DayPoint>,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    reference: Pair<Int, Int>? = null,
    target: Pair<Int, Int>? = null,
    showPulse: Boolean = false,
) {
    val c = Bp.colors
    val muted = c.muted
    val grid = c.border
    val draw = rememberIntro()
    LaunchedEffect(days.size, days.firstOrNull()?.date, days.lastOrNull()?.date) {
        draw.replay(tween(900, easing = Motion.SmoothOut))
    }
    var scrub by remember { mutableStateOf<Int?>(null) }
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 10.sp, color = muted)

    if (days.size < 2) {
        Box(modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
            Text("The trend appears after readings on two different days", color = muted, style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    Column(modifier) {
        // Scrub readout
        val sel = scrub?.let { days.getOrNull(it) }
        Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
            if (sel != null) {
                Column(Modifier.weight(1f)) {
                    Text(sel.date.format(dayFmt), style = MaterialTheme.typography.labelMedium, color = muted)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("${sel.sys.roundToInt()}", style = MaterialTheme.typography.titleLarge, color = c.sys)
                        Text("/", style = MaterialTheme.typography.titleLarge, color = muted)
                        Text("${sel.dia.roundToInt()}", style = MaterialTheme.typography.titleLarge, color = c.dia)
                        Spacer(Modifier.width(8.dp))
                        Text("${sel.pulse.roundToInt()} bpm · ${sel.count} reading${if (sel.count == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = muted, modifier = Modifier.padding(bottom = 4.dp))
                    }
                }
            } else {
                Legend(listOf("Systolic" to c.sys, "Diastolic" to c.dia) + if (showPulse) listOf("Pulse" to c.pulse) else emptyList())
            }
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(height)
                .pointerInput(days) {
                    fun indexAt(x: Float): Int {
                        val left = 30.dp.toPx()
                        val w = size.width - left
                        return (((x - left) / w) * (days.size - 1)).roundToInt().coerceIn(0, days.size - 1)
                    }
                    detectHorizontalDragGestures(
                        onDragStart = { scrub = indexAt(it.x); haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onDragEnd = { scrub = null },
                        onDragCancel = { scrub = null },
                    ) { change, _ ->
                        val i = indexAt(change.position.x)
                        if (i != scrub) { scrub = i; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                    }
                }
                .pointerInput(days) {
                    detectTapGestures(onPress = {
                        val left = 30.dp.toPx()
                        val w = size.width - left
                        scrub = (((it.x - left) / w) * (days.size - 1)).roundToInt().coerceIn(0, days.size - 1)
                        tryAwaitRelease()
                        scrub = null
                    })
                },
        ) {
            val left = 30.dp.toPx()
            val bottom = size.height - 18.dp.toPx()
            val top = 6.dp.toPx()
            val vals = days.flatMap { listOf(it.sys, it.dia) + if (showPulse) listOf(it.pulse) else emptyList() } +
                listOfNotNull(reference?.first?.toDouble(), reference?.second?.toDouble(), target?.first?.toDouble(), target?.second?.toDouble())
            val lo = floor((vals.min() - 6) / 10) * 10
            val hi = ceil((vals.max() + 6) / 10) * 10
            fun x(i: Int) = left + i * (size.width - left) / (days.size - 1)
            fun y(v: Double) = (bottom - (v - lo) / (hi - lo) * (bottom - top)).toFloat()

            // grid
            val step = if (hi - lo > 80) 20 else 10
            var v = lo
            while (v <= hi) {
                drawLine(grid, Offset(left, y(v)), Offset(size.width, y(v)), 1.dp.toPx())
                label(measurer, "${v.roundToInt()}", Offset(0f, y(v) - 7.dp.toPx()), labelStyle)
                v += step
            }
            label(measurer, days.first().date.format(axisFmt), Offset(left, bottom + 4.dp.toPx()), labelStyle)
            val lastLabel = days.last().date.format(axisFmt)
            val lw = measurer.measure(lastLabel, labelStyle).size.width
            label(measurer, lastLabel, Offset(size.width - lw, bottom + 4.dp.toPx()), labelStyle)

            val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
            reference?.let { (rs, rd) ->
                drawLine(c.sys.copy(alpha = 0.35f), Offset(left, y(rs.toDouble())), Offset(size.width, y(rs.toDouble())), 1.dp.toPx(), pathEffect = dash)
                drawLine(c.dia.copy(alpha = 0.35f), Offset(left, y(rd.toDouble())), Offset(size.width, y(rd.toDouble())), 1.dp.toPx(), pathEffect = dash)
            }
            target?.let { (ts, td) ->
                drawLine(c.success.copy(alpha = 0.6f), Offset(left, y(ts.toDouble())), Offset(size.width, y(ts.toDouble())), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f, 6f)), cap = StrokeCap.Round)
                drawLine(c.success.copy(alpha = 0.6f), Offset(left, y(td.toDouble())), Offset(size.width, y(td.toDouble())), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f, 6f)), cap = StrokeCap.Round)
            }

            val sysPts = days.mapIndexed { i, d -> Offset(x(i), y(d.sys)) }
            val diaPts = days.mapIndexed { i, d -> Offset(x(i), y(d.dia)) }
            val revealX = left + (size.width - left) * draw.value

            clipRect(right = revealX) {
                // band between the two lines
                val band = Path().apply {
                    addPath(smoothPath(sysPts))
                    diaPts.reversed().forEach { lineTo(it.x, it.y) }
                    close()
                }
                drawPath(band, Brush.verticalGradient(listOf(c.sys.copy(alpha = 0.14f), c.dia.copy(alpha = 0.10f)), startY = top, endY = bottom))
                if (showPulse) {
                    drawPath(smoothPath(days.mapIndexed { i, d -> Offset(x(i), y(d.pulse)) }), c.pulse.copy(alpha = 0.7f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
                }
                drawPath(smoothPath(diaPts), c.dia, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawPath(smoothPath(sysPts), c.sys, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (days.size <= 40) {
                    sysPts.forEach { drawCircle(c.sys, 3.dp.toPx(), it) }
                    diaPts.forEach { drawCircle(c.dia, 3.dp.toPx(), it) }
                }
            }

            scrub?.let { i ->
                val px = x(i)
                drawLine(muted.copy(alpha = 0.5f), Offset(px, top), Offset(px, bottom), 1.dp.toPx())
                listOf(sysPts[i] to c.sys, diaPts[i] to c.dia).forEach { (p, col) ->
                    drawCircle(col.copy(alpha = 0.2f), 10.dp.toPx(), p)
                    drawCircle(col, 5.dp.toPx(), p)
                    drawCircle(Color.White, 2.dp.toPx(), p)
                }
            }
        }
    }
}

private fun DrawScope.label(m: TextMeasurer, text: String, at: Offset, style: TextStyle) {
    drawText(m, text, at, style)
}

@Composable
fun Legend(items: List<Pair<String, Color>>, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        items.forEach { (l, col) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(col, 8.dp)
                Spacer(Modifier.width(6.dp))
                Text(l, style = MaterialTheme.typography.labelMedium, color = Bp.colors.muted)
            }
        }
    }
}

/** Tiny line of recent systolic values, drawn in on appear. */
@Composable
fun Sparkline(values: List<Int>, color: Color, modifier: Modifier = Modifier) {
    val p = rememberIntro()
    LaunchedEffect(values) { p.replay(tween(1100, easing = Motion.SmoothOut)) }
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val lo = values.min() - 4f
        val hi = values.max() + 4f
        val pts = values.mapIndexed { i, v -> Offset(i * size.width / (values.size - 1), size.height - (v - lo) / (hi - lo) * size.height) }
        val path = smoothPath(pts)
        val m = PathMeasure().apply { setPath(path, false) }
        val seg = Path()
        m.getSegment(0f, m.length * p.value, seg, true)
        val fill = Path().apply { addPath(path); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        clipRect(right = size.width * p.value) {
            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.25f), color.copy(alpha = 0f))))
        }
        drawPath(seg, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (p.value > 0.98f) {
            drawCircle(color.copy(alpha = 0.25f), 6.dp.toPx(), pts.last())
            drawCircle(color, 3.dp.toPx(), pts.last())
        }
    }
}

/** Stacked bar of readings per reference band, segments grow in. */
@Composable
fun DistributionBar(bands: List<Band>, counts: List<Int>, modifier: Modifier = Modifier) {
    val total = counts.sum().coerceAtLeast(1)
    val grow by animateFloatAsState(1f, tween(900, easing = Motion.SmoothOut), label = "grow")
    val start = rememberIntro()
    LaunchedEffect(counts) { start.replay(tween(900, easing = Motion.SmoothOut)) }
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(50))) {
            var x = 0f
            val gap = 2.dp.toPx()
            bands.forEachIndexed { i, b ->
                val w = size.width * counts[i] / total * start.value * grow
                if (w > 0f) {
                    drawRoundRect(Color(b.color), Offset(x, 0f), Size((w - gap).coerceAtLeast(0f), size.height), CornerRadius(4.dp.toPx()))
                    x += w
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        bands.forEachIndexed { i, b ->
            val pct = (100.0 * counts[i] / total).roundToInt()
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Dot(Color(b.color), 10.dp)
                Spacer(Modifier.width(10.dp))
                Text(b.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text("${counts[i]}", style = MaterialTheme.typography.bodyMedium, color = Bp.colors.muted)
                Spacer(Modifier.width(12.dp))
                Text("$pct%", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(42.dp))
            }
        }
    }
}

/** 24 bars of mean systolic by hour; empty hours stay as faint ticks. */
@Composable
fun HourStrip(hourly: List<Double?>, color: Color, modifier: Modifier = Modifier) {
    val p = rememberIntro()
    LaunchedEffect(hourly) { p.replay(tween(800, easing = Motion.SmoothOut)) }
    val muted = Bp.colors.muted
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontSize = 9.sp, color = muted)
    Canvas(modifier.fillMaxWidth().height(96.dp)) {
        val present = hourly.filterNotNull()
        val lo = (present.minOrNull() ?: 100.0) - 12
        val hi = (present.maxOrNull() ?: 140.0) + 4
        val chartH = size.height - 16.dp.toPx()
        val bw = size.width / 24f
        hourly.forEachIndexed { h, v ->
            val x = h * bw
            if (v != null) {
                val bh = ((v - lo) / (hi - lo) * chartH).toFloat().coerceAtLeast(3f) * p.value
                val strength = ((v - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f)
                drawRoundRect(
                    color.copy(alpha = 0.3f + 0.7f * strength),
                    Offset(x + 2f, chartH - bh), Size(bw - 4f, bh), CornerRadius(3.dp.toPx()),
                )
            } else {
                drawRoundRect(muted.copy(alpha = 0.15f), Offset(x + 2f, chartH - 3f), Size(bw - 4f, 3f), CornerRadius(2f))
            }
            if (h % 6 == 0) drawText(measurer, "%02d".format(h), Offset(x, chartH + 3.dp.toPx()), style)
        }
    }
}

/** Two horizontal bars comparing morning and evening averages. */
@Composable
fun CompareBars(rows: List<Triple<String, Int?, Int?>>, maxValue: Int = 180, modifier: Modifier = Modifier) {
    val c = Bp.colors
    val p = rememberIntro()
    LaunchedEffect(rows) { p.replay(tween(800, easing = Motion.SmoothOut)) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        rows.forEach { (label, sys, dia) ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    Text(if (sys != null) "$sys/$dia" else "–", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(6.dp))
                listOf(sys to c.sys, dia to c.dia).forEach { (v, col) ->
                    Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).height(8.dp).clip(RoundedCornerShape(50)).background(col.copy(alpha = 0.12f))) {
                        if (v != null) Box(Modifier.fillMaxWidth((v / maxValue.toFloat()).coerceIn(0f, 1f) * p.value).height(8.dp).clip(RoundedCornerShape(50)).background(col))
                    }
                }
            }
        }
    }
}

/** Intro progress 0 → 1 that is already finished in previews and snapshot tests. */
class Intro(private val anim: Animatable<Float, AnimationVector1D>, private val static: Boolean) {
    val value: Float get() = anim.value
    suspend fun replay(spec: AnimationSpec<Float>) {
        if (static) return
        anim.snapTo(0f)
        anim.animateTo(1f, spec)
    }
}

@Composable
private fun rememberIntro(): Intro {
    val inspecting = LocalInspectionMode.current
    return remember { Intro(Animatable(if (inspecting) 1f else 0f), inspecting) }
}
