package com.personal.healthbridge

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

class Connect(private val context: Context, private val ledger: Ledger) {
    companion object {
        val read = HealthPermission.getReadPermission(StepsRecord::class)
        val write = HealthPermission.getWritePermission(StepsRecord::class)
        val permissions = setOf(read, write)
        private val gate = Mutex()
    }

    fun status() = HealthConnectClient.getSdkStatus(context)
    fun requireProvider() {
        val code = status()
        if (code == HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED)
            throw Problem("HC_PROVIDER_$code", "请安装或更新 Health Connect 提供程序。")
        ensure(code == HealthConnectClient.SDK_AVAILABLE, "HC_UNAVAILABLE_$code",
            "系统未提供可用的 Health Connect 服务，请检查系统健康连接组件及当前用户配置。")
    }
    private val client by lazy { HealthConnectClient.getOrCreate(context) }
    suspend fun granted(): Set<String> {
        requireProvider()
        return client.permissionController.getGrantedPermissions()
    }

    private suspend fun saved(day: Day): List<Entry> {
        val rows = ledger.find(day.key, day.start.toEpochMilli(), day.end.toEpochMilli())
        ensure(rows.all { it.zone == day.zone.id && it.day == day.key },
            "ZONE_CHANGED", "之前的同步使用了不同时区。为防止重复，请恢复原时区后再试。")
        return rows.map { it.entry() }
    }

    // Raw reads are restricted to this app, never used as Samsung input.
    private suspend fun own(day: Day): List<Entry> {
        val records = mutableListOf<Entry>()
        var token: String? = null
        do {
            val result = client.readRecords(ReadRecordsRequest(
                recordType = StepsRecord::class,
                timeRangeFilter = TimeRangeFilter.between(day.start, day.end),
                dataOriginFilter = setOf(DataOrigin(context.packageName)),
                pageToken = token
            ))
            for (r in result.records) {
                val slot = Slot(r.startTime, r.endTime, r.count)
                ensure(r.metadata.dataOrigin.packageName == context.packageName &&
                    r.metadata.clientRecordId == slot.id && slot.start >= day.start && slot.end <= day.end &&
                    r.startZoneOffset == day.zone.rules.getOffset(slot.start) &&
                    r.endZoneOffset == day.zone.rules.getOffset(slot.end),
                    "HC_ORIGIN_RANGE", "回读来源、标识或时区不一致，已停止。请核对健康桥在系统中的记录。")
                records.add(Entry(slot, r.metadata.clientRecordVersion))
            }
            token = result.pageToken
        } while (!token.isNullOrBlank())
        return records
    }

    suspend fun sync(samsung: Samsung, onRead: (Snapshot) -> Unit): Plan = gate.withLock {
        val snapshot = samsung.today()
        onRead(snapshot)
        ensure(granted().containsAll(permissions), "HC_DENIED", "需要 Health Connect 步数读写权限才能同步并回读。")
        val day = snapshot.day
        val local = saved(day)
        val p = plan(snapshot, own(day), local)
        val records = p.changes.map { (s, version) ->
            StepsRecord(
                startTime = s.start, startZoneOffset = day.zone.rules.getOffset(s.start),
                endTime = s.end, endZoneOffset = day.zone.rules.getOffset(s.end), count = s.count,
                metadata = Metadata.unknownRecordingMethod(clientRecordId = s.id, clientRecordVersion = version)
            )
        }
        ensure(day.current(), "CLOCK_CHANGED", "日期或时区已变化，请重试。")
        if (records.isNotEmpty()) client.insertRecords(records)
        val actual = own(day)
        verify(p.expected, actual)
        val at = System.currentTimeMillis()
        ledger.save(actual.map { (s, version) ->
            Mapping(s.id, day.key, day.zone.id, s.start.toEpochMilli(), s.end.toEpochMilli(), s.count, version, at)
        })
        p
    }

    suspend fun checkToday(): Long = gate.withLock {
        ensure(read in granted(), "HC_READ", "需要授予 Health Connect 步数读取权限。")
        val day = Day.today()
        val previous = saved(day)
        ensure(previous.isNotEmpty(), "NO_SNAPSHOT", "今天还没有已核验的同步快照。请先执行单次同步。")
        verify(previous, own(day))
    }

    suspend fun clear() = gate.withLock {
        ensure(write in granted(), "HC_WRITE", "清除健康桥记录需要 Health Connect 步数写入权限。")
        // The time-range delete contract is scoped to the calling package only.
        client.deleteRecords(StepsRecord::class, TimeRangeFilter.between(Instant.EPOCH, Instant.now().plusSeconds(1)))
        ledger.reset()
    }
}
