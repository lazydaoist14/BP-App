package dev.bpsync.app.ui.screens

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.bpsync.app.data.ReadingRepository
import dev.bpsync.app.data.SettingsRepository
import dev.bpsync.app.ui.components.PillButton
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.motion.TextReveal
import dev.bpsync.app.ui.motion.driftingGradient
import dev.bpsync.app.ui.motion.rememberEntrance
import dev.bpsync.app.ui.theme.Bp
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.absoluteValue
import kotlin.math.sin

@HiltViewModel
class OnboardingViewModel @Inject constructor(private val settings: SettingsRepository, private val repo: ReadingRepository) : ViewModel() {
    fun finish(demo: Boolean, then: () -> Unit) = viewModelScope.launch {
        repo.ensureDefaultProfiles()
        settings.update { it.copy(onboarded = true, demoMode = demo || it.demoMode) }
        then()
    }
}

private data class Page(val eyebrow: String, val title: String, val body: String)

private val pages = listOf(
    Page("Sync", "Your readings, every time.", "One tap pulls every reading from your monitor. Nothing gets lost, even if a sync is interrupted."),
    Page("Private", "Yours alone. No account.", "Readings stay on this phone. Back them up to a file you control, encrypted with your own password."),
    Page("Insight", "Ready for your doctor.", "Morning and evening averages, trends and a clean PDF report you can share in seconds."),
)

@Composable
fun OnboardingScreen(onPair: () -> Unit, onDemo: () -> Unit, vm: OnboardingViewModel = hiltViewModel()) {
    OnboardingContent(onPair = { vm.finish(false, onPair) }, onDemo = { vm.finish(true, onDemo) })
}

@Composable
fun OnboardingContent(onPair: () -> Unit, onDemo: () -> Unit, initialPage: Int = 0) {
    val pager = rememberPagerState(initialPage) { pages.size }
    val scope = rememberCoroutineScope()
    val c = Bp.colors

    Box(Modifier.fillMaxSize().driftingGradient(listOf(c.sys.copy(alpha = 0.28f), c.pulse.copy(alpha = 0.26f), c.dia.copy(alpha = 0.3f)), MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp)) {
            HorizontalPager(pager, Modifier.weight(1f)) { i ->
                val offset = (pager.currentPage - i + pager.currentPageOffsetFraction).absoluteValue
                Column(
                    Modifier.fillMaxSize().graphicsLayer {
                        alpha = 1f - offset.coerceIn(0f, 1f) * 0.6f
                        val s = 1f - offset.coerceIn(0f, 1f) * 0.06f
                        scaleX = s; scaleY = s
                    }.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) {
                    // Landscape phones have room for the words or the picture, not both.
                    if (LocalConfiguration.current.screenHeightDp >= 480) {
                        Box(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1.2f), contentAlignment = Alignment.Center) {
                            when (i) {
                                0 -> PulseArt(Modifier.fillMaxSize(0.9f))
                                1 -> LockArt(Modifier.fillMaxSize(0.7f))
                                else -> BarsArt(Modifier.fillMaxSize(0.8f))
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                    if (pager.currentPage == i) {
                        Text(pages[i].eyebrow.uppercase(), style = MaterialTheme.typography.labelSmall, color = c.muted)
                        Spacer(Modifier.height(8.dp))
                        TextReveal(pages[i].title, style = MaterialTheme.typography.headlineLarge)
                        Spacer(Modifier.height(12.dp))
                        TextReveal(pages[i].body, style = MaterialTheme.typography.bodyLarge, color = c.muted, baseDelay = 220)
                    }
                }
            }
            // Indicator: active dot stretches (spring)
            Row(Modifier.padding(vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(pages.size) { i ->
                    val w by animateDpAsState(if (pager.currentPage == i) 26.dp else 8.dp, Motion.island(), label = "dot")
                    Box(Modifier.height(8.dp).width(w).clip(RoundedCornerShape(50)).background(if (pager.currentPage == i) MaterialTheme.colorScheme.onSurface else c.borderStrong))
                }
            }
            if (pager.currentPage < pages.size - 1) {
                PillButton("Next", { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, Modifier.fillMaxWidth())
                TextButton(onClick = { scope.launch { pager.animateScrollToPage(pages.size - 1) } }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Skip") }
            } else {
                PillButton("Pair my monitor", onPair, Modifier.fillMaxWidth())
                TextButton(onClick = onDemo, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Try it with a demo monitor") }
            }
        }
    }
}

@Composable
private fun PulseArt(modifier: Modifier) {
    val c = Bp.colors
    val draw = rememberEntrance(tween(1400, easing = Motion.SmoothOut))
    val t = rememberInfiniteTransition(label = "pulse")
    val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "phase")
    Canvas(modifier) {
        val w = size.width; val h = size.height; val mid = h / 2
        val p = Path().apply {
            moveTo(0f, mid)
            lineTo(w * 0.28f, mid); lineTo(w * 0.34f, mid - h * 0.08f); lineTo(w * 0.40f, mid + h * 0.04f)
            lineTo(w * 0.46f, mid - h * 0.34f); lineTo(w * 0.53f, mid + h * 0.22f); lineTo(w * 0.58f, mid)
            lineTo(w * 0.66f, mid); lineTo(w * 0.72f, mid - h * 0.1f); lineTo(w * 0.78f, mid); lineTo(w, mid)
        }
        val m = PathMeasure().apply { setPath(p, false) }
        val seg = Path(); m.getSegment(0f, m.length * draw.value, seg, true)
        drawPath(seg, c.sys.copy(alpha = 0.25f), style = Stroke(14.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(seg, c.sys, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        if (draw.value > 0.99f) {
            val pos = m.getPosition(m.length * phase)
            drawCircle(c.sys.copy(alpha = 0.25f), 14.dp.toPx(), pos)
            drawCircle(Color.White, 5.dp.toPx(), pos)
        }
    }
}

@Composable
private fun LockArt(modifier: Modifier) {
    val c = Bp.colors
    val t = rememberInfiniteTransition(label = "lock")
    val bob by t.animateFloat(0f, 1f, infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "bob")
    val close = rememberEntrance(tween(900, 300, Motion.Bounce))
    Canvas(modifier.graphicsLayer { translationY = sin(bob * 2 * Math.PI).toFloat() * 8.dp.toPx() }) {
        val w = size.width; val h = size.height
        val bodyW = w * 0.62f; val bodyH = h * 0.46f
        val bx = (w - bodyW) / 2; val by = h * 0.46f
        val shackleLift = (1f - close.value) * h * 0.12f
        drawArc(
            c.dia, 180f, 180f, false, Offset(bx + bodyW * 0.18f, by - bodyH * 0.62f - shackleLift), Size(bodyW * 0.64f, bodyH * 1.1f),
            style = Stroke(w * 0.07f, cap = StrokeCap.Round),
        )
        drawLine(c.dia, Offset(bx + bodyW * 0.18f, by - bodyH * 0.07f - shackleLift), Offset(bx + bodyW * 0.18f, by + 4f), w * 0.07f)
        drawLine(c.dia, Offset(bx + bodyW * 0.82f, by - bodyH * 0.07f - shackleLift), Offset(bx + bodyW * 0.82f, by + 4f), w * 0.07f)
        drawRoundRect(c.dia, Offset(bx, by), Size(bodyW, bodyH), CornerRadius(w * 0.08f))
        drawCircle(Color.White, w * 0.05f, Offset(w / 2, by + bodyH * 0.42f))
        drawRoundRect(Color.White, Offset(w / 2 - w * 0.018f, by + bodyH * 0.45f), Size(w * 0.036f, bodyH * 0.25f), CornerRadius(8f))
    }
}

@Composable
private fun BarsArt(modifier: Modifier) {
    val c = Bp.colors
    val grow = rememberEntrance(tween(1100, easing = Motion.SmoothOut))
    val heights = listOf(0.55f, 0.72f, 0.48f, 0.8f, 0.62f, 0.9f, 0.68f)
    Canvas(modifier) {
        val n = heights.size
        val gap = size.width * 0.04f
        val bw = (size.width - gap * (n - 1)) / n
        heights.forEachIndexed { i, hv ->
            val local = ((grow.value * (n + 2) - i) / 3f).coerceIn(0f, 1f)
            val bh = size.height * hv * Motion.Bounce.transform(local)
            val x = i * (bw + gap)
            drawRoundRect(if (i % 2 == 0) c.sys else c.dia, Offset(x, size.height - bh), Size(bw, bh), CornerRadius(bw * 0.3f))
        }
    }
}

