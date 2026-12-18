package com.personal.healthbridge

import android.content.Context
import androidx.core.content.edit
import androidx.health.connect.client.permission.HealthPermission
import androidx.work.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

class Options(context: Context) {
    private val prefs = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    fun selected() = Metric.entries.filter { prefs.getBoolean(it.name, true) }
    fun enable(type: Metric, enabled: Boolean) = prefs.edit { putBoolean(type.name, enabled) }
    val minutes get() = prefs.getInt("interval", 60)
    val auto get() = prefs.getBoolean("auto", false)
    fun schedule(context: Context, enabled: Boolean, interval: Int) {
        require(interval in intervals)
        prefs.edit { putBoolean("auto", enabled).putInt("interval", interval) }
        val manager = WorkManager.getInstance(context)
        if (!enabled) manager.cancelUniqueWork(WORK)
        else manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<BridgeWorker>(interval.toLong(), TimeUnit.MINUTES)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES).build())
    }
    companion object {
        val intervals = listOf(15, 30, 60, 180, 360, 720, 1440)
        private const val WORK = "bridge-periodic"
    }
}

class BridgeWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val options = Options(applicationContext)
        if (!options.auto) return Result.success()
        return try {
            val result = SyncEngine(applicationContext).sync(options.selected(), background = true)
            if (runAttemptCount < 3 && result.any { it.result in retryable }) Result.retry() else Result.success()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { if (runAttemptCount < 3) Result.retry() else Result.failure() }
    }
    companion object {
        private val retryable = setOf("SH_9004", "SH_9006", "SH_9007", "SH_PARTIAL", "HC_VERIFY", "TIMEOUT",
            "ERROR_IOException", "ERROR_RemoteException", "ERROR_DeadObjectException")
    }
}

internal class SyncCoordinator(
    private val ledger: Ledger,
    private val sourceFactory: () -> SyncSource,
    private val target: SyncTarget,
    private val clock: () -> Long = System::currentTimeMillis
) {
    suspend fun sync(
        types: List<Metric>,
        repair: Boolean = false,
        background: Boolean = false,
        progress: (String) -> Unit = {},
        today: (Long) -> Unit = {},
        todayVerified: (Long) -> Unit = {}
    ): List<SyncStatus> {
        val now = Instant.ofEpochMilli(clock())
        val todayDate = now.atZone(SHANGHAI).toLocalDate()
        val deadlineMs = if (background) clock() + 480_000L else Long.MAX_VALUE
        val ordered = if (Metric.HEART in types && Metric.EXERCISE in types &&
            types.indexOf(Metric.HEART) > types.indexOf(Metric.EXERCISE)) {
            listOf(Metric.HEART) + types.filter { it != Metric.HEART }
        } else types
        val session = sourceFactory()
        var heartReady = false
        return ordered.map { type ->
            coroutineContext.ensureActive()
            val previous = ledger.previous(type.name)
            val stats = Totals()
            val trace = if (type == Metric.HEART) HeartTrace() else null
            val cursor = previous?.cursor ?: 0L
            var measuredExercise = false
            var result = "OK"
            var detail: String
            var checkpoint = cursor
            progress("正在同步 · ${type.label}")
            try {
                val budgetMs = if (background) minOf(120_000L, deadlineMs - clock()) else 240_000L
                ensure(budgetMs > 0L, "TIMEOUT", "后台同步达到时间预算，其余项目将在下次继续。")
                val done = withTimeoutOrNull(budgetMs) {
                    session.requireRead(type)
                    trace?.stage = "三星已授权，检查健康连接"
                    val granted = target.granted()
                    ensure(!background || HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in granted,
                        "HC_BACKGROUND", "请允许后台读取健康数据，或使用手动同步。")
                    ensure(granted.containsAll(type.access), "HC_DENIED", "请授权 Health Connect 读写${type.label}。")
                    val stride = when (type) {
                        Metric.STEPS -> 1L
                        Metric.HEART, Metric.OXYGEN -> 2L
                        else -> 7L
                    }
                    var ranges = windows(now, cursor, repair, stride)
                    // Without history permission the OS can hide old third-party measurements.
                    if (type.scale && HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY !in granted) {
                        ranges = clampStart(ranges, now.minusSeconds(30L * 86400))
                    }
                    var stepFailure: Pair<LocalDate, Problem>? = null
                    for ((index, range) in ranges.withIndex()) {
                        coroutineContext.ensureActive()
                        progress("${type.label} · ${index + 1} / ${ranges.size}")
                        if (type == Metric.STEPS) {
                            try {
                                val snapshot = session.steps(range)
                                if (snapshot != null && snapshot.day.date == todayDate) today(snapshot.total)
                                if (snapshot == null || snapshot.total == 0L) {
                                    if (target.hasSteps(Day(range.date, SHANGHAI))) {
                                        throw Problem("SOURCE_GAP",
                                            "先前写入的区间现在缺失或为零，已保留原记录并暂停。请核对三星数据，必要时清理 HealthLink 记录后重试。")
                                    }
                                    continue
                                }
                                stats.found += snapshot.slots.count { it.count > 0 }
                                val p = target.syncSteps(snapshot)
                                stats.written += p.changes.size
                                stats.skipped += p.skipped
                                if (snapshot.day.date == todayDate) todayVerified(snapshot.total)
                            } catch (e: Problem) {
                                // One damaged day must not prevent restoration of other days.
                                if (stepFailure == null) stepFailure = range.date to e
                            }
                        } else {
                            val items = when (type) {
                                Metric.ACTIVE, Metric.DISTANCE -> session.activity(type, range, stats)
                                else -> {
                                    // Include parent series/sessions starting before midnight. Emit only in-window samples.
                                    val sourceRange = if (type == Metric.HEART || type == Metric.OXYGEN ||
                                        type == Metric.GLUCOSE || type == Metric.EXERCISE)
                                        Window(range.start.minusSeconds(86400), range.end) else range
                                    session.read(type, sourceRange, range, trace, stats)
                                }
                            }
                            stats.found += items.size
                            trace?.stage = "Health Connect 比对与回读"
                            target.transfer(type, range, items, stats)
                            if (type == Metric.EXERCISE && Metric.HEART in ordered && heartReady &&
                                HealthPermission.getReadPermission(Metric.HEART.target) in granted) {
                                stats.points += target.matchingHeartPoints(range, items)
                                measuredExercise = true
                            }
                        }
                    }
                    stepFailure?.let { (failedDate, err) ->
                        if (err.code == "SOURCE_GAP" && failedDate < todayDate.minusDays(2) && stats.found > 0) {
                            checkpoint = now.toEpochMilli()
                        }
                        throw Problem(err.code, "$failedDate · ${err.help}")
                    }
                    true
                }
                ensure(done == true, "TIMEOUT", "同步超时，可能已部分写入。重试将先比对目标记录。")
                val badCount = stats.invalid + (trace?.missing ?: 0)
                if (stats.found == 0) {
                    if (badCount > 0) {
                        result = "INVALID_SOURCE"
                        detail = "缺失或无效的原始值 $badCount 条，未写这些值。"
                    } else {
                        result = "EMPTY"
                        detail = if (type == Metric.HEART) "未取得有效心率。空列表不能证明存在地区限制。"
                            else "此范围内未读到该指标，未写入。"
                    }
                } else {
                    detail = when (type) {
                        Metric.HEART -> "采样点 ${stats.points} 个，按小时保存"
                        Metric.SLEEP -> "睡眠分期 ${stats.points} 段"
                        Metric.EXERCISE -> if (measuredExercise) "运动时段匹配 HealthLink 心率 ${stats.points} 个采样点"
                            else "未核对心率，请同时开启心率并授权"
                        else -> "目标比对完成"
                    }
                    if (badCount > 0) detail += " · 已跳过无效原始值 $badCount 条"
                    checkpoint = now.toEpochMilli()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val issue = e.problem()
                result = issue.code
                detail = issue.help
                trace?.raw = "${e.javaClass.simpleName} · ${issue.code} · ${issue.help}"
            }
            if (type == Metric.HEART && (result == "OK" || result == "EMPTY")) heartReady = true
            if (stats.removed > 0) detail += " · 已移除本应用重复项 ${stats.removed} 条"
            val diagnostic = trace?.describe().orEmpty()
            val status = SyncStatus(type.name, clock(), checkpoint, stats.written,
                stats.skipped, result, detail, diagnostic)
            ledger.report(status)
            ledger.log(Event(at = clock(), action = (if (background) "自动" else "手动") + type.label, code = result,
                diagnostic = if (result == "OK") "" else diagnostic))
            status
        }
    }

    suspend fun clear(types: List<Metric>) {
        val granted = target.granted()
        ensure(types.all { HealthPermission.getWritePermission(it.target) in granted },
            "HC_WRITE", "请检查所选项目的健康连接写入权限。")
        for (type in types) target.clear(type)
        ledger.log(Event(at = clock(), action = "清理所选数据", code = "OK"))
    }

    // Diagnostic does not require Health Connect. Keep the error text in the private database only.
    suspend fun diagnoseHeart(): String {
        val now = Instant.ofEpochMilli(clock())
        val window = Window(now.minusSeconds(86400), now)
        val (code, primary) = probe(window, false)
        val alternative = if (code != "OK" && code != "SH_DENIED")
            "\n本地时间过滤复核\n" + probe(window, true).second else ""
        val text = primary + alternative
        ledger.report(SyncStatus("HEART_PROBE", clock(), 0, 0, 0, code, "", text))
        ledger.log(Event(at = clock(), action = "独立心率诊断", code = code, diagnostic = text))
        return text
    }

    private suspend fun probe(window: Window, local: Boolean): Pair<String, String> {
        val trace = HeartTrace()
        val totals = Totals()
        var code = "OK"
        try {
            val session = sourceFactory()
            session.requireRead(Metric.HEART)
            val items = session.read(Metric.HEART, window, window, trace, totals, local)
            if (items.isEmpty()) code = if (trace.rows == 0) "EMPTY" else "NO_VALID_SAMPLE"
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val issue = e.problem()
            code = issue.code
            trace.raw = "${e.javaClass.simpleName} · $code · ${issue.help}"
        }
        val text = "最近 24 小时 · $code · 有效点 ${totals.points}\n${trace.describe()}"
        return code to text
    }
}

class SyncEngine(private val context: Context) {
    val ledger = BridgeDatabase.get(context).ledger()
    val samsung = Samsung(context)
    val connect = Connect(context, ledger)
    private val coordinator = SyncCoordinator(ledger, { samsung.session() }, connect)

    companion object {
        private val lock = Mutex()
        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()
        private val _progress = MutableStateFlow("")
        val progress: StateFlow<String> = _progress.asStateFlow()
    }

    suspend fun sync(types: List<Metric>, repair: Boolean = false, background: Boolean = false,
                     progress: (String) -> Unit = {}, today: (Long) -> Unit = {},
                     todayVerified: (Long) -> Unit = {}): List<SyncStatus> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                _running.value = true
                _progress.value = if (background) "后台同步中" else "正在同步"
                try {
                    coordinator.sync(types, repair, background, { label ->
                        _progress.value = if (background) "后台 · $label" else label
                        progress(label)
                    }, today, todayVerified)
                } finally {
                    _running.value = false
                    _progress.value = ""
                }
            }
        }

    suspend fun clear(types: List<Metric>) = withContext(Dispatchers.IO) {
        lock.withLock {
            _running.value = true
            _progress.value = "正在清理数据"
            try {
                coordinator.clear(types)
            } finally {
                _running.value = false
                _progress.value = ""
            }
        }
    }

    suspend fun diagnoseHeart(): String = withContext(Dispatchers.IO) {
        coordinator.diagnoseHeart()
    }
}
