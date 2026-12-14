package dev.bpsync.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.bpsync.app.sync.SyncState
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.motion.PulseDot
import dev.bpsync.app.ui.motion.RadarRings
import dev.bpsync.app.ui.motion.RollingNumber
import dev.bpsync.app.ui.motion.ShimmerText
import dev.bpsync.app.ui.motion.SuccessCheck
import dev.bpsync.app.ui.motion.pressScale
import dev.bpsync.app.ui.motion.shake
import dev.bpsync.app.ui.theme.Bp

/**
 * A black "island" that morphs between sync states (beUI dynamic island / toast stack):
 * its size rides one spring (0.45 s, bounce 0.08) while the content cross-fades in with a short
 * rise and blur (opacity 180 ms after 50 ms; exit 100 ms).
 */
@Composable
fun SyncIsland(
    state: SyncState,
    idleText: String,
    onClick: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Bp.colors
    val interaction = remember { MutableInteractionSource() }
    val radius = when (state) {
        is SyncState.Working, is SyncState.Failed, is SyncState.Done -> 28.dp
        else -> 26.dp
    }
    Box(
        modifier
            .shake((state as? SyncState.Failed)?.title)
            .pressScale(interaction, Motion.ScaleMedium)
            .clip(RoundedCornerShape(radius))
            .background(colors.island)
            .clickable(interaction, null, onClick = onClick)
            .animateContentSize(Motion.island())
            .widthIn(min = 52.dp),
    ) {
        AnimatedContent(
            targetState = state,
            contentKey = { it::class },
            transitionSpec = {
                ContentTransform(
                    targetContentEnter = fadeIn(tween(180, 50, Motion.EaseOut)) +
                        slideInVertically(tween(260, 0, Motion.EaseOut)) { 10 } +
                        scaleIn(tween(260, 0, Motion.EaseOut), initialScale = Motion.ScaleMedium),
                    initialContentExit = fadeOut(tween(100, easing = Motion.EaseOut)) +
                        scaleOut(tween(100, easing = Motion.EaseOut), targetScale = Motion.ScaleMedium),
                    sizeTransform = null,
                )
            },
            label = "island",
        ) { s ->
            val on = colors.onIsland
            when (s) {
                SyncState.Idle -> Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Sync, null, tint = on, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(idleText, color = on, style = MaterialTheme.typography.labelLarge)
                }
                is SyncState.Searching -> Row(
                    Modifier.padding(start = 6.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        RadarRings(Modifier.size(44.dp), Color(0xFF2FD4E3))
                        Icon(Icons.Rounded.Bluetooth, null, tint = Color(0xFF2FD4E3), modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f, fill = false)) {
                        ShimmerText(
                            if (s.pairing) "Looking for monitors…" else "Looking for your monitor…",
                            style = MaterialTheme.typography.labelLarge,
                            base = on.copy(alpha = 0.55f), highlight = on,
                        )
                        Text(
                            if (s.pairing) "Hold Bluetooth until -P- blinks" else "Measure, or short-press its Bluetooth button",
                            color = on.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        Icons.Rounded.Close, "Cancel", tint = on.copy(alpha = 0.7f),
                        modifier = Modifier.size(32.dp).clip(RoundedCornerShape(50)).clickable(onClick = onCancel).padding(7.dp),
                    )
                }
                SyncState.Connecting -> Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PulseDot(Color(0xFF2FD4E3))
                    Spacer(Modifier.width(6.dp))
                    ShimmerText("Connecting", style = MaterialTheme.typography.labelLarge, base = on.copy(alpha = 0.55f), highlight = on)
                }
                is SyncState.Pairing -> Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PulseDot(colors.warning)
                    Spacer(Modifier.width(6.dp))
                    Text(s.stage, color = on, style = MaterialTheme.typography.labelLarge)
                }
                is SyncState.Working -> WorkingContent(s, on)
                is SyncState.Done -> Row(
                    Modifier.padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SuccessCheck(color = colors.success, size = 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            when (s.added) { 0 -> "Up to date"; 1 -> "1 new reading"; else -> "${s.added} new readings" },
                            color = on, style = MaterialTheme.typography.titleSmall,
                        )
                        val sub = buildList {
                            if (s.newestSys != null && s.added > 0) add("Latest ${s.newestSys}/${s.newestDia}")
                            if (s.clockSet) add("clock set")
                        }.joinToString(" · ").ifEmpty { "Nothing new on the monitor" }
                        Text(sub, color = on.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
                    }
                }
                is SyncState.Paired -> Row(
                    Modifier.padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SuccessCheck(color = colors.success, size = 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Paired with ${s.name}", color = on, style = MaterialTheme.typography.titleSmall)
                }
                is SyncState.Failed -> Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp).widthIn(max = 360.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = colors.danger, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(s.title, color = on, style = MaterialTheme.typography.titleSmall)
                        Text(s.hint, color = on.copy(alpha = 0.65f), style = MaterialTheme.typography.bodySmall)
                        Text("Tap to dismiss", color = on.copy(alpha = 0.4f), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkingContent(s: SyncState.Working, on: Color) {
    val p by animateFloatAsState(s.progress, Motion.smooth(Motion.MEDIUM), label = "progress")
    Column(Modifier.width(280.dp).padding(horizontal = 18.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(
                s.stage,
                transitionSpec = {
                    (fadeIn(tween(Motion.QUICK, 50)) + slideInVertically(tween(Motion.FAST, easing = Motion.SmoothOut)) { it / 2 }) togetherWith
                        fadeOut(tween(Motion.MICRO))
                },
                label = "stage",
                modifier = Modifier.weight(1f),
            ) { Text(it, color = on, style = MaterialTheme.typography.labelLarge) }
            RollingNumber((p * 100).toInt(), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = on)
            Text("%", color = on.copy(alpha = 0.6f), style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(on.copy(alpha = 0.15f))) {
            Box(
                Modifier.fillMaxWidth(p.coerceIn(0.02f, 1f)).height(6.dp).clip(RoundedCornerShape(50))
                    .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color(0xFF2FD4E3), Color(0xFF8E7CF0)))),
            )
        }
    }
}

@Suppress("unused")
private val arrangement = Arrangement.Center
