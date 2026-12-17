package com.personal.healthbridge

import android.app.Activity
import android.content.Context
import com.samsung.android.sdk.health.data.HealthDataService
import com.samsung.android.sdk.health.data.data.HealthDataPoint
import com.samsung.android.sdk.health.data.error.HealthDataException
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.*
import java.time.Instant

class HeartTrace {
    var rows = 0
    var pages = 0
    var series = 0
    var single = 0
    var missing = 0
    var empty = 0
    var stage = "检查三星权限"
    var raw = ""
    var suppressed = 0
    fun describe() = "HEART_RATE · $stage\n页数 $pages · 原始记录 $rows · 序列点 $series · 单点 $single · 缺字段 $missing · 空页 $empty · 排除来源 $suppressed\n$raw"
}

class Samsung(private val context: Context) {
    private val store by lazy { HealthDataService.getStore(context.applicationContext) }

    suspend fun granted(types: Collection<Metric>): Set<Permission> {
        val keys = types.map { it.permission }.toSet()
        return if (keys.isEmpty()) emptySet() else store.getGrantedPermissions(keys)
    }

    suspend fun requireRead(type: Metric) {
        ensure(type.permission in granted(listOf(type)), "SH_DENIED", "三星健康未授予${type.label}读取权限，尚未调用 readData。")
    }

    suspend fun authorize(activity: Activity, types: Collection<Metric>) {
        val keys = types.map { it.permission }.toSet() - granted(types)
        if (keys.isNotEmpty()) store.requestPermissions(keys, activity)
    }

    suspend fun steps(window: Window): Snapshot? {
        val day = Day(window.date, SHANGHAI)
        val request = DataType.StepsType.TOTAL.requestBuilder
            .setSourceFilter(AggregateSourceFilter.fromPlatform())
            .setLocalTimeFilterWithGroup(window.localFilter(), LocalTimeGroup.of(LocalTimeGroupUnit.HOURLY, 1))
            .setOrdering(Ordering.ASC).build()
        val result = store.aggregateData(request)
        ensure(result.pageToken.isNullOrEmpty(), "SH_PARTIAL", "三星步数分页不完整，停止写入。")
        val slots = result.dataList.mapNotNull { point ->
            val count = point.value ?: return@mapNotNull null
            Slot(point.startTime, minOf(point.endTime, window.end), count)
        }
        return if (slots.isEmpty()) null else validate(day, window.end, slots)
    }

    private fun Window.localFilter() = LocalTimeFilter.of(start.atZone(SHANGHAI).toLocalDateTime(),
        end.atZone(SHANGHAI).toLocalDateTime(), true, false)

    suspend fun activity(type: Metric, window: Window): List<Candidate> {
        val op = if (type == Metric.ACTIVE) DataType.ActivitySummaryType.TOTAL_ACTIVE_CALORIES_BURNED
            else DataType.ActivitySummaryType.TOTAL_DISTANCE
        val request = op.requestBuilder
            .setLocalTimeFilterWithGroup(window.localFilter(), LocalTimeGroup.of(LocalTimeGroupUnit.HOURLY, 1))
            .setOrdering(Ordering.ASC).build()
        val response = store.aggregateData(request)
        ensure(response.pageToken.isNullOrEmpty(), "SH_PARTIAL", "活动聚合结果不完整。")
        return response.dataList.mapNotNull {
            val value = it.value?.toDouble() ?: return@mapNotNull null
            if (value == 0.0) return@mapNotNull null
            val end = minOf(window.end, it.endTime)
            ensure(it.startTime in window && it.startTime < end && value > 0, "SH_RANGE", "活动区间异常。")
            activityItem(type, it.startTime, end, value)
        }
    }

    private fun builder(type: Metric) = when (type) {
        Metric.HEART -> DataTypes.HEART_RATE.readDataRequestBuilder
        Metric.SLEEP -> DataTypes.SLEEP.readDataRequestBuilder
        Metric.EXERCISE -> DataTypes.EXERCISE.readDataRequestBuilder
        Metric.WEIGHT, Metric.FAT, Metric.BMR -> DataTypes.BODY_COMPOSITION.readDataRequestBuilder
        Metric.PRESSURE -> DataTypes.BLOOD_PRESSURE.readDataRequestBuilder
        Metric.OXYGEN -> DataTypes.BLOOD_OXYGEN.readDataRequestBuilder
        Metric.GLUCOSE -> DataTypes.BLOOD_GLUCOSE.readDataRequestBuilder
        else -> error("Aggregate only")
    }

    suspend fun points(type: Metric, window: Window, trace: HeartTrace, local: Boolean = false): List<HealthDataPoint> {
        val result = mutableListOf<HealthDataPoint>()
        val seen = mutableSetOf<String>()
        var token: String? = null
        do {
            val mode = if (local) "LocalTimeFilter" else "InstantTimeFilter"
            trace.stage = "readData · ${window.date} 起 · $mode"
            val builder = builder(type).setOrdering(Ordering.ASC).setPageSize(100)
            if (local) builder.setLocalTimeFilter(window.localFilter())
            else builder.setInstantTimeFilter(InstantTimeFilter.of(window.start, window.end, true, false))
            token?.let { builder.setPageToken(it) }
            val response = store.readData(builder.build())
            trace.pages++
            if (response.dataList.isEmpty()) {
                trace.empty++
                trace.raw = "readData(HEART_RATE, $mode, ${window.start} … ${window.end}) → dataList=[], pageToken=" +
                    (if (response.pageToken == null) "null" else "存在") + "；SDK 未抛异常"
            }
            trace.rows += response.dataList.size
            result.addAll(response.dataList)
            token = response.pageToken?.takeIf { it.isNotBlank() }
            if (token != null) ensure(seen.add(token), "SH_PAGE_LOOP", "三星返回重复分页令牌。")
        } while (token != null)
        trace.stage = "解析字段"
        val excluded = setOf(context.packageName, "com.google.android.apps.healthdata")
        return result.filter { it.dataSource?.appId !in excluded }.also { trace.suppressed += result.size - it.size }
    }
}

fun Throwable.problem(): Problem = when (this) {
    is Problem -> this
    is HealthDataException -> {
        val hint = when (errorCode) {
            2000 -> "请检查三星健康的数据读取授权。"
            1002, 2003 -> "请核对数据读取开发模式或官方登记的包名、签名与权限范围。"
            2004 -> "请核对三星健康的官方签名和安装来源。"
            2005 -> "请检查账号年龄限制。"
            3000, 3001 -> "请安装或更新官方三星健康。"
            3002, 3003 -> "请启用并打开三星健康，完成初始设置。"
            9004, 9006, 9007 -> "请打开三星健康后重试连接。"
            else -> "请核对三星健康版本、开发测试设置及官方支持范围。"
        }
        Problem("SH_${errorCode ?: "UNKNOWN"}", "${javaClass.simpleName} · $errorMessage\n$hint")
    }
    is SecurityException -> Problem("SECURITY", "系统拒绝访问，请检查两端权限和应用身份。")
    else -> if (android.os.Build.VERSION.SDK_INT >= 34 && this is android.health.connect.HealthConnectException) Problem("HC_$errorCode", message.orEmpty()) else Problem("ERROR_${javaClass.simpleName}", "${message.orEmpty().take(300)}\n请重新检测环境并核对授权。")
}
