package com.personal.healthbridge

import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DashboardTest {
    private val day = LocalDate.of(2026, 1, 2).dayRange()
    private val t = day.start
    private val later = t.plusSeconds(3600)
    private val meta = Metadata.unknownRecordingMethod()
    private val z = t.offset

    @Test fun checkStatusIsIndependentOfTheDisplayedDate() {
        assertEquals(Check.VERIFIED, checkFor("OK"))
        assertEquals(Check.EMPTY, checkFor("EMPTY"))
        assertEquals(Check.PENDING, checkFor(null))
        assertEquals(Check.FAILED, checkFor("SH_DENIED"))
        for (metric in Metric.entries) assertEquals("—", summarize(metric, day, emptyList()).value)
    }

    @Test fun stepsAreSummedOnceByShanghaiHourWithExclusiveEnd() {
        val data = listOf(StepsRecord(t, z, later, z, 1222, meta),
            StepsRecord(later, z, later.plusSeconds(1800), z, 12, meta),
            StepsRecord(day.end, z, day.end.plusSeconds(30), z, 1, meta))
        val result = summarize(Metric.STEPS, day, data)
        assertEquals("1,234", result.value)
        assertEquals(mapOf(0 to 1222.0, 1 to 12.0), result.hourly)
        assertEquals(result, summarize(Metric.STEPS, day, data.reversed()))
    }

    @Test fun latestHeartRateUsesMeasurementNotOrderAndExcludesMidnightOfNextDay() {
        val points = listOf(HeartRateRecord.Sample(day.end, 99), HeartRateRecord.Sample(t.plusSeconds(30), 80),
            HeartRateRecord.Sample(t, 60))
        val row = HeartRateRecord(t, z, day.end.plusSeconds(1), z, points, meta)
        val result = summarize(Metric.HEART, day, listOf(row))
        assertEquals("80", result.value)
        assertEquals(mapOf(0 to 70.0), result.hourly)
        assertTrue("最低 / 最高" to "60 / 80 次/分" in result.details)
    }

    @Test fun sleepAppearsOnlyOnWakeDateWithRealStages() {
        val a = t.minusSeconds(3600)
        val stages = listOf(SleepSessionRecord.Stage(a, t, SleepSessionRecord.STAGE_TYPE_DEEP),
            SleepSessionRecord.Stage(t, later, SleepSessionRecord.STAGE_TYPE_AWAKE))
        val data = listOf(SleepSessionRecord(a, z, later, z, meta, stages = stages))
        val result = summarize(Metric.SLEEP, day, data)
        assertEquals("2 小时", result.value)
        assertEquals("", result.unit)
        assertTrue("深睡" to "1 小时 0 分" in result.details)
        assertTrue("清醒" to "1 小时 0 分" in result.details)
        assertFalse(result.details.any { it.first == "浅睡" })
        assertEquals("—", summarize(Metric.SLEEP, day.date.minusDays(1).dayRange(), data).value)
    }

    @Test fun sleepLabelUsesEachUnitOnceWithoutAClockSuffix() {
        val start = t.minusSeconds(2 * 3600)
        val end = t.plusSeconds(5 * 3600 + 24 * 60 + 50)
        val record = SleepSessionRecord(start, z, end, z, meta)
        val result = summarize(Metric.SLEEP, day, listOf(record))
        assertEquals("7 小时 24 分钟", result.value)
        assertTrue(result.unit.isEmpty())
        assertEquals("含清醒 · 1 段", result.caption)
        assertTrue("会话总时长" to "7 小时 24 分" in result.details)
    }

    @Test fun shortSleepAndMultipleSessionsKeepTheirExistingDuration() {
        fun session(start: Long, seconds: Long) =
            SleepSessionRecord(t.plusSeconds(start), z, t.plusSeconds(start + seconds), z, meta)
        val nap = session(0, 35 * 60)
        assertEquals("35 分钟", summarize(Metric.SLEEP, day, listOf(nap)).value)
        assertEquals("45 秒", summarize(Metric.SLEEP, day, listOf(session(0, 45))).value)
        val two = summarize(Metric.SLEEP, day, listOf(nap, session(3600, 31 * 60)))
        assertEquals("1 小时 6 分钟", two.value)
        assertEquals("含清醒 · 2 段", two.caption)
        assertEquals("—", summarize(Metric.SLEEP, day, emptyList()).value)
    }

    @Test fun sleepGoalsUseEitherWordsOrACompactClockWithoutTrailingUnits() {
        val kind = ActivityGoalKind.SLEEP
        assertEquals("7 小时 30 分钟", formatGoalValue(kind, 450.0))
        assertEquals("7:30", formatGoalValue(kind, 450.0, withUnit = false))
        assertEquals("8 小时", formatGoalTarget(kind, 480))
        assertEquals("30 分钟", formatGoalValue(ActivityGoalKind.EXERCISE, 30.0))
    }

    @Test fun identicalScaleValuesCollapseButDifferentTimesAreKept() {
        val first = WeightRecord(t, z, Mass.kilograms(63.2), meta)
        val second = WeightRecord(t, z, Mass.kilograms(63.2f.toDouble()), meta)
        val third = WeightRecord(later, z, Mass.kilograms(63.1), meta)
        val weight = summarize(Metric.WEIGHT, day, listOf(first, second, third))
        assertEquals("63.1", weight.value)
        assertEquals("2 个采样点", weight.details.first().second)
        val fat = BodyFatRecord(t, z, Percentage(19.2), meta)
        assertEquals("1 个采样点", summarize(Metric.FAT, day, listOf(fat, fat)).details.first().second)
    }

    @Test fun unitsAndTotalsMatchHealthConnect() {
        val distance = DistanceRecord(t, z, later, z, Length.meters(1234.0), meta)
        assertEquals("1.234", summarize(Metric.DISTANCE, day, listOf(distance)).value)
        val active = ActiveCaloriesBurnedRecord(t, z, later, z, Energy.kilocalories(57.5), meta)
        assertEquals("57.5", summarize(Metric.ACTIVE, day, listOf(active)).value)
        val basal = BasalMetabolicRateRecord(t, z, Power.kilocaloriesPerDay(1670.0), meta)
        assertEquals("1,670", summarize(Metric.BMR, day, listOf(basal)).value)
        val oxygen = OxygenSaturationRecord(t, z, Percentage(95.0), meta)
        assertEquals("95", summarize(Metric.OXYGEN, day, listOf(oxygen)).value)
        val exercise = ExerciseSessionRecord(t, z, later, z, meta, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING)
        assertEquals("跑步", summarize(Metric.EXERCISE, day, listOf(exercise)).details.single().first)
        val pressure = BloodPressureRecord(t, z, meta, Pressure.millimetersOfMercury(119.0), Pressure.millimetersOfMercury(79.0))
        assertEquals("119/79", summarize(Metric.PRESSURE, day, listOf(pressure)).value)
        val glucose = BloodGlucoseRecord(t, z, meta, BloodGlucose.millimolesPerLiter(4.8))
        assertEquals("4.8", summarize(Metric.GLUCOSE, day, listOf(glucose)).value)
    }

    @Test fun mappedExerciseTypesRenderChineseNames() {
        val samples = mapOf(
            ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON to "羽毛球",
            ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL to "篮球",
            ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY to "动感单车",
            ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER to "公开水域游泳",
            ExerciseSessionRecord.EXERCISE_TYPE_TABLE_TENNIS to "乒乓球",
            ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING to "拉伸"
        )
        for ((code, expected) in samples) {
            val session = ExerciseSessionRecord(t, z, later, z, meta, code)
            assertEquals(expected, session.kind())
        }
        val other = ExerciseSessionRecord(t, z, later, z, meta, ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT, title = "JUMP_ROPE")
        assertEquals("JUMP_ROPE", other.kind())
        val unnamed = ExerciseSessionRecord(t, z, later, z, meta, ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT)
        assertEquals("其他运动", unnamed.kind())
    }

    @Test fun scaleOriginLabelCallbackIsSupported() {
        val weight = WeightRecord(t, z, Mass.kilograms(64.5), meta)
        val summary = summarize(Metric.WEIGHT, day, listOf(weight)) { pkg -> if (pkg == "com.fitdays") "Fitdays" else pkg }
        assertEquals("64.5", summary.value)
        assertEquals(1, summary.details.count { it.first == "记录来源" })
    }
}
