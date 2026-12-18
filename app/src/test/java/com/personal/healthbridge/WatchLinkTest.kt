package com.personal.healthbridge

import androidx.health.connect.client.records.HeartRateRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.*
import java.time.Instant
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class WatchLinkTest {
    private val hour = Instant.parse("2026-12-17T15:00:00Z")
    private val start = hour.toEpochMilli()
    private val one = Pulse(start + 312, 75)
    private val two = Pulse(start + 2500, 81)
    private val key = PulseWire.secret()

    @Test fun retryDoesNotIncreaseCountsOrVersion() {
        val first = mergeWatchHour(hour, null, listOf(two, one, one))
        val initial = planRecords("HEART", first, emptyMap(), emptyList(), 7)
        val record = initial.changes.values.single() as HeartRateRecord
        assertEquals(listOf(75L,81L), record.samples.map { it.beatsPerMinute })
        val retry = mergeWatchHour(hour, record, listOf(one,two))
        val plan = planRecords("HEART", retry, initial.expected, emptyList(), 99)
        assertTrue(plan.changes.isEmpty())
        assertEquals(1, plan.skipped)
        assertEquals(stableId("HEART", hour.toString()), retry.single().id)
    }

    @Test fun lateSamsungReplacesSameSecondAndPreservesMissingSeconds() {
        val watch = listOf(one, two)
        val samsung = heartBuckets(mapOf(hour.plusMillis(777) to 77L))
        val wanted = withWatch(samsung, watch).single()
        val saved = wanted.record(4) as HeartRateRecord
        assertEquals(listOf(77L,81L), saved.samples.map { it.beatsPerMinute })
        assertEquals(hour.plusMillis(777), saved.startTime)
        val reverse = mergeWatchHour(hour, samsung.single().record(2) as HeartRateRecord, watch)
        assertTrue(sameContent(saved, reverse.single().record(3)))
        assertEquals(wanted.id, samsung.single().id)
    }

    @Test fun shanghaiMidnightSeparatesHoursAndKeepsMilliseconds() {
        val items = withWatch(emptyList(), listOf(Pulse(start+3_599_999,70), Pulse(start+3_600_000,72)))
        assertEquals(2,items.size)
        assertNotEquals(items.first().id, items.last().id)
        val left = items.first().record(2) as HeartRateRecord
        val right = items.last().record(2) as HeartRateRecord
        assertEquals(left.endTime, right.startTime)
        assertEquals(0,right.startTime.atZone(SHANGHAI).hour)
    }

    @Test fun rejectOutOfHourAndInvalidValues() {
        assertThrows(IllegalArgumentException::class.java) { Pulse(start, 0) }
        assertThrows(IllegalArgumentException::class.java) { Pulse(start, 301) }
        assertThrows(IllegalArgumentException::class.java) {
            mergeWatchHour(hour, null, listOf(Pulse(start+3_600_000,72)))
        }
    }

    // Exercise both real endpoints with blocking streams, including failure before ACK.
    private fun exchange(phoneKey: ByteArray? = key, pair: (ByteArray) -> Unit = { error("unexpected") },
                         save: (List<Pulse>) -> Unit = { error("unexpected") },
                         send: (DataInputStream, DataOutputStream) -> Unit): Pair<Boolean, Boolean> {
        val phoneIn = PipedInputStream(16384)
        val watchIn = PipedInputStream(16384)
        val phoneOut = PipedOutputStream(watchIn)
        val watchOut = PipedOutputStream(phoneIn)
        val task = FutureTask {
            phoneOut.use {
                runCatching {
                    runBlocking { PulseWire.receive(DataInputStream(phoneIn), DataOutputStream(it), phoneKey, pair, save) }
                }.isSuccess
            }
        }
        Thread(task).apply { isDaemon = true }.start()
        val ok = watchOut.use { runCatching { send(DataInputStream(watchIn), DataOutputStream(it)) }.isSuccess }
        return ok to task.get(3,TimeUnit.SECONDS)
    }

    @Test(timeout=5000) fun pairingDoesNotSendHealthData() {
        var code: String? = null
        assertEquals(true to true, exchange(null, { code = PulseWire.code(it) }) { input, out ->
            PulseWire.request(input, out, key)
        })
        assertEquals(PulseWire.code(key), code)
        assertEquals(false to false, exchange { input,out -> PulseWire.request(input,out,key) })
    }

    @Test(timeout=5000) fun authenticatedBatchRoundTripsAndAckFollowsSave() {
        val batch = List(PulseWire.LIMIT) { Pulse(start + it * 1000, 72) }
        var received = emptyList<Pulse>()
        assertEquals(true to true, exchange(save = { received = it }) { input, out ->
            PulseWire.send(input, out, key, batch)
        })
        assertEquals(batch, received)
    }

    @Test(timeout=5000) fun differentSecretNeverWrites() {
        var wrote = false
        assertEquals(false to false, exchange(save = { wrote = true }) { input,out ->
            PulseWire.send(input,out,PulseWire.secret(),listOf(one))
        })
        assertFalse(wrote)
    }

    @Test(timeout=5000) fun failedWriteIsNotAcknowledged() {
        assertEquals(false to false, exchange(save = { throw IOException() }) { input,out ->
            PulseWire.send(input,out,key,listOf(two))
        })
    }
}
