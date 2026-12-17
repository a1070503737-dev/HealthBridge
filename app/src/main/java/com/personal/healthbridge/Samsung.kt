package com.personal.healthbridge

import android.app.Activity
import android.content.Context
import com.samsung.android.sdk.health.data.HealthDataService
import com.samsung.android.sdk.health.data.error.HealthDataException
import com.samsung.android.sdk.health.data.permission.AccessType
import com.samsung.android.sdk.health.data.permission.Permission
import com.samsung.android.sdk.health.data.request.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.temporal.ChronoUnit

class Samsung(private val context: Context) {
    private val store by lazy { HealthDataService.getStore(context.applicationContext) }
    private val permissions by lazy { setOf(Permission.of(DataTypes.STEPS, AccessType.READ)) }

    suspend fun allowed() = store.getGrantedPermissions(permissions).containsAll(permissions)

    suspend fun authorize(activity: Activity) {
        if (!allowed()) store.requestPermissions(permissions, activity)
        ensure(allowed(), "SH_DENIED", "三星健康没有授予步数读取权限，请检查数据权限和开发测试设置。")
    }

    suspend fun today(): Snapshot = withContext(Dispatchers.IO) {
        ensure(allowed(), "SH_DENIED", "请先请求三星健康步数读取权限。")
        val day = Day.today()
        day.checkClock()
        val now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
        ensure(now > day.start, "CLOCK_MIDNIGHT", "日期刚刚切换，请稍后再试。")
        val time = LocalTimeFilter.of(day.date.atStartOfDay(), now.atZone(day.zone).toLocalDateTime(), true, false)
        val request = DataType.StepsType.TOTAL.requestBuilder
            .setSourceFilter(AggregateSourceFilter.fromPlatform())
            .setLocalTimeFilterWithGroup(time, LocalTimeGroup.of(LocalTimeGroupUnit.HOURLY, 1))
            .setOrdering(Ordering.ASC)
            .build()
        val result = store.aggregateData(request)
        ensure(result.pageToken.isNullOrEmpty(), "SH_PARTIAL", "三星返回的数据不完整，已停止写入。")
        val slots = result.dataList.mapNotNull { point ->
            val count = point.value ?: return@mapNotNull null
            // A grouped query can report the full last bucket. The filter ends at now.
            val end = minOf(point.endTime, now)
            Slot(point.startTime, end, count)
        }
        ensure(day.current(), "CLOCK_CHANGED", "日期或时区已改变，请重新读取。")
        validate(day, now, slots)
    }
}

fun Throwable.problem(): Problem = when (this) {
    is Problem -> this
    is HealthDataException -> {
        val hint = when (errorCode) {
            2000 -> "请检查三星健康的步数读取授权。"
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
    else -> Problem("ERROR_${javaClass.simpleName}", "${message.orEmpty().take(300)}\n请重新检测环境并核对授权。")
}
