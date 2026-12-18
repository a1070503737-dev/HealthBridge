package com.personal.healthbridge

import androidx.health.connect.client.permission.HealthPermission
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class BriefTest {
    private val first = Instant.parse("2026-01-05T00:00:00Z") // Monday 08:00 Shanghai
    private val plan = AdvicePlan("job", 1, 480, AdviceRange.WEEK, Goal.RECOVERY,
        setOf(Metric.STEPS, Metric.SLEEP), first.toEpochMilli())

    @Test fun dailyRollsAtShanghaiMidnightAndYearBoundary() {
        val before = Instant.parse("2026-12-31T15:59:59Z")
        val next = Instant.parse("2026-12-31T16:00:00Z")
        assertEquals(next.toEpochMilli(), nextAnalysis(before, 0, 0))
        assertEquals(next.plusSeconds(86400).toEpochMilli(), nextAnalysis(next, 0, 0))
        assertEquals("每天 00:00", cadenceLabel(0, 0))
    }

    @Test fun weeklyCadenceReturnsToSelectedTimeAfterDelay() {
        assertEquals("每周一 08:00", plan.label)
        assertNull(plan.dueSlot(first.minusMillis(1)))
        assertEquals(first.toEpochMilli(), plan.dueSlot(first))
        assertEquals(first.toEpochMilli(), plan.dueSlot(first.plusSeconds(7200)))
        assertEquals(first.plusSeconds(7 * 86400L).toEpochMilli(), plan.next(first.plusSeconds(7200)))
        assertEquals(first.plusSeconds(14 * 86400L).toEpochMilli(), plan.dueSlot(first.plusSeconds(15 * 86400L)))
    }

    @Test fun disabledOrReplacedPlanCannotSendAndDuplicateSlotsAreSkipped() {
        assertTrue(maySendSlot("a", "a", 1, 2))
        assertFalse(maySendSlot("a", "a", 2, 2))
        assertFalse(maySendSlot("a", "a", 2, 1))
        assertFalse(maySendSlot("a", "b", 1, 2))
        assertFalse(maySendSlot(null, "a", 1, 2))
    }

    @Test fun requiresCurrentBackgroundGrantAndEverySelectedMetric() {
        val grants = plan.permissions()
        assertEquals(3, grants.size)
        assertTrue(plan.permitted(plan.metrics, grants))
        assertFalse(plan.permitted(plan.metrics, grants - HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND))
        assertFalse(plan.permitted(plan.metrics, grants - HealthPermission.getReadPermission(Metric.SLEEP.target)))
        assertFalse(plan.permitted(setOf(Metric.SLEEP), grants))
    }

    @Test fun onlyScheduleAndScopeAreSerialized() {
        assertEquals(plan, AdvicePlan.decode(plan.encode()))
        assertFalse(plan.encode().contains("note"))
        assertFalse(plan.encode().contains("token"))
        assertThrows(IllegalArgumentException::class.java) { plan.copy(weekday = 8) }
        assertThrows(IllegalArgumentException::class.java) { plan.copy(minutes = 1440) }
        assertThrows(IllegalArgumentException::class.java) { plan.copy(metrics = emptySet()) }
    }

    @Test fun briefRoundTripPreservesOriginalAnswerAndWindow() {
        val brief = Brief(100, LocalDate.of(2026,1,5), AdviceRange.WEEK, Goal.MUSCLE, true, "运动｜慢走\n饮食｜均衡\n恢复｜休息")
        assertEquals(brief, Brief.decode(brief.encode()))
        assertEquals("2025-12-29 至 2026-01-04", brief.range)
        assertEquals("2026-01-05", brief.copy(period = AdviceRange.TODAY).range)
    }

    @Test fun displayUsesActualLabeledLinesAndNeverInventsMissingCategories() {
        val answer = "运动｜散步\n**饮食**：搭配蔬菜\n- 恢复:早点休息\n\n详细说明"
        assertEquals(listOf("运动" to "散步", "饮食" to "搭配蔬菜", "恢复" to "早点休息"), briefLines(answer))
        assertTrue(briefLines("饮食｜蔬菜\n恢复｜休息").isEmpty())
        assertTrue(briefLines("请先就医\n$answer").isEmpty())
    }
}
