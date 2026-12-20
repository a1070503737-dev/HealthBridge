package com.personal.healthbridge

import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class ActivityGoalsTest {
    private val meta = Metadata.unknownRecordingMethod()
    private val allGoalMetrics = setOf(Metric.STEPS, Metric.ACTIVE, Metric.EXERCISE, Metric.SLEEP)

    @Test fun weightedScoreNormalizesAcrossEnabledAndAvailableGoals() {
        val day = LocalDate.of(2026, 12, 18)
        val targets = ActivityTargets(
            stepsTarget = 10000,
            activeTarget = 400,
            exerciseTarget = 30,
            sleepTargetMinutes = 480,
            passScore = 80
        )
        // 50% steps (15), 100% active (25), 200% exercise capped at 100% (25), 50% sleep (10) -> 75
        val totals = DailyMetricTotals(steps = 5000.0, activeKcal = 400.0, exerciseMinutes = 60.0, sleepMinutes = 240.0)
        val scored = scoreDay(day, totals, targets, allGoalMetrics)
        assertEquals(75, scored.score)
        assertEquals(ScoreGrade.GOOD, scored.grade)
        assertEquals(2, scored.closedCount)
        assertEquals(4, scored.activeCount)
        assertTrue(scored.hasData)

        // Overachievement in one dimension never inflates total above 100 or compensates missing goals.
        val unbalanced = DailyMetricTotals(steps = 30000.0, activeKcal = 0.0, exerciseMinutes = 0.0, sleepMinutes = 0.0)
        val partial = scoreDay(day, unbalanced, targets, allGoalMetrics)
        assertEquals(30, partial.score)
        assertEquals(ScoreGrade.NEEDS_WORK, partial.grade)
        assertEquals(1, partial.closedCount)

        // When sleep is disabled, weights (30, 25, 25 -> sum 80) renormalize to 100.
        val noSleep = targets.copy(sleepEnabled = false)
        val fullThree = DailyMetricTotals(steps = 10000.0, activeKcal = 400.0, exerciseMinutes = 30.0)
        val renorm = scoreDay(day, fullThree, noSleep, allGoalMetrics)
        assertEquals(100, renorm.score)
        assertEquals(ScoreGrade.EXCELLENT, renorm.grade)
        assertEquals(3, renorm.closedCount)

        // Missing Health Connect permission marks item as missing and renormalizes remaining weights.
        val missingSleepPerm = scoreDay(day, fullThree, targets, setOf(Metric.STEPS, Metric.ACTIVE, Metric.EXERCISE))
        assertEquals(100, missingSleepPerm.score)
        assertEquals(3, missingSleepPerm.activeCount)
        assertTrue(missingSleepPerm.items.single { it.kind == ActivityGoalKind.SLEEP }.permissionMissing)
    }

    @Test fun emptyDayReturnsNullScoreInsteadOfZero() {
        val day = LocalDate.of(2026, 12, 18)
        val result = scoreDay(day, DailyMetricTotals(), ActivityTargets(), allGoalMetrics)
        assertNull(result.score)
        assertFalse(result.hasData)
        assertEquals(ScoreGrade.NONE, result.grade)
    }

    @Test fun streakCarriesFromYesterdayWhenTodayIsInProgress() {
        val today = LocalDate.of(2026, 12, 18)
        val targets = ActivityTargets(passScore = 80)
        fun mk(d: LocalDate, s: Int?) = DailyScore(
            date = d,
            score = s,
            grade = gradeFor(s, 80),
            items = emptyList(),
            closedCount = 0,
            activeCount = 4,
            hasData = s != null
        )

        // Yesterday & day before passed, today still at 50 -> current streak should still be 2.
        val map1 = mapOf(
            today.minusDays(4) to mk(today.minusDays(4), 90),
            today.minusDays(3) to mk(today.minusDays(3), 65),
            today.minusDays(2) to mk(today.minusDays(2), 82),
            today.minusDays(1) to mk(today.minusDays(1), 88),
            today to mk(today, 50)
        )
        val streak1 = computeStreak(map1, today, 80)
        assertEquals(2, streak1.current)
        assertEquals(2, streak1.best)
        assertEquals(3, streak1.achievedDays)
        assertEquals(5, streak1.totalScoredDays)

        // Once today reaches 85, current streak becomes 3.
        val map2 = map1 + (today to mk(today, 85))
        val streak2 = computeStreak(map2, today, 80)
        assertEquals(3, streak2.current)
        assertEquals(3, streak2.best)
    }

    @Test fun weekAndMonthRangesFollowIsoCalendarAndLeapYears() {
        // 2026-12-18 is Friday -> Monday 12-14 to Sunday 12-20.
        val (ws, we) = weekRange(LocalDate.of(2026, 12, 18))
        assertEquals(LocalDate.of(2026, 12, 14), ws)
        assertEquals(LocalDate.of(2026, 12, 20), we)

        // Leap year February 2028
        val (ms, me) = monthRange(YearMonth.of(2028, 2))
        assertEquals(LocalDate.of(2028, 2, 1), ms)
        assertEquals(LocalDate.of(2028, 2, 29), me)
    }

    @Test fun extractDailyTotalsMatchesDashboardAttributionAndDeduplication() {
        val d1 = LocalDate.of(2026, 12, 16)
        val d2 = LocalDate.of(2026, 12, 17)
        val t1 = d1.dayRange().start.plusSeconds(3600)
        val t2 = d2.dayRange().start.plusSeconds(7200)
        val z1 = t1.offset
        val z2 = t2.offset

        // Cross-midnight sleep starting on d1 23:00 and ending on d2 06:30 -> attributed to wake day d2 (450 min).
        val sleepStart = d1.dayRange().end.minusSeconds(3600)
        val sleepEnd = d2.dayRange().start.plusSeconds(6 * 3600 + 1800)

        val records = mapOf<Metric, List<Record>>(
            Metric.STEPS to listOf(
                StepsRecord(t1, z1, t1.plusSeconds(1800), z1, 4500, meta),
                StepsRecord(t1.plusSeconds(3600), z1, t1.plusSeconds(5400), z1, 3500, meta)
            ),
            Metric.ACTIVE to listOf(
                ActiveCaloriesBurnedRecord(t1, z1, t1.plusSeconds(3600), z1, Energy.kilocalories(420.0), meta)
            ),
            Metric.EXERCISE to listOf(
                ExerciseSessionRecord(t1, z1, t1.plusSeconds(2700), z1, meta, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING)
            ),
            Metric.SLEEP to listOf(
                SleepSessionRecord(sleepStart, sleepStart.offset, sleepEnd, sleepEnd.offset, meta)
            ),
            Metric.DISTANCE to listOf(
                DistanceRecord(t1, z1, t1.plusSeconds(3600), z1, Length.meters(6250.0), meta)
            ),
            Metric.HEART to listOf(
                HeartRateRecord(
                    t1, z1, t1.plusSeconds(120), z1,
                    listOf(HeartRateRecord.Sample(t1, 60), HeartRateRecord.Sample(t1.plusSeconds(60), 100)),
                    meta
                )
            ),
            Metric.WEIGHT to listOf(
                WeightRecord(t1, z1, Mass.kilograms(70.5), meta),
                WeightRecord(t1, z1, Mass.kilograms(70.5f.toDouble()), meta),
                WeightRecord(t2, z2, Mass.kilograms(69.8), meta)
            )
        )

        val extracted = extractDailyTotals(listOf(d1, d2), records)
        val day1 = extracted.getValue(d1)
        val day2 = extracted.getValue(d2)

        assertEquals(8000.0, day1.steps, 0.01)
        assertEquals(420.0, day1.activeKcal, 0.01)
        assertEquals(45.0, day1.exerciseMinutes, 0.01)
        assertEquals(1, day1.exerciseSessions)
        assertEquals(0.0, day1.sleepMinutes, 0.01)
        assertEquals(6.25, day1.distanceKm, 0.001)
        assertEquals(80.0, day1.heartAvg!!, 0.01)
        assertEquals(70.5, day1.weightKg!!, 0.01)

        assertEquals(450.0, day2.sleepMinutes, 0.01)
        assertEquals(69.8, day2.weightKg!!, 0.01)
    }

    @Test fun periodStatsIgnoresFutureAndEmptyDaysAndComputesPeriodDelta() {
        val today = LocalDate.of(2026, 12, 18) // Friday
        val (start, end) = weekRange(today) // Dec 14 .. Dec 20
        val prevStart = start.minusDays(7)
        val prevEnd = end.minusDays(7)
        val targets = ActivityTargets(stepsTarget = 8000, activeTarget = 400, exerciseTarget = 30, sleepTargetMinutes = 450)

        val totals = mapOf(
            // Previous week: 1 day at 50% (score 50)
            prevStart to DailyMetricTotals(steps = 4000.0, activeKcal = 200.0, exerciseMinutes = 15.0, sleepMinutes = 225.0),
            // Current week: Mon 100%, Tue 80%, Wed empty, Thu 100%, Fri empty, Sat/Sun future
            start to DailyMetricTotals(
                steps = 8000.0, activeKcal = 400.0, exerciseMinutes = 30.0, sleepMinutes = 450.0,
                exerciseSessions = 1, exerciseByKind = mapOf("跑步" to ExerciseKindStat("跑步", 1, 30.0)),
                distanceKm = 5.0, weightKg = 70.0
            ),
            start.plusDays(1) to DailyMetricTotals(
                steps = 6400.0, activeKcal = 320.0, exerciseMinutes = 24.0, sleepMinutes = 360.0,
                exerciseSessions = 1, exerciseByKind = mapOf("骑行" to ExerciseKindStat("骑行", 1, 24.0)),
                distanceKm = 3.0
            ),
            start.plusDays(3) to DailyMetricTotals(
                steps = 9000.0, activeKcal = 450.0, exerciseMinutes = 40.0, sleepMinutes = 480.0,
                exerciseSessions = 1, exerciseByKind = mapOf("跑步" to ExerciseKindStat("跑步", 1, 40.0)),
                weightKg = 69.5
            )
        )

        val stats = buildPeriodStats(
            mode = PeriodMode.WEEK,
            startDate = start,
            endDate = end,
            prevStart = prevStart,
            prevEnd = prevEnd,
            today = today,
            allTotals = totals,
            targets = targets,
            selectedMetrics = setOf(Metric.STEPS, Metric.ACTIVE, Metric.EXERCISE, Metric.SLEEP, Metric.DISTANCE, Metric.WEIGHT),
            availableMetrics = setOf(Metric.STEPS, Metric.ACTIVE, Metric.EXERCISE, Metric.SLEEP, Metric.DISTANCE, Metric.WEIGHT)
        )

        assertEquals(7, stats.days.size)
        assertEquals(5, stats.elapsedDays) // Mon..Fri
        assertEquals(3, stats.scoredDays) // Mon, Tue, Thu
        assertEquals(3, stats.achievedDays) // 100, 80, 100 all >= 80
        assertEquals(93, stats.avgScore) // (100 + 80 + 100) / 3 = 93.33 -> 93
        assertEquals(50, stats.prevAvgScore)
        assertEquals(start.plusDays(3), stats.bestDay?.date) // tie broken by latest date
        assertEquals(2, stats.exerciseBreakdown.size)
        assertEquals("跑步", stats.exerciseBreakdown.first().kind)
        assertEquals(70.0, stats.exerciseBreakdown.first().minutes, 0.01)
        assertTrue(stats.extraSummaries.any { it.metric == Metric.DISTANCE && "8 公里" in it.primary })
        assertTrue(stats.extraSummaries.any { it.metric == Metric.WEIGHT && "-0.5 kg" in it.secondary })

        // When previous period is excluded (no history permission), prevAvgScore is null.
        val noPrev = buildPeriodStats(
            mode = PeriodMode.WEEK,
            startDate = start,
            endDate = end,
            prevStart = prevStart,
            prevEnd = prevEnd,
            today = today,
            allTotals = totals,
            targets = targets,
            selectedMetrics = allGoalMetrics,
            availableMetrics = allGoalMetrics,
            historyLimited = true,
            includePrevious = false
        )
        assertNull(noPrev.prevAvgScore)
        assertTrue(noPrev.historyLimited)
    }

    @Test fun targetNormalizationAndFormatting() {
        val raw = ActivityTargets(stepsTarget = -10, activeTarget = 99999, exerciseTarget = 0, sleepTargetMinutes = 1000, passScore = 10)
        val clean = raw.normalized()
        assertEquals(ActivityGoalKind.STEPS.minTarget, clean.stepsTarget)
        assertEquals(ActivityGoalKind.ACTIVE.maxTarget, clean.activeTarget)
        assertEquals(ActivityGoalKind.EXERCISE.minTarget, clean.exerciseTarget)
        assertEquals(ActivityGoalKind.SLEEP.maxTarget, clean.sleepTargetMinutes)
        assertEquals(50, clean.passScore)

        assertEquals("7 小时 30 分钟", formatGoalTarget(ActivityGoalKind.SLEEP, 450))
        assertEquals("8 小时", formatGoalTarget(ActivityGoalKind.SLEEP, 480))
        assertEquals("8,000 步", formatGoalTarget(ActivityGoalKind.STEPS, 8000))
        assertEquals("+25%", formatPercentDelta(500.0, 400.0))
        assertEquals("-20%", formatPercentDelta(400.0, 500.0))
        assertEquals("持平", formatPercentDelta(400.0, 400.0))
        assertNull(formatPercentDelta(400.0, 0.0))
    }
}
