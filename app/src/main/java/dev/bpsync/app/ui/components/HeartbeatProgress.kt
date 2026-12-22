package dev.bpsync.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.exp

private const val BEATS = 4

/** Height of the line above its baseline at [t] (0..1) of one beat; 1 is the tall spike. */
internal fun heartbeat(t: Float): Float {
    fun bump(centre: Float, width: Float, height: Float): Float {
        val d = (t - centre) / width
        return height * exp(-d * d)
    }
    return bump(0.24f, 0.045f, 0.14f) - bump(0.385f, 0.014f, 0.19f) + bump(0.42f, 0.016f, 1f) -
        bump(0.455f, 0.016f, 0.38f) + bump(0.66f, 0.06f, 0.24f)
}

/**
 * Progress drawn as a heartbeat line that fills from left to right, with nothing shown ahead of it.
 * Decoration only: the monitor records no ECG, so the shape is fixed and must never follow a
 * reading's pulse or flags, or be labelled as one.
 */
@Composable
fun HeartbeatProgress(progress: Float, modifier: Modifier = Modifier) {
    val glow by rememberInfiniteTransition(label = "heartbeat")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(520, easing = LinearEasing), RepeatMode.Reverse), label = "glow")
    val p = progress.coerceIn(0f, 1f)
    Spacer(
        modifier
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(p, 0f..1f) }
            .drawWithCache {
                val base = size.height * 0.66f
                val amp = size.height * 0.54f
                fun y(x: Float) = base - amp * heartbeat(x / size.width * BEATS % 1f)
                val line = Path().apply {
                    moveTo(0f, y(0f))
                    val step = 0.75.dp.toPx()
                    var x = step
                    while (x <= size.width) { lineTo(x, y(x)); x += step }
                }
                val brush = Brush.horizontalGradient(listOf(Color(0xFF2FD4E3), Color(0xFF8E7CF0)))
                val stroke = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                onDrawBehind {
                    val x = size.width * p.coerceAtLeast(0.01f)
                    // Room on the other sides so the clip only cuts at the leading edge.
                    clipRect(left = -stroke.width, top = -stroke.width, right = x, bottom = size.height + stroke.width) {
                        drawPath(line, brush, style = stroke)
                    }
                    val head = Offset(x, y(x))
                    drawCircle(Color.White.copy(alpha = 0.2f), (6 + 1.5f * glow).dp.toPx(), head)
                    drawCircle(Color.White, (2.6f + 0.6f * glow).dp.toPx(), head)
                }
            },
    )
}
