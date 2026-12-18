package com.personal.healthbridge

import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.Record
import java.time.Instant
import kotlin.math.roundToLong

// Match at the source precision (Float kg or percent) across different unit encodings.
data class ScaleKey(val metric: String, val millis: Long, val value: Float)
fun scaleKey(metric: String, time: Instant, value: Double) = ScaleKey(metric, time.toEpochMilli(), value.toFloat())
fun Record.scaleKey(): ScaleKey? = when (this) {
    is WeightRecord -> scaleKey("kg", time, weight.inKilograms)
    is BodyFatRecord -> scaleKey("percent", time, percentage.value)
    else -> null
}

private fun Double.fixed(): Long {
    require(isFinite()) { "Non-finite metric value: $this" }
    return (this * 1_000_000).roundToLong()
}

internal fun Record.bounds(): Pair<Instant, Instant> = when (this) {
    is HeartRateRecord -> startTime to endTime
    is SleepSessionRecord -> startTime to endTime
    is ExerciseSessionRecord -> startTime to endTime
    is ActiveCaloriesBurnedRecord -> startTime to endTime
    is DistanceRecord -> startTime to endTime
    is StepsRecord -> startTime to endTime
    is WeightRecord -> time to time.plusMillis(1)
    is BodyFatRecord -> time to time.plusMillis(1)
    is OxygenSaturationRecord -> time to time.plusMillis(1)
    is BasalMetabolicRateRecord -> time to time.plusMillis(1)
    is BloodGlucoseRecord -> time to time.plusMillis(1)
    is BloodPressureRecord -> time to time.plusMillis(1)
    else -> error("Unsupported record type")
}

private fun Record.content(): List<Any?> = when (this) {
    is HeartRateRecord -> listOf(startTime, endTime, samples.sortedBy { it.time })
    is SleepSessionRecord -> listOf(startTime, endTime, stages.sortedBy { it.startTime })
    is ExerciseSessionRecord -> listOf(startTime, endTime, exerciseType, title)
    is ActiveCaloriesBurnedRecord -> listOf(startTime, endTime, energy.inKilocalories.fixed())
    is DistanceRecord -> listOf(startTime, endTime, distance.inMeters.fixed())
    is WeightRecord, is BodyFatRecord -> listOf(scaleKey())
    is OxygenSaturationRecord -> listOf(time, percentage.value.fixed())
    is BasalMetabolicRateRecord -> listOf(time, basalMetabolicRate.inWatts.fixed())
    is BloodGlucoseRecord -> listOf(time, level.inMillimolesPerLiter.fixed())
    is BloodPressureRecord -> listOf(time, systolic.inMillimetersOfMercury.fixed(), diastolic.inMillimetersOfMercury.fixed())
    else -> error("Unsupported record type")
}

fun sameContent(a: Record, b: Record) = a.javaClass == b.javaClass && a.content() == b.content()

data class RecordPlan(
    val changes: Map<String, Record>,
    val expected: Map<String, Record>,
    val remove: Set<String>,
    val skipped: Int
)

// Existing contains only Health Bridge records, other is used only for comparison.
fun planRecords(metric: String, items: List<Candidate>, existing: Map<String, Record>,
                other: List<Record>, versionFloor: Long): RecordPlan {
    var skipped = 0
    val external = other.mapNotNull { it.scaleKey() }.toSet()
    val dedup = mutableSetOf<ScaleKey>()
    val changes = linkedMapOf<String, Record>()
    val expected = linkedMapOf<String, Record>()
    val remove = mutableSetOf<String>()
    // A direct Fitdays write can arrive after this app has already written the measurement.
    existing.forEach { (id, record) ->
        if (id.startsWith("hb.v2.${metric}.") && record.scaleKey() in external) remove += id
    }
    for (item in items) {
        ensure(item.id !in expected, "SH_DUPLICATE", "同一三星记录出现多次，无法安全写入。")
        val previous = existing[item.id]
        val oldVersion = previous?.metadata?.clientRecordVersion ?: 0L
        val wanted = item.record(oldVersion)
        val scale = wanted.scaleKey()
        if (scale != null && (scale in external || !dedup.add(scale))) {
            if (previous != null) remove += item.id
            skipped++
            continue
        }
        remove -= item.id
        if (previous != null && sameContent(wanted, previous)) {
            expected[item.id] = previous
            skipped++
        } else {
            val change = item.record(maxOf(versionFloor, Math.addExact(oldVersion, 1L)))
            changes[item.id] = change
            expected[item.id] = change
        }
    }
    return RecordPlan(changes, expected, remove, skipped)
}

fun linkedSamples(sessions: List<ExerciseSessionRecord>, heart: List<HeartRateRecord>): Int =
    heart.sumOf { series -> series.samples.count { sample ->
        sessions.any { sample.time >= it.startTime && sample.time < it.endTime }
    } }
