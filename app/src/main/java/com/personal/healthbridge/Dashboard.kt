package com.personal.healthbridge

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val colors @Composable get() = MaterialTheme.colorScheme
private val fonts @Composable get() = MaterialTheme.typography
private val dayPickerFormat = DateTimeFormatter.ofPattern("M月d日  EEEE", Locale.CHINA)

private val Metric.icon get() = when (this) {
    Metric.HEART -> R.drawable.ic_heart
    Metric.SLEEP -> R.drawable.ic_sleep
    Metric.STEPS -> R.drawable.ic_steps
    Metric.DISTANCE -> R.drawable.ic_distance
    Metric.ACTIVE -> R.drawable.ic_active
    Metric.BMR -> R.drawable.ic_bmr
    Metric.OXYGEN -> R.drawable.ic_oxygen
    Metric.EXERCISE -> R.drawable.ic_exercise
    Metric.WEIGHT -> R.drawable.ic_weight
    Metric.FAT -> R.drawable.ic_fat
    Metric.PRESSURE -> R.drawable.ic_pressure
    Metric.GLUCOSE -> R.drawable.ic_glucose
}

@Composable
internal fun Metric.accent(): Color {
    val dark = isSystemInDarkTheme()
    return when (this) {
        Metric.HEART, Metric.PRESSURE -> if (dark) Color(0xffffa3ad) else Color(0xffb83150)
        Metric.SLEEP, Metric.BMR -> if (dark) Color(0xffc7b6ff) else Color(0xff6552a8)
        Metric.OXYGEN, Metric.DISTANCE, Metric.WEIGHT -> if (dark) Color(0xff8acbff) else Color(0xff216ea3)
        Metric.ACTIVE, Metric.GLUCOSE -> if (dark) Color(0xffffbb80) else Color(0xffae500d)
        else -> if (dark) Color(0xff72d9c6) else Color(0xff047467)
    }
}

@Composable
fun MetricIcon(metric: Metric) {
    val tint = metric.accent()
    Box(Modifier.size(34.dp).background(tint.copy(alpha = .13f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(painterResource(metric.icon), null, Modifier.size(21.dp), tint)
    }
}

@Composable
internal fun Check.tint() = when (this) {
    Check.VERIFIED -> if (isSystemInDarkTheme()) Color(0xff73e0c5) else Color(0xff0f7162)
    Check.EMPTY -> if (isSystemInDarkTheme()) Color(0xffffc989) else Color(0xff925416)
    Check.FAILED -> colors.error
    Check.PENDING -> colors.onSurfaceVariant
}

@Composable
internal fun CheckLabel(check: Check) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(6.dp).background(check.tint(), CircleShape))
        Text(check.text, style = fonts.labelMedium, color = check.tint())
    }
}

@Composable
internal fun SyncOverviewCard(checks: List<Check>, filter: Check?, last: Long?, enabled: Boolean,
                              choose: (Check?) -> Unit, sync: () -> Unit) {
    val parts = Check.entries.filter { it != Check.PENDING || it in checks }
    val ring = checks.sorted().map { it.tint() }
    val base = colors.onSurface.copy(.09f)
    val count = checks.count { it == Check.VERIFIED }
    Column(Modifier.fillMaxWidth().glassPanel(featured = true).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().padding(5.dp)) {
                    val stroke = Stroke(6.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(base, style = stroke)
                    val step = 360f / ring.size.coerceAtLeast(1)
                    val sweep = (step - 12f).coerceAtLeast(1f)
                    ring.forEachIndexed { i, color ->
                        drawArc(color, -90f + i * step + 6f, sweep, false, style = stroke)
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$count/${checks.size}", fontWeight = FontWeight.Bold, style = fonts.titleLarge)
                    Text("已核对", style = fonts.labelSmall)
                }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (last == null) "尚未同步" else "最近同步  ${shortTime(last)}",
                    style = fonts.bodySmall, color = colors.onSurfaceVariant)
                Button(sync, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled,
                    contentPadding = PaddingValues(8.dp)) {
                    Icon(painterResource(R.drawable.ic_sync), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text("立即同步", fontWeight = FontWeight.Bold)
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(colors.surface.copy(.46f), RoundedCornerShape(20.dp)).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            parts.forEach { check ->
                val selected = filter == check
                Surface(onClick = { choose(if (selected) null else check) }, modifier = Modifier.weight(1f),
                    color = if (selected) check.tint() else Color.Transparent,
                    contentColor = if (!selected) colors.onSurface else if (isSystemInDarkTheme()) Color.Black else Color.White,
                    shape = RoundedCornerShape(17.dp)) {
                    Column(Modifier.padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(checks.count { it == check }.toString(), style = fonts.titleLarge,
                            fontWeight = FontWeight.Bold, color = if (selected) LocalContentColor.current else check.tint())
                        Text(check.text, style = fonts.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun HourBars(hours: Map<Int, Double>, tint: Color, height: Int) {
    val peak = hours.values.maxOrNull()?.coerceAtLeast(1e-8) ?: return
    Canvas(Modifier.fillMaxWidth().height(height.dp)) {
        val width = size.width / 24
        for (h in 0..23) {
            val value = hours[h]
            val bar = if (value == null || value <= 0) 2.dp.toPx() else
                (size.height * (value / peak).toFloat()).coerceAtLeast(2.dp.toPx())
            drawRoundRect(if (value == null || value <= 0) tint.copy(.16f) else tint,
                Offset(width * (h + .12f), size.height - bar),
                Size(width * .76f, bar), CornerRadius(2.dp.toPx()))
        }
    }
}

@Composable
private fun Value(reading: Reading) {
    FlowRow(verticalArrangement = Arrangement.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(reading.value, fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold)
        if (reading.unit.isNotBlank()) Text(reading.unit, style = fonts.bodySmall,
            modifier = Modifier.align(Alignment.Bottom).padding(bottom = 4.dp), color = colors.onSurfaceVariant)
    }
}

@Composable
private fun MetricCard(metric: Metric, check: Check, reading: Reading, modifier: Modifier, open: () -> Unit) {
    Surface(onClick = open, modifier = modifier.glassPanel(), shape = RoundedCornerShape(24.dp), color = Color.Transparent) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MetricIcon(metric)
                Spacer(Modifier.width(8.dp))
                Text(metric.label, Modifier.weight(1f), style = fonts.titleSmall, fontWeight = FontWeight.SemiBold)
                if (check == Check.FAILED) Box(Modifier.size(7.dp).background(colors.error, CircleShape))
            }
            Value(reading)
            if (reading.hourly.isNotEmpty()) HourBars(reading.hourly, metric.accent(), 25)
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(reading.caption, Modifier.weight(1f), style = fonts.bodySmall,
                    color = if (reading.error == null) colors.onSurfaceVariant else colors.error)
                Icon(painterResource(R.drawable.ic_right), null, Modifier.size(15.dp), colors.outline)
            }
        }
    }
}

@Composable
internal fun DateControl(
    date: LocalDate,
    today: LocalDate,
    minDate: LocalDate,
    modifier: Modifier = Modifier,
    change: (LocalDate) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        IconButton({ change(date.minusDays(1)) }, enabled = date > minDate) {
            Icon(painterResource(R.drawable.ic_left), "前一天")
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            var menu by remember { mutableStateOf(false) }
            TextButton({ menu = true }) {
                Text((if (date == today) "今天  " else "") + date.format(dayPickerFormat) + "  ▾",
                    style = fonts.titleMedium, fontWeight = FontWeight.Bold)
            }
            DropdownMenu(menu, { menu = false }, Modifier.heightIn(max = 360.dp)) {
                for (ago in 0L..30L) {
                    val option = today.minusDays(ago)
                    DropdownMenuItem(text = {
                        Text((if (ago == 0L) "今天  " else "") + option.format(dayPickerFormat),
                            color = if (option == date) colors.primary else colors.onSurface,
                            fontWeight = if (option == date) FontWeight.Bold else FontWeight.Normal)
                    }, onClick = { change(option); menu = false })
                }
            }
        }
        IconButton({ change(date.plusDays(1)) }, enabled = date < today) {
            Icon(painterResource(R.drawable.ic_right), "后一天")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MetricDetails(metric: Metric, date: LocalDate, reading: Reading, status: SyncStatus?, close: () -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricIcon(metric)
                    Text(metric.label, Modifier.weight(1f), style = fonts.titleLarge, fontWeight = FontWeight.Bold)
                    TextButton(close) { Text("完成") }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("$date  ·  上海时间", style = fonts.bodyMedium, color = colors.onSurfaceVariant)
                    Value(reading)
                    Text(reading.caption)
                    reading.error?.let { Text(it, color = colors.error) }
                }
            }
            if (reading.hourly.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HourBars(reading.hourly, metric.accent(), 68)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            listOf("00", "06", "12", "18", "24").forEach { Text(it, style = fonts.labelSmall) }
                        }
                        Text(if (metric == Metric.HEART || metric == Metric.OXYGEN) "每小时采样均值" else "每小时累计",
                            style = fonts.labelSmall)
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("最近同步", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        CheckLabel(checkFor(status?.result))
                    }
                    if (status != null) {
                        Field("执行时间", time(status.attempted))
                        Field("写入 / 跳过", "${status.written} / ${status.skipped} 条")
                        if (checkFor(status.result) == Check.FAILED) Text(status.result, color = colors.error)
                        Text(status.detail, style = fonts.bodyMedium)
                    }
                    HorizontalDivider()
                    Text(if (metric.scale) "Health Connect · 包含其他应用，同时间同值已合并" else "Health Connect · 仅 HealthLink 写入",
                        style = fonts.bodySmall, color = colors.onSurfaceVariant)
                    if (metric == Metric.SLEEP) Text("睡眠按结束日期归类，总时长包含会话中的清醒时间。", style = fonts.bodySmall)
                }
            }
            items(reading.details) { (k, v) -> Field(k, v) }
        }
    }
}

@Composable
internal fun Dashboard(
    model: BridgeModel,
    state: State,
    rows: List<SyncStatus>,
    today: LocalDate,
    dayEpoch: Long,
    onDayChange: (Long) -> Unit,
    onOpenStats: () -> Unit,
    onOpenSync: () -> Unit,
    openCoach: () -> Unit
) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val targets by model.targets.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf<Metric?>(null) }
    var hasHistory by remember { mutableStateOf(state.history) }
    val effectiveHistory = state.history || hasHistory
    val minDate = if (effectiveHistory) today.minusDays(365) else today.minusDays(30)
    val date = LocalDate.ofEpochDay(dayEpoch).coerceIn(minDate, today)
    val statuses = remember(rows) { rows.associateBy { it.metric } }
    val checks = remember(state.selected, statuses) {
        state.selected.associateWith { checkFor(statuses[it.name]?.result) }
    }
    val syncStamp = remember(state.selected, statuses) {
        state.selected.map { statuses[it.name]?.attempted } + statuses["WATCH"]?.attempted
    }
    var showAll by rememberSaveable { mutableStateOf(false) }
    val failedCount = remember(checks) { checks.values.count { it == Check.FAILED } }
    var board by remember(date, state.selected) { mutableStateOf(Board(date)) }
    var dayScore by remember(date, state.selected, targets) { mutableStateOf<DailyScore?>(null) }
    var streak by remember { mutableStateOf(StreakSummary()) }
    var loadedDate by remember { mutableStateOf(date) }

    LaunchedEffect(date, state.selected, targets, lifecycle, state.busy, syncStamp, refresh) {
        if (lifecycle == Lifecycle.State.RESUMED && !state.busy) {
            board = board.copy(loading = true)
            if (date != loadedDate) delay(250)
            val result = model.readDayBoard(date, state.selected, targets)
            board = result.board
            dayScore = result.score
            hasHistory = result.hasHistory
            loadedDate = date
        }
    }
    LaunchedEffect(today, targets, lifecycle, state.busy, syncStamp, refresh) {
        if (lifecycle == Lifecycle.State.RESUMED && !state.busy) {
            streak = model.readStreak(today, targets)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        DateControl(date, today, minDate, Modifier.fillMaxWidth().glassPanel()) { onDayChange(it.toEpochDay()) }
        DayOverview(date, today, dayScore, streak, targets, board.loading, onOpenStats)
        if (date == today) {
            val latest by model.briefing.collectAsStateWithLifecycle()
            BriefCard(latest, openCoach, model::clearBrief, !state.busy)
        }

        if (state.selected.isEmpty() || checks.values.all { it == Check.PENDING } || board.readings.values.any { it.error != null }) {
            Action("前往同步与授权", !state.busy, onOpenSync)
        }

        if (state.selected.isNotEmpty()) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("健康指标", style = fonts.titleLarge, fontWeight = FontWeight.Bold)
                        if (!board.loading) Text("当天 ${board.readings.values.count { it.value != "—" && it.error == null }} 项有记录",
                            style = fonts.bodySmall, color = colors.onSurfaceVariant)
                    }
                    if (failedCount > 0) {
                        TextButton(onClick = onOpenSync) {
                            Text("$failedCount 项异常", color = colors.error)
                        }
                    }
                    IconButton({ refresh++ }, enabled = !state.busy && !board.loading) {
                        Icon(painterResource(R.drawable.ic_sync), "刷新看板", tint = colors.primary)
                    }
                }
                if (board.loading && !state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            fun reading(m: Metric) = board.readings[m] ?: Reading(caption = if (state.busy) "等待操作完成" else "正在读取")
            val ordered = orderedMetrics(state.selected, board.readings)
            val visible = if (showAll) ordered else ordered.take(6)
            BoxWithConstraints(Modifier.fillMaxWidth().animateContentSize()) {
                val columns = if (maxWidth < 316.dp || LocalDensity.current.fontScale > 1.18f) 1 else 2
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    visible.chunked(columns).forEach { line ->
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            line.forEach { metric ->
                                MetricCard(metric, checks.getValue(metric), reading(metric), Modifier.weight(1f).fillMaxHeight()) {
                                    expanded = metric
                                }
                            }
                            if (line.size < columns) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            if (ordered.size > 6) Action(if (showAll) "收起" else "查看全部 ${ordered.size} 项指标", true) { showAll = !showAll }
            Text("来自本机健康连接。体重和体脂含其他来源，其余仅显示 HealthLink 写入的记录。",
                style = fonts.bodySmall, color = colors.onSurfaceVariant)
        }
    }

    expanded?.takeIf { it in state.selected }?.let { metric ->
        val fallback = Reading(caption = if (state.busy) "等待操作完成" else "正在读取")
        MetricDetails(metric, date, board.readings[metric] ?: fallback, statuses[metric.name]) { expanded = null }
    }
}

@Composable
internal fun StatsScreen(
    model: BridgeModel,
    state: State,
    rows: List<SyncStatus>,
    today: LocalDate,
    dayEpoch: Long,
    onDayChange: (Long) -> Unit,
    mode: PeriodMode,
    onModeChange: (PeriodMode) -> Unit,
    onEditGoals: () -> Unit,
    onOpenDashboardDay: (LocalDate) -> Unit,
    onOpenSync: () -> Unit
) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val targets by model.targets.collectAsStateWithLifecycle()
    var weekOffset by rememberSaveable { mutableIntStateOf(0) }
    var monthOffset by rememberSaveable { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var hasHistory by remember { mutableStateOf(state.history) }
    val effectiveHistory = state.history || hasHistory
    val minDate = if (effectiveHistory) today.minusDays(365) else today.minusDays(30)
    val date = LocalDate.ofEpochDay(dayEpoch).coerceIn(minDate, today)
    val statuses = remember(rows) { rows.associateBy { it.metric } }
    val syncStamp = remember(state.selected, statuses) {
        state.selected.map { statuses[it.name]?.attempted } + statuses["WATCH"]?.attempted
    }

    var dayLoading by remember(date, state.selected, targets) { mutableStateOf(true) }
    var dayScore by remember(date, state.selected, targets) { mutableStateOf<DailyScore?>(null) }
    var streak by remember { mutableStateOf(StreakSummary()) }
    var loadedDate by remember { mutableStateOf(date) }

    val periodAnchor = remember(mode, today, weekOffset, monthOffset) {
        when (mode) {
            PeriodMode.WEEK -> today.plusWeeks(weekOffset.toLong())
            PeriodMode.MONTH -> YearMonth.from(today).plusMonths(monthOffset.toLong()).atDay(1)
            PeriodMode.DAY -> date
        }
    }
    val initialPeriodRange = remember(mode, periodAnchor) {
        when (mode) {
            PeriodMode.WEEK -> weekRange(periodAnchor)
            PeriodMode.MONTH -> monthRange(YearMonth.from(periodAnchor))
            PeriodMode.DAY -> periodAnchor to periodAnchor
        }
    }
    var periodStats by remember(mode, periodAnchor) {
        mutableStateOf(PeriodStats(mode, initialPeriodRange.first, initialPeriodRange.second, loading = true))
    }

    LaunchedEffect(mode, date, state.selected, targets, lifecycle, state.busy, syncStamp, refresh) {
        if (mode == PeriodMode.DAY && lifecycle == Lifecycle.State.RESUMED && !state.busy) {
            dayLoading = true
            if (date != loadedDate) delay(200)
            val result = model.readDayBoard(date, state.selected, targets)
            dayScore = result.score
            hasHistory = result.hasHistory
            loadedDate = date
            dayLoading = false
        }
    }
    LaunchedEffect(mode, today, targets, lifecycle, state.busy, syncStamp, refresh) {
        if (mode == PeriodMode.DAY && lifecycle == Lifecycle.State.RESUMED && !state.busy) {
            streak = model.readStreak(today, targets)
        }
    }
    LaunchedEffect(mode, periodAnchor, state.selected, targets, lifecycle, state.busy, syncStamp, refresh) {
        if (mode != PeriodMode.DAY && lifecycle == Lifecycle.State.RESUMED && !state.busy) {
            periodStats = periodStats.copy(loading = true, error = null)
            periodStats = model.readPeriodStats(mode, periodAnchor, state.selected, targets)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PeriodModeSwitcher(mode, onModeChange)

        if (mode == PeriodMode.DAY) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DateControl(date, today, minDate, Modifier.weight(1f)) { onDayChange(it.toEpochDay()) }
                    IconButton({ refresh++ }, enabled = !state.busy && !dayLoading) {
                        Icon(painterResource(R.drawable.ic_sync), "刷新评分", tint = colors.primary)
                    }
                }
                if (dayLoading && !state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            ActivityScoreCard(
                date = date,
                today = today,
                score = dayScore,
                streak = streak,
                targets = targets,
                loading = dayLoading,
                onEditGoals = onEditGoals,
                onSelectDate = { picked -> onDayChange(picked.toEpochDay()) }
            )
            DailyScoreBreakdownCard(
                date = date,
                today = today,
                score = dayScore,
                targets = targets,
                onOpenDashboard = { onOpenDashboardDay(date) }
            )
            Text(
                "活动评分仅基于本机 Health Connect 已同步记录计算，不会改变 AI 分析发送内容。",
                style = fonts.bodySmall,
                color = colors.onSurfaceVariant
            )
        } else {
            val minWeekOffset = if (effectiveHistory) -26 else -5
            val minMonthOffset = if (effectiveHistory) -12 else -1
            PeriodDashboard(
                stats = periodStats,
                mode = mode,
                today = today,
                targets = targets,
                canGoBack = if (mode == PeriodMode.WEEK) weekOffset > minWeekOffset else monthOffset > minMonthOffset,
                canGoForward = if (mode == PeriodMode.WEEK) weekOffset < 0 else monthOffset < 0,
                busy = state.busy,
                onPrev = {
                    if (mode == PeriodMode.WEEK && weekOffset > minWeekOffset) weekOffset--
                    else if (mode == PeriodMode.MONTH && monthOffset > minMonthOffset) monthOffset--
                },
                onNext = {
                    if (mode == PeriodMode.WEEK && weekOffset < 0) weekOffset++
                    else if (mode == PeriodMode.MONTH && monthOffset < 0) monthOffset++
                },
                onJumpCurrent = {
                    if (mode == PeriodMode.WEEK) weekOffset = 0 else monthOffset = 0
                },
                onRefresh = { refresh++ },
                onEditGoals = onEditGoals,
                onOpenDay = { chosen ->
                    onDayChange(chosen.toEpochDay())
                    onModeChange(PeriodMode.DAY)
                },
                onManagePermissions = onOpenSync
            )
        }
    }
}
