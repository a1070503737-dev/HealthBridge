package com.personal.healthbridge

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.Record
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.DataType
import com.samsung.android.sdk.health.data.request.DataTypes
import java.security.MessageDigest
import java.time.*
import kotlin.reflect.KClass

val SHANGHAI: ZoneId = ZoneId.of("Asia/Shanghai")
val Instant.offset: ZoneOffset get() = SHANGHAI.rules.getOffset(this)

enum class Metric(val label: String, val source: DataType, val target: KClass<out Record>) {
    HEART("心率", DataTypes.HEART_RATE, HeartRateRecord::class),
    SLEEP("睡眠与分期", DataTypes.SLEEP, SleepSessionRecord::class),
    STEPS("步数", DataTypes.STEPS, StepsRecord::class),
    DISTANCE("活动距离", DataTypes.ACTIVITY_SUMMARY, DistanceRecord::class),
    ACTIVE("活动消耗", DataTypes.ACTIVITY_SUMMARY, ActiveCaloriesBurnedRecord::class),
    BMR("基础代谢", DataTypes.BODY_COMPOSITION, BasalMetabolicRateRecord::class),
    OXYGEN("血氧", DataTypes.BLOOD_OXYGEN, OxygenSaturationRecord::class),
    EXERCISE("运动记录", DataTypes.EXERCISE, ExerciseSessionRecord::class),
    WEIGHT("体重", DataTypes.BODY_COMPOSITION, WeightRecord::class),
    FAT("体脂率", DataTypes.BODY_COMPOSITION, BodyFatRecord::class),
    PRESSURE("血压", DataTypes.BLOOD_PRESSURE, BloodPressureRecord::class),
    GLUCOSE("血糖", DataTypes.BLOOD_GLUCOSE, BloodGlucoseRecord::class);

    val permission get() = Permission.of(source, AccessType.READ)
    val access get() = setOf(HealthPermission.getReadPermission(target), HealthPermission.getWritePermission(target))
    val scale get() = this == WEIGHT || this == FAT
}

data class Window(val start: Instant, val end: Instant) {
    init { require(start < end) }
    operator fun contains(time: Instant) = time >= start && time < end
    val date get() = start.atZone(SHANGHAI).toLocalDate()
}

// A two-day overlap catches late watch syncs, cross-midnight sessions and corrections.
fun windows(now: Instant, cursor: Long, repair: Boolean, days: Long): List<Window> {
    val today = now.atZone(SHANGHAI).toLocalDate()
    val first = if (repair || cursor <= 0L || cursor > now.toEpochMilli()) today.minusDays(30)
        else maxOf(today.minusDays(30), Instant.ofEpochMilli(cursor).atZone(SHANGHAI).toLocalDate().minusDays(2))
    return buildList {
        var date = first
        while (date <= today) {
            val start = date.atStartOfDay(SHANGHAI).toInstant()
            date = date.plusDays(days)
            if (start < now) add(Window(start, minOf(now, date.atStartOfDay(SHANGHAI).toInstant())))
        }
    }
}

fun clampStart(ranges: List<Window>, lower: Instant): List<Window> =
    ranges.mapNotNull { r ->
        val start = maxOf(r.start, lower)
        if (start < r.end) Window(start, r.end) else null
    }

fun stableId(type: String, source: String): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(source.toByteArray())
    return "hb.v2.$type." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

data class Totals(var written: Int = 0, var skipped: Int = 0, var removed: Int = 0,
                  var found: Int = 0, var points: Int = 0, var invalid: Int = 0)
