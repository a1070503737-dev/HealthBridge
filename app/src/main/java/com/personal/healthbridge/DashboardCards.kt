package com.personal.healthbridge

import android.content.Context
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import kotlin.math.roundToInt

internal val LocalPageScroll = staticCompositionLocalOf<LazyListState> { error("Missing page scroll") }

@Composable
internal fun DashboardCards(
    defaults: List<Metric>, checks: Map<Metric, Check>, readings: Map<Metric, Reading>,
    busy: Boolean, open: (Metric) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("dashboard", Context.MODE_PRIVATE) }
    var saved by remember(prefs) { mutableStateOf(readMetricOrder(prefs.getString("order", null))) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    val order = dashboardOrder(defaults, saved)
    if (order.isEmpty()) return
    if (order.size > 1) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("长按卡片拖动排序", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (saved.isNotEmpty()) TextButton({ reset = true }) { Text("恢复默认") }
        }
    }
    if (reset) AlertDialog(onDismissRequest = { reset = false },
        title = { Text("恢复默认排序？") },
        text = { Text("将优先显示当天有记录的指标，清除自定义顺序。健康数据和同步设置不受影响。") },
        confirmButton = { TextButton({
            prefs.edit { remove("order") }
            saved = emptyList()
            reset = false
        }) { Text("恢复默认") } },
        dismissButton = { TextButton({ reset = false }) { Text("取消") } })
    val visibleCount = if (showAll) order.size else minOf(6, order.size)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth < 316.dp || LocalDensity.current.fontScale > 1.18f) 1 else 2
        key(columns, visibleCount, defaults.toSet()) {
            ReorderGrid(order, visibleCount, columns, save = { updated ->
                saved = mergeMetricOrder(saved, updated)
                prefs.edit { putString("order", saved.joinToString(",") { it.name }) }
            }) { metric, modifier, dragging ->
                val fallback = Reading(caption = if (busy) "等待操作完成" else "正在读取")
                MetricCard(metric, checks.getValue(metric), readings[metric] ?: fallback, modifier) {
                    if (!dragging) open(metric)
                }
            }
        }
    }
    if (order.size > 6) Action(if (showAll) "收起" else "查看全部 ${order.size} 项指标", true) { showAll = !showAll }
}

// The grid has one coordinate system for both hit testing and placement.
// The last empty half-row accepts a drop at the end but cannot start a drag.
internal class CardSlots(val columns: Int, val count: Int) {
    var pitch = Offset.Zero
    var gap = 0f
    var coordinates: LayoutCoordinates? = null

    fun cell(i: Int) = Offset((i % columns).toFloat(), (i / columns).toFloat())
    fun origin(cell: Offset) = Offset(cell.x * pitch.x, cell.y * pitch.y)
    fun hit(p: Offset): Int? {
        if (pitch.x <= 0 || pitch.y <= 0 || p.x < 0 || p.y < 0) return null
        val col = (p.x / pitch.x).toInt()
        val i = (p.y / pitch.y).toInt() * columns + col
        if (col >= columns || i >= count || p.x % pitch.x >= pitch.x - gap || p.y % pitch.y >= pitch.y - gap) return null
        return i
    }
    fun target(p: Offset): Int {
        val col = ((p.x + gap / 2) / pitch.x).toInt().coerceIn(0, columns - 1)
        val row = ((p.y + gap / 2) / pitch.y).toInt().coerceAtLeast(0)
        return (row * columns + col).coerceAtMost(count - 1)
    }
}

private class CardDrag(val order: List<Metric>, val from: Int, val start: Offset) {
    var finger by mutableStateOf(start)
    var to by mutableIntStateOf(from)
    fun move(point: Offset, slots: CardSlots) {
        finger = point
        to = slots.target(point)
    }
}

@Composable
private fun ReorderGrid(
    order: List<Metric>, count: Int, columns: Int, save: (List<Metric>) -> Unit,
    content: @Composable (Metric, Modifier, Boolean) -> Unit
) {
    val slots = remember { CardSlots(columns, count) }
    var drag by remember { mutableStateOf<CardDrag?>(null) }
    val latest by rememberUpdatedState(order)
    val commit by rememberUpdatedState(save)
    val haptic = LocalHapticFeedback.current
    val page = LocalPageScroll.current
    val density = LocalDensity.current
    val nav = WindowInsets.navigationBars.getBottom(density)
    val status = WindowInsets.statusBars.getTop(density)
    val active = drag
    if (active != null) LaunchedEffect(active) {
        // Use the actual consumed scroll so the card stays under a stationary finger.
        val band = with(density) { 64.dp.toPx() }
        val dock = with(density) { 82.dp.toPx() }
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceAtMost(.05f)
            last = now
            val grid = slots.coordinates?.takeIf { it.isAttached } ?: continue
            val y = grid.positionInRoot().y + active.finger.y
            val bottom = grid.findRootCoordinates().size.height - nav - dock
            val speed = when {
                y < status + band && active.finger.y > 0 -> (y - status - band) / band
                y > bottom - band && active.finger.y < grid.size.height -> (y - bottom + band) / band
                else -> 0f
            }
            if (speed != 0f) {
                val dy = page.scrollBy(speed.coerceIn(-1f, 1f) * band * 10f * dt)
                if (dy != 0f) active.move(active.finger + Offset(0f, dy), slots)
            }
        }
    }
    val original = active?.order ?: order
    val preview = active?.let { original.moveCard(it.from, it.to) } ?: original
    val gestures = if (count < 2) Modifier else Modifier.pointerInput(slots) {
        detectDragGesturesAfterLongPress(
            onDragStart = { point ->
                slots.hit(point)?.let { from ->
                    drag = CardDrag(latest, from, point)
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            },
            onDrag = { change, _ -> drag?.move(change.position, slots) },
            onDragCancel = { drag = null },
            onDragEnd = {
                val done = drag
                drag = null
                if (done != null && done.from != done.to) commit(done.order.moveCard(done.from, done.to))
            }
        )
    }
    val lifted = RoundedCornerShape(24.dp)
    Layout(
        modifier = Modifier.fillMaxWidth().onGloballyPositioned { slots.coordinates = it }.then(gestures),
        content = {
            original.take(count).forEachIndexed { index, metric ->
                key(metric) {
                    val held = active?.from == index
                    val cell = animateOffsetAsState(slots.cell(preview.indexOf(metric)), tween(175), label = "卡片位置")
                    val actions = Modifier.semantics {
                        customActions = buildList {
                            if (index > 0) add(CustomAccessibilityAction("向前移一位") {
                                commit(original.moveCard(index, index - 1)); true
                            })
                            if (index < original.lastIndex) add(CustomAccessibilityAction("向后移一位") {
                                commit(original.moveCard(index, index + 1)); true
                            })
                        }
                    }
                    val highlight = if (held) Modifier.graphicsLayer {
                        scaleX = 1.04f
                        scaleY = 1.04f
                        shadowElevation = 12.dp.toPx()
                        shape = lifted
                    }.background(MaterialTheme.colorScheme.surface, lifted)
                        .border(2.dp, metric.accent(), lifted) else Modifier
                    Box(Modifier.offset {
                        val pos = if (active != null && held)
                            slots.origin(slots.cell(index)) + active.finger - active.start
                        else slots.origin(cell.value)
                        androidx.compose.ui.unit.IntOffset(pos.x.roundToInt(), pos.y.roundToInt())
                    }.then(highlight), propagateMinConstraints = true) {
                        content(metric, actions, active != null)
                    }
                }
            }
        }
    ) { children, constraints ->
        val space = 12.dp.roundToPx()
        val width = (constraints.maxWidth - space * (columns - 1)) / columns
        val height = children.maxOf { it.maxIntrinsicHeight(width) }
        val tiles = children.map { it.measure(Constraints.fixed(width, height)) }
        val rows = (count + columns - 1) / columns
        slots.gap = space.toFloat()
        slots.pitch = Offset((width + space).toFloat(), (height + space).toFloat())
        layout(constraints.maxWidth, rows * (height + space) - space) {
            tiles.forEachIndexed { index, tile ->
                tile.place(0, 0, zIndex = if (active?.from == index) 1f else 0f)
            }
        }
    }
}
