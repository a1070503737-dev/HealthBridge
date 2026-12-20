package com.personal.healthbridge

import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.Record
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class Check(val text: String) {
    VERIFIED("已核对"), EMPTY("无数据"), FAILED("异常"), PENDING("待同步")
}

fun checkFor(result: String?) = when (result) {
    "OK" -> Check.VERIFIED
    "EMPTY" -> Check.EMPTY
    null -> Check.PENDING
    else -> Check.FAILED
}

data class Board(
    val date: LocalDate = LocalDate.now(SHANGHAI),
    val readings: Map<Metric, Reading> = emptyMap(),
    val loading: Boolean = true
)

data class Reading(
    val value: String = "—", val unit: String = "", val caption: String = "当天暂无记录",
    val details: List<Pair<String, String>> = emptyList(),
    val hourly: Map<Int, Double> = emptyMap(), val error: String? = null
)

fun LocalDate.dayRange() = Window(atStartOfDay(SHANGHAI).toInstant(), plusDays(1).atStartOfDay(SHANGHAI).toInstant())
private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA).withZone(SHANGHAI)
private val stamp = DateTimeFormatter.ofPattern("MM/dd HH:mm", Locale.CHINA).withZone(SHANGHAI)
private fun Instant.hour() = atZone(SHANGHAI).hour
private fun interval(a: Instant, b: Instant) = stamp.format(a) + " – " +
    if (a.atZone(SHANGHAI).toLocalDate() == b.atZone(SHANGHAI).toLocalDate()) clock.format(b) else stamp.format(b)

private fun duration(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val minutes = safe / 60000
    return when {
        minutes >= 60 -> "${minutes / 60} 小时 ${minutes % 60} 分"
        minutes > 0 -> "$minutes 分钟"
        else -> "${safe / 1000} 秒"
    }
}

private val formatters = ThreadLocal.withInitial { mutableMapOf<String, DecimalFormat>() }
private fun Number.fmt(pattern: String = "#,##0.##"): String =
    formatters.get()!!.getOrPut(pattern) {
        DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.CHINA))
    }.format(this)

private fun Map<Int, Double>.hourRows(unit: String) = toSortedMap(reverseOrder()).map { (h, n) ->
    "%02d:00 – %02d:00".format(Locale.CHINA, h, h + 1) to "${n.fmt(if (unit == "公里") "0.###" else "#,##0.##")} $unit"
}

private data class Point(val at: Instant, val n: Double, val text: String, val origin: String = "")

private fun samples(points: List<Point>, unit: String, series: Boolean = false): Reading {
    if (points.isEmpty()) return Reading()
    val sorted = points.sortedByDescending { it.at }
    val last = sorted.first()
    val hourly = if (series) sorted.groupBy { it.at.hour() }.mapValues { (_, v) -> v.map { it.n }.average() }
        else emptyMap()
    val lines = buildList {
        add("记录数" to "${points.size.fmt()} 个采样点")
        if (series) {
            add("最低 / 最高" to "${points.minOf { it.n }.fmt()} / ${points.maxOf { it.n }.fmt()} $unit")
            add("采样均值" to "${points.map { it.n }.average().fmt()} $unit")
            add("每小时均值" to "按实际采样点")
            addAll(hourly.hourRows(unit))
        }
        if (points.size > 50 || series) add("最近采样" to "显示 ${minOf(50, sorted.size)} 条")
        for (p in sorted.take(50)) {
            add(DateTimeFormatter.ISO_LOCAL_TIME.format(p.at.atZone(SHANGHAI).toLocalTime().withNano(0)) to "${p.text} $unit")
            if (p.origin.isNotBlank()) add("记录来源" to p.origin)
        }
    }
    return Reading(last.text, unit, "最新  ${clock.format(last.at)}", lines, hourly)
}

private fun sleep(rows: List<SleepSessionRecord>): Reading {
    if (rows.isEmpty()) return Reading()
    val sessions = rows.sortedByDescending { it.endTime }
    val spans = sessions.sumOf { Duration.between(it.startTime, it.endTime).toMillis().coerceAtLeast(0L) }
    val stages = sessions.flatMap { it.stages }.groupBy { it.stage }.mapValues { (_, list) ->
        list.sumOf { Duration.between(it.startTime, it.endTime).toMillis().coerceAtLeast(0L) }
    }
    val lines = buildList {
        add("会话总时长" to duration(spans))
        sessions.forEach { add("睡眠区间" to interval(it.startTime, it.endTime)) }
        if (stages.isEmpty()) add("睡眠分期" to "未提供")
        for ((code, ms) in stages) {
            val label = when (code) {
                SleepSessionRecord.STAGE_TYPE_DEEP -> "深睡"
                SleepSessionRecord.STAGE_TYPE_LIGHT -> "浅睡"
                SleepSessionRecord.STAGE_TYPE_REM -> "快速眼动"
                SleepSessionRecord.STAGE_TYPE_AWAKE -> "清醒"
                SleepSessionRecord.STAGE_TYPE_SLEEPING -> "睡眠（未细分）"
                else -> "未分类"
            }
            add(label to duration(ms))
        }
    }
    val label = if (spans < 60_000) duration(spans) else sleepDurationLabel(spans / 60_000)
    return Reading(label, caption = "含清醒 · ${sessions.size} 段", details = lines)
}

internal fun ExerciseSessionRecord.kind(allowTitle: Boolean = true) = when (exerciseType) {
    ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON -> "羽毛球"
    ExerciseSessionRecord.EXERCISE_TYPE_BASEBALL -> "棒球"
    ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL -> "篮球"
    ExerciseSessionRecord.EXERCISE_TYPE_BIKING -> "骑行"
    ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> "动感单车"
    ExerciseSessionRecord.EXERCISE_TYPE_BOXING -> "拳击"
    ExerciseSessionRecord.EXERCISE_TYPE_CRICKET -> "板球"
    ExerciseSessionRecord.EXERCISE_TYPE_DANCING -> "舞蹈"
    ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> "椭圆机"
    ExerciseSessionRecord.EXERCISE_TYPE_FOOTBALL_AMERICAN -> "美式橄榄球"
    ExerciseSessionRecord.EXERCISE_TYPE_FRISBEE_DISC -> "飞盘"
    ExerciseSessionRecord.EXERCISE_TYPE_GOLF -> "高尔夫"
    ExerciseSessionRecord.EXERCISE_TYPE_HANDBALL -> "手球"
    ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> "徒步"
    ExerciseSessionRecord.EXERCISE_TYPE_ICE_HOCKEY -> "冰球"
    ExerciseSessionRecord.EXERCISE_TYPE_ICE_SKATING -> "滑冰"
    ExerciseSessionRecord.EXERCISE_TYPE_MARTIAL_ARTS -> "武术"
    ExerciseSessionRecord.EXERCISE_TYPE_PILATES -> "普拉提"
    ExerciseSessionRecord.EXERCISE_TYPE_RACQUETBALL -> "美式壁球"
    ExerciseSessionRecord.EXERCISE_TYPE_ROCK_CLIMBING -> "攀岩"
    ExerciseSessionRecord.EXERCISE_TYPE_ROWING -> "赛艇"
    ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> "划船机"
    ExerciseSessionRecord.EXERCISE_TYPE_RUGBY -> "橄榄球"
    ExerciseSessionRecord.EXERCISE_TYPE_RUNNING -> "跑步"
    ExerciseSessionRecord.EXERCISE_TYPE_SAILING -> "帆船"
    ExerciseSessionRecord.EXERCISE_TYPE_SCUBA_DIVING -> "水肺潜水"
    ExerciseSessionRecord.EXERCISE_TYPE_SKATING -> "轮滑"
    ExerciseSessionRecord.EXERCISE_TYPE_SKIING -> "滑雪"
    ExerciseSessionRecord.EXERCISE_TYPE_SNOWBOARDING -> "单板滑雪"
    ExerciseSessionRecord.EXERCISE_TYPE_SNOWSHOEING -> "雪鞋行走"
    ExerciseSessionRecord.EXERCISE_TYPE_SOCCER -> "足球"
    ExerciseSessionRecord.EXERCISE_TYPE_SOFTBALL -> "垒球"
    ExerciseSessionRecord.EXERCISE_TYPE_SQUASH -> "壁球"
    ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING -> "爬楼梯"
    ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE -> "登山机"
    ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING -> "力量训练"
    ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING -> "拉伸"
    ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "公开水域游泳"
    ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL -> "游泳"
    ExerciseSessionRecord.EXERCISE_TYPE_TABLE_TENNIS -> "乒乓球"
    ExerciseSessionRecord.EXERCISE_TYPE_TENNIS -> "网球"
    ExerciseSessionRecord.EXERCISE_TYPE_VOLLEYBALL -> "排球"
    ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> "步行"
    ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> "瑜伽"
    ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT -> title?.takeIf { allowTitle && it.isNotBlank() } ?: "其他运动"
    else -> title?.takeIf { allowTitle && it.isNotBlank() } ?: if (allowTitle) "运动类型 $exerciseType" else "其他运动"
}

// Derive a read-only view. Never feed dashboard totals back into the transfer pipeline.
fun summarize(
    type: Metric,
    day: Window,
    records: List<Record>,
    originLabel: (String) -> String = { it }
): Reading {
    val rows = records.filter { r ->
        when (r) {
            is SleepSessionRecord -> r.endTime in day
            is HeartRateRecord -> r.endTime > day.start && r.startTime < day.end
            is StepsRecord -> r.startTime in day
            is DistanceRecord -> r.startTime in day
            is ActiveCaloriesBurnedRecord -> r.startTime in day
            is ExerciseSessionRecord -> r.startTime in day
            is WeightRecord -> r.time in day
            is BodyFatRecord -> r.time in day
            is BasalMetabolicRateRecord -> r.time in day
            is BloodGlucoseRecord -> r.time in day
            is BloodPressureRecord -> r.time in day
            is OxygenSaturationRecord -> r.time in day
            else -> false
        }
    }
    if (rows.isEmpty()) return Reading()
    fun scaleOrigin(r: Record) = when (val id = r.metadata.dataOrigin.packageName) {
        BuildConfig.APPLICATION_ID -> "HealthLink"
        "" -> "来源未知"
        else -> originLabel(id)
    }
    return when (type) {
        Metric.HEART -> samples(rows.filterIsInstance<HeartRateRecord>().flatMap { it.samples }
            .filter { it.time in day }.map { Point(it.time, it.beatsPerMinute.toDouble(), it.beatsPerMinute.toString()) }, "次/分", true)
        Metric.SLEEP -> sleep(rows.filterIsInstance<SleepSessionRecord>())
        Metric.STEPS, Metric.DISTANCE, Metric.ACTIVE -> {
            val unit = when (type) {
                Metric.STEPS -> "步"
                Metric.DISTANCE -> "公里"
                else -> "千卡"
            }
            val hours = rows.groupBy {
                when (it) {
                    is StepsRecord -> it.startTime.hour()
                    is DistanceRecord -> it.startTime.hour()
                    is ActiveCaloriesBurnedRecord -> it.startTime.hour()
                    else -> error("记录类型不符")
                }
            }.mapValues { (_, values) ->
                values.sumOf { r ->
                    when (r) {
                        is StepsRecord -> r.count.toDouble()
                        is DistanceRecord -> r.distance.inMeters / 1000
                        is ActiveCaloriesBurnedRecord -> r.energy.inKilocalories
                        else -> error("记录类型不符")
                    }
                }
            }
            val label = if (type == Metric.STEPS) "分时步数" else "按记录开始时间"
            Reading(hours.values.sum().fmt(if (type == Metric.DISTANCE) "0.###" else "#,##0.##"),
                unit, "全天累计 · ${rows.size} 条", listOf(label to unit) + hours.hourRows(unit), hours)
        }
        Metric.BMR -> samples(rows.filterIsInstance<BasalMetabolicRateRecord>().map {
            val n = it.basalMetabolicRate.inKilocaloriesPerDay
            Point(it.time, n, n.fmt("#,##0"))
        }, "千卡/天")
        Metric.OXYGEN -> samples(rows.filterIsInstance<OxygenSaturationRecord>().map {
            Point(it.time, it.percentage.value, it.percentage.value.fmt())
        }, "%", true)
        Metric.EXERCISE -> {
            val sessions = rows.filterIsInstance<ExerciseSessionRecord>().sortedByDescending { it.startTime }
            val ms = sessions.sumOf { Duration.between(it.startTime, it.endTime).toMillis().coerceAtLeast(0L) }
            Reading(sessions.size.toString(), "次", duration(ms), sessions.map { it.kind() to interval(it.startTime, it.endTime) })
        }
        Metric.WEIGHT, Metric.FAT -> samples(
            rows.sortedBy { if (it.metadata.dataOrigin.packageName == BuildConfig.APPLICATION_ID) 1 else 0 }
                .distinctBy { it.scaleKey() }
                .map {
                    when (it) {
                        is WeightRecord -> Point(it.time, it.weight.inKilograms, it.weight.inKilograms.fmt(), scaleOrigin(it))
                        is BodyFatRecord -> Point(it.time, it.percentage.value, it.percentage.value.fmt(), scaleOrigin(it))
                        else -> error("记录类型不符")
                    }
                },
            if (type == Metric.WEIGHT) "kg" else "%"
        )
        Metric.PRESSURE -> samples(rows.filterIsInstance<BloodPressureRecord>().map {
            val high = it.systolic.inMillimetersOfMercury
            val low = it.diastolic.inMillimetersOfMercury
            Point(it.time, high, "${high.fmt("0")}/${low.fmt("0")}")
        }, "mmHg")
        Metric.GLUCOSE -> samples(rows.filterIsInstance<BloodGlucoseRecord>().map {
            Point(it.time, it.level.inMillimolesPerLiter, it.level.inMillimolesPerLiter.fmt())
        }, "mmol/L")
    }
}
