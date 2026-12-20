package com.personal.healthbridge

import android.content.Context
import androidx.core.content.edit
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.Record
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.roundToInt

internal enum class PeriodMode(val label: String) {
    DAY("日"), WEEK("周"), MONTH("月")
}

internal enum class ActivityGoalKind(
    val metric: Metric,
    val label: String,
    val unit: String,
    val defaultTarget: Int,
    val minTarget: Int,
    val maxTarget: Int,
    val step: Int,
    val weight: Int,
    val presets: List<Int>
) {
    STEPS(Metric.STEPS, "步数", "步", 8000, 1000, 50000, 500, 30, listOf(6000, 8000, 10000, 12000)),
    ACTIVE(Metric.ACTIVE, "活动消耗", "千卡", 400, 50, 3000, 25, 25, listOf(250, 400, 500, 600)),
    EXERCISE(Metric.EXERCISE, "运动时长", "分钟", 30, 10, 240, 5, 25, listOf(20, 30, 45, 60)),
    SLEEP(Metric.SLEEP, "睡眠时长", "分钟", 450, 240, 720, 15, 20, listOf(420, 450, 480, 510))
}

internal data class ActivityTargets(
    val stepsEnabled: Boolean = true,
    val stepsTarget: Int = ActivityGoalKind.STEPS.defaultTarget,
    val activeEnabled: Boolean = true,
    val activeTarget: Int = ActivityGoalKind.ACTIVE.defaultTarget,
    val exerciseEnabled: Boolean = true,
    val exerciseTarget: Int = ActivityGoalKind.EXERCISE.defaultTarget,
    val sleepEnabled: Boolean = true,
    val sleepTargetMinutes: Int = ActivityGoalKind.SLEEP.defaultTarget,
    val passScore: Int = 80
) {
    fun normalized() = copy(
        stepsTarget = stepsTarget.coerceIn(ActivityGoalKind.STEPS.minTarget, ActivityGoalKind.STEPS.maxTarget),
        activeTarget = activeTarget.coerceIn(ActivityGoalKind.ACTIVE.minTarget, ActivityGoalKind.ACTIVE.maxTarget),
        exerciseTarget = exerciseTarget.coerceIn(ActivityGoalKind.EXERCISE.minTarget, ActivityGoalKind.EXERCISE.maxTarget),
        sleepTargetMinutes = sleepTargetMinutes.coerceIn(ActivityGoalKind.SLEEP.minTarget, ActivityGoalKind.SLEEP.maxTarget),
        passScore = passScore.coerceIn(50, 100)
    )

    fun isEnabled(kind: ActivityGoalKind): Boolean = when (kind) {
        ActivityGoalKind.STEPS -> stepsEnabled
        ActivityGoalKind.ACTIVE -> activeEnabled
        ActivityGoalKind.EXERCISE -> exerciseEnabled
        ActivityGoalKind.SLEEP -> sleepEnabled
    }

    fun targetFor(kind: ActivityGoalKind): Int = when (kind) {
        ActivityGoalKind.STEPS -> stepsTarget
        ActivityGoalKind.ACTIVE -> activeTarget
        ActivityGoalKind.EXERCISE -> exerciseTarget
        ActivityGoalKind.SLEEP -> sleepTargetMinutes
    }

    fun withEnabled(kind: ActivityGoalKind, value: Boolean): ActivityTargets = when (kind) {
        ActivityGoalKind.STEPS -> copy(stepsEnabled = value)
        ActivityGoalKind.ACTIVE -> copy(activeEnabled = value)
        ActivityGoalKind.EXERCISE -> copy(exerciseEnabled = value)
        ActivityGoalKind.SLEEP -> copy(sleepEnabled = value)
    }

    fun withTarget(kind: ActivityGoalKind, value: Int): ActivityTargets = when (kind) {
        ActivityGoalKind.STEPS -> copy(stepsTarget = value)
        ActivityGoalKind.ACTIVE -> copy(activeTarget = value)
        ActivityGoalKind.EXERCISE -> copy(exerciseTarget = value)
        ActivityGoalKind.SLEEP -> copy(sleepTargetMinutes = value)
    }.normalized()

    fun enabledKinds(): List<ActivityGoalKind> = ActivityGoalKind.entries.filter(::isEnabled)
}

internal class GoalStore(context: Context) {
    private val prefs = context.getSharedPreferences("activity_goals", Context.MODE_PRIVATE)

    fun load(): ActivityTargets = ActivityTargets(
        stepsEnabled = prefs.getBoolean("steps_enabled", true),
        stepsTarget = prefs.getInt("steps_target", ActivityGoalKind.STEPS.defaultTarget),
        activeEnabled = prefs.getBoolean("active_enabled", true),
        activeTarget = prefs.getInt("active_target", ActivityGoalKind.ACTIVE.defaultTarget),
        exerciseEnabled = prefs.getBoolean("exercise_enabled", true),
        exerciseTarget = prefs.getInt("exercise_target", ActivityGoalKind.EXERCISE.defaultTarget),
        sleepEnabled = prefs.getBoolean("sleep_enabled", true),
        sleepTargetMinutes = prefs.getInt("sleep_target", ActivityGoalKind.SLEEP.defaultTarget),
        passScore = prefs.getInt("pass_score", 80)
    ).normalized()

    fun save(targets: ActivityTargets) {
        val clean = targets.normalized()
        prefs.edit {
            putBoolean("steps_enabled", clean.stepsEnabled)
            putInt("steps_target", clean.stepsTarget)
            putBoolean("active_enabled", clean.activeEnabled)
            putInt("active_target", clean.activeTarget)
            putBoolean("exercise_enabled", clean.exerciseEnabled)
            putInt("exercise_target", clean.exerciseTarget)
            putBoolean("sleep_enabled", clean.sleepEnabled)
            putInt("sleep_target", clean.sleepTargetMinutes)
            putInt("pass_score", clean.passScore)
        }
    }
}

internal enum class ScoreGrade(val label: String) {
    EXCELLENT("极佳"),
    ACHIEVED("达标"),
    GOOD("良好"),
    NEEDS_WORK("待提升"),
    NONE("暂无")
}

internal fun gradeFor(score: Int?, passScore: Int = 80): ScoreGrade {
    if (score == null) return ScoreGrade.NONE
    val excellent = maxOf(90, passScore + 10).coerceAtMost(100)
    val good = (passScore - 20).coerceAtLeast(40)
    return when {
        score >= excellent -> ScoreGrade.EXCELLENT
        score >= passScore -> ScoreGrade.ACHIEVED
        score >= good -> ScoreGrade.GOOD
        else -> ScoreGrade.NEEDS_WORK
    }
}

internal data class ExerciseKindStat(
    val kind: String,
    val sessions: Int,
    val minutes: Double
)

internal data class DailyMetricTotals(
    val steps: Double = 0.0,
    val activeKcal: Double = 0.0,
    val exerciseMinutes: Double = 0.0,
    val exerciseSessions: Int = 0,
    val exerciseByKind: Map<String, ExerciseKindStat> = emptyMap(),
    val sleepMinutes: Double = 0.0,
    val distanceKm: Double = 0.0,
    val heartAvg: Double? = null,
    val heartMin: Double? = null,
    val heartMax: Double? = null,
    val oxygenAvg: Double? = null,
    val oxygenMin: Double? = null,
    val weightKg: Double? = null,
    val fatPercent: Double? = null,
    val bmrKcal: Double? = null,
    val systolicAvg: Double? = null,
    val diastolicAvg: Double? = null,
    val glucoseAvg: Double? = null,
    val glucoseMin: Double? = null,
    val glucoseMax: Double? = null
) {
    fun valueFor(kind: ActivityGoalKind): Double = when (kind) {
        ActivityGoalKind.STEPS -> steps
        ActivityGoalKind.ACTIVE -> activeKcal
        ActivityGoalKind.EXERCISE -> exerciseMinutes
        ActivityGoalKind.SLEEP -> sleepMinutes
    }
}

internal data class GoalProgress(
    val kind: ActivityGoalKind,
    val actual: Double,
    val target: Int,
    val ratio: Double,
    val earnedPoints: Double,
    val maxPoints: Double,
    val achieved: Boolean,
    val permissionMissing: Boolean
)

internal data class DailyScore(
    val date: LocalDate,
    val score: Int?,
    val grade: ScoreGrade,
    val items: List<GoalProgress>,
    val closedCount: Int,
    val activeCount: Int,
    val hasData: Boolean
)

internal data class StreakSummary(
    val current: Int = 0,
    val best: Int = 0,
    val achievedDays: Int = 0,
    val totalScoredDays: Int = 0,
    val recent7: List<DailyScore> = emptyList()
)

internal data class PeriodDaySummary(
    val date: LocalDate,
    val totals: DailyMetricTotals,
    val score: DailyScore,
    val isFuture: Boolean
)

internal data class GoalPeriodSummary(
    val kind: ActivityGoalKind,
    val enabled: Boolean,
    val permissionMissing: Boolean,
    val target: Int,
    val total: Double,
    val recordedDays: Int,
    val elapsedDays: Int,
    val dailyAvg: Double?,
    val prevDailyAvg: Double?,
    val achievedDays: Int,
    val maxValue: Double
)

internal data class ExtraMetricSummary(
    val metric: Metric,
    val primary: String,
    val secondary: String
)

internal data class PeriodStats(
    val mode: PeriodMode,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val days: List<PeriodDaySummary> = emptyList(),
    val avgScore: Int? = null,
    val prevAvgScore: Int? = null,
    val bestDay: PeriodDaySummary? = null,
    val achievedDays: Int = 0,
    val elapsedDays: Int = 0,
    val scoredDays: Int = 0,
    val streak: StreakSummary = StreakSummary(),
    val goalSummaries: List<GoalPeriodSummary> = emptyList(),
    val exerciseBreakdown: List<ExerciseKindStat> = emptyList(),
    val extraSummaries: List<ExtraMetricSummary> = emptyList(),
    val historyLimited: Boolean = false,
    val loading: Boolean = true,
    val error: String? = null
)

internal fun weekRange(anchor: LocalDate): Pair<LocalDate, LocalDate> {
    val monday = anchor.minusDays((anchor.dayOfWeek.value - 1).toLong())
    return monday to monday.plusDays(6)
}

internal fun monthRange(month: YearMonth): Pair<LocalDate, LocalDate> =
    month.atDay(1) to month.atEndOfMonth()

internal fun dateSequence(start: LocalDate, end: LocalDate): List<LocalDate> = buildList {
    var d = start
    while (!d.isAfter(end)) {
        add(d)
        d = d.plusDays(1)
    }
}

private class DayAccumulator {
    var steps = 0.0
    var activeKcal = 0.0
    var exerciseMinutes = 0.0
    var exerciseSessions = 0
    val exerciseKindSessions = mutableMapOf<String, Int>()
    val exerciseKindMinutes = mutableMapOf<String, Double>()
    var sleepMinutes = 0.0
    var distanceKm = 0.0
    var heartSum = 0.0
    var heartCount = 0
    var heartMin = Double.POSITIVE_INFINITY
    var heartMax = Double.NEGATIVE_INFINITY
    var oxygenSum = 0.0
    var oxygenCount = 0
    var oxygenMin = Double.POSITIVE_INFINITY
    var weightTime = Long.MIN_VALUE
    var weightKg: Double? = null
    var fatTime = Long.MIN_VALUE
    var fatPercent: Double? = null
    var bmrTime = Long.MIN_VALUE
    var bmrKcal: Double? = null
    var bpSysSum = 0.0
    var bpDiaSum = 0.0
    var bpCount = 0
    var glucoseSum = 0.0
    var glucoseCount = 0
    var glucoseMin = Double.POSITIVE_INFINITY
    var glucoseMax = Double.NEGATIVE_INFINITY

    fun build() = DailyMetricTotals(
        steps = steps,
        activeKcal = activeKcal,
        exerciseMinutes = exerciseMinutes,
        exerciseSessions = exerciseSessions,
        exerciseByKind = exerciseKindSessions.mapValues { (k, c) ->
            ExerciseKindStat(k, c, exerciseKindMinutes[k] ?: 0.0)
        },
        sleepMinutes = sleepMinutes,
        distanceKm = distanceKm,
        heartAvg = if (heartCount > 0) heartSum / heartCount else null,
        heartMin = if (heartCount > 0) heartMin else null,
        heartMax = if (heartCount > 0) heartMax else null,
        oxygenAvg = if (oxygenCount > 0) oxygenSum / oxygenCount else null,
        oxygenMin = if (oxygenCount > 0) oxygenMin else null,
        weightKg = weightKg,
        fatPercent = fatPercent,
        bmrKcal = bmrKcal,
        systolicAvg = if (bpCount > 0) bpSysSum / bpCount else null,
        diastolicAvg = if (bpCount > 0) bpDiaSum / bpCount else null,
        glucoseAvg = if (glucoseCount > 0) glucoseSum / glucoseCount else null,
        glucoseMin = if (glucoseCount > 0) glucoseMin else null,
        glucoseMax = if (glucoseCount > 0) glucoseMax else null
    )
}

internal fun extractDailyTotals(
    dates: List<LocalDate>,
    recordsByMetric: Map<Metric, List<Record>>
): Map<LocalDate, DailyMetricTotals> {
    val buckets = dates.associateWith { DayAccumulator() }

    recordsByMetric[Metric.STEPS]?.filterIsInstance<StepsRecord>()?.forEach { r ->
        val day = r.startTime.atZone(SHANGHAI).toLocalDate()
        buckets[day]?.let { it.steps += r.count.toDouble() }
    }

    recordsByMetric[Metric.ACTIVE]?.filterIsInstance<ActiveCaloriesBurnedRecord>()?.forEach { r ->
        val day = r.startTime.atZone(SHANGHAI).toLocalDate()
        buckets[day]?.let { it.activeKcal += r.energy.inKilocalories }
    }

    recordsByMetric[Metric.DISTANCE]?.filterIsInstance<DistanceRecord>()?.forEach { r ->
        val day = r.startTime.atZone(SHANGHAI).toLocalDate()
        buckets[day]?.let { it.distanceKm += r.distance.inMeters / 1000.0 }
    }

    recordsByMetric[Metric.EXERCISE]?.filterIsInstance<ExerciseSessionRecord>()?.forEach { r ->
        val day = r.startTime.atZone(SHANGHAI).toLocalDate()
        buckets[day]?.let { acc ->
            val mins = Duration.between(r.startTime, r.endTime).toMillis().coerceAtLeast(0L) / 60_000.0
            acc.exerciseMinutes += mins
            acc.exerciseSessions += 1
            val kind = r.kind()
            acc.exerciseKindSessions[kind] = (acc.exerciseKindSessions[kind] ?: 0) + 1
            acc.exerciseKindMinutes[kind] = (acc.exerciseKindMinutes[kind] ?: 0.0) + mins
        }
    }

    recordsByMetric[Metric.SLEEP]?.filterIsInstance<SleepSessionRecord>()?.forEach { r ->
        // Sleep is attributed to the wake date in Asia/Shanghai, consistent with DashboardData.
        val day = r.endTime.atZone(SHANGHAI).toLocalDate()
        buckets[day]?.let { acc ->
            acc.sleepMinutes += Duration.between(r.startTime, r.endTime).toMillis().coerceAtLeast(0L) / 60_000.0
        }
    }

    recordsByMetric[Metric.HEART]?.filterIsInstance<HeartRateRecord>()?.forEach { r ->
        r.samples.forEach { sample ->
            val day = sample.time.atZone(SHANGHAI).toLocalDate()
            buckets[day]?.let { acc ->
                val bpm = sample.beatsPerMinute.toDouble()
                acc.heartSum += bpm
                acc.heartCount += 1
                if (bpm < acc.heartMin) acc.heartMin = bpm
                if (bpm > acc.heartMax) acc.heartMax = bpm
            }
        }
    }

    recordsByMetric[Metric.OXYGEN]?.filterIsInstance<OxygenSaturationRecord>()?.forEach { r ->
        val day = r.time.atZone(SHANGHAI).toLocalDate()
        buckets[day]?.let { acc ->
            val pct = r.percentage.value
            acc.oxygenSum += pct
            acc.oxygenCount += 1
            if (pct < acc.oxygenMin) acc.oxygenMin = pct
        }
    }

    recordsByMetric[Metric.WEIGHT]?.filterIsInstance<WeightRecord>()
        ?.sortedBy { if (it.metadata.dataOrigin.packageName == BuildConfig.APPLICATION_ID) 1 else 0 }
        ?.distinctBy { it.scaleKey() }
        ?.forEach { r ->
            val day = r.time.atZone(SHANGHAI).toLocalDate()
            buckets[day]?.let { acc ->
                val ms = r.time.toEpochMilli()
                if (ms >= acc.weightTime) {
                    acc.weightTime = ms
                    acc.weightKg = r.weight.inKilograms
                }
            }
        }

    recordsByMetric[Metric.FAT]?.filterIsInstance<BodyFatRecord>()
        ?.sortedBy { if (it.metadata.dataOrigin.packageName == BuildConfig.APPLICATION_ID) 1 else 0 }
        ?.distinctBy { it.scaleKey() }
        ?.forEach { r ->
            val day = r.time.atZone(SHANGHAI).toLocalDate()
            buckets[day]?.let { acc ->
                val ms = r.time.toEpochMilli()
                if (ms >= acc.fatTime) {
                    acc.fatTime = ms
                    acc.fatPercent = r.percentage.value
                }
            }
        }

    recordsByMetric[Metric.BMR]?.filterIsInstance<BasalMetabolicRateRecord>()?.forEach { r ->
        val day = r.time.atZone(SHANGHAI).toLocalDate()
        buckets[day]?.let { acc ->
            val ms = r.time.toEpochMilli()
            if (ms >= acc.bmrTime) {
                acc.bmrTime = ms
                acc.bmrKcal = r.basalMetabolicRate.inKilocaloriesPerDay
            }
        }
    }

    recordsByMetric[Metric.PRESSURE]?.filterIsInstance<BloodPressureRecord>()?.forEach { r ->
        val day = r.time.atZone(SHANGHAI).toLocalDate()
        buckets[day]?.let { acc ->
            acc.bpSysSum += r.systolic.inMillimetersOfMercury
            acc.bpDiaSum += r.diastolic.inMillimetersOfMercury
            acc.bpCount += 1
        }
    }

    recordsByMetric[Metric.GLUCOSE]?.filterIsInstance<BloodGlucoseRecord>()?.forEach { r ->
        val day = r.time.atZone(SHANGHAI).toLocalDate()
        buckets[day]?.let { acc ->
            val v = r.level.inMillimolesPerLiter
            acc.glucoseSum += v
            acc.glucoseCount += 1
            if (v < acc.glucoseMin) acc.glucoseMin = v
            if (v > acc.glucoseMax) acc.glucoseMax = v
        }
    }

    return buckets.mapValues { it.value.build() }
}

internal fun scoreDay(
    date: LocalDate,
    totals: DailyMetricTotals,
    targets: ActivityTargets,
    availableMetrics: Set<Metric>
): DailyScore {
    val clean = targets.normalized()
    val enabled = clean.enabledKinds()
    val scorable = enabled.filter { it.metric in availableMetrics }
    val totalWeight = scorable.sumOf { it.weight }.toDouble()

    val items = enabled.map { kind ->
        val missing = kind.metric !in availableMetrics
        val target = clean.targetFor(kind)
        val actual = if (missing) 0.0 else totals.valueFor(kind).coerceAtLeast(0.0)
        val maxPoints = if (!missing && totalWeight > 0.0) 100.0 * kind.weight / totalWeight else 0.0
        val ratio = if (!missing && target > 0) actual / target.toDouble() else 0.0
        val earned = ratio.coerceAtMost(1.0) * maxPoints
        GoalProgress(
            kind = kind,
            actual = actual,
            target = target,
            ratio = ratio,
            earnedPoints = earned,
            maxPoints = maxPoints,
            achieved = !missing && ratio >= 1.0,
            permissionMissing = missing
        )
    }

    val hasData = items.any { !it.permissionMissing && it.actual > 0.0 }
    val score = if (hasData && scorable.isNotEmpty()) {
        items.sumOf { it.earnedPoints }.roundToInt().coerceIn(0, 100)
    } else null
    val grade = gradeFor(score, clean.passScore)
    val closedCount = items.count { it.achieved }

    return DailyScore(
        date = date,
        score = score,
        grade = grade,
        items = items,
        closedCount = closedCount,
        activeCount = scorable.size,
        hasData = hasData
    )
}

internal fun computeStreak(
    scores: Map<LocalDate, DailyScore>,
    today: LocalDate,
    passScore: Int,
    rangeDates: List<LocalDate>? = null
): StreakSummary {
    fun passed(day: LocalDate): Boolean {
        val s = scores[day] ?: return false
        return s.score != null && s.score >= passScore
    }

    // Ongoing streak carries over from yesterday when today is still in progress.
    val anchor = if (passed(today)) today else today.minusDays(1)
    var current = 0
    var cursor = anchor
    while (passed(cursor)) {
        current++
        cursor = cursor.minusDays(1)
    }

    val ordered = (rangeDates ?: scores.keys.sorted()).filter { !it.isAfter(today) }.sorted()
    var best = 0
    var run = 0
    var prev: LocalDate? = null
    var achievedDays = 0
    var totalScored = 0
    for (d in ordered) {
        val item = scores[d]
        if (item?.score != null) totalScored++
        if (passed(d)) {
            achievedDays++
            run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1
            if (run > best) best = run
        } else {
            run = 0
        }
        prev = d
    }

    val recent7 = (6L downTo 0L).mapNotNull { scores[today.minusDays(it)] }
    return StreakSummary(
        current = current,
        best = maxOf(best, if (rangeDates == null) current else best),
        achievedDays = achievedDays,
        totalScoredDays = totalScored,
        recent7 = recent7
    )
}

internal fun buildPeriodStats(
    mode: PeriodMode,
    startDate: LocalDate,
    endDate: LocalDate,
    prevStart: LocalDate,
    prevEnd: LocalDate,
    today: LocalDate,
    allTotals: Map<LocalDate, DailyMetricTotals>,
    targets: ActivityTargets,
    selectedMetrics: Set<Metric>,
    availableMetrics: Set<Metric>,
    historyLimited: Boolean = false,
    includePrevious: Boolean = true,
    error: String? = null
): PeriodStats {
    val clean = targets.normalized()
    val periodDates = dateSequence(startDate, endDate)
    val prevDates = if (includePrevious) dateSequence(prevStart, prevEnd) else emptyList()

    val scoreMap = (prevDates + periodDates).distinct().associateWith { d ->
        scoreDay(d, allTotals[d] ?: DailyMetricTotals(), clean, availableMetrics)
    }

    val days = periodDates.map { d ->
        PeriodDaySummary(
            date = d,
            totals = allTotals[d] ?: DailyMetricTotals(),
            score = scoreMap.getValue(d),
            isFuture = d.isAfter(today)
        )
    }

    val elapsed = days.filter { !it.isFuture }
    val scored = elapsed.filter { it.score.score != null }
    val avgScore = scored.mapNotNull { it.score.score }.takeIf { it.isNotEmpty() }?.average()?.roundToInt()

    val prevScored = prevDates.filter { !it.isAfter(today) }.mapNotNull { scoreMap[it]?.score }
    val prevAvgScore = if (includePrevious) prevScored.takeIf { it.isNotEmpty() }?.average()?.roundToInt() else null

    val bestDay = scored.maxWithOrNull(compareBy<PeriodDaySummary> { it.score.score ?: -1 }.thenBy { it.date })
    val streak = computeStreak(scoreMap, today, clean.passScore, periodDates)

    val prevElapsedTotals = if (includePrevious) {
        prevDates.filter { !it.isAfter(today) }.map { allTotals[it] ?: DailyMetricTotals() }
    } else emptyList()

    val goalSummaries = ActivityGoalKind.entries.map { kind ->
        val enabled = clean.isEnabled(kind)
        val missing = kind.metric !in availableMetrics
        val target = clean.targetFor(kind)
        val values = elapsed.map { it.totals.valueFor(kind) }
        val positive = values.filter { it > 0.0 }
        val total = positive.sum()
        val dailyAvg = positive.takeIf { it.isNotEmpty() }?.average()
        val prevPositive = prevElapsedTotals.map { it.valueFor(kind) }.filter { it > 0.0 }
        val prevAvg = prevPositive.takeIf { it.isNotEmpty() }?.average()
        val achieved = if (!missing && target > 0) values.count { it >= target.toDouble() } else 0
        GoalPeriodSummary(
            kind = kind,
            enabled = enabled,
            permissionMissing = missing,
            target = target,
            total = total,
            recordedDays = positive.size,
            elapsedDays = elapsed.size,
            dailyAvg = dailyAvg,
            prevDailyAvg = prevAvg,
            achievedDays = achieved,
            maxValue = positive.maxOrNull() ?: 0.0
        )
    }

    val kindSessions = mutableMapOf<String, Int>()
    val kindMinutes = mutableMapOf<String, Double>()
    for (d in elapsed) {
        for ((k, stat) in d.totals.exerciseByKind) {
            kindSessions[k] = (kindSessions[k] ?: 0) + stat.sessions
            kindMinutes[k] = (kindMinutes[k] ?: 0.0) + stat.minutes
        }
    }
    val exerciseBreakdown = kindSessions.map { (k, c) ->
        ExerciseKindStat(k, c, kindMinutes[k] ?: 0.0)
    }.sortedByDescending { it.minutes }.take(6)

    val extraSummaries = buildExtraSummaries(elapsed, selectedMetrics, availableMetrics)

    return PeriodStats(
        mode = mode,
        startDate = startDate,
        endDate = endDate,
        days = days,
        avgScore = avgScore,
        prevAvgScore = prevAvgScore,
        bestDay = bestDay,
        achievedDays = streak.achievedDays,
        elapsedDays = elapsed.size,
        scoredDays = scored.size,
        streak = streak,
        goalSummaries = goalSummaries,
        exerciseBreakdown = exerciseBreakdown,
        extraSummaries = extraSummaries,
        historyLimited = historyLimited,
        loading = false,
        error = error
    )
}

private fun buildExtraSummaries(
    elapsed: List<PeriodDaySummary>,
    selectedMetrics: Set<Metric>,
    availableMetrics: Set<Metric>
): List<ExtraMetricSummary> = buildList {
    fun has(m: Metric) = m in selectedMetrics && m in availableMetrics

    if (has(Metric.DISTANCE)) {
        val vals = elapsed.map { it.totals.distanceKm }.filter { it > 0.0 }
        if (vals.isNotEmpty()) {
            add(ExtraMetricSummary(
                Metric.DISTANCE,
                "累计 ${fmtNumber(vals.sum(), "0.##")} 公里",
                "日均 ${fmtNumber(vals.average(), "0.##")} 公里 · ${vals.size} 天有记录"
            ))
        }
    }

    if (has(Metric.HEART)) {
        val avgs = elapsed.mapNotNull { it.totals.heartAvg }
        val mins = elapsed.mapNotNull { it.totals.heartMin }
        val maxs = elapsed.mapNotNull { it.totals.heartMax }
        if (avgs.isNotEmpty()) {
            add(ExtraMetricSummary(
                Metric.HEART,
                "均 ${fmtNumber(avgs.average(), "0")} 次/分",
                "范围 ${fmtNumber(mins.min(), "0")} – ${fmtNumber(maxs.max(), "0")} 次/分 · ${avgs.size} 天"
            ))
        }
    }

    if (has(Metric.WEIGHT)) {
        val weights = elapsed.mapNotNull { it.totals.weightKg }
        if (weights.isNotEmpty()) {
            val latest = weights.last()
            val delta = if (weights.size >= 2) weights.last() - weights.first() else null
            val deltaText = delta?.let {
                val sign = if (it > 0.05) "+" else ""
                " · 较期初 $sign${fmtNumber(it, "0.0")} kg"
            }.orEmpty()
            add(ExtraMetricSummary(
                Metric.WEIGHT,
                "最新 ${fmtNumber(latest, "0.0")} kg",
                "均 ${fmtNumber(weights.average(), "0.0")} kg$deltaText"
            ))
        }
    }

    if (has(Metric.FAT)) {
        val fats = elapsed.mapNotNull { it.totals.fatPercent }
        if (fats.isNotEmpty()) {
            val delta = if (fats.size >= 2) fats.last() - fats.first() else null
            val deltaText = delta?.let {
                val sign = if (it > 0.05) "+" else ""
                " · 较期初 $sign${fmtNumber(it, "0.0")}%"
            }.orEmpty()
            add(ExtraMetricSummary(
                Metric.FAT,
                "最新 ${fmtNumber(fats.last(), "0.0")}%",
                "均 ${fmtNumber(fats.average(), "0.0")}%$deltaText"
            ))
        }
    }

    if (has(Metric.OXYGEN)) {
        val avgs = elapsed.mapNotNull { it.totals.oxygenAvg }
        val mins = elapsed.mapNotNull { it.totals.oxygenMin }
        if (avgs.isNotEmpty()) {
            add(ExtraMetricSummary(
                Metric.OXYGEN,
                "均 ${fmtNumber(avgs.average(), "0.#")}%",
                "最低 ${fmtNumber(mins.min(), "0.#")}% · ${avgs.size} 天"
            ))
        }
    }

    if (has(Metric.PRESSURE)) {
        val pairs = elapsed.mapNotNull { d ->
            val s = d.totals.systolicAvg
            val di = d.totals.diastolicAvg
            if (s != null && di != null) s to di else null
        }
        if (pairs.isNotEmpty()) {
            val sys = pairs.map { it.first }.average()
            val dia = pairs.map { it.second }.average()
            add(ExtraMetricSummary(
                Metric.PRESSURE,
                "均 ${fmtNumber(sys, "0")}/${fmtNumber(dia, "0")} mmHg",
                "${pairs.size} 天有测量"
            ))
        }
    }

    if (has(Metric.GLUCOSE)) {
        val avgs = elapsed.mapNotNull { it.totals.glucoseAvg }
        val mins = elapsed.mapNotNull { it.totals.glucoseMin }
        val maxs = elapsed.mapNotNull { it.totals.glucoseMax }
        if (avgs.isNotEmpty()) {
            add(ExtraMetricSummary(
                Metric.GLUCOSE,
                "均 ${fmtNumber(avgs.average(), "0.0")} mmol/L",
                "范围 ${fmtNumber(mins.min(), "0.0")} – ${fmtNumber(maxs.max(), "0.0")} · ${avgs.size} 天"
            ))
        }
    }

    if (has(Metric.BMR)) {
        val vals = elapsed.mapNotNull { it.totals.bmrKcal }
        if (vals.isNotEmpty()) {
            add(ExtraMetricSummary(
                Metric.BMR,
                "均 ${fmtNumber(vals.average(), "#,##0")} 千卡/天",
                "${vals.size} 天有记录"
            ))
        }
    }
}

private val goalFormatters = ThreadLocal.withInitial { mutableMapOf<String, DecimalFormat>() }

internal fun fmtNumber(value: Number, pattern: String = "#,##0"): String =
    goalFormatters.get()!!.getOrPut(pattern) {
        DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.CHINA))
    }.format(value)

internal fun sleepDurationLabel(totalMinutes: Long): String {
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours == 0L -> "$minutes 分钟"
        minutes == 0L -> "$hours 小时"
        else -> "$hours 小时 $minutes 分钟"
    }
}

internal fun formatMinutesHM(minutes: Double, compact: Boolean = false): String {
    val total = minutes.roundToInt().coerceAtLeast(0)
    val h = total / 60
    val m = total % 60
    return if (compact) {
        "%d:%02d".format(Locale.CHINA, h, m)
    } else when {
        h > 0 && m > 0 -> "$h 小时 $m 分"
        h > 0 -> "$h 小时"
        else -> "$m 分钟"
    }
}

internal fun formatGoalTarget(kind: ActivityGoalKind, target: Int): String = when (kind) {
    ActivityGoalKind.STEPS -> "${fmtNumber(target, "#,##0")} 步"
    ActivityGoalKind.ACTIVE -> "${fmtNumber(target, "#,##0")} 千卡"
    ActivityGoalKind.EXERCISE -> "$target 分钟"
    ActivityGoalKind.SLEEP -> sleepDurationLabel(target.toLong())
}

internal fun formatGoalValue(kind: ActivityGoalKind, value: Double, withUnit: Boolean = true): String = when (kind) {
    ActivityGoalKind.STEPS -> fmtNumber(value.roundToInt(), "#,##0") + if (withUnit) " 步" else ""
    ActivityGoalKind.ACTIVE -> fmtNumber(value.roundToInt(), "#,##0") + if (withUnit) " 千卡" else ""
    ActivityGoalKind.EXERCISE -> "${value.roundToInt()}" + if (withUnit) " 分钟" else ""
    ActivityGoalKind.SLEEP -> if (withUnit) sleepDurationLabel(value.roundToInt().coerceAtLeast(0).toLong()) else formatMinutesHM(value, compact = true)
}

internal fun formatPercentDelta(current: Double?, previous: Double?): String? {
    if (current == null || previous == null || previous <= 0.0) return null
    val pct = ((current - previous) / previous * 100.0).roundToInt()
    return when {
        pct > 0 -> "+$pct%"
        pct < 0 -> "$pct%"
        else -> "持平"
    }
}
