package com.personal.healthbridge

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.*
import org.junit.Test

class MetricOrderTest {
    private val all = Metric.entries.toList()

    @Test fun blankAndStalePreferencesFallBackToAutomaticOrder() {
        assertEquals(all, dashboardOrder(all, readMetricOrder(null)))
        assertEquals(all, dashboardOrder(all, readMetricOrder("OLD,,UNKNOWN")))
        assertEquals(listOf(Metric.SLEEP, Metric.STEPS), readMetricOrder("SLEEP,STEPS,SLEEP,x"))
    }

    @Test fun moveAcrossRowsKeepsTheOtherCardsInSequence() {
        val moved = all.moveCard(8, 0)
        assertEquals(all[8], moved.first())
        assertEquals(all.take(5), moved.subList(1, 6))
        assertEquals(all, moved.moveCard(0, 8))
    }

    @Test fun movingVisibleCardsDoesNotTouchTheCollapsedTail() {
        val moved = all.moveCard(0, 5)
        assertEquals(all.drop(6), moved.drop(6))
        assertEquals(all.first(), moved[5])
        assertEquals(all, all.moveCard(-1, 3))
        assertEquals(all, all.moveCard(1, 200))
    }

    @Test fun orderSurvivesRefreshAndReopenEvenWhenReadingsDisappear() {
        val moved = all.moveCard(7, 1)
        val restored = readMetricOrder(moved.joinToString(",") { it.name })
        assertEquals(moved, dashboardOrder(all.reversed(), restored))
        assertEquals(moved, dashboardOrder(orderedMetrics(all, emptyMap()), restored))
        assertEquals(all.reversed(), dashboardOrder(all.reversed(), readMetricOrder(null)))
    }

    @Test fun disabledCardsRetainTheirSlotsAfterAnotherMove() {
        val visible = all.filterNot { it == all[1] || it == all[7] }
        val updated = visible.moveCard(6, 0)
        val saved = mergeMetricOrder(all, updated)
        assertEquals(updated, dashboardOrder(visible, saved))
        assertEquals(all[1], saved[1])
        assertEquals(all[7], saved[7])
        assertEquals(all.toSet(), saved.toSet())
    }

    @Test fun newlyEnabledItemsAreAppendedOnlyOnce() {
        val saved = all.take(3).reversed()
        val expected = saved + all.drop(3)
        assertEquals(expected, dashboardOrder(all, saved))
        assertEquals(expected, mergeMetricOrder(saved, expected))
    }

    @Test fun allDragPairsAndColumnCountsPreserveUniqueMetrics() {
        for (n in 1..all.size) for (columns in 1..2) {
            val cards = all.take(n)
            val slots = CardSlots(columns,n).apply { pitch = Offset(160f,180f); gap = 12f }
            for (start in cards.indices) for (end in cards.indices) {
                val point = slots.origin(slots.cell(end)) + Offset(50f,70f)
                assertEquals(end, slots.hit(point))
                val new = cards.moveCard(start, slots.target(point))
                assertEquals(cards[start], new[end])
                assertEquals(cards.size, new.size)
                assertEquals(cards.toSet(), new.toSet())
            }
        }
    }

    @Test fun gapsAndEmptyLastSlotCannotStartDragsAndDropClampsToGrid() {
        val slots = CardSlots(2,5).apply { pitch = Offset(160f,180f); gap = 12f }
        assertNull(slots.hit(Offset(154f,80f)))
        assertNull(slots.hit(Offset(180f,170f)))
        assertNull(slots.hit(Offset(220f,440f)))
        assertEquals(4, slots.target(Offset(220f,440f)))
        assertEquals(0, slots.target(Offset(-40f,-60f)))
        assertEquals(4, slots.target(Offset(300f,1000f)))
    }
}
