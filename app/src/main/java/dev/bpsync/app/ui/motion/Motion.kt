package dev.bpsync.app.ui.motion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.pow

/**
 * Motion tokens ported from the libraries this app's motion is modelled on, re-implemented for
 * Compose (no code is copied; only the published timing values are used):
 *
 * - transitions.dev: duration, distance, blur and scale scales, "smooth-out" and bounce curves,
 *   tabs sliding (250 ms), page side-by-side (250 ms, 8 px, blur 3 px), success check (500 ms,
 *   rotate 80°, blur 10 px, 40 px bob), error shake (6 px, overshoot 4 px), skeleton pulse
 *   (1000 ms, min 0.5) and reveal (400 ms, blur 3.5 px).
 * - beUI: ease-out / ease-in-out / drawer curves, digit swap (180 ms, 45 % travel, 6 ms stagger),
 *   island spring (0.45 s, bounce 0.08), press scale 0.92, content blur-in (opacity 180 ms,
 *   blur 220 ms, delay 50 ms), drawer (500 ms).
 * - affectUI: number ticker (900 ms, ease-out-quart, column enter 450 ms from −35 %), text reveal
 *   (700 ms, 40 ms stagger, 8 px blur), shimmer (2 s linear sweep).
 */
object Motion {
    // ---- easing ----
    /** transitions.dev `--ease-smooth-out`; also affectUI's number ticker. */
    val SmoothOut: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
    /** beUI `--ease-out` (expo-like). */
    val EaseOut: Easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    /** beUI `--ease-in-out`. */
    val EaseInOut: Easing = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)
    /** beUI `--ease-drawer`. */
    val Drawer: Easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
    /** transitions.dev `--ease-bounce`. */
    val Bounce: Easing = CubicBezierEasing(0.34f, 1.36f, 0.64f, 1f)
    /** transitions.dev success-check bob curve. */
    val BounceSoft: Easing = CubicBezierEasing(0.34f, 1.35f, 0.64f, 1f)
    /** affectUI text-reveal curve. */
    val Reveal: Easing = CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f)
    /** affectUI number ticker: 1 − (1 − t)^4. */
    val OutQuart: Easing = Easing { t -> 1f - (1f - t).pow(4) }

    // ---- durations (ms), transitions.dev scale ----
    const val MICRO = 80
    const val QUICK = 150
    const val FAST = 250
    const val MEDIUM = 350
    const val SLOW = 400
    const val VERY_SLOW = 500
    const val STAGGER = 40

    // ---- distances / blur / scale, transitions.dev scale ----
    val DistanceMicro = 4.dp
    val DistanceSmall = 6.dp
    val DistanceBase = 8.dp
    val DistanceMedium = 12.dp
    val DistanceLarge = 30.dp
    val BlurSmall = 2.dp
    val BlurMedium = 3.dp
    val BlurLarge = 8.dp
    const val ScaleTiny = 0.99f
    const val ScaleSmall = 0.98f
    const val ScaleMedium = 0.97f
    const val ScaleLarge = 0.96f

    /** beUI's whileTap scale for small controls; 0.97 for large surfaces. */
    const val PressSmall = 0.92f
    const val PressLarge = 0.97f

    fun <T> smooth(duration: Int = FAST, delay: Int = 0): FiniteAnimationSpec<T> = tween(duration, delay, SmoothOut)

    /**
     * Converts a framer-motion style spring (perceptual `duration` in seconds and `bounce`) into a
     * Compose spring: damping ratio = 1 − bounce, stiffness = (2π / duration)².
     */
    fun <T> bounceSpring(durationSec: Float, bounce: Float, visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
        val omega = 2 * PI / durationSec
        return spring(
            dampingRatio = (1f - bounce).coerceIn(0.05f, 1f),
            stiffness = (omega * omega).toFloat(),
            visibilityThreshold = visibilityThreshold,
        )
    }

    /** beUI island / toast spring. */
    fun <T> island(): FiniteAnimationSpec<T> = bounceSpring(0.45f, 0.08f)
    /** beUI tab shell spring. */
    fun <T> shell(): FiniteAnimationSpec<T> = bounceSpring(0.58f, 0.06f)
    /** Press feedback. */
    fun <T> press(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow * 2)
}
