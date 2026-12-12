package dev.bpsync.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.theme.Bp

enum class MonitorMode { HOLD_FOR_PAIRING, SHORT_PRESS }

/**
 * A generic upper-arm monitor (original drawing, no brand styling) showing which button to press:
 * a finger presses the Bluetooth button and the display shows "-P-" blinking (pairing) or the
 * Bluetooth symbol blinking (transfer).
 */
@Composable
fun MonitorIllustration(mode: MonitorMode, modifier: Modifier) {
    val c = Bp.colors
    val t = rememberInfiniteTransition(label = "monitor")
    val cycle = if (mode == MonitorMode.HOLD_FOR_PAIRING) 3200 else 2200
    // Finger travel: down, hold (long for pairing), up.
    val press by t.animateFloat(
        0f, 0f,
        infiniteRepeatable(keyframes {
            durationMillis = cycle
            0f at 0
            1f at 300 using Motion.SmoothOut
            1f at (if (mode == MonitorMode.HOLD_FOR_PAIRING) 2200 else 600)
            0f at (if (mode == MonitorMode.HOLD_FOR_PAIRING) 2500 else 900) using Motion.SmoothOut
        }),
        label = "press",
    )
    val blink by t.animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing)), label = "blink")
    val measurer = rememberTextMeasurer()
    val body = if (c.isDark) Color(0xFF2A2A2A) else Color(0xFFF2F2F2)
    val bodyEdge = if (c.isDark) Color(0xFF3A3A3A) else Color(0xFFDADADA)
    val lcd = Color(0xFFC9D6C4)
    val lcdInk = Color(0xFF1E2A1E)

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        // Body
        val bw = w * 0.78f; val bh = h * 0.78f
        val bx = (w - bw) / 2; val by = h * 0.08f
        drawRoundRect(Brush.verticalGradient(listOf(body, bodyEdge), startY = by, endY = by + bh), Offset(bx, by), Size(bw, bh), CornerRadius(bw * 0.12f))
        drawRoundRect(bodyEdge, Offset(bx, by), Size(bw, bh), CornerRadius(bw * 0.12f), style = Stroke(2f))
        // Display
        val dx = bx + bw * 0.12f; val dy = by + bh * 0.1f; val dw = bw * 0.76f; val dh = bh * 0.46f
        drawRoundRect(lcd, Offset(dx, dy), Size(dw, dh), CornerRadius(dw * 0.06f))
        val showGlyph = press > 0.5f && blink < 0.6f || mode == MonitorMode.SHORT_PRESS && press < 0.1f && blink < 0.5f
        if (mode == MonitorMode.HOLD_FOR_PAIRING) {
            if (press > 0.95f && blink < 0.6f) {
                val layout = measurer.measure("-P-", TextStyle(fontSize = (dh / 2.6f).toSp(), fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = lcdInk))
                drawText(layout, topLeft = Offset(dx + (dw - layout.size.width) / 2, dy + (dh - layout.size.height) / 2))
            } else {
                // Idle: faint segments
                val layout = measurer.measure("88:88", TextStyle(fontSize = (dh / 3.4f).toSp(), fontFamily = FontFamily.Monospace, color = lcdInk.copy(alpha = 0.12f)))
                drawText(layout, topLeft = Offset(dx + (dw - layout.size.width) / 2, dy + (dh - layout.size.height) / 2))
            }
        } else if (showGlyph || press > 0.2f) {
            // Bluetooth rune
            val cx = dx + dw / 2; val cy = dy + dh / 2; val s = dh * 0.32f
            if (blink < 0.6f) {
                val p = Path().apply {
                    moveTo(cx - s * 0.45f, cy - s * 0.4f); lineTo(cx + s * 0.45f, cy + s * 0.4f); lineTo(cx, cy + s * 0.85f)
                    lineTo(cx, cy - s * 0.85f); lineTo(cx + s * 0.45f, cy - s * 0.4f); lineTo(cx - s * 0.45f, cy + s * 0.4f)
                }
                drawPath(p, lcdInk, style = Stroke(dh * 0.05f, cap = StrokeCap.Round))
            }
        }
        // Buttons: start (big round) and Bluetooth (small, right)
        val btnY = by + bh * 0.78f
        drawCircle(if (c.isDark) Color(0xFF3B3B3B) else Color.White, bw * 0.11f, Offset(bx + bw * 0.36f, btnY))
        drawCircle(bodyEdge, bw * 0.11f, Offset(bx + bw * 0.36f, btnY), style = Stroke(2f))
        val btCenter = Offset(bx + bw * 0.72f, btnY)
        val pressedScale = 1f - press * 0.12f
        drawCircle(c.dia.copy(alpha = 0.25f + 0.35f * press), bw * 0.085f * pressedScale * (1.4f + 0.3f * press), btCenter)
        drawCircle(c.dia, bw * 0.07f * pressedScale, btCenter)
        // tiny BT rune on the button
        run {
            val s = bw * 0.03f
            val p = Path().apply {
                moveTo(btCenter.x - s * 0.5f, btCenter.y - s * 0.45f); lineTo(btCenter.x + s * 0.5f, btCenter.y + s * 0.45f); lineTo(btCenter.x, btCenter.y + s)
                lineTo(btCenter.x, btCenter.y - s); lineTo(btCenter.x + s * 0.5f, btCenter.y - s * 0.45f); lineTo(btCenter.x - s * 0.5f, btCenter.y + s * 0.45f)
            }
            drawPath(p, Color.White, style = Stroke(2.2f, cap = StrokeCap.Round))
        }
        // Finger (rounded capsule coming from below)
        val fingerW = bw * 0.13f
        val travel = h * 0.12f
        val tipY = btCenter.y - fingerW * 0.1f + (1f - press) * travel
        val fingerColor = if (c.isDark) Color(0xFFD9B8A0) else Color(0xFFE8C4AA)
        drawRoundRect(fingerColor, Offset(btCenter.x - fingerW / 2, tipY), Size(fingerW, h - tipY + fingerW), CornerRadius(fingerW / 2))
        drawRoundRect(fingerColor.copy(alpha = 0.6f), Offset(btCenter.x - fingerW * 0.3f, tipY + fingerW * 0.12f), Size(fingerW * 0.6f, fingerW * 0.45f), CornerRadius(fingerW * 0.2f))
        // Hold timer arc for pairing
        if (mode == MonitorMode.HOLD_FOR_PAIRING && press > 0.98f) {
            val sweep = 360f * ((blink * 0 + 1f).coerceAtMost(1f))
            drawArc(c.warning, -90f, sweep, false, Offset(btCenter.x - bw * 0.13f, btCenter.y - bw * 0.13f), Size(bw * 0.26f, bw * 0.26f), style = Stroke(3f, cap = StrokeCap.Round))
        }
    }
}

@Suppress("unused")
private val textSize = 12.sp
