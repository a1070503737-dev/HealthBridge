package com.personal.healthbridge

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

internal interface SyncTarget {
    suspend fun granted(): Set<String>
    suspend fun hasSteps(day: Day): Boolean
    suspend fun syncSteps(snapshot: Snapshot): Plan
    suspend fun transfer(type: Metric, window: Window, items: List<Candidate>, stats: Totals)
    suspend fun matchingHeartPoints(window: Window, items: List<Candidate>): Int
    suspend fun clear(type: Metric)
}

class Connect(private val context: Context, private val ledger: Ledger) : SyncTarget {
    companion object {
        val read = HealthPermission.getReadPermission(StepsRecord::class)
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
    override suspend fun granted(): Set<String> {
        requireProvider()
        return client.permissionController.getGrantedPermissions()
    }

    private suspend fun saved(day: Day): List<Entry> {
        val rows = ledger.find(day.key, day.start.toEpochMilli(), day.end.toEpochMilli())
        ensure(rows.all { row ->
            val prior = Day(day.date, java.time.ZoneId.of(row.zone))
            row.day == day.key && day.start == prior.start && day.end == prior.end
        },
            "ZONE_CHANGED", "之前的同步使用了不同时区。为防止重复，请恢复原时区后再试。")
        return rows.map { it.entry() }
    }

    // Raw reads are restricted to this app, never used as Samsung input.
    private suspend fun own(day: Day): List<Entry> {
        val records = mutableListOf<Entry>()
        val seen = mutableSetOf<String>()
        var token: String? = null
        do {
            val result = client.readRecords(ReadRecordsRequest(
                recordType = StepsRecord::class,
                timeRangeFilter = TimeRangeFilter.between(day.start, day.end),
                dataOriginFilter = setOf(DataOrigin(context.packageName)),
                pageToken = token
            ))
            for (r in result.records) {
                if (r.endTime <= day.start || r.startTime >= day.end) continue
                val slot = Slot(r.startTime, r.endTime, r.count)
                ensure(r.metadata.dataOrigin.packageName == context.packageName &&
                    r.metadata.clientRecordId == slot.id && slot.start >= day.start && slot.end <= day.end &&
                    r.startZoneOffset == day.zone.rules.getOffset(slot.start) &&
                    r.endZoneOffset == day.zone.rules.getOffset(slot.end),
                    "HC_ORIGIN_RANGE", "回读来源、标识或时区不一致，已停止。请核对 HealthLink 在系统中的记录。")
                records.add(Entry(slot, r.metadata.clientRecordVersion))
            }
            token = result.pageToken?.takeIf { it.isNotBlank() }
            if (token != null) ensure(seen.add(token), "HC_PAGE_LOOP", "Health Connect 返回重复分页令牌。")
        } while (token != null)
        return records
    }

    override suspend fun hasSteps(day: Day): Boolean = gate.withLock {
        saved(day).isNotEmpty() || own(day).isNotEmpty()
    }

    override suspend fun syncSteps(snapshot: Snapshot): Plan = gate.withLock {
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
        ensure(day.start <= Instant.now(), "CLOCK_CHANGED", "系统时间异常，请重试。")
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

    fun supports(feature: Int) = client.features.getFeatureStatus(feature) == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

    fun requested(selected: Collection<Metric>, background: Boolean): Set<String> {
        requireProvider()
        val ask = selected.flatMap { it.access }.toMutableSet()
        if (background && supports(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND))
            ask += HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
        if (supports(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY))
            ask += HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY
        return ask
    }

    internal suspend fun readWindow(type: Metric, window: Window): List<Record> {
        val origin = if (type.scale) emptySet() else setOf(DataOrigin(context.packageName))
        val result = mutableListOf<Record>()
        val seen = mutableSetOf<String>()
        var next: String? = null
        do {
            val response = client.readRecords(ReadRecordsRequest(
                recordType = type.target, timeRangeFilter = TimeRangeFilter.between(window.start, window.end),
                dataOriginFilter = origin, pageSize = 250, pageToken = next))
            result.addAll(response.records)
            next = response.pageToken?.takeIf { it.isNotBlank() }
            if (next != null) ensure(seen.add(next), "HC_PAGE_LOOP", "Health Connect 返回重复分页令牌。")
        } while (next != null)
        return result
    }

    private fun expandWindow(window: Window, records: Collection<Record>): Window =
        records.fold(window) { acc, record ->
            val (s, e) = record.bounds()
            Window(minOf(acc.start, s), maxOf(acc.end, e))
        }

    override suspend fun transfer(type: Metric, window: Window, items: List<Candidate>, stats: Totals) = gate.withLock {
        if (items.isEmpty() && !type.scale) return@withLock
        val queryWindow = expandWindow(window, items.map { it.record(0) })
        val before = readWindow(type, queryWindow)
        val (mine, other) = before.partition { it.metadata.dataOrigin.packageName == context.packageName }
        val existing = mine.mapNotNull { r -> r.metadata.clientRecordId?.let { it to r } }.toMap()
        ensure(existing.size == mine.size, "HC_ID", "本应用的旧记录缺少唯一标识，已暂停写入。")
        val incoming = if (type == Metric.HEART) {
            val through = context.getSharedPreferences("upgrade-081", Context.MODE_PRIVATE).getLong("through", 0L)
            protectHistory(items, existing, through)
        } else items
        val (changes, expected, remove, skipped) = planRecords(type.name, incoming, existing, other, System.currentTimeMillis())
        stats.skipped += skipped
        if (changes.isEmpty() && remove.isEmpty()) return@withLock
        for (batch in changes.values.chunked(if (type == Metric.HEART) 8 else 100)) {
            client.insertRecords(batch)
            stats.written += batch.size
        }
        for (ids in remove.chunked(100)) {
            client.deleteRecords(type.target, emptyList(), ids)
            stats.removed += ids.size
        }
        val readbackWindow = expandWindow(queryWindow, expected.values)
        val after = readWindow(type, readbackWindow)
        val returned = after.filter { it.metadata.dataOrigin.packageName == context.packageName }
            .groupBy { it.metadata.clientRecordId }
        for ((id, entry) in expected) {
            val row = returned[id]?.singleOrNull()
            ensure(row != null && row.metadata.clientRecordVersion == entry.metadata.clientRecordVersion &&
                sameContent(row, entry), "HC_VERIFY", "写后回读不一致，可能存在部分写入，请补同步。")
        }
        ensure(remove.none { it in returned }, "HC_DUPLICATE", "本应用的重复体成分记录仍存在，请重试。")
    }

    override suspend fun matchingHeartPoints(window: Window, items: List<Candidate>): Int {
        val sessions = items.map { it.record(0) as ExerciseSessionRecord }
        if (sessions.isEmpty()) return 0
        val start = minOf(window.start, sessions.minOf { it.startTime })
        val end = maxOf(window.end, sessions.maxOf { it.endTime })
        val records = readWindow(Metric.HEART, Window(start, end)).filterIsInstance<HeartRateRecord>()
        return linkedSamples(sessions, records)
    }

    override suspend fun clear(type: Metric) = gate.withLock {
        ensure(HealthPermission.getWritePermission(type.target) in granted(), "HC_WRITE", "请先授予写入权限。")
        // Health Connect scopes time-range deletion to the calling application.
        client.deleteRecords(type.target, TimeRangeFilter.after(Instant.EPOCH))
        if (type == Metric.STEPS) ledger.reset()
        if (type == Metric.HEART) context.getSharedPreferences("upgrade-081", Context.MODE_PRIVATE)
            .edit().remove("through").apply()
        ledger.forget(type.name)
    }
}
