package com.personal.healthbridge

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val shortDateFmt = DateTimeFormatter.ofPattern("M/d", Locale.CHINA)
private val monthDayFmt = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)
private val weekNames = listOf("一", "二", "三", "四", "五", "六", "日")

@Composable
internal fun ScoreGrade.tint(): Color {
    val dark = isSystemInDarkTheme()
    return when (this) {
        ScoreGrade.EXCELLENT -> if (dark) Color(0xff5eead4) else Color(0xff0b7a68)
        ScoreGrade.ACHIEVED -> if (dark) Color(0xff73e0c5) else Color(0xff106b65)
        ScoreGrade.GOOD -> if (dark) Color(0xffffc989) else Color(0xffb56913)
        ScoreGrade.NEEDS_WORK -> if (dark) Color(0xffffa3ad) else Color(0xffc0394d)
        ScoreGrade.NONE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
internal fun PeriodModeSwitcher(mode: PeriodMode, onSelect: (PeriodMode) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .glassPanel()
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        PeriodMode.entries.forEach { item ->
            val selected = mode == item
            Surface(
                onClick = { onSelect(item) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(18.dp),
                color = if (selected) colors.primary else Color.Transparent,
                contentColor = if (selected) {
                    if (dark) Color(0xff003833) else Color.White
                } else colors.onSurfaceVariant
            ) {
                Text(
                    text = when (item) {
                        PeriodMode.DAY -> "日统计"
                        PeriodMode.WEEK -> "周统计"
                        PeriodMode.MONTH -> "月统计"
                    },
                    modifier = Modifier.padding(vertical = 9.dp),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

@Composable
internal fun CompactScoreStrip(
    date: LocalDate,
    today: LocalDate,
    score: DailyScore?,
    streak: StreakSummary,
    targets: ActivityTargets,
    loading: Boolean,
    onOpenStats: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val grade = score?.grade ?: ScoreGrade.NONE
    val gradeColor = grade.tint()
    val enabled = targets.enabledKinds()
    val track = colors.onSurface.copy(alpha = .09f)
    val targetFraction = ((score?.score ?: 0) / 100f).coerceIn(0f, 1f)
    val sweep by animateFloatAsState(
        targetValue = targetFraction * 360f,
        animationSpec = tween(durationMillis = 420),
        label = "紧凑评分进度"
    )

    Surface(
        onClick = onOpenStats,
        shape = RoundedCornerShape(24.dp),
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth().glassPanel()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().padding(3.dp)) {
                    val stroke = Stroke(4.5.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(track, style = stroke)
                    if (score?.score != null && sweep > 0f) {
                        drawArc(
                            color = gradeColor,
                            startAngle = -90f,
                            sweepAngle = sweep.coerceAtLeast(4f),
                            useCenter = false,
                            style = stroke
                        )
                    }
                }
                Text(
                    text = score?.score?.toString() ?: "—",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (score?.score != null) gradeColor else colors.onSurfaceVariant
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (date == today) "今日活动评分" else "${date.format(monthDayFmt)}活动评分",
                        style = fonts.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (score?.score != null) {
                        Text(
                            text = grade.label,
                            modifier = Modifier
                                .background(gradeColor.copy(alpha = .14f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                            style = fonts.labelSmall,
                            color = gradeColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                val summary = when {
                    enabled.isEmpty() -> "未启用活动目标 · 点此配置"
                    loading && score == null -> "正在计算活动评分…"
                    else -> {
                        val closed = "已达标 ${score?.closedCount ?: 0}/${score?.activeCount ?: enabled.size} 项"
                        val tail = if (streak.current > 0) "连续达标 ${streak.current} 天" else "达标线 ${targets.passScore} 分"
                        "$closed  ·  $tail"
                    }
                }
                Text(
                    text = summary,
                    style = fonts.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "统计",
                    style = fonts.labelMedium,
                    color = colors.primary,
                    fontWeight = FontWeight.SemiBold
                )
                Icon(painterResource(R.drawable.ic_right), "查看统计看板", Modifier.size(16.dp), tint = colors.primary)
            }
        }
    }
}

@Composable
internal fun DailyScoreBreakdownCard(
    date: LocalDate,
    today: LocalDate,
    score: DailyScore?,
    targets: ActivityTargets,
    onOpenDashboard: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val items = score?.items.orEmpty()
    Panel("评分拆解") {
        if (items.isEmpty()) {
            Text(
                "尚未启用活动评分目标，点击右上角「目标」开启步数、消耗、运动或睡眠评分。",
                style = fonts.bodySmall,
                color = colors.onSurfaceVariant
            )
        } else {
            items.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(color = colors.onSurface.copy(alpha = .07f))
                val accent = item.kind.metric.accent()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricIcon(item.kind.metric)
                    Column(Modifier.weight(1f)) {
                        Text(item.kind.label, style = fonts.titleSmall, fontWeight = FontWeight.SemiBold)
                        val detail = if (item.permissionMissing) "缺少 Health Connect 读取权限"
                        else "${formatGoalValue(item.kind, item.actual)} / 目标 ${
                            if (item.kind == ActivityGoalKind.SLEEP) formatMinutesHM(item.target.toDouble(), compact = true)
                            else "${fmtNumber(item.target, "#,##0")} ${item.kind.unit}"
                        }"
                        Text(
                            detail,
                            style = fonts.bodySmall,
                            color = if (item.permissionMissing) colors.error else colors.onSurfaceVariant
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        val pts = if (item.permissionMissing) "—" else "${item.earnedPoints.roundToInt()}/${item.maxPoints.roundToInt()} 分"
                        Text(
                            pts,
                            style = fonts.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (item.achieved) accent else colors.onSurface
                        )
                        val statusText = when {
                            item.permissionMissing -> "待授权"
                            item.achieved -> "已达标"
                            else -> "${(item.ratio * 100).roundToInt()}%"
                        }
                        Text(
                            statusText,
                            style = fonts.labelSmall,
                            color = if (item.achieved) accent else colors.onSurfaceVariant
                        )
                    }
                }
            }
            HorizontalDivider(color = colors.onSurface.copy(alpha = .07f))
            Text(
                "满分 100 分，按已启用项目权重加权计算；总分达到 ${targets.passScore} 分即计入连续达标。",
                style = fonts.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
        Action(
            label = if (date == today) "在看板查看今日全部健康指标" else "在看板查看 ${date.format(monthDayFmt)} 全部健康指标",
            enabled = true,
            onClick = onOpenDashboard
        )
    }
}

@Composable
internal fun ScoreRing(
    score: Int?,
    grade: ScoreGrade,
    passScore: Int,
    sizeDp: Dp = 94.dp,
    caption: String? = null
) {
    val tint = grade.tint()
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = .09f)
    val marker = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .45f)
    val targetFraction = ((score ?: 0) / 100f).coerceIn(0f, 1f)
    val sweep by animateFloatAsState(
        targetValue = targetFraction * 360f,
        animationSpec = tween(durationMillis = 480),
        label = "活动评分进度"
    )
    Box(Modifier.size(sizeDp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val strokePx = 7.dp.toPx()
            val stroke = Stroke(strokePx, cap = StrokeCap.Round)
            drawCircle(track, style = stroke)
            if (score != null && sweep > 0f) {
                drawArc(
                    color = tint,
                    startAngle = -90f,
                    sweepAngle = sweep.coerceAtLeast(3f),
                    useCenter = false,
                    style = stroke
                )
            }
            // Subtle pass-threshold tick on the ring perimeter.
            val angleRad = (-90.0 + 360.0 * (passScore / 100.0)) * PI / 180.0
            val radius = (size.minDimension - strokePx) / 2f
            val cx = size.width / 2f + (radius * cos(angleRad)).toFloat()
            val cy = size.height / 2f + (radius * sin(angleRad)).toFloat()
            drawCircle(marker, radius = 2.dp.toPx(), center = Offset(cx, cy))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = score?.toString() ?: "—",
                    fontSize = 26.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (score != null) tint else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (score != null) {
                    Text(
                        text = "分",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 3.dp, start = 1.dp)
                    )
                }
            }
            Text(
                text = caption ?: grade.label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun ActivityScoreCard(
    date: LocalDate,
    today: LocalDate,
    score: DailyScore?,
    streak: StreakSummary,
    targets: ActivityTargets,
    loading: Boolean,
    onEditGoals: () -> Unit,
    onSelectDate: (LocalDate) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val grade = score?.grade ?: ScoreGrade.NONE
    val gradeColor = grade.tint()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glassPanel(featured = true)
            .animateContentSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (date == today) "今日活动评分" else "${date.format(monthDayFmt)}活动评分",
                style = fonts.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (score?.score != null) {
                Text(
                    text = grade.label,
                    modifier = Modifier
                        .background(gradeColor.copy(alpha = .14f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    style = fonts.labelMedium,
                    color = gradeColor,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.weight(1f))
            Surface(
                onClick = onEditGoals,
                shape = RoundedCornerShape(14.dp),
                color = colors.primary.copy(alpha = .12f),
                contentColor = colors.primary
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(painterResource(R.drawable.adjust), null, Modifier.size(14.dp))
                    Text("目标", style = fonts.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        val enabled = targets.enabledKinds()
        if (enabled.isEmpty()) {
            Text(
                "尚未启用活动评分目标，点击右上角「目标」开启。",
                style = fonts.bodyMedium,
                color = colors.onSurfaceVariant
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ScoreRing(
                    score = score?.score,
                    grade = grade,
                    passScore = targets.passScore,
                    sizeDp = 96.dp
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val items = score?.items ?: enabled.map { kind ->
                        GoalProgress(kind, 0.0, targets.targetFor(kind), 0.0, 0.0, 0.0, false, false)
                    }
                    items.forEach { item ->
                        GoalProgressRow(item, loading && score == null)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val closedText = if (score != null) "达标 ${score.closedCount}/${score.activeCount} 项" else "正在计算"
                MetricPill(closedText, gradeColor)
                val streakText = if (streak.current > 0) "连续达标 ${streak.current} 天" else "达标线 ${targets.passScore} 分"
                MetricPill(streakText, colors.primary)
                if (streak.best > 0) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        "近30天最长 ${streak.best} 天",
                        style = fonts.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }

            if (streak.recent7.isNotEmpty()) {
                HorizontalDivider(color = colors.onSurface.copy(alpha = .07f))
                RecentSevenStrip(
                    recent = streak.recent7,
                    selectedDate = date,
                    today = today,
                    onSelect = onSelectDate
                )
            }
        }
    }
}

@Composable
private fun GoalProgressRow(item: GoalProgress, loading: Boolean) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val accent = item.kind.metric.accent()
    val fraction by animateFloatAsState(
        targetValue = item.ratio.toFloat().coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 420),
        label = item.kind.label
    )
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).background(accent, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(item.kind.label, style = fonts.labelMedium, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            val valueText = when {
                item.permissionMissing -> "待授权"
                loading -> "…"
                else -> "${formatGoalValue(item.kind, item.actual, withUnit = false)} / ${
                    if (item.kind == ActivityGoalKind.SLEEP) formatMinutesHM(item.target.toDouble(), compact = true)
                    else fmtNumber(item.target, "#,##0")
                }"
            }
            Text(
                text = valueText,
                style = fonts.labelSmall,
                color = if (item.permissionMissing) colors.error else colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!item.permissionMissing && !loading) {
                val pct = (item.ratio * 100).roundToInt()
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (item.achieved) "✓" else "$pct%",
                    style = fonts.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (item.achieved) accent else colors.onSurfaceVariant
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = .14f))
        ) {
            if (!item.permissionMissing && fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(accent)
                )
            }
        }
    }
}

@Composable
private fun MetricPill(text: String, tint: Color) {
    Text(
        text = text,
        modifier = Modifier
            .background(tint.copy(alpha = .11f), RoundedCornerShape(12.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        color = tint,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun RecentSevenStrip(
    recent: List<DailyScore>,
    selectedDate: LocalDate,
    today: LocalDate,
    onSelect: (LocalDate) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        recent.forEach { day ->
            val isSelected = day.date == selectedDate
            val tint = day.grade.tint()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isSelected) colors.primary.copy(alpha = .12f) else Color.Transparent)
                    .clickable { onSelect(day.date) }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = if (day.date == today) "今" else weekNames[day.date.dayOfWeek.value - 1],
                    style = fonts.labelSmall,
                    fontWeight = if (isSelected || day.date == today) FontWeight.Bold else FontWeight.Normal,
                    color = if (isSelected) colors.primary else colors.onSurfaceVariant
                )
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(
                            if (day.score != null) tint.copy(alpha = .18f)
                            else colors.onSurface.copy(alpha = .06f)
                        )
                        .then(
                            if (isSelected) Modifier.border(1.5.dp, colors.primary, CircleShape)
                            else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = day.score?.toString() ?: "·",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (day.score != null) tint else colors.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoalSettingsSheet(
    targets: ActivityTargets,
    onSave: (ActivityTargets) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(targets) { mutableStateOf(targets) }
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("活动目标与评分", style = fonts.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { draft = ActivityTargets() }) { Text("恢复默认") }
            }
            Text(
                "每日综合分按已启用目标的完成度加权计算（步数 30% · 消耗 25% · 运动 25% · 睡眠 20%，关闭某项时自动归一至 100 分）。单项超出 100% 不溢出。",
                style = fonts.bodySmall,
                color = colors.onSurfaceVariant
            )

            val enabledCount = draft.enabledKinds().size
            ActivityGoalKind.entries.forEach { kind ->
                val enabled = draft.isEnabled(kind)
                val target = draft.targetFor(kind)
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = colors.surfaceContainerLow.copy(alpha = .75f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MetricIcon(kind.metric)
                            Column(Modifier.weight(1f)) {
                                Text(kind.label, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = if (enabled) "每日目标 ${formatGoalTarget(kind, target)} · 权重 ${kind.weight}%"
                                    else "已关闭，不计入评分",
                                    style = fonts.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = enabled,
                                onCheckedChange = { checked ->
                                    if (checked || enabledCount > 1) {
                                        draft = draft.withEnabled(kind, checked)
                                    }
                                }
                            )
                        }
                        if (enabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { draft = draft.withTarget(kind, target - kind.step) },
                                    enabled = target > kind.minTarget,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) { Text("−", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                                Text(
                                    text = formatGoalTarget(kind, target),
                                    modifier = Modifier.weight(1f),
                                    textAlign = TextAlign.Center,
                                    style = fonts.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                OutlinedButton(
                                    onClick = { draft = draft.withTarget(kind, target + kind.step) },
                                    enabled = target < kind.maxTarget,
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) { Text("+", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                kind.presets.forEach { preset ->
                                    FilterChip(
                                        selected = target == preset,
                                        onClick = { draft = draft.withTarget(kind, preset) },
                                        label = {
                                            Text(
                                                if (kind == ActivityGoalKind.SLEEP) formatMinutesHM(preset.toDouble(), compact = true) + "h"
                                                else fmtNumber(preset, "#,##0")
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = colors.surfaceContainerLow.copy(alpha = .75f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("达标分数线", fontWeight = FontWeight.SemiBold)
                    Text(
                        "单日综合分达到或超过该分数即记为「达标日」，用于计算连续达标天数。",
                        style = fonts.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(70, 75, 80, 85, 90).forEach { threshold ->
                            FilterChip(
                                selected = draft.passScore == threshold,
                                onClick = { draft = draft.copy(passScore = threshold) },
                                label = { Text("$threshold 分") }
                            )
                        }
                    }
                }
            }

            Button(
                onClick = { onSave(draft); onDismiss() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text("保存目标", fontWeight = FontWeight.Bold)
            }
        }
    }
}

private enum class TrendMetric(val label: String) {
    SCORE("综合分"),
    STEPS("步数"),
    ACTIVE("活动消耗"),
    EXERCISE("运动时长"),
    SLEEP("睡眠时长"),
    DISTANCE("活动距离")
}

@Composable
internal fun PeriodDashboard(
    stats: PeriodStats,
    mode: PeriodMode,
    today: LocalDate,
    targets: ActivityTargets,
    canGoBack: Boolean,
    canGoForward: Boolean,
    busy: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onJumpCurrent: () -> Unit,
    onRefresh: () -> Unit,
    onEditGoals: () -> Unit,
    onOpenDay: (LocalDate) -> Unit,
    onManagePermissions: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val isCurrentPeriod = !today.isBefore(stats.startDate) && !today.isAfter(stats.endDate)
    val periodTitle = when (mode) {
        PeriodMode.WEEK -> {
            val prefix = if (isCurrentPeriod) "本周  " else ""
            "$prefix${stats.startDate.format(shortDateFmt)} – ${stats.endDate.format(shortDateFmt)}"
        }
        PeriodMode.MONTH -> "${stats.startDate.year}年${stats.startDate.monthValue}月"
        PeriodMode.DAY -> stats.startDate.format(monthDayFmt)
    }

    var selectedDayDate by remember(stats.startDate, stats.endDate) {
        mutableStateOf<LocalDate?>(null)
    }
    val effectiveSelectedDay = remember(stats.days, selectedDayDate, today) {
        stats.days.find { it.date == selectedDayDate }
            ?: stats.days.find { it.date == today && !it.isFuture }
            ?: stats.days.lastOrNull { !it.isFuture && it.score.score != null }
            ?: stats.days.lastOrNull { !it.isFuture }
    }
    var trendMetric by remember { mutableStateOf(TrendMetric.SCORE) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Period navigator bar
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onPrev, enabled = canGoBack && !busy) {
                Icon(painterResource(R.drawable.ic_left), if (mode == PeriodMode.WEEK) "上一周" else "上一月")
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                TextButton(onClick = { if (!isCurrentPeriod) onJumpCurrent() }) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(periodTitle, style = fonts.titleMedium, fontWeight = FontWeight.Bold)
                        if (!isCurrentPeriod) {
                            Text(
                                if (mode == PeriodMode.WEEK) "点此回到本周" else "点此回到本月",
                                style = fonts.labelSmall,
                                color = colors.primary
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onNext, enabled = canGoForward && !busy) {
                Icon(painterResource(R.drawable.ic_right), if (mode == PeriodMode.WEEK) "下一周" else "下一月")
            }
            IconButton(onClick = onRefresh, enabled = !busy && !stats.loading) {
                Icon(painterResource(R.drawable.ic_sync), "刷新统计", tint = colors.primary)
            }
        }

        if (stats.loading && !busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        stats.error?.let { err ->
            Surface(Modifier.fillMaxWidth().glassPanel(), color = Color.Transparent, shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("统计读取失败", fontWeight = FontWeight.Bold, color = colors.error)
                    Text(err, style = fonts.bodySmall)
                    Action("前往同步与记录检查授权", !busy, onManagePermissions)
                }
            }
        }

        if (stats.historyLimited) {
            Surface(Modifier.fillMaxWidth().glassPanel(), color = Color.Transparent, shape = RoundedCornerShape(20.dp)) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "未授予 Health Connect 历史读取权限，超过 30 天前的记录无法统计。",
                        modifier = Modifier.weight(1f),
                        style = fonts.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                    TextButton(onClick = onManagePermissions) { Text("去授权") }
                }
            }
        }

        // Card 1: Period Overview & Score
        PeriodOverviewCard(stats, mode, targets, onEditGoals)

        // Card 2: Weekly Bar Chart OR Monthly Calendar Heatmap + Selected Day Detail
        Column(
            modifier = Modifier.fillMaxWidth().glassPanel().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (mode == PeriodMode.WEEK) "每日评分分布" else "月历评分热力图",
                    style = fonts.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "达标线 ${targets.passScore} 分",
                    style = fonts.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }

            if (mode == PeriodMode.WEEK) {
                WeeklyScoreBars(
                    days = stats.days,
                    passScore = targets.passScore,
                    selected = effectiveSelectedDay?.date,
                    today = today,
                    onSelect = { selectedDayDate = it }
                )
            } else {
                MonthScoreHeatmap(
                    days = stats.days,
                    selected = effectiveSelectedDay?.date,
                    today = today,
                    onSelect = { selectedDayDate = it }
                )
            }

            effectiveSelectedDay?.let { day ->
                SelectedDayBrief(day, today, onOpenDay)
            }
        }

        // Card 3: Interactive Trend Chart across days
        if (stats.days.isNotEmpty()) {
            PeriodTrendCard(
                stats = stats,
                mode = mode,
                targets = targets,
                selectedMetric = trendMetric,
                onSelectMetric = { trendMetric = it }
            )
        }

        // Card 4: Core 4 Activity Goals Period Summary
        PeriodGoalsSummaryCard(stats, mode)

        // Card 5: Exercise Breakdown (if any)
        if (stats.exerciseBreakdown.isNotEmpty()) {
            ExerciseBreakdownCard(stats.exerciseBreakdown)
        }

        // Card 6: Other Health Metrics Summary (if any)
        if (stats.extraSummaries.isNotEmpty()) {
            ExtraMetricsSummaryCard(stats.extraSummaries)
        }

        Text(
            "统计基于本机 Health Connect 已同步记录。空白日期不记作零分，均分与日均值按有记录天数计算。",
            style = fonts.bodySmall,
            color = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun PeriodOverviewCard(
    stats: PeriodStats,
    mode: PeriodMode,
    targets: ActivityTargets,
    onEditGoals: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val grade = gradeFor(stats.avgScore, targets.passScore)
    val deltaText = if (stats.avgScore != null && stats.prevAvgScore != null) {
        val diff = stats.avgScore - stats.prevAvgScore
        when {
            diff > 0 -> "+$diff 分"
            diff < 0 -> "$diff 分"
            else -> "持平"
        }
    } else "暂无对比"
    val deltaColor = when {
        stats.avgScore == null || stats.prevAvgScore == null -> colors.onSurfaceVariant
        stats.avgScore > stats.prevAvgScore -> ScoreGrade.ACHIEVED.tint()
        stats.avgScore < stats.prevAvgScore -> ScoreGrade.NEEDS_WORK.tint()
        else -> colors.onSurfaceVariant
    }

    Column(
        modifier = Modifier.fillMaxWidth().glassPanel(featured = true).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (mode == PeriodMode.WEEK) "本周活动总览" else "本月活动总览",
                style = fonts.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Surface(
                onClick = onEditGoals,
                shape = RoundedCornerShape(14.dp),
                color = colors.primary.copy(alpha = .12f),
                contentColor = colors.primary
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(painterResource(R.drawable.adjust), null, Modifier.size(14.dp))
                    Text("目标", style = fonts.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ScoreRing(
                score = stats.avgScore,
                grade = grade,
                passScore = targets.passScore,
                sizeDp = 94.dp,
                caption = if (mode == PeriodMode.WEEK) "周均分" else "月均分"
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KpiTile(
                        label = "达标天数",
                        value = "${stats.achievedDays}/${stats.elapsedDays} 天",
                        tint = ScoreGrade.ACHIEVED.tint(),
                        modifier = Modifier.weight(1f)
                    )
                    KpiTile(
                        label = if (mode == PeriodMode.WEEK) "较上周" else "较上月",
                        value = deltaText,
                        tint = deltaColor,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KpiTile(
                        label = "最长连胜",
                        value = "${stats.streak.best} 天",
                        tint = colors.primary,
                        modifier = Modifier.weight(1f)
                    )
                    val bestText = stats.bestDay?.let {
                        val dayLabel = if (mode == PeriodMode.WEEK) "周${weekNames[it.date.dayOfWeek.value - 1]}"
                        else it.date.format(shortDateFmt)
                        "$dayLabel ${it.score.score}分"
                    } ?: "—"
                    KpiTile(
                        label = "最佳表现",
                        value = bestText,
                        tint = colors.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Text(
            text = "统计 ${stats.scoredDays} 天有效记录 · 达标线 ${targets.passScore} 分" +
                if (stats.streak.current > 0) " · 当前连续达标 ${stats.streak.current} 天" else "",
            style = fonts.labelSmall,
            color = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun KpiTile(label: String, value: String, tint: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = .48f)
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun WeeklyScoreBars(
    days: List<PeriodDaySummary>,
    passScore: Int,
    selected: LocalDate?,
    today: LocalDate,
    onSelect: (LocalDate) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val passLineColor = colors.primary.copy(alpha = .45f)
    val chartHeight = 132.dp

    Box(Modifier.fillMaxWidth()) {
        // Dashed pass-score reference line behind bars
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp)
                .height(chartHeight)
        ) {
            val y = size.height * (1f - passScore / 100f)
            drawLine(
                color = passLineColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            days.forEach { day ->
                val isSelected = day.date == selected
                val score = day.score.score
                val tint = day.score.grade.tint()
                val ratio = ((score ?: 0) / 100f).coerceIn(0f, 1f)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSelected) colors.primary.copy(alpha = .11f) else Color.Transparent)
                        .clickable(enabled = !day.isFuture) { onSelect(day.date) }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = score?.toString() ?: "",
                        style = fonts.labelSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (score != null) tint else colors.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.height(16.dp)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(chartHeight),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.onSurface.copy(alpha = .05f))
                        )
                        if (score != null && score > 0) {
                            Box(
                                modifier = Modifier
                                    .width(20.dp)
                                    .fillMaxHeight(ratio.coerceAtLeast(.05f))
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) tint else tint.copy(alpha = .82f))
                            )
                        } else if (!day.isFuture) {
                            Box(
                                modifier = Modifier
                                    .width(20.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(colors.onSurface.copy(alpha = .16f))
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (day.date == today) "今" else weekNames[day.date.dayOfWeek.value - 1],
                        style = fonts.labelMedium,
                        fontWeight = if (isSelected || day.date == today) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected || day.date == today) colors.primary else colors.onSurface
                    )
                    Text(
                        text = "${day.date.dayOfMonth}",
                        style = fonts.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthScoreHeatmap(
    days: List<PeriodDaySummary>,
    selected: LocalDate?,
    today: LocalDate,
    onSelect: (LocalDate) -> Unit
) {
    if (days.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val dark = isSystemInDarkTheme()
    val leadBlanks = days.first().date.dayOfWeek.value - 1
    val cells: List<PeriodDaySummary?> = List(leadBlanks) { null } + days
    val rows = cells.chunked(7)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            weekNames.forEach { name ->
                Text(
                    text = name,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = fonts.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
        rows.forEach { week ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (i in 0 until 7) {
                    val day = week.getOrNull(i)
                    if (day == null) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        val isSelected = day.date == selected
                        val isToday = day.date == today
                        val score = day.score.score
                        val tint = day.score.grade.tint()
                        val cellBg = when {
                            day.isFuture -> colors.onSurface.copy(alpha = .025f)
                            score == null -> colors.onSurface.copy(alpha = .065f)
                            day.score.grade == ScoreGrade.EXCELLENT -> tint.copy(alpha = if (dark) .36f else .28f)
                            day.score.grade == ScoreGrade.ACHIEVED -> tint.copy(alpha = if (dark) .26f else .20f)
                            day.score.grade == ScoreGrade.GOOD -> tint.copy(alpha = if (dark) .22f else .18f)
                            else -> tint.copy(alpha = if (dark) .20f else .15f)
                        }
                        val borderMod = when {
                            isSelected -> Modifier.border(1.8.dp, colors.primary, RoundedCornerShape(10.dp))
                            isToday -> Modifier.border(1.2.dp, colors.primary.copy(alpha = .55f), RoundedCornerShape(10.dp))
                            else -> Modifier
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(cellBg)
                                .then(borderMod)
                                .clickable(enabled = !day.isFuture) { onSelect(day.date) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "${day.date.dayOfMonth}",
                                fontSize = 12.sp,
                                lineHeight = 14.sp,
                                fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Medium,
                                color = when {
                                    day.isFuture -> colors.onSurfaceVariant.copy(alpha = .4f)
                                    score != null -> colors.onSurface
                                    else -> colors.onSurfaceVariant
                                }
                            )
                            Text(
                                text = score?.toString() ?: if (day.isFuture) "" else "·",
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (score != null) tint else colors.onSurfaceVariant.copy(alpha = .5f)
                            )
                        }
                    }
                }
            }
        }
        // Legend
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LegendDot("无数据", colors.onSurface.copy(alpha = .18f))
            LegendDot("待提升", ScoreGrade.NEEDS_WORK.tint().copy(alpha = .5f))
            LegendDot("良好", ScoreGrade.GOOD.tint().copy(alpha = .55f))
            LegendDot("达标", ScoreGrade.ACHIEVED.tint().copy(alpha = .65f))
            LegendDot("极佳", ScoreGrade.EXCELLENT.tint().copy(alpha = .85f))
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SelectedDayBrief(
    day: PeriodDaySummary,
    today: LocalDate,
    onOpenDay: (LocalDate) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val tint = day.score.grade.tint()
    val dayTitle = (if (day.date == today) "今天 · " else "") +
        "${day.date.format(monthDayFmt)} 周${weekNames[day.date.dayOfWeek.value - 1]}"

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.surface.copy(alpha = .52f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(dayTitle, style = fonts.labelLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = day.score.score?.let { "$it 分 · ${day.score.grade.label}" } ?: "暂无记录",
                    style = fonts.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tint
                )
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { onOpenDay(day.date) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text("查看当日", style = fonts.labelMedium)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniStatCell("步数", formatGoalValue(ActivityGoalKind.STEPS, day.totals.steps, false), Modifier.weight(1f))
                MiniStatCell("消耗", "${day.totals.activeKcal.roundToInt()}千卡", Modifier.weight(1f))
                MiniStatCell("运动", "${day.totals.exerciseMinutes.roundToInt()}分", Modifier.weight(1f))
                MiniStatCell("睡眠", if (day.totals.sleepMinutes > 0) formatMinutesHM(day.totals.sleepMinutes, true) else "—", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MiniStatCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PeriodTrendCard(
    stats: PeriodStats,
    mode: PeriodMode,
    targets: ActivityTargets,
    selectedMetric: TrendMetric,
    onSelectMetric: (TrendMetric) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val accent = when (selectedMetric) {
        TrendMetric.SCORE -> colors.primary
        TrendMetric.STEPS -> Metric.STEPS.accent()
        TrendMetric.ACTIVE -> Metric.ACTIVE.accent()
        TrendMetric.EXERCISE -> Metric.EXERCISE.accent()
        TrendMetric.SLEEP -> Metric.SLEEP.accent()
        TrendMetric.DISTANCE -> Metric.DISTANCE.accent()
    }
    val targetLine: Double? = when (selectedMetric) {
        TrendMetric.SCORE -> targets.passScore.toDouble()
        TrendMetric.STEPS -> targets.stepsTarget.toDouble()
        TrendMetric.ACTIVE -> targets.activeTarget.toDouble()
        TrendMetric.EXERCISE -> targets.exerciseTarget.toDouble()
        TrendMetric.SLEEP -> targets.sleepTargetMinutes.toDouble()
        TrendMetric.DISTANCE -> null
    }

    val series: List<Pair<PeriodDaySummary, Double?>> = stats.days.map { d ->
        val v: Double? = if (d.isFuture) null else when (selectedMetric) {
            TrendMetric.SCORE -> d.score.score?.toDouble()
            TrendMetric.STEPS -> d.totals.steps.takeIf { it > 0 }
            TrendMetric.ACTIVE -> d.totals.activeKcal.takeIf { it > 0 }
            TrendMetric.EXERCISE -> d.totals.exerciseMinutes.takeIf { it > 0 }
            TrendMetric.SLEEP -> d.totals.sleepMinutes.takeIf { it > 0 }
            TrendMetric.DISTANCE -> d.totals.distanceKm.takeIf { it > 0 }
        }
        d to v
    }

    val recorded = series.mapNotNull { it.second }
    val peak = maxOf(
        recorded.maxOrNull() ?: 0.0,
        targetLine ?: 0.0,
        if (selectedMetric == TrendMetric.SCORE) 100.0 else 1.0
    ).coerceAtLeast(1.0)

    fun formatMetricNum(v: Double): String = when (selectedMetric) {
        TrendMetric.SCORE -> "${v.roundToInt()} 分"
        TrendMetric.STEPS -> "${fmtNumber(v.roundToInt(), "#,##0")} 步"
        TrendMetric.ACTIVE -> "${fmtNumber(v.roundToInt(), "#,##0")} 千卡"
        TrendMetric.EXERCISE -> formatMinutesHM(v)
        TrendMetric.SLEEP -> formatMinutesHM(v)
        TrendMetric.DISTANCE -> "${fmtNumber(v, "0.##")} 公里"
    }

    Column(
        modifier = Modifier.fillMaxWidth().glassPanel().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("每日趋势", style = fonts.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            targetLine?.let {
                Text("目标线 ${formatMetricNum(it)}", style = fonts.labelSmall, color = colors.onSurfaceVariant)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TrendMetric.entries.forEach { m ->
                FilterChip(
                    selected = selectedMetric == m,
                    onClick = { onSelectMetric(m) },
                    label = { Text(m.label) }
                )
            }
        }

        val guideColor = accent.copy(alpha = .5f)
        val mutedColor = colors.onSurface.copy(alpha = .10f)
        Canvas(modifier = Modifier.fillMaxWidth().height(124.dp)) {
            val count = series.size.coerceAtLeast(1)
            val slotW = size.width / count
            val barW = (slotW * (if (count <= 7) .48f else .66f)).coerceAtLeast(3.dp.toPx())
            val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())

            targetLine?.let { goal ->
                val y = size.height * (1f - (goal / peak).toFloat().coerceIn(0f, 1f))
                drawLine(
                    color = guideColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f), 0f)
                )
            }

            series.forEachIndexed { idx, (day, value) ->
                val left = idx * slotW + (slotW - barW) / 2f
                if (value != null && value > 0.0) {
                    val h = (size.height * (value / peak).toFloat()).coerceAtLeast(3.dp.toPx())
                    val met = targetLine != null && value >= targetLine
                    drawRoundRect(
                        color = if (met || targetLine == null) accent else accent.copy(alpha = .52f),
                        topLeft = Offset(left, size.height - h),
                        size = Size(barW, h),
                        cornerRadius = radius
                    )
                } else if (!day.isFuture) {
                    val h = 2.dp.toPx()
                    drawRoundRect(
                        color = mutedColor,
                        topLeft = Offset(left, size.height - h),
                        size = Size(barW, h),
                        cornerRadius = radius
                    )
                }
            }
        }

        // X-axis tick labels
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (mode == PeriodMode.WEEK) {
                weekNames.forEach { Text(it, style = fonts.labelSmall, color = colors.onSurfaceVariant) }
            } else {
                val endDay = stats.endDate.dayOfMonth
                listOf("1日", "8日", "15日", "22日", "${endDay}日").forEach {
                    Text(it, style = fonts.labelSmall, color = colors.onSurfaceVariant)
                }
            }
        }

        HorizontalDivider(color = colors.onSurface.copy(alpha = .07f))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val avgText = recorded.takeIf { it.isNotEmpty() }?.average()?.let(::formatMetricNum) ?: "—"
            val maxText = recorded.maxOrNull()?.let(::formatMetricNum) ?: "—"
            val thirdLabel = if (selectedMetric == TrendMetric.SCORE) "有效天数" else if (selectedMetric == TrendMetric.SLEEP) "达标天数" else "周期累计"
            val thirdValue = when (selectedMetric) {
                TrendMetric.SCORE -> "${recorded.size} 天"
                TrendMetric.SLEEP -> targetLine?.let { goal -> "${recorded.count { it >= goal }} 天" } ?: "${recorded.size} 天"
                else -> if (recorded.isNotEmpty()) formatMetricNum(recorded.sum()) else "—"
            }
            KpiTile("日均", avgText, accent, Modifier.weight(1f))
            KpiTile("最高", maxText, colors.onSurface, Modifier.weight(1f))
            KpiTile(thirdLabel, thirdValue, colors.onSurface, Modifier.weight(1f))
        }
    }
}

@Composable
private fun PeriodGoalsSummaryCard(stats: PeriodStats, mode: PeriodMode) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val comparePrefix = if (mode == PeriodMode.WEEK) "较上周 " else "较上月 "

    Column(
        modifier = Modifier.fillMaxWidth().glassPanel().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("四项目标周期汇总", style = fonts.titleMedium, fontWeight = FontWeight.Bold)
        stats.goalSummaries.forEachIndexed { idx, item ->
            val accent = item.kind.metric.accent()
            val avgRatio = if (item.dailyAvg != null && item.target > 0) {
                (item.dailyAvg / item.target.toDouble()).toFloat().coerceIn(0f, 1f)
            } else 0f
            val delta = formatPercentDelta(item.dailyAvg, item.prevDailyAvg)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MetricIcon(item.kind.metric)
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.kind.label, fontWeight = FontWeight.SemiBold)
                            if (!item.enabled) {
                                Text("未计分", style = fonts.labelSmall, color = colors.onSurfaceVariant)
                            }
                        }
                        Text(
                            text = "每日目标 ${formatGoalTarget(item.kind, item.target)}",
                            style = fonts.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    if (item.permissionMissing) {
                        Text("待授权", style = fonts.labelMedium, color = colors.error)
                    } else {
                        MetricPill("达标 ${item.achievedDays}/${item.elapsedDays} 天", accent)
                    }
                }
                if (!item.permissionMissing) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val summaryLine = if (item.recordedDays == 0) {
                            "本周期暂无记录"
                        } else if (item.kind == ActivityGoalKind.SLEEP) {
                            "日均 ${formatMinutesHM(item.dailyAvg ?: 0.0)} · ${item.recordedDays} 天有记录"
                        } else {
                            "累计 ${formatGoalValue(item.kind, item.total)} · 日均 ${formatGoalValue(item.kind, item.dailyAvg ?: 0.0)}"
                        }
                        Text(
                            text = summaryLine,
                            modifier = Modifier.weight(1f),
                            style = fonts.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        if (delta != null) {
                            Text(
                                text = "$comparePrefix$delta",
                                style = fonts.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (delta.startsWith("+")) ScoreGrade.ACHIEVED.tint()
                                else if (delta.startsWith("-")) ScoreGrade.NEEDS_WORK.tint()
                                else colors.onSurfaceVariant
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = .14f))
                    ) {
                        if (avgRatio > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(avgRatio)
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(accent)
                            )
                        }
                    }
                }
            }
            if (idx < stats.goalSummaries.lastIndex) {
                HorizontalDivider(color = colors.onSurface.copy(alpha = .06f))
            }
        }
    }
}

@Composable
private fun ExerciseBreakdownCard(items: List<ExerciseKindStat>) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val accent = Metric.EXERCISE.accent()
    val totalSessions = items.sumOf { it.sessions }
    val totalMinutes = items.sumOf { it.minutes }
    val peak = items.maxOf { it.minutes }.coerceAtLeast(1.0)

    Column(
        modifier = Modifier.fillMaxWidth().glassPanel().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("运动项目分布", style = fonts.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("共 $totalSessions 次 · ${formatMinutesHM(totalMinutes)}", style = fonts.bodySmall, color = colors.onSurfaceVariant)
        }
        items.forEach { stat ->
            val ratio = (stat.minutes / peak).toFloat().coerceIn(.05f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stat.kind, style = fonts.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text(
                        "${stat.sessions} 次 · ${formatMinutesHM(stat.minutes)}",
                        style = fonts.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = .14f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(ratio)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(accent)
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtraMetricsSummaryCard(items: List<ExtraMetricSummary>) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    Column(
        modifier = Modifier.fillMaxWidth().glassPanel().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("其他健康指标汇总", style = fonts.titleMedium, fontWeight = FontWeight.Bold)
        items.forEachIndexed { idx, item ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricIcon(item.metric)
                Column(Modifier.weight(1f)) {
                    Text(item.metric.label, fontWeight = FontWeight.SemiBold)
                    Text(item.secondary, style = fonts.bodySmall, color = colors.onSurfaceVariant)
                }
                Text(item.primary, style = fonts.labelLarge, fontWeight = FontWeight.Bold)
            }
            if (idx < items.lastIndex) {
                HorizontalDivider(color = colors.onSurface.copy(alpha = .06f))
            }
        }
    }
}
