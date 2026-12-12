package dev.bpsync.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.motion.shake
import dev.bpsync.app.ui.theme.Bp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One toast at a time, shown above the tab bar. View models call [show]; the host in AppNav
 * draws it. A newer toast replaces the current one, as most toasters do.
 */
@Singleton
class Toaster @Inject constructor() {
    enum class Kind { INFO, SUCCESS, ERROR }

    data class Toast(
        val id: Long,
        val text: String,
        val kind: Kind,
        val action: String?,
        val onAction: (() -> Unit)?,
        val durationMs: Long,
    )

    private val ids = AtomicLong()
    private val _current = MutableStateFlow<Toast?>(null)
    val current: StateFlow<Toast?> = _current.asStateFlow()

    fun show(text: String, kind: Kind = Kind.INFO, action: String? = null, durationMs: Long? = null, onAction: (() -> Unit)? = null) {
        _current.value = Toast(ids.incrementAndGet(), text, kind, action, onAction, durationMs ?: if (action != null) 5_000 else 3_000)
    }

    fun success(text: String) = show(text, Kind.SUCCESS)
    fun error(text: String) = show(text, Kind.ERROR, durationMs = 4_500)

    fun dismiss(id: Long) { if (_current.value?.id == id) _current.value = null }
}

val LocalToaster = staticCompositionLocalOf<Toaster?> { null }

/**
 * transitions.dev "toast open/close": opens in 350 ms and closes in 250 ms on the smooth-out
 * curve, rising 12 dp from scale 0.97 with a 2 px blur that clears as it lands. Swipe down or
 * tap to dismiss; errors shake once on arrival.
 */
@Composable
fun ToastHost(toaster: Toaster, modifier: Modifier = Modifier) {
    val toast by toaster.current.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val rise = with(density) { Motion.DistanceMedium.roundToPx() }
    val blurPx = with(density) { Motion.BlurSmall.toPx() }

    LaunchedEffect(toast?.id) {
        val t = toast ?: return@LaunchedEffect
        delay(t.durationMs)
        toaster.dismiss(t.id)
    }

    AnimatedContent(
        targetState = toast,
        modifier = modifier,
        contentKey = { it?.id },
        transitionSpec = {
            (fadeIn(tween(Motion.MEDIUM, easing = Motion.SmoothOut)) +
                slideInVertically(tween(Motion.MEDIUM, easing = Motion.SmoothOut)) { rise } +
                scaleIn(tween(Motion.MEDIUM, easing = Motion.SmoothOut), initialScale = Motion.ScaleMedium)) togetherWith
                (fadeOut(tween(Motion.FAST, easing = Motion.SmoothOut)) +
                    slideOutVertically(tween(Motion.FAST, easing = Motion.SmoothOut)) { rise / 2 } +
                    scaleOut(tween(Motion.FAST, easing = Motion.SmoothOut), targetScale = Motion.ScaleMedium))
        },
        contentAlignment = Alignment.BottomCenter,
        label = "toast",
    ) { t ->
        if (t == null) { Box(Modifier); return@AnimatedContent }
        val blur by transition.animateFloat({ tween(if (targetState == EnterExitState.Visible) Motion.MEDIUM else Motion.FAST, easing = Motion.SmoothOut) }, label = "blur") {
            if (it == EnterExitState.Visible) 0f else 1f
        }
        ToastCard(
            t,
            Modifier.graphicsLayer {
                val b = blur * blurPx
                renderEffect = if (b > 0.3f && android.os.Build.VERSION.SDK_INT >= 31) BlurEffect(b, b, TileMode.Decal) else null
            },
            onDismiss = { toaster.dismiss(t.id) },
            onAction = { t.onAction?.invoke(); toaster.dismiss(t.id) },
        )
    }
}

@Composable
fun ToastCard(t: Toaster.Toast, modifier: Modifier = Modifier, onDismiss: () -> Unit = {}, onAction: () -> Unit = {}) {
    val c = Bp.colors
    val shape = RoundedCornerShape(22.dp)
    val (icon, tint) = when (t.kind) {
        Toaster.Kind.SUCCESS -> Icons.Rounded.CheckCircle to c.success
        Toaster.Kind.ERROR -> Icons.Rounded.ErrorOutline to c.danger
        Toaster.Kind.INFO -> Icons.Rounded.Info to c.onIsland.copy(alpha = 0.6f)
    }
    Row(
        modifier
            .padding(horizontal = 20.dp)
            .shake(if (t.kind == Toaster.Kind.ERROR) t.id else null)
            .widthIn(max = 480.dp)
            .shadow(18.dp, shape, ambientColor = c.island.copy(alpha = 0.35f), spotColor = c.island.copy(alpha = 0.35f))
            .clip(shape)
            .background(c.island)
            .pointerInput(t.id) { detectVerticalDragGestures { _, dy -> if (dy > 8) onDismiss() } }
            .clickable(onClick = onDismiss)
            .padding(start = 16.dp, end = if (t.action != null) 6.dp else 18.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            t.text, color = c.onIsland, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false).padding(vertical = 10.dp),
        )
        if (t.action != null) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.clip(RoundedCornerShape(16.dp)).background(c.onIsland.copy(alpha = 0.12f)).clickable(onClick = onAction)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) { Text(t.action, color = c.onIsland, style = MaterialTheme.typography.labelLarge) }
        }
    }
}
