package dev.bpsync.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.bpsync.app.ui.motion.Motion
import dev.bpsync.app.ui.motion.pressScale
import dev.bpsync.app.ui.theme.Bp
import kotlin.math.roundToInt

/** Rounded surface with a hairline border (beUI card: 6 % ink border, card fill). */
@Composable
fun BpCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(18.dp),
    color: Color = Bp.colors.card,
    radius: Dp = 24.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(radius)
    Column(
        modifier
            .then(if (onClick != null) Modifier.pressScale(interaction) else Modifier)
            .clip(shape)
            .background(color)
            .border(1.dp, Bp.colors.border, shape)
            .then(if (onClick != null) Modifier.clickable(interaction, indication = null, onClick = onClick) else Modifier)
            .padding(padding),
        content = content,
    )
}

/** Small uppercase label above a value. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = Bp.colors.muted) {
    Text(text.uppercase(), modifier = modifier, style = MaterialTheme.typography.labelSmall, color = color)
}

/**
 * Segmented control whose pill slides to the selected option (transitions.dev "tabs sliding":
 * 250 ms, smooth-out). Label colours cross-fade at the same pace.
 */
@Composable
fun <T> SlidingPills(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    leading: (@Composable (T) -> Unit)? = null,
) {
    val bounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val density = LocalDensity.current
    val selIndex = options.indexOf(selected).coerceAtLeast(0)
    val target = bounds[selIndex]
    val x by animateFloatAsState(target?.first ?: 0f, Motion.smooth(Motion.FAST), label = "pillX")
    val w by animateFloatAsState(target?.second ?: 0f, Motion.smooth(Motion.FAST), label = "pillW")
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(4.dp),
    ) {
        if (target != null) {
            Box(
                Modifier
                    .offset { IntOffset(x.roundToInt(), 0) }
                    .width(with(density) { w.toDp() })
                    .height(36.dp)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .border(1.dp, Bp.colors.border, shape),
            )
        }
        Row(Modifier.height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { i, opt ->
                val active = i == selIndex
                val color by animateColorAsState(
                    if (active) MaterialTheme.colorScheme.onSurface else Bp.colors.muted,
                    Motion.smooth(Motion.FAST), label = "pillText",
                )
                Row(
                    Modifier
                        .fillMaxHeight()
                        .onGloballyPositioned { bounds[i] = it.positionInParent().x to it.size.width.toFloat() }
                        .clip(shape)
                        .clickable(role = Role.Tab) { onSelect(opt) }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    leading?.invoke(opt)
                    Text(label(opt), style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1)
                }
            }
        }
    }
}

/** A coloured dot. */
@Composable
fun Dot(color: Color, size: Dp = 8.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(CircleShape).background(color))
}

/** Pill-shaped tag with optional selection (scale pop on toggle, transitions.dev like-pop 0.82). */
@Composable
fun TagChip(text: String, selected: Boolean = false, color: Color = MaterialTheme.colorScheme.onSurface, onClick: (() -> Unit)? = null) {
    val interaction = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (selected) color.copy(alpha = 0.14f) else Color.Transparent, Motion.smooth(), label = "chipBg")
    val border by animateColorAsState(if (selected) color.copy(alpha = 0.4f) else Bp.colors.borderStrong, Motion.smooth(), label = "chipBorder")
    val shape = RoundedCornerShape(50)
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) color else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .then(if (onClick != null) Modifier.pressScale(interaction, 0.9f) else Modifier)
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .then(if (onClick != null) Modifier.clickable(interaction, null) { onClick() } else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
fun FlagChip(text: String, color: Color) {
    // Solid background and normal text colour: band colours like Elevated's yellow-green were
    // unreadable as text on the Home card's gradient. The colour stays in the dot.
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(color, 8.dp)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Arm colours, shared with the PDF: distinct from the SYS red and DIA teal. */
object ArmColors {
    const val LEFT = 0xFF5B6CF0.toInt()   // indigo
    const val RIGHT = 0xFFD9488F.toInt()  // magenta
    fun of(arm: String) = if (arm == "left") LEFT else RIGHT
    fun label(arm: String) = if (arm == "left") "Left arm" else "Right arm"
}

/** Small pill under a reading: "Left arm" / "Right arm". */
@Composable
fun ArmPill(arm: String, modifier: Modifier = Modifier) {
    val color = Color(ArmColors.of(arm))
    Text(
        ArmColors.label(arm),
        style = MaterialTheme.typography.labelSmall, color = color,
        modifier = modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.13f)).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** Settings-style row. */
@Composable
fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(19.dp), tint = MaterialTheme.colorScheme.onSurface) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Bp.colors.muted)
        }
        if (trailing != null) { Spacer(Modifier.width(10.dp)); trailing() }
    }
}

@Composable
fun SwitchRow(icon: ImageVector, title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    SettingRow(icon, title, subtitle, onClick = { onChange(!checked) }) {
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Primary pill button with press spring. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    container: Color = MaterialTheme.colorScheme.primary,
    content: Color = MaterialTheme.colorScheme.onPrimary,
) {
    val interaction = remember { MutableInteractionSource() }
    val alpha by animateFloatAsState(if (enabled) 1f else 0.45f, Motion.smooth(), label = "btnAlpha")
    val height by animateDpAsState(52.dp, label = "h")
    Row(
        modifier
            .pressScale(interaction)
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(container.copy(alpha = alpha))
            .clickable(interaction, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = content, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, color = content)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}
