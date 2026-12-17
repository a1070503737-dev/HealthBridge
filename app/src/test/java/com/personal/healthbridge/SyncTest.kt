package com.personal.healthbridge

import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class SyncTest {
    private val t = Instant.parse("2026-12-17T05:48:51.123Z")
    private val weightId = stableId("WEIGHT", "scale-id-1")
    private val fatId = stableId("FAT", "scale-id-1")
    private fun weight(kg: Double, time: Instant = t, id: String = weightId) =
        Candidate(id) { WeightRecord(time, time.offset, Mass.kilograms(kg), it) }
    private fun fat(value: Double) = Candidate(fatId) { BodyFatRecord(t, t.offset, Percentage(value), it) }

    @Test fun firstWindowAndManualRepairIncludeDec16And30PriorDays() {
        val ranges = windows(t, 0L, false, 1)
        assertEquals(31, ranges.size)
        assertEquals(LocalDate.of(2026, 11, 17), ranges.first().date)
        assertTrue(ranges.any { it.date == LocalDate.of(2026,12,16) })
        assertEquals(ranges, windows(t, t.toEpochMilli(), true, 1))
        assertTrue(ranges.zipWithNext().all { (a,b) -> a.end == b.start })
        assertEquals(t, ranges.last().end)
    }

    @Test fun incrementalOverlapIsInShanghai() {
        val day = Instant.parse("2026-12-16T16:01:00Z")
        val ranges = windows(day, day.minusSeconds(10).toEpochMilli(), false, 1)
        assertEquals(3, ranges.size)
        assertEquals(Instant.parse("2026-12-16T16:00:00Z"), ranges.last().start)
        assertEquals(ZoneOffset.ofHours(8), day.offset)
    }

    @Test fun existingFitdaysWeightAndFatSkipWithoutChangingOtherApps() {
        val other = listOf(weight(63.2).record(7), fat(20.4).record(1))
        val plan = planRecords("WEIGHT", listOf(weight(63.2f.toDouble())), emptyMap(), other, 8)
        assertEquals(1, plan.skipped)
        assertTrue(plan.changes.isEmpty() && plan.remove.isEmpty())
        val pct = planRecords("FAT", listOf(fat(20.4f.toDouble())), emptyMap(), other, 8)
        assertEquals(1, pct.skipped)
        assertTrue(pct.changes.isEmpty() && pct.remove.isEmpty())
    }

    @Test fun fitdaysArrivingLaterOnlyRemovesOurMatchingId() {
        val item = weight(70.0)
        val prior = mapOf(weightId to item.record(1))
        val direct = weight(70.0, id = "fitdays").record(2)
        val plan = planRecords("WEIGHT", listOf(item), prior, listOf(direct), 3)
        assertEquals(setOf(weightId), plan.remove)
        assertTrue(plan.changes.isEmpty())
    }

    @Test fun differentTimeOrValueIsDistinct() {
        val direct = listOf(weight(70.0).record(1))
        val later = weight(70.0, t.plusMillis(1), "later")
        val plan = planRecords("WEIGHT", listOf(weight(70.01), later), emptyMap(), direct, 5)
        assertEquals(2, plan.changes.size)
        assertNotEquals(weightId, fatId)
    }

    @Test fun sourceDuplicateScaleValuesHaveOneTarget() {
        val plan = planRecords("WEIGHT", listOf(weight(65.0), weight(65.0, id="second")), emptyMap(), emptyList(), 1)
        assertEquals(1, plan.changes.size)
        assertEquals(1, plan.skipped)
    }

    @Test fun correctionAndReplayKeepIdAndMonotoneVersion() {
        val first = planRecords("WEIGHT", listOf(weight(60.0)), emptyMap(), emptyList(), 50)
        val update = planRecords("WEIGHT", listOf(weight(61.0)), first.expected, emptyList(), 40)
        val replay = planRecords("WEIGHT", listOf(weight(61.0)), update.expected, emptyList(), 70)
        assertEquals(51L, update.changes.getValue(weightId).metadata.clientRecordVersion)
        assertEquals(0, replay.changes.size)
        assertEquals(first.expected.keys, replay.expected.keys)
    }

    @Test fun heartAndExerciseShareOnlyMeasuredTimes() {
        val meta = Metadata.unknownRecordingMethod()
        val session = ExerciseSessionRecord(t, t.offset, t.plusSeconds(60), t.offset, meta, exerciseCode("RUNNING"))
        val samples = listOf(-1L, 0L, 42L, 60L).map { HeartRateRecord.Sample(t.plusSeconds(it), 67) }
        val heart = HeartRateRecord(samples.first().time, t.offset, t.plusSeconds(61), t.offset, samples, meta)
        assertEquals(2, linkedSamples(listOf(session), listOf(heart)))
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, session.exerciseType)
        assertEquals(ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT, exerciseCode("UNDEFINED"))
    }

    @Test fun crossMidnightSleepStagesStayInOneSession() {
        val start = Instant.parse("2026-12-16T15:00:00Z")
        val end = start.plusSeconds(8*3600)
        val stages = listOf(SleepSessionRecord.STAGE_TYPE_DEEP, SleepSessionRecord.STAGE_TYPE_LIGHT,
            SleepSessionRecord.STAGE_TYPE_REM, SleepSessionRecord.STAGE_TYPE_AWAKE).mapIndexed { i, kind ->
            SleepSessionRecord.Stage(start.plusSeconds(i*7200L), start.plusSeconds((i+1)*7200L), kind)
        }
        val item = Candidate(stableId("SLEEP","night")) {
            SleepSessionRecord(start, start.offset, end, end.offset, it, stages = stages)
        }
        val first = planRecords("SLEEP", listOf(item), emptyMap(), emptyList(), 1)
        assertEquals(1, first.changes.size)
        assertEquals(4, (first.expected.values.single() as SleepSessionRecord).stages.size)
        assertEquals(1, planRecords("SLEEP", listOf(item), first.expected, emptyList(), 2).skipped)
    }

    @Test fun healthConnectUnitsRoundTrip() {
        val meta = Metadata.unknownRecordingMethod()
        val fixtures = listOf(
            DistanceRecord(t, t.offset, t.plusSeconds(30), t.offset, Length.meters(50.0), meta),
            ActiveCaloriesBurnedRecord(t, t.offset, t.plusSeconds(30), t.offset, Energy.kilocalories(25.0), meta),
            BasalMetabolicRateRecord(t, t.offset, Power.kilocaloriesPerDay(1492.0), meta),
            BloodPressureRecord(t, t.offset, meta, Pressure.millimetersOfMercury(121.0), Pressure.millimetersOfMercury(81.0)),
            BloodGlucoseRecord(t, t.offset, meta, BloodGlucose.millimolesPerLiter(5.2)),
            OxygenSaturationRecord(t, t.offset, Percentage(96.0), meta)
        )
        assertTrue(fixtures.all { sameContent(it,it) })
        assertEquals(1492.0, (fixtures[2] as BasalMetabolicRateRecord).basalMetabolicRate.inKilocaloriesPerDay, 0.001)
    }

    @Test fun realSampleTimesAndReplayingHeartBuckets() {
        val series = mapOf(t.plusSeconds(15) to 91L, t to 79L, t.plusSeconds(3600) to 103L)
        val items = heartBuckets(series)
        assertEquals(2, items.size)
        val first = planRecords("HEART", items, emptyMap(), emptyList(), 5)
        val replay = planRecords("HEART", items, first.expected, emptyList(), 6)
        assertTrue(replay.changes.isEmpty())
        val samples = first.expected.values.flatMap { (it as HeartRateRecord).samples }
        assertEquals(series, samples.associate { it.time to it.beatsPerMinute })
        val change = planRecords("HEART", heartBuckets(series + (t to 78L)), first.expected, emptyList(), 7)
        assertEquals(1, change.changes.size)
        assertEquals(first.expected.keys, change.expected.keys)
    }

    @Test fun removedDayRecreatesExactlyTheOldStepId() {
        val yesterday = Day(LocalDate.parse("2026-12-16"), SHANGHAI)
        val hour = Slot(yesterday.start, yesterday.start.plusSeconds(3600), 202)
        val src = validate(yesterday, yesterday.end, listOf(hour))
        val p = plan(src, emptyList(), listOf(Entry(hour, 8)))
        assertEquals("hb.steps.v1.${yesterday.start.toEpochMilli()}", p.changes.single().slot.id)
        assertEquals(9L, p.changes.single().version)
        assertEquals(0, plan(src, p.expected, p.expected).changes.size)
    }
}
