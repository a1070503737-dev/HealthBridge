package com.personal.healthbridge

import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.units.*
import com.samsung.android.sdk.health.data.data.HealthDataPoint
import com.samsung.android.sdk.health.data.request.DataType.*
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong

data class Candidate(val id: String, val build: (Metadata) -> Record) {
    fun record(version: Long) = build(Metadata.unknownRecordingMethod(clientRecordId = id, clientRecordVersion = version))
}

fun activityItem(type: Metric, start: Instant, end: Instant, amount: Double) =
    Candidate(stableId(type.name, start.toString())) { meta ->
        if (type == Metric.ACTIVE) ActiveCaloriesBurnedRecord(start, start.offset, end, end.offset,
            Energy.kilocalories(amount), meta)
        else DistanceRecord(start, start.offset, end, end.offset, Length.meters(amount), meta)
    }

fun convert(type: Metric, raw: List<HealthDataPoint>, window: Window, trace: HeartTrace,
            totals: Totals): List<Candidate> {
    if (type == Metric.HEART) return heartItems(raw, window, trace, totals)
    val items = mutableListOf<Candidate>()
    for (p in raw) {
        val t = p.startTime
        val source = p.uid.takeIf { it.isNotBlank() } ?: t.toString()
        fun add(suffix: String = "", make: (Metadata) -> Record) {
            items += Candidate(stableId(type.name, source + suffix), make)
        }
        when (type) {
            Metric.SLEEP -> if (t in window) {
                val sessions = p.getValue(SleepType.SESSIONS).orEmpty()
                val end = p.endTime ?: sessions.maxOfOrNull { it.endTime }
                    ?: throw Problem("SLEEP_END", "缺少睡眠结束时间。")
                val stages = sessions.flatMap { it.stages.orEmpty() }.sortedBy { it.startTime }.map {
                    SleepSessionRecord.Stage(it.startTime, it.endTime, when (it.stage) {
                        SleepType.StageType.AWAKE -> SleepSessionRecord.STAGE_TYPE_AWAKE
                        SleepType.StageType.LIGHT -> SleepSessionRecord.STAGE_TYPE_LIGHT
                        SleepType.StageType.DEEP -> SleepSessionRecord.STAGE_TYPE_DEEP
                        SleepType.StageType.REM -> SleepSessionRecord.STAGE_TYPE_REM
                        else -> SleepSessionRecord.STAGE_TYPE_UNKNOWN
                    })
                }
                totals.points += stages.size
                add { SleepSessionRecord(t, t.offset, end, end.offset, it, stages = stages) }
            }
            Metric.EXERCISE -> if (t in window) {
                val sessions = p.getValue(ExerciseType.SESSIONS).orEmpty()
                fun session(i: Int, start: Instant, end: Instant, name: String) {
                    val code = exerciseCode(name)
                    add("#$i") { ExerciseSessionRecord(start, start.offset, end, end.offset, it, code,
                        title = name.takeIf { code == ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT }) }
                }
                if (sessions.isEmpty()) {
                    val end = p.endTime ?: throw Problem("EXERCISE_END", "运动缺少结束时间。")
                    session(0, t, end, p.getValue(ExerciseType.EXERCISE_TYPE)?.name ?: "OTHER")
                } else sessions.forEachIndexed { i, s -> session(i, s.startTime, s.endTime, s.exerciseType.name) }
            }
            Metric.OXYGEN -> {
                val series = p.getValue(BloodOxygenType.SERIES_DATA).orEmpty()
                fun oxygen(time: Instant, percent: Float, suffix: String) {
                    if (time in window) add(suffix) { OxygenSaturationRecord(time, time.offset, Percentage(percent.toDouble()), it) }
                }
                if (series.isEmpty()) p.getValue(BloodOxygenType.OXYGEN_SATURATION)?.let { oxygen(t, it, "") }
                else series.forEach { oxygen(it.startTime, it.oxygenSaturation, "#${it.startTime}") }
            }
            Metric.GLUCOSE -> {
                val series = p.getValue(BloodGlucoseType.SERIES_DATA).orEmpty()
                fun glucose(time: Instant, value: Float, suffix: String) {
                    if (time in window) add(suffix) { BloodGlucoseRecord(time, time.offset, it,
                        BloodGlucose.millimolesPerLiter(value.toDouble())) }
                }
                if (series.isEmpty()) p.getValue(BloodGlucoseType.GLUCOSE_LEVEL)?.let { glucose(t, it, "") }
                else series.forEach { glucose(it.timestamp, it.glucose, "#${it.timestamp}") }
            }
            Metric.PRESSURE -> if (t in window) {
                val sys = p.getValue(BloodPressureType.SYSTOLIC)
                val dia = p.getValue(BloodPressureType.DIASTOLIC)
                if (sys != null && dia != null) add { BloodPressureRecord(t, t.offset, it,
                    Pressure.millimetersOfMercury(sys.toDouble()), Pressure.millimetersOfMercury(dia.toDouble())) }
                else totals.invalid++
            }
            Metric.WEIGHT -> if (t in window) p.getValue(BodyCompositionType.WEIGHT)?.let { kg ->
                add { WeightRecord(t, t.offset, Mass.kilograms(kg.toDouble()), it) }
            }
            Metric.FAT -> if (t in window) p.getValue(BodyCompositionType.BODY_FAT)?.let { percent ->
                add { BodyFatRecord(t, t.offset, Percentage(percent.toDouble()), it) }
            }
            Metric.BMR -> if (t in window) p.getValue(BodyCompositionType.BASAL_METABOLIC_RATE)?.let { kcal ->
                add { BasalMetabolicRateRecord(t, t.offset, Power.kilocaloriesPerDay(kcal.toDouble()), it) }
            }
            else -> error("Use aggregate API")
        }
    }
    return items
}

// The sample timestamp is the Samsung measurement time, never the sync clock.
// Hour keys remain stable as additional samples arrive and when Samsung re-batches its series.
private fun heartItems(raw: List<HealthDataPoint>, window: Window, trace: HeartTrace, totals: Totals): List<Candidate> {
    val samples = sortedMapOf<Instant, Long>()
    fun collect(t: Instant, value: Float) {
        if (t !in window) return
        if (!value.isFinite() || value !in 1f..300f) { totals.invalid++; return }
        samples[t] = value.roundToLong()
    }
    for (p in raw.sortedBy { it.updateTime }) {
        val series = p.getValue(HeartRateType.SERIES_DATA).orEmpty()
        if (series.isNotEmpty()) {
            trace.series += series.size
            for (sample in series) collect(sample.startTime, sample.heartRate)
        } else {
            val single = p.getValue(HeartRateType.HEART_RATE)
            if (single != null) { trace.single++; collect(p.startTime, single) }
            else { trace.missing++; trace.raw = "SERIES_DATA=[] / HEART_RATE=null" }
        }
    }
    totals.points += samples.size
    return heartBuckets(samples)
}

internal fun heartBuckets(samples: Map<Instant, Long>): List<Candidate> {
    return samples.toSortedMap().entries.groupBy { it.key.truncatedTo(ChronoUnit.HOURS) }.map { (hour, points) ->
        val values = points.map { HeartRateRecord.Sample(it.key, it.value) }
        val start = values.first().time
        val end = values.last().time.plusMillis(1)
        Candidate(stableId("HEART", hour.toString())) {
            HeartRateRecord(start, start.offset, end, end.offset, values, it)
        }
    }
}

internal fun exerciseCode(name: String) = when (name) {
    "BADMINTON" -> ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON
    "BASEBALL" -> ExerciseSessionRecord.EXERCISE_TYPE_BASEBALL
    "BASKETBALL" -> ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL
    "BIKING" -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
    "BOXING" -> ExerciseSessionRecord.EXERCISE_TYPE_BOXING
    "CRICKET" -> ExerciseSessionRecord.EXERCISE_TYPE_CRICKET
    "DANCING" -> ExerciseSessionRecord.EXERCISE_TYPE_DANCING
    "ELLIPTICAL" -> ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL
    "GOLF" -> ExerciseSessionRecord.EXERCISE_TYPE_GOLF
    "HANDBALL" -> ExerciseSessionRecord.EXERCISE_TYPE_HANDBALL
    "HIKING" -> ExerciseSessionRecord.EXERCISE_TYPE_HIKING
    "ICE_HOCKEY" -> ExerciseSessionRecord.EXERCISE_TYPE_ICE_HOCKEY
    "ICE_SKATING" -> ExerciseSessionRecord.EXERCISE_TYPE_ICE_SKATING
    "MARTIAL_ARTS" -> ExerciseSessionRecord.EXERCISE_TYPE_MARTIAL_ARTS
    "PILATES" -> ExerciseSessionRecord.EXERCISE_TYPE_PILATES
    "RACQUETBALL" -> ExerciseSessionRecord.EXERCISE_TYPE_RACQUETBALL
    "ROCK_CLIMBING" -> ExerciseSessionRecord.EXERCISE_TYPE_ROCK_CLIMBING
    "ROWING" -> ExerciseSessionRecord.EXERCISE_TYPE_ROWING
    "ROWING_MACHINE" -> ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE
    "RUGBY" -> ExerciseSessionRecord.EXERCISE_TYPE_RUGBY
    "RUNNING" -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
    "SAILING" -> ExerciseSessionRecord.EXERCISE_TYPE_SAILING
    "SCUBA_DIVING" -> ExerciseSessionRecord.EXERCISE_TYPE_SCUBA_DIVING
    "SKIING" -> ExerciseSessionRecord.EXERCISE_TYPE_SKIING
    "SNOWBOARDING" -> ExerciseSessionRecord.EXERCISE_TYPE_SNOWBOARDING
    "SNOWSHOEING" -> ExerciseSessionRecord.EXERCISE_TYPE_SNOWSHOEING
    "SOCCER" -> ExerciseSessionRecord.EXERCISE_TYPE_SOCCER
    "SOFTBALL" -> ExerciseSessionRecord.EXERCISE_TYPE_SOFTBALL
    "SQUASH" -> ExerciseSessionRecord.EXERCISE_TYPE_SQUASH
    "STAIR_CLIMBING" -> ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING
    "STAIR_CLIMBING_MACHINE" -> ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE
    "STRETCHING" -> ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING
    "TABLE_TENNIS" -> ExerciseSessionRecord.EXERCISE_TYPE_TABLE_TENNIS
    "TENNIS" -> ExerciseSessionRecord.EXERCISE_TYPE_TENNIS
    "VOLLEYBALL" -> ExerciseSessionRecord.EXERCISE_TYPE_VOLLEYBALL
    "WALKING" -> ExerciseSessionRecord.EXERCISE_TYPE_WALKING
    "YOGA" -> ExerciseSessionRecord.EXERCISE_TYPE_YOGA
    "STATIONARY_BIKING" -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY
    "TRACK_RUNNING" -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
    "MOUNTAIN_BIKING" -> ExerciseSessionRecord.EXERCISE_TYPE_BIKING
    "POOL_SWIMMING" -> ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL
    "OPEN_WATER_SWIMMING" -> ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER
    "FLYING_DISC" -> ExerciseSessionRecord.EXERCISE_TYPE_FRISBEE_DISC
    "AMERICAN_FOOTBALL" -> ExerciseSessionRecord.EXERCISE_TYPE_FOOTBALL_AMERICAN
    "BEACH_VOLLEYBALL" -> ExerciseSessionRecord.EXERCISE_TYPE_VOLLEYBALL
    "ALPINE_SKIING" -> ExerciseSessionRecord.EXERCISE_TYPE_SKIING
    "BALLROOM_DANCING" -> ExerciseSessionRecord.EXERCISE_TYPE_DANCING
    "INLINE_SKATING" -> ExerciseSessionRecord.EXERCISE_TYPE_SKATING
    "ROLLER_SKATING" -> ExerciseSessionRecord.EXERCISE_TYPE_SKATING
    "WEIGHT_MACHINE" -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
    else -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
}
