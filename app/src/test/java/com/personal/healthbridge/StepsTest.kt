package com.personal.healthbridge

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class StepsTest {
    private val day = Day(LocalDate.of(2026, 3, 3), ZoneId.of("Asia/Shanghai"))
    private val hour = Slot(day.start, day.start.plusSeconds(3600), 321)
    private val part = Slot(hour.end, hour.end.plusSeconds(600), 12)
    private val source = validate(day, part.end, listOf(part, hour))
    private val first = plan(source, emptyList(), emptyList())

    @Test fun orderedAndNotDailyTotals() {
        assertEquals(listOf(hour, part), source.slots)
        assertEquals(333L, source.total)
        assertEquals(2, first.added)
        assertNotEquals(hour.id, part.id)
    }

    @Test fun repeatedSyncIsNoOp() {
        val retry = plan(source, first.expected, first.expected)
        assertEquals(0, retry.changes.size)
        assertEquals(2, retry.skipped)
        assertEquals(333L, verify(first.expected, retry.expected.reversed()))
    }

    @Test fun openHourWithNoNewStepsIsSkipped() {
        val later = part.copy(end = part.end.plusSeconds(180))
        val again = plan(validate(day, later.end, listOf(hour, later)), first.expected, first.expected)
        assertTrue(again.changes.isEmpty())
    }

    @Test fun correctedAndGrowingCountsReplaceOriginals() {
        val changed = listOf(hour.copy(count = 280), part.copy(count = 20, end = part.end.plusSeconds(280)))
        val p = plan(validate(day, day.end, changed), first.expected, first.expected)
        assertEquals(0, p.added)
        assertEquals(2, p.updated)
        assertTrue(p.changes.all { it.version == 2L })
        assertEquals(first.expected.map { it.slot.id }, p.expected.map { it.slot.id })
        assertEquals(300L, verify(p.expected, p.changes))
    }

    @Test fun crashAfterInsertBeforeLocalCommit() {
        val partial = plan(source, first.expected.take(1), emptyList())
        assertEquals(part, partial.changes.single().slot)
        assertEquals(0, plan(source, first.expected, emptyList()).changes.size)
    }

    @Test fun recoverDeletedTargetWithHigherVersion() {
        val p = plan(source, emptyList(), first.expected)
        assertEquals(2, p.added)
        assertTrue(p.changes.all { it.version == 2L })
    }

    @Test fun gapsAndZerosNeverMasqueradeAsSuccess() {
        assertThrows(Problem::class.java) { validate(day, day.end, emptyList()) }
        assertThrows(Problem::class.java) { plan(Snapshot(day, listOf(hour)), first.expected, emptyList()) }
        assertThrows(Problem::class.java) { plan(Snapshot(day, listOf(hour.copy(count = 0))), emptyList(), emptyList()) }
    }

    @Test fun duplicateAndFutureRangesAreRejected() {
        assertThrows(Problem::class.java) { validate(day, day.end, listOf(hour, hour)) }
        assertThrows(Problem::class.java) { validate(day, hour.end, listOf(part)) }
        assertThrows(Problem::class.java) { plan(source, first.expected + first.expected, emptyList()) }
    }

    @Test fun verificationChecksMoreThanTotals() {
        val wrong = listOf(Entry(hour.copy(count = 322), 1), Entry(part.copy(count = 11), 1))
        assertThrows(Problem::class.java) { verify(first.expected, wrong) }
        assertThrows(Problem::class.java) { verify(first.expected, first.expected.map { it.copy(version = 4) }) }
        assertThrows(Problem::class.java) { verify(first.expected, emptyList()) }
        assertThrows(Problem::class.java) { verify(emptyList(), emptyList()) }
    }

    @Test fun dstClockTransitionsAreRejected() {
        day.checkClock()
        val zone = ZoneId.of("America/New_York")
        for ((date, hours) in mapOf("2026-03-08" to 23L, "2026-11-01" to 25L)) {
            val d = Day(LocalDate.parse(date), zone)
            assertEquals(hours, Duration.between(d.start, d.end).toHours())
            assertThrows(Problem::class.java) { d.checkClock() }
        }
    }
}
