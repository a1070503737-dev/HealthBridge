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

    @Test fun clampStartDropsExpiredWindowsAndTrimsPartialWindow() {
        val w1 = Window(t.minusSeconds(7200), t.minusSeconds(3600))
        val w2 = Window(t.minusSeconds(3600), t)
        val clamped = clampStart(listOf(w1, w2), t.minusSeconds(1800))
        assertEquals(listOf(Window(t.minusSeconds(1800), t)), clamped)
        assertTrue(clampStart(emptyList(), t).isEmpty())
    }

    @Test fun validatorsRejectNonFiniteAndOutOfDomainValues() {
        assertTrue(validHeartRate(72f) && !validHeartRate(0f) && !validHeartRate(Float.NaN) && !validHeartRate(350f))
        assertTrue(validPercent(98.5f) && !validPercent(0f) && !validPercent(101f) && !validPercent(Float.POSITIVE_INFINITY))
        assertTrue(validWeightKg(65f) && !validWeightKg(0f) && !validWeightKg(-5f) && !validWeightKg(1500f))
        assertTrue(validBmrKcal(1500f) && !validBmrKcal(0f) && !validBmrKcal(20_000f))
        assertTrue(validBloodPressure(120f, 80f) && !validBloodPressure(15f, 80f) && !validBloodPressure(120f, 200f))
        assertTrue(validGlucoseMmol(5.4f) && !validGlucoseMmol(0f) && !validGlucoseMmol(60f))
    }

    @Test fun sleepStageSanitizerClampsOverflowAndDropsDegenerateStages() {
        val start = t
        val end = t.plusSeconds(7200)
        val raw = listOf(
            SleepSessionRecord.Stage(start.minusSeconds(300), start.plusSeconds(1800), SleepSessionRecord.STAGE_TYPE_LIGHT),
            SleepSessionRecord.Stage(end.plusSeconds(60), end.plusSeconds(600), SleepSessionRecord.STAGE_TYPE_DEEP),
            SleepSessionRecord.Stage(start.plusSeconds(3600), end.plusSeconds(300), SleepSessionRecord.STAGE_TYPE_REM)
        )
        val (kept, dropped) = sanitizeSleepStages(start, end, raw)
        assertEquals(1, dropped)
        assertEquals(2, kept.size)
        assertEquals(start, kept[0].startTime)
        assertEquals(end, kept[1].endTime)
    }

    @Test fun seriesDeduplicationKeepsLatestUpdateAndCountsInvalidValues() {
        val window = Window(t.minusSeconds(60), t.plusSeconds(600))
        val totals = Totals()
        val points = listOf(
            Triple("uid1#$t", t, 95f),
            Triple("uid1#$t", t, 97f),
            Triple("uid1#${t.plusSeconds(10)}", t.plusSeconds(10), 0f),
            Triple("uid1#${t.minusSeconds(120)}", t.minusSeconds(120), 98f)
        )
        val items = dedupSeriesCandidates("OXYGEN", points, window, ::validPercent, totals) { time, value, meta ->
            OxygenSaturationRecord(time, time.offset, Percentage(value.toDouble()), meta)
        }
        assertEquals(1, items.size)
        assertEquals(1, totals.invalid)
        assertEquals(97.0, (items.single().record(1) as OxygenSaturationRecord).percentage.value, 0.001)
    }

    @Test fun coordinatorAdvancesCheckpointOnPartialInvalidAndHoldsOnAllInvalid(): Unit = kotlinx.coroutines.runBlocking {
        val ledger = FakeLedger()
        val target = FakeSyncTarget(granted = Metric.HEART.access)
        val validSample = heartBuckets(mapOf(t.minusSeconds(10) to 75L))
        val source = object : FakeSyncSource() {
            override suspend fun read(type: Metric, sourceRange: Window, targetWindow: Window,
                                      trace: HeartTrace?, totals: Totals, local: Boolean): List<Candidate> {
                totals.invalid += 1
                return if (t.minusSeconds(10) in targetWindow) validSample else emptyList()
            }
        }
        val coordinator = SyncCoordinator(ledger, { source }, target) { t.toEpochMilli() }
        val okStatus = coordinator.sync(listOf(Metric.HEART)).single()
        assertEquals("OK", okStatus.result)
        assertEquals(t.toEpochMilli(), okStatus.cursor)
        assertTrue(okStatus.detail.contains("已跳过无效原始值"))

        val badLedger = FakeLedger()
        val allInvalid = object : FakeSyncSource() {
            override suspend fun read(type: Metric, sourceRange: Window, targetWindow: Window,
                                      trace: HeartTrace?, totals: Totals, local: Boolean): List<Candidate> {
                totals.invalid += 2
                return emptyList()
            }
        }
        val badStatus = SyncCoordinator(badLedger, { allInvalid }, target) { t.toEpochMilli() }
            .sync(listOf(Metric.HEART)).single()
        assertEquals("INVALID_SOURCE", badStatus.result)
        assertEquals(0L, badStatus.cursor)
    }

    @Test fun coordinatorDetectsFullDayStepSourceGapAndOrdersHeartBeforeExercise(): Unit = kotlinx.coroutines.runBlocking {
        val ledger = FakeLedger()
        val gapDay = t.atZone(SHANGHAI).toLocalDate()
        val target = FakeSyncTarget(
            granted = Metric.STEPS.access + Metric.HEART.access + Metric.EXERCISE.access,
            existingStepDays = setOf(gapDay)
        )
        val order = mutableListOf<Metric>()
        val source = object : FakeSyncSource() {
            override suspend fun requireRead(type: Metric) { order += type }
            override suspend fun steps(window: Window): Snapshot? = null
            override suspend fun read(type: Metric, sourceRange: Window, targetWindow: Window,
                                      trace: HeartTrace?, totals: Totals, local: Boolean): List<Candidate> {
                return if (type == Metric.EXERCISE && t.minusSeconds(120) in targetWindow) {
                    listOf(Candidate(stableId("EXERCISE", "run#0")) {
                        ExerciseSessionRecord(t.minusSeconds(120), t.offset, t.minusSeconds(60), t.offset, it,
                            ExerciseSessionRecord.EXERCISE_TYPE_RUNNING)
                    })
                } else emptyList()
            }
        }
        val coordinator = SyncCoordinator(ledger, { source }, target) { t.toEpochMilli() }
        val stepRes = coordinator.sync(listOf(Metric.STEPS)).single()
        assertEquals("SOURCE_GAP", stepRes.result)

        order.clear()
        val combo = coordinator.sync(listOf(Metric.EXERCISE, Metric.HEART))
        assertEquals(listOf(Metric.HEART, Metric.EXERCISE), order)
        assertTrue(combo.last().detail.contains("匹配 HealthLink 心率"))

        coordinator.clear(listOf(Metric.STEPS))
        assertTrue(ledger.logged.any { it.action == "清理所选数据" && it.code == "OK" })
    }

    @Test fun samsungSdkParcelizeRuntimeIsAvailable() {
        assertNotNull(Class.forName("kotlinx.parcelize.Parceler"))
        val request = com.samsung.android.sdk.health.data.request.DataTypes.HEART_RATE
            .readDataRequestBuilder
            .setInstantTimeFilter(
                com.samsung.android.sdk.health.data.request.InstantTimeFilter.of(
                    t.minusSeconds(3600), t, true, false
                )
            )
            .build()
        assertNotNull(request)
    }
}

private open class FakeSyncSource : SyncSource {
    override suspend fun requireRead(type: Metric) = Unit
    override suspend fun steps(window: Window): Snapshot? = null
    override suspend fun activity(type: Metric, window: Window, totals: Totals): List<Candidate> = emptyList()
    override suspend fun read(type: Metric, sourceRange: Window, targetWindow: Window,
                              trace: HeartTrace?, totals: Totals, local: Boolean): List<Candidate> = emptyList()
}

private class FakeSyncTarget(
    private val granted: Set<String>,
    private val existingStepDays: Set<LocalDate> = emptySet()
) : SyncTarget {
    override suspend fun granted(): Set<String> = granted
    override suspend fun hasSteps(day: Day): Boolean = day.date in existingStepDays
    override suspend fun syncSteps(snapshot: Snapshot): Plan = Plan(emptyList(), emptyList(), 0)
    override suspend fun transfer(type: Metric, window: Window, items: List<Candidate>, stats: Totals) = Unit
    override suspend fun matchingHeartPoints(window: Window, items: List<Candidate>): Int = 3
    override suspend fun clear(type: Metric) = Unit
}

private class FakeLedger : Ledger {
    private val statusesMap = linkedMapOf<String, SyncStatus>()
    val logged = mutableListOf<Event>()
    override fun statuses() = kotlinx.coroutines.flow.flowOf(statusesMap.values.toList())
    override suspend fun previous(metric: String): SyncStatus? = statusesMap[metric]
    override suspend fun report(item: SyncStatus) { statusesMap[item.metric] = item }
    override suspend fun forget(metric: String) { statusesMap.remove(metric) }
    override suspend fun find(date: String, start: Long, end: Long): List<Mapping> = emptyList()
    override suspend fun save(rows: List<Mapping>) = Unit
    override suspend fun reset() = Unit
    override suspend fun add(event: Event) { logged += event }
    override suspend fun trim() = Unit
    override fun events() = kotlinx.coroutines.flow.flowOf(logged.toList())
}
