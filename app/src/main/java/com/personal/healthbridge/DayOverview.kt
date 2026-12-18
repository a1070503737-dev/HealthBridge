package com.personal.healthbridge

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

internal enum class Routine(val label: String, val targets: ActivityTargets) {
    LIGHT("轻松", ActivityTargets(stepsTarget = 6000, activeTarget = 250, exerciseTarget = 20)),
    DAILY("日常", ActivityTargets()),
    ACTIVE("活跃", ActivityTargets(stepsTarget = 10000, activeTarget = 500, exerciseTarget = 45))
}

internal fun Routine.summary(): String = with(targets) {
    "${fmtNumber(stepsTarget)} 步 · $activeTarget 千卡 · 运动 $exerciseTarget 分钟 · 睡眠 ${formatMinutesHM(sleepTargetMinutes.toDouble())}"
}

internal fun orderedMetrics(selected: List<Metric>, readings: Map<Metric, Reading>): List<Metric> {
    val preferred = listOf(Metric.STEPS, Metric.HEART, Metric.SLEEP, Metric.ACTIVE, Metric.OXYGEN, Metric.WEIGHT)
    val ordered = (preferred + selected).distinct().filter { it in selected }
    return ordered.sortedBy { m ->
        val reading = readings[m]
        when {
            reading?.error != null -> 1
            reading == null || reading.value == "—" -> 2
            else -> 0
        }
    }
}

private val ActivityGoalKind.ink: Color get() = when (this) {
    ActivityGoalKind.STEPS -> Color(0xff5ff4ca)
    ActivityGoalKind.ACTIVE -> Color(0xffffb578)
    ActivityGoalKind.EXERCISE -> Color(0xff88ceff)
    ActivityGoalKind.SLEEP -> Color(0xffd7bcff)
}

@Composable
private fun ProgressOrbit(items: List<GoalProgress>, score: Int?, modifier: Modifier) {
    val progress = items.map { item ->
        key(item.kind) {
            animateFloatAsState(item.ratio.toFloat().coerceIn(0f, 1f), tween(700), label = item.kind.label)
        }
    }
    val largeText = LocalDensity.current.fontScale > 1.35f
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val unit = size.minDimension / 150f
            val width = unit * 7.5f
            items.forEachIndexed { index, item ->
                val inset = unit * (6f + index * 10.4f)
                val diameter = size.minDimension - 2 * inset
                val corner = Offset(inset, inset)
                val track = Size(diameter, diameter)
                val stroke = Stroke(width, cap = StrokeCap.Round)
                drawArc(item.kind.ink.copy(.16f), -90f, 360f, false, corner, track, style = stroke)
                val fraction = progress[index].value
                if (fraction > 0f && !item.permissionMissing) {
                    drawArc(item.kind.ink, -90f, 360f * fraction, false, corner, track, style = stroke)
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(score?.toString() ?: "—", color = Color.White, fontSize = if (largeText) 17.sp else 24.sp, lineHeight = 27.sp,
                fontWeight = FontWeight.Bold)
            if (!largeText) Text("活动分", color = Color.White.copy(.78f), fontSize = 10.sp, lineHeight = 14.sp)
        }
    }
}

@Composable
internal fun DayOverview(date: LocalDate, today: LocalDate, score: DailyScore?, streak: StreakSummary,
                         targets: ActivityTargets, loading: Boolean, open: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val muted = Color.White.copy(.75f)
    val steps = score?.items?.find { it.kind == ActivityGoalKind.STEPS && !it.permissionMissing }
    val detail = when {
        loading -> "正在读取活动记录"
        targets.enabledKinds().isEmpty() -> "尚未启用活动目标"
        score?.score == null -> "这一天暂无活动评分"
        date == today && steps != null && steps.actual > 0 && !steps.achieved ->
            "再走 ${fmtNumber(steps.target - steps.actual)} 步就能达成步数目标"
        else -> "已完成 ${score.closedCount} / ${score.activeCount} 项目标"
    }
    val shape = RoundedCornerShape(30.dp)
    Surface(onClick = open, color = Color.Transparent, contentColor = Color.White,
        modifier = Modifier.fillMaxWidth(), shape = shape) {
        Column(Modifier.background(Brush.linearGradient(if (dark)
            listOf(Color(0xff123e40), Color(0xff112c36), Color(0xff202c48))
            else listOf(Color(0xff10675f), Color(0xff104650), Color(0xff244165))))
            .padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (date == today) "今日活动" else "当日活动", fontWeight = FontWeight.Bold, fontSize = 18.sp,
                    modifier = Modifier.weight(1f))
                Text("查看统计", color = muted, style = MaterialTheme.typography.labelLarge)
                Icon(painterResource(R.drawable.ic_right), null, Modifier.size(16.dp), tint = muted)
            }
            val items = score?.items.orEmpty()
            if (items.isNotEmpty()) BoxWithConstraints(Modifier.fillMaxWidth()) {
                val orbitSize = (maxWidth * .47f).coerceAtMost(174.dp)
                val stacked = maxWidth < 290.dp || LocalDensity.current.fontScale > 1.12f
                val goals: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items.forEach { item ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).background(item.kind.ink, CircleShape))
                                Spacer(Modifier.width(7.dp))
                                Text(when (item.kind) {
                                    ActivityGoalKind.STEPS -> "步数"
                                    ActivityGoalKind.ACTIVE -> "消耗"
                                    ActivityGoalKind.EXERCISE -> "运动"
                                    ActivityGoalKind.SLEEP -> "睡眠"
                                }, color = muted, style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.weight(1f))
                                Text(when {
                                    item.permissionMissing -> "不可用"
                                    item.actual <= 0 -> "—"
                                    item.kind == ActivityGoalKind.SLEEP -> formatMinutesHM(item.actual)
                                    else -> formatGoalValue(item.kind, item.actual)
                                }, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                if (stacked) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ProgressOrbit(items, score?.score, Modifier.width(190.dp))
                    Spacer(Modifier.height(14.dp))
                    goals()
                } else Row(verticalAlignment = Alignment.CenterVertically) {
                    ProgressOrbit(items, score?.score, Modifier.width(orbitSize))
                    Spacer(Modifier.width(16.dp))
                    Box(Modifier.weight(1f)) { goals() }
                }
            }
            HorizontalDivider(color = Color.White.copy(.14f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(detail, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Color.White)
                if (!loading && date == today && streak.current > 0)
                    Text("连续 ${streak.current} 天达标", color = muted, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
