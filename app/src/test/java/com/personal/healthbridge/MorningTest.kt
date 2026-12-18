package com.personal.healthbridge

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.Metadata
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class MorningTest {
    private val today = LocalDate.of(2027, 1, 1)
    private val yesterday = today.minusDays(1)
    private val day = yesterday.dayRange()
    private val atEight = Instant.parse("2027-01-01T00:00:00Z")
    private val plan = AdvicePlan("daily", 0, MORNING_MINUTE, AdviceRange.YESTERDAY, Goal.HEALTH,
        setOf(Metric.STEPS), atEight.toEpochMilli())
    private val meta = Metadata.unknownRecordingMethod()

    @Test fun shanghaiYesterdayIsACompleteCalendarDayEvenAcrossYears() {
        assertEquals(listOf(yesterday), analysisDays(today, AdviceRange.YESTERDAY))
        assertEquals(Instant.parse("2026-12-30T16:00:00Z"), day.start)
        assertEquals(Instant.parse("2026-12-31T16:00:00Z"), day.end)
        assertEquals(listOf(LocalDate.of(2028,2,29)), analysisDays(LocalDate.of(2028,3,1), AdviceRange.YESTERDAY))
    }

    @Test fun morningUsesOnlyPreviousDayAndPlansForToday() = runBlocking {
        val preview = buildAdvicePreview(today, plan.period, plan.metrics, plan.goal, "", plan.permissions()) { _, range ->
            assertEquals(day, range)
            fun steps(t: Instant, count: Long) = StepsRecord(t, t.offset, t.plusSeconds(60), t.offset, count, meta)
            listOf(steps(day.start.minusSeconds(60), 88), steps(day.start, 500), steps(day.end.minusSeconds(60), 67),
                steps(day.end, 99))
        }
        assertTrue("567 步" in preview.text)
        assertTrue("昨天" in preview.text && "今天的安排" in preview.text)
        assertFalse("7 个完整日" in preview.text || "今天，数据尚不完整" in preview.text)
        assertFalse("2026-" in preview.text || "2027-" in preview.text)
    }

    @Test fun priorNightSleepIsAttributedToWakeDayOnly() = runBlocking {
        val sleep = Metric.SLEEP
        val preview = buildAdvicePreview(today, plan.period, setOf(sleep), plan.goal, "",
            setOf(HealthPermission.getReadPermission(sleep.target))) { _, range ->
            assertEquals(yesterday.minusDays(1).dayRange().start, range.start)
            assertEquals(day.end, range.end)
            fun sleepAt(t: Instant) = SleepSessionRecord(t.minusSeconds(3600), t.offset, t.plusSeconds(7 * 3600L), t.offset, meta)
            listOf(sleepAt(day.start), sleepAt(day.end))
        }
        assertTrue("480 分钟" in preview.text)
        assertFalse("960 分钟" in preview.text)
    }

    @Test fun emptyYesterdayNeverSubstitutesToday() = runBlocking {
        val t = day.end
        val preview = buildAdvicePreview(today, plan.period, plan.metrics, plan.goal, "", plan.permissions()) { _, _ ->
            listOf(StepsRecord(t, t.offset, t.plusSeconds(60), t.offset, 80, meta))
        }
        assertTrue(preview.included.isEmpty())
        assertThrows(CoachError::class.java) { payload(ChatTarget.parse("https://example.org", "demo"), preview) }
        Unit
    }

    @Test fun runsOnceInTheCorrectSlotAndRejectsLatePreviousDay() {
        assertEquals(480, MORNING_MINUTE)
        assertEquals(atEight.toEpochMilli(), plan.next(atEight.minusSeconds(1)))
        assertNull(plan.dueSlot(atEight.minusSeconds(1)))
        assertEquals(atEight.toEpochMilli(), plan.dueSlot(atEight.plusSeconds(7200)))
        assertNull(plan.dueSlot(atEight.plusSeconds(17 * 3600L)))
        assertEquals(atEight.plusSeconds(86400).toEpochMilli(), plan.dueSlot(atEight.plusSeconds(86400)))
        val d = today.toEpochDay()
        assertTrue(morningAlreadyAttempted(d, d))
        assertFalse(morningAlreadyAttempted(d, d + 1))
        assertFalse(morningAlreadyAttempted(d, null))
    }

    @Test fun newAndPreUpgradePlansAndReportsKeepTheirOriginalScope() {
        assertEquals(plan, AdvicePlan.decode(plan.encode()))
        val report = Brief(12, today, plan.period, plan.goal, true, "建议")
        assertEquals(report, Brief.decode(report.encode()))
        assertEquals(yesterday.toString(), report.range)
        assertEquals("1月1日建议", report.heading)
        val oldPlan = """{"id":"daily","weekday":0,"minutes":480,"week":true,"goal":"HEALTH","metrics":"STEPS","first":12}"""
        val oldBrief = """{"created":12,"day":"2027-01-01","week":false,"goal":"HEALTH","auto":true,"answer":"建议"}"""
        assertEquals(AdviceRange.WEEK, AdvicePlan.decode(oldPlan).period)
        assertEquals(AdviceRange.TODAY, AdvicePlan.decode(oldPlan.replace("true","false")).period)
        assertEquals(today.toString(), Brief.decode(oldBrief).range)
        assertEquals("2026-12-25 至 2026-12-31", Brief.decode(oldBrief.replace("false","true")).range)
    }

    @Test fun initialScheduleUsesDelayWithoutOverrideAndSubsequentCalibratesWallClock() {
        val id = java.util.UUID.randomUUID()
        val scheduled = plan.copy(id = id.toString())
        val initial = scheduled.initialRequest(atEight.minusSeconds(3600))
        assertEquals(id, initial.id)
        assertEquals(3_600_000L, initial.workSpec.initialDelay)
        assertEquals(Long.MAX_VALUE, initial.workSpec.nextScheduleTimeOverride)

        val immediate = scheduled.initialRequest(atEight.plusSeconds(30))
        assertEquals(0L, immediate.workSpec.initialDelay)
        assertEquals(Long.MAX_VALUE, immediate.workSpec.nextScheduleTimeOverride)

        val nextSlot = scheduled.next(atEight.plusSeconds(30))
        val updated = scheduled.nextRequest(nextSlot)
        assertEquals(id, updated.id)
        assertEquals(0L, updated.workSpec.initialDelay)
        assertEquals(nextSlot, updated.workSpec.nextScheduleTimeOverride)
    }
}
