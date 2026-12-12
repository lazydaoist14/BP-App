package dev.bpsync.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.bpsync.app.ui.theme.Bp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs

/**
 * A number wheel in the manner of beUI's wheel picker: rows sit on a cylinder (each row tilts
 * with rotateX by its distance from the centre), fling coasts and snaps to the nearest row, and
 * every row that passes the centre ticks the haptics.
 */
@Composable
fun WheelPicker(
    range: IntRange,
    value: Int,
    onValue: (Int) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    color: Color = MaterialTheme.colorScheme.onSurface,
    rowHeight: Dp = 42.dp,
    visibleRows: Int = 5,
) {
    val items = remember(range) { range.toList() }
    val start = (value - range.first).coerceIn(0, items.lastIndex)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val fling = rememberSnapFlingBehavior(state)
    val haptics = LocalHapticFeedback.current
    val currentOnValue by rememberUpdatedState(onValue)
    val half = visibleRows / 2

    val centre by remember {
        derivedStateOf {
            val info = state.layoutInfo
            val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - mid) }?.index ?: start
        }
    }
    LaunchedEffect(state) {
        var first = true
        snapshotFlow { centre }.distinctUntilChanged().collect { i ->
            if (!first) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            first = false
            items.getOrNull(i)?.let(currentOnValue)
        }
    }

    Box(
        modifier.height(rowHeight * visibleRows).semantics {
            contentDescription = label
            stateDescription = "${items.getOrNull(centre) ?: value}"
        },
        contentAlignment = Alignment.Center,
    ) {
        // Selection band behind the centre row.
        Box(Modifier.fillMaxWidth().height(rowHeight).clip(RoundedCornerShape(14.dp)).background(Bp.colors.card))
        LazyColumn(
            state = state,
            flingBehavior = fling,
            contentPadding = PaddingValues(vertical = rowHeight * half),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(items.size) { i ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                        .graphicsLayer {
                            val info = state.layoutInfo
                            val row = info.visibleItemsInfo.firstOrNull { v -> v.index == i } ?: return@graphicsLayer
                            val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                            val d = ((row.offset + row.size / 2f) - mid) / row.size
                            val a = abs(d)
                            rotationX = (-d * 22f).coerceIn(-70f, 70f)
                            alpha = (1f - a * 0.3f).coerceIn(0.1f, 1f)
                            scaleX = 1f - a * 0.06f
                            scaleY = scaleX
                            cameraDistance = 12f * density
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${items[i]}",
                        style = MaterialTheme.typography.headlineSmall,
                        color = if (i == centre) color else Bp.colors.muted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
