package com.personal.healthbridge

import org.junit.Assert.*
import org.junit.Test

class QuickStartTest {
    private val selection = listOf(Metric.HEART, Metric.STEPS)
    private val fresh = State(selected = selection)
    private fun result(key: String, code: String) = SyncStatus(key, 1L, 0L, 0, 0, code, "", "")

    @Test fun onboardingRequiresOverlap() {
        assertEquals(SetupStep.SELECT, State().setupStep())
        assertEquals(SetupStep.SAMSUNG, fresh.setupStep())
        val samsung = fresh.copy(shRead = setOf(Metric.STEPS))
        assertEquals(SetupStep.CONNECT, samsung.setupStep())
        val disjoint = samsung.copy(hcAccess = setOf(Metric.HEART))
        assertTrue(disjoint.readyMetrics().isEmpty())
        assertEquals(SetupStep.CONNECT, disjoint.setupStep())
        val ready = samsung.copy(hcAccess = selection.toSet())
        assertEquals(listOf(Metric.STEPS), ready.readyMetrics())
        assertEquals(SetupStep.SYNC, ready.setupStep())
        assertFalse(ready.auto)
    }

    @Test fun diagnosticOrFailureIsNotFirstSync() {
        assertTrue(needsSetup(selection, emptyList()))
        assertTrue(needsSetup(selection, listOf(result("HEART_PROBE","OK"),result("STEPS","ERROR"))))
        assertFalse(needsSetup(selection, listOf(result("HEART","EMPTY"))))
        assertFalse(needsSetup(selection, listOf(result("STEPS","OK"))))
        assertTrue(needsSetup(selection, listOf(result("FAT","OK"))))
    }

    @Test fun hideNoRecordsBehindAvailableValuesWithoutDroppingAnySelection() {
        val selected = Metric.entries.toList()
        val readings = mapOf(Metric.STEPS to Reading(), Metric.HEART to Reading(error = "授权"),
            Metric.WEIGHT to Reading(value = "0"), Metric.GLUCOSE to Reading(value = "有记录"))
        val order = orderedMetrics(selected, readings)
        assertEquals(listOf(Metric.WEIGHT, Metric.GLUCOSE, Metric.HEART), order.take(3))
        assertEquals(selected.size, order.size)
        assertEquals(selected.toSet(), order.toSet())
        assertEquals(listOf(Metric.SLEEP), orderedMetrics(listOf(Metric.SLEEP), readings))
    }

    @Test fun presetsAreValidAndDailyPreservesExistingDefaults() {
        assertEquals(ActivityTargets(), Routine.DAILY.targets)
        assertEquals(listOf(6000,8000,10000), Routine.entries.map { it.targets.stepsTarget })
        Routine.entries.forEach {
            assertEquals(it.targets, it.targets.normalized())
            assertTrue(it.summary().contains("睡眠"))
        }
    }
}
