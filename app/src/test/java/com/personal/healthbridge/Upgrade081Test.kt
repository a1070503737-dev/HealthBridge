package com.personal.healthbridge

import androidx.health.connect.client.records.HeartRateRecord
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class Upgrade081Test {
    private val t = Instant.parse("2026-12-17T12:15:00Z")
    private val first = heartBuckets(mapOf(t to 72L, t.plusSeconds(2) to 91L, t.plusSeconds(5) to 80L)).single()
    private val stored = mapOf(first.id to first.record(7))
    private val incoming = heartBuckets(mapOf(t.plusMillis(400) to 76L, t.plusSeconds(10) to 90L))
    private val through = t.plusSeconds(2).toEpochMilli()

    @Test fun protectOnlyExistingEarlierPointsAndAllowCorrections() {
        val updated = protectHistory(incoming, stored, through).single()
        assertEquals(first.id, updated.id)
        val series = updated.record(8) as HeartRateRecord
        assertEquals(listOf(76L,91L,90L), series.samples.map { it.beatsPerMinute })
        assertEquals(t.plusMillis(400),series.startTime)
    }

    @Test fun noPriorSourceOrDeletedRecordsStayUntouched() {
        assertSame(incoming,protectHistory(incoming, stored, 0L))
        assertEquals(incoming, protectHistory(incoming, emptyMap(), through))
        assertTrue(protectHistory(emptyList(), stored, through).isEmpty())
    }

    @Test fun repeatedEveningSyncDoesNotDuplicatePoints() {
        val full = heartBuckets(mapOf(t to 72L, t.plusSeconds(2) to 91L, t.plusSeconds(5) to 80L, t.plusSeconds(50) to 74L))
        val plan = planRecords("HEART",protectHistory(full,stored,through),stored,emptyList(),8)
        assertEquals(1,plan.changes.size)
        val again = planRecords("HEART",protectHistory(full,plan.expected,through),plan.expected,emptyList(),9)
        assertEquals(0,again.changes.size)
        assertEquals(4,(again.expected.values.single() as HeartRateRecord).samples.size)
    }
}
