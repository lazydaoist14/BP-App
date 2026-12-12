package dev.bpsync.app.ui.motion

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

private val blurSupported = Build.VERSION.SDK_INT >= 31

private fun blurOrNull(px: Float) = if (blurSupported && px > 0.5f) BlurEffect(px, px, TileMode.Decal) else null

/** Springy press feedback (beUI `whileTap` scale). */
fun Modifier.pressScale(interaction: MutableInteractionSource, pressed: Float = Motion.PressLarge): Modifier = composed {
    val isPressed by interaction.collectIsPressedAsState()
    val s = remember { Animatable(1f) }
    LaunchedEffect(isPressed) { s.animateTo(if (isPressed) pressed else 1f, Motion.press()) }
    graphicsLayer { scaleX = s.value; scaleY = s.value }
}

/**
 * Staggered entrance: rise, fade and un-blur (affectUI text reveal: 700 ms, 40 ms stagger,
 * 8 px blur, reveal curve). Runs once per composition.
 */
fun Modifier.revealIn(
    index: Int = 0,
    rise: Dp = Motion.DistanceMedium,
    blur: Dp = Motion.BlurLarge,
    duration: Int = 700,
    stagger: Int = Motion.STAGGER,
    baseDelay: Int = 0,
): Modifier = composed {
    val inspecting = LocalInspectionMode.current
    val p = remember { Animatable(if (inspecting) 1f else 0f) }
    val density = LocalDensity.current
    LaunchedEffect(Unit) {
        if (!inspecting) p.animateTo(1f, tween(duration, baseDelay + index.coerceAtMost(12) * stagger, Motion.Reveal))
    }
    val risePx = with(density) { rise.toPx() }
    val blurPx = with(density) { blur.toPx() }
    graphicsLayer {
        val v = p.value
        alpha = v
        translationY = (1f - v) * risePx
        renderEffect = blurOrNull((1f - v) * blurPx)
    }
}

/** affectUI-style text reveal, word by word. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TextReveal(text: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current, color: Color = Color.Unspecified, baseDelay: Int = 0) {
    FlowRow(modifier) {
        text.split(" ").forEachIndexed { i, word ->
            Text(
                "$word ", style = style, color = color,
                modifier = Modifier.revealIn(index = i, rise = 10.dp, baseDelay = baseDelay),
            )
        }
    }
}

/**
 * Digits that roll individually when the value changes (beUI digit swap: 180 ms per glyph,
 * 45 % travel, 6 ms stagger, ease-out). Direction follows the change.
 */
@Composable
fun RollingNumber(value: Int, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current, color: Color = LocalContentColor.current) {
    val text = value.toString()
    var previous by remember { mutableStateOf(value) }
    val up = value >= previous
    LaunchedEffect(value) { previous = value }
    Row(modifier) {
        text.forEachIndexed { pos, ch ->
            // Key slots from the right so units stay units when the digit count changes.
            val slot = text.length - pos
            androidx.compose.runtime.key(slot) {
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        val delay = pos * 6
                        (slideInVertically(tween(180, delay, Motion.EaseOut)) { h -> if (up) (h * 0.45f).toInt() else -(h * 0.45f).toInt() } +
                            fadeIn(tween(180, delay, Motion.EaseOut))) togetherWith
                            (slideOutVertically(tween(180, delay, Motion.EaseOut)) { h -> if (up) -(h * 0.45f).toInt() else (h * 0.45f).toInt() } +
                                fadeOut(tween(120, delay, Motion.EaseOut)))
                    },
                    label = "digit",
                ) { c -> Text(c.toString(), style = style, color = color) }
            }
        }
    }
}

/** Counts up to [value] (affectUI number ticker: 900 ms, ease-out-quart), then follows changes. */
@Composable
fun TickerNumber(value: Int, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current, color: Color = LocalContentColor.current, duration: Int = 900) {
    val inspecting = LocalInspectionMode.current
    val anim = remember { Animatable(if (inspecting) value.toFloat() else 0f) }
    LaunchedEffect(value) { if (!inspecting) anim.animateTo(value.toFloat(), tween(duration, easing = Motion.OutQuart)) else anim.snapTo(value.toFloat()) }
    Text(anim.value.toInt().toString(), modifier = modifier, style = style, color = color)
}

/** A highlight band sweeping across text (2 s linear, band 400 %). */
@Composable
fun ShimmerText(text: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current, base: Color, highlight: Color) {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2000, easing = LinearEasing)), label = "x")
    Text(
        text, modifier = modifier,
        style = style.copy(
            brush = Brush.linearGradient(
                colorStops = arrayOf(0f to base, 0.4f to base, 0.5f to highlight, 0.6f to base, 1f to base),
                start = Offset(-1200f + 2400f * x, 0f), end = Offset(-400f + 2400f * x, 0f),
                tileMode = TileMode.Clamp,
            ),
        ),
    )
}

/**
 * transitions.dev success check: the circle bobs up 40 px with a soft bounce while un-rotating
 * from 80°, un-blurring from 10 px and fading in (500 ms); the tick draws 80 ms later.
 */
@Composable
fun SuccessCheck(modifier: Modifier = Modifier, color: Color, size: Dp = 64.dp, onDone: () -> Unit = {}) {
    val start = if (LocalInspectionMode.current) 1f else 0f
    val body = remember { Animatable(start) }
    val bob = remember { Animatable(start) }
    val path = remember { Animatable(start) }
    LaunchedEffect(Unit) {
        if (start == 1f) return@LaunchedEffect
        launch { bob.animateTo(1f, tween(Motion.VERY_SLOW, easing = Motion.BounceSoft)) }
        launch { path.animateTo(1f, tween(Motion.VERY_SLOW, Motion.MICRO, Motion.SmoothOut)) }
        body.animateTo(1f, tween(Motion.VERY_SLOW, easing = Motion.SmoothOut))
        delay(Motion.MICRO.toLong())
        onDone()
    }
    val density = LocalDensity.current
    val bobPx = with(density) { 40.dp.toPx() }
    val blurPx = with(density) { 10.dp.toPx() }
    Canvas(
        modifier.size(size).graphicsLayer {
            alpha = body.value
            rotationZ = 80f * (1f - body.value)
            translationY = bobPx * (1f - bob.value)
            renderEffect = blurOrNull(blurPx * (1f - body.value))
        },
    ) {
        drawCircle(color)
        val p = Path().apply {
            moveTo(this@Canvas.size.width * 0.28f, this@Canvas.size.height * 0.52f)
            lineTo(this@Canvas.size.width * 0.44f, this@Canvas.size.height * 0.67f)
            lineTo(this@Canvas.size.width * 0.73f, this@Canvas.size.height * 0.36f)
        }
        val m = PathMeasure().apply { setPath(p, false) }
        val seg = Path()
        m.getSegment(0f, m.length * path.value, seg, true)
        drawPath(seg, Color.White, style = Stroke(width = this.size.width * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * transitions.dev error shake: 6 px out, back past centre, 4 px overshoot, settle. Re-runs
 * whenever [trigger] changes to a non-null value.
 */
fun Modifier.shake(trigger: Any?): Modifier = composed {
    val x = remember { Animatable(0f) }
    val density = LocalDensity.current
    val d = with(density) { Motion.DistanceSmall.toPx() }
    val o = with(density) { 4.dp.toPx() }
    LaunchedEffect(trigger) {
        if (trigger == null) return@LaunchedEffect
        x.snapTo(0f)
        x.animateTo(0f, keyframes {
            durationMillis = 280
            d at 80 using Motion.SmoothOut
            -d at 160 using Motion.SmoothOut
            o at 220 using Motion.SmoothOut
            0f at 280 using Motion.SmoothOut
        })
    }
    graphicsLayer { translationX = x.value }
}

/** transitions.dev skeleton pulse: opacity 1 → 0.5 → 1 over 1000 ms. */
@Composable
fun Skeleton(modifier: Modifier, color: Color, radius: Dp = 12.dp) {
    val t = rememberInfiniteTransition(label = "skeleton")
    val a by t.animateFloat(1f, 0.5f, infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "a")
    Box(modifier.graphicsLayer { alpha = a }.background(color, RoundedCornerShape(radius)))
}

/** Expanding rings for "searching for your monitor". */
@Composable
fun RadarRings(modifier: Modifier, color: Color, rings: Int = 3, period: Int = 2400) {
    val t = rememberInfiniteTransition(label = "radar")
    val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(period, easing = LinearEasing)), label = "phase")
    Canvas(modifier) {
        val maxR = size.minDimension / 2
        repeat(rings) { i ->
            val p = (phase + i / rings.toFloat()) % 1f
            val eased = Motion.SmoothOut.transform(p)
            drawCircle(color.copy(alpha = (1f - p) * 0.45f), radius = maxR * (0.25f + 0.75f * eased), style = Stroke(width = 2.dp.toPx()))
        }
        drawCircle(color.copy(alpha = 0.12f), radius = maxR * 0.25f)
    }
}

/**
 * A slow, soft gradient that drifts behind hero cards. Three radial blobs orbit on co-prime
 * periods so the pattern never visibly repeats.
 */
fun Modifier.driftingGradient(colors: List<Color>, base: Color): Modifier = composed {
    val t = rememberInfiniteTransition(label = "drift")
    val a by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(17_000, easing = LinearEasing)), label = "a")
    val b by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(23_000, easing = LinearEasing)), label = "b")
    drawWithCache {
        onDrawBehind {
            drawRect(base)
            val w = size.width; val h = size.height
            val centers = listOf(
                Offset(w * (0.25f + 0.15f * cos(a)), h * (0.3f + 0.2f * sin(a))),
                Offset(w * (0.8f + 0.12f * sin(b)), h * (0.25f + 0.2f * cos(b))),
                Offset(w * (0.55f + 0.2f * cos(a + b)), h * (0.95f + 0.1f * sin(b))),
            )
            centers.forEachIndexed { i, c ->
                val col = colors[i % colors.size]
                drawCircle(
                    Brush.radialGradient(listOf(col.copy(alpha = 0.55f), col.copy(alpha = 0f)), center = c, radius = size.maxDimension * 0.5f),
                    radius = size.maxDimension * 0.5f, center = c,
                )
            }
        }
    }
}

/**
 * A 0→1 entrance value that plays once on first composition. In previews and snapshots it
 * starts finished, since no frames are advanced there.
 */
@Composable
fun rememberEntrance(spec: androidx.compose.animation.core.AnimationSpec<Float>): Animatable<Float, androidx.compose.animation.core.AnimationVector1D> {
    val inspecting = LocalInspectionMode.current
    val a = remember { Animatable(if (inspecting) 1f else 0f) }
    LaunchedEffect(Unit) { if (!inspecting) a.animateTo(1f, spec) }
    return a
}

/** A dot that breathes (status indicator). */
@Composable
fun PulseDot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp) {
    val t = rememberInfiniteTransition(label = "dot")
    val s by t.animateFloat(1f, 2.4f, infiniteRepeatable(tween(1200, easing = Motion.SmoothOut)), label = "s")
    val a by t.animateFloat(0.5f, 0f, infiniteRepeatable(tween(1200, easing = Motion.SmoothOut)), label = "a")
    Box(modifier.size(size * 2.4f), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).graphicsLayer { scaleX = s; scaleY = s; alpha = a }.background(color, RoundedCornerShape(50)))
        Box(Modifier.size(size).background(color, RoundedCornerShape(50)))
    }
}

@Suppress("unused")
private fun Size.center() = Offset(width / 2, height / 2)
