package com.personal.healthbridge

import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.health.connect.client.permission.HealthPermission
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.Instant

import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.ConcurrentHashMap

internal data class DayBoard(
    val board: Board,
    val score: DailyScore? = null,
    val hasHistory: Boolean = false
)

data class State(
    val busy: Boolean = false, val title: String = "正在检测", val detail: String = "",
    val version: String = "待检测", val sdk: String = "待检测", val hc: String = "待检测",
    val shRead: Set<Metric> = emptySet(), val hcAccess: Set<Metric> = emptySet(),
    val background: Boolean = false, val history: Boolean = false,
    val selected: List<Metric> = emptyList(),
    val auto: Boolean = false, val minutes: Int = 60,
    val source: Long? = null, val checked: Long? = null
)

class BridgeModel(private val app: Application) : AndroidViewModel(app) {
    private val engine = SyncEngine(app)
    private val db = engine.ledger
    private val options = Options(app)
    private val goalStore = GoalStore(app)
    private val _targets = MutableStateFlow(goalStore.load())
    internal val targets: StateFlow<ActivityTargets> = _targets.asStateFlow()
    private val appLabels = ConcurrentHashMap<String, String>()
    private val mutable = MutableStateFlow(State(selected = options.selected(), auto = options.auto, minutes = options.minutes))
    val state: StateFlow<State> = combine(mutable, SyncEngine.running, SyncEngine.progress) { local, running, label ->
        if (!local.busy && running) local.copy(busy = true, title = label.ifBlank { "后台同步中" })
        else local
    }.stateIn(viewModelScope, SharingStarted.Eagerly, mutable.value)
    private val coach = CoachSettings(app)
    internal val briefing = coach.updates().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BriefState())
    internal fun clearBrief() = action("清除简报") {
        withContext(Dispatchers.IO) { coach.eraseBrief() }
        "已清除本机 AI 简报"
    }
    internal fun updateTargets(next: ActivityTargets) {
        val clean = next.normalized()
        goalStore.save(clean)
        _targets.value = clean
    }
    val statuses = db.statuses().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val events = db.events().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private var date = Day.today()
    init { detect() }

    private fun resolveAppLabel(packageName: String): String = appLabels.getOrPut(packageName) {
        try {
            @Suppress("DEPRECATION")
            val info = app.packageManager.getApplicationInfo(packageName, 0)
            app.packageManager.getApplicationLabel(info).toString().ifBlank { packageName }
        } catch (_: Exception) {
            packageName
        }
    }

    private suspend fun readRecordsRange(
        type: Metric,
        startDate: LocalDate,
        endDate: LocalDate,
        grants: Set<String>,
        hasHistory: Boolean,
        historyFloor: Instant
    ): List<androidx.health.connect.client.records.Record>? {
        if (HealthPermission.getReadPermission(type.target) !in grants) return null
        val rawStart = if (type == Metric.SLEEP) startDate.minusDays(1).dayRange().start else startDate.dayRange().start
        val rawEnd = endDate.dayRange().end
        val query = if (!hasHistory) {
            if (rawEnd <= historyFloor) return emptyList()
            Window(maxOf(rawStart, historyFloor), rawEnd)
        } else {
            Window(rawStart, rawEnd)
        }
        return engine.connect.readWindow(type, query)
    }

    // Called from a foreground-only Compose effect. Leaving this screen cancels the read.
    suspend fun readBoard(day: LocalDate, selected: List<Metric>): Board =
        readDayBoard(day, selected, targets.value).board

    internal suspend fun readDayBoard(day: LocalDate, selected: List<Metric>, targets: ActivityTargets): DayBoard =
        withContext(Dispatchers.IO) {
            val range = day.dayRange()
            val historyFloor = Instant.now().minusSeconds(30L * 86400).plusSeconds(120)
            fun failure(e: Exception): Reading {
                val issue = e.problem()
                return Reading(caption = "读取失败", error = "${issue.code} · ${issue.help}")
            }
            val grants = try {
                engine.connect.granted()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                return@withContext DayBoard(Board(day, selected.associateWith { failure(e) }, false), null, false)
            }
            val hasHistory = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in grants
            val goalMetrics = targets.enabledKinds().map { it.metric }.toSet()
            val rawForScore = mutableMapOf<Metric, List<androidx.health.connect.client.records.Record>>()
            val availableGoalMetrics = mutableSetOf<Metric>()

            val data = selected.associateWith { type ->
                ensureActive()
                try {
                    if (HealthPermission.getReadPermission(type.target) !in grants) {
                        Reading(caption = "待授权", error = "请在同步管理中授予 Health Connect 读取权限。")
                    } else {
                        val rawQuery = if (type == Metric.SLEEP) Window(day.minusDays(1).dayRange().start, range.end) else range
                        if (!hasHistory && rawQuery.end <= historyFloor) {
                            Reading(caption = "需历史权限", error = "查看 30 天前的记录需授予 Health Connect 历史读取权限。")
                        } else {
                            val query = if (!hasHistory && rawQuery.start < historyFloor) {
                                Window(historyFloor, rawQuery.end)
                            } else rawQuery
                            val records = engine.connect.readWindow(type, query)
                            if (type in goalMetrics) {
                                rawForScore[type] = records
                                availableGoalMetrics += type
                            }
                            summarize(type, range, records, ::resolveAppLabel)
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { failure(e) }
            }

            // Read any enabled goal metrics that were not already fetched in the selected list.
            for (type in goalMetrics) {
                if (type in selected) continue
                ensureActive()
                try {
                    val records = readRecordsRange(type, day, day, grants, hasHistory, historyFloor)
                    if (records != null) {
                        rawForScore[type] = records
                        availableGoalMetrics += type
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Leave unavailable so score weights normalize cleanly */ }
            }

            val totals = extractDailyTotals(listOf(day), rawForScore)[day] ?: DailyMetricTotals()
            val score = scoreDay(day, totals, targets, availableGoalMetrics)
            DayBoard(Board(day, data, false), score, hasHistory)
        }

    internal suspend fun readStreak(today: LocalDate, targets: ActivityTargets): StreakSummary =
        withContext(Dispatchers.IO) {
            val grants = try {
                engine.connect.granted()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { return@withContext StreakSummary() }

            val hasHistory = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in grants
            val historyFloor = Instant.now().minusSeconds(30L * 86400).plusSeconds(120)
            val start = today.minusDays(29)
            val dates = dateSequence(start, today)
            val raw = mutableMapOf<Metric, List<androidx.health.connect.client.records.Record>>()
            val available = mutableSetOf<Metric>()

            for (kind in targets.enabledKinds()) {
                ensureActive()
                try {
                    val records = readRecordsRange(kind.metric, start, today, grants, hasHistory, historyFloor)
                    if (records != null) {
                        raw[kind.metric] = records
                        available += kind.metric
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Ignore individual metric read error for streak */ }
            }

            val totals = extractDailyTotals(dates, raw)
            val scores = dates.associateWith { d ->
                scoreDay(d, totals[d] ?: DailyMetricTotals(), targets, available)
            }
            computeStreak(scores, today, targets.passScore)
        }

    internal suspend fun readPeriodStats(
        mode: PeriodMode,
        anchor: LocalDate,
        selected: List<Metric>,
        targets: ActivityTargets
    ): PeriodStats = withContext(Dispatchers.IO) {
        val today = LocalDate.now(SHANGHAI)
        val (startDate, endDate) = when (mode) {
            PeriodMode.WEEK -> weekRange(anchor)
            PeriodMode.MONTH -> monthRange(YearMonth.from(anchor))
            PeriodMode.DAY -> anchor to anchor
        }
        val (prevStart, prevEnd) = when (mode) {
            PeriodMode.WEEK -> startDate.minusDays(7) to endDate.minusDays(7)
            PeriodMode.MONTH -> monthRange(YearMonth.from(anchor).minusMonths(1))
            PeriodMode.DAY -> anchor.minusDays(1) to anchor.minusDays(1)
        }

        val grants = try {
            engine.connect.granted()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val issue = e.problem()
            return@withContext PeriodStats(mode, startDate, endDate, loading = false, error = "${issue.code} · ${issue.help}")
        }

        val hasHistory = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in grants
        val historyFloor = Instant.now().minusSeconds(30L * 86400).plusSeconds(120)
        val historyLimited = !hasHistory && startDate.dayRange().start.isBefore(historyFloor)
        val includePrevious = hasHistory || !prevStart.dayRange().start.isBefore(historyFloor)
        val queryEnd = minOf(endDate, today)

        val goalMetrics = ActivityGoalKind.entries.map { it.metric }.toSet()
        val selectedSet = selected.toSet()
        val raw = mutableMapOf<Metric, List<androidx.health.connect.client.records.Record>>()
        val available = mutableSetOf<Metric>()

        if (!queryEnd.isBefore(startDate)) {
            for (metric in (goalMetrics + selectedSet)) {
                ensureActive()
                val rangeStart = if (metric in goalMetrics && includePrevious) prevStart else startDate
                try {
                    val records = readRecordsRange(metric, rangeStart, queryEnd, grants, hasHistory, historyFloor)
                    if (records != null) {
                        raw[metric] = records
                        available += metric
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Keep other metrics intact */ }
            }
        }

        val allDates = if (includePrevious) dateSequence(prevStart, endDate) else dateSequence(startDate, endDate)
        val allTotals = extractDailyTotals(allDates, raw)

        buildPeriodStats(
            mode = mode,
            startDate = startDate,
            endDate = endDate,
            prevStart = prevStart,
            prevEnd = prevEnd,
            today = today,
            allTotals = allTotals,
            targets = targets,
            selectedMetrics = selectedSet,
            availableMetrics = available,
            historyLimited = historyLimited,
            includePrevious = includePrevious
        )
    }

    fun checkDate() {
        if (!date.current()) {
            date = Day.today()
            mutable.update { it.copy(source = null, checked = null) }
        }
    }

    private suspend fun runAction(name: String, block: suspend () -> String) {
        if (state.value.busy) return
        mutable.update { it.copy(busy = true, title = name, detail = "") }
        try {
            val message = block()
            mutable.update { it.copy(title = message) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val p = e.problem()
            mutable.update { it.copy(title = "$name · ${p.code}", detail = p.help) }
            db.log(Event(action = name, code = p.code))
        } finally { mutable.update { it.copy(busy = false) } }
    }

    private fun action(name: String, block: suspend () -> String) {
        if (state.value.busy) return
        viewModelScope.launch { runAction(name, block) }
    }

    @Suppress("DEPRECATION")
    private suspend fun inspect() {
        val version = try {
            app.packageManager.getPackageInfo("com.sec.android.app.shealth", 0).versionName ?: "已安装"
        } catch (_: PackageManager.NameNotFoundException) { "未发现" }
        mutable.update { it.copy(version = version, shRead = emptySet(), hcAccess = emptySet(), background = false, history = false) }
        val errors = mutableListOf<String>()
        try {
            val granted = engine.samsung.granted(Metric.entries)
            mutable.update { it.copy(sdk = "已连接", shRead = Metric.entries.filter { m -> m.permission in granted }.toSet()) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val issue = e.problem()
            errors += issue.help
            mutable.update { it.copy(sdk = issue.code) }
        }
        try {
            val granted = engine.connect.granted()
            mutable.update { s -> s.copy(hc = "可用",
                hcAccess = Metric.entries.filter { granted.containsAll(it.access) }.toSet(),
                background = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in granted,
                history = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in granted) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val issue = e.problem()
            errors += issue.help
            mutable.update { it.copy(hc = issue.code) }
        }
        mutable.update { it.copy(detail = errors.joinToString("\n")) }
    }

    fun detect(enableAutoIfGranted: Boolean = false) = action("检测运行环境") {
        inspect()
        val s = mutable.value
        val ready = s.selected.count { it in s.shRead && it in s.hcAccess }
        if (enableAutoIfGranted) {
            if (!s.background || ready == 0) return@action "自动同步未开启，请确认后台读取和两端指标权限"
            schedule(true, s.minutes)
            return@action "已开启自动同步"
        }
        "已就绪 $ready / ${s.selected.size} 项"
    }

    fun enable(type: Metric, value: Boolean) {
        options.enable(type, value)
        if (!value && type == Metric.HEART) WatchReceiver.stop(app)
        mutable.update { it.copy(selected = options.selected(), title = "已选 ${options.selected().size} 项") }
    }

    fun schedule(enable: Boolean, minutes: Int) {
        options.schedule(app, enable, minutes)
        mutable.update { it.copy(auto = enable, minutes = minutes) }
    }

    // Invoked from Activity lifecycleScope so ViewModel never retains an Activity reference.
    suspend fun samsungPermission(activity: Activity) = runAction("三星授权") {
        engine.samsung.authorize(activity, state.value.selected)
        inspect()
        "三星读取已授权 ${state.value.selected.count { it in state.value.shRead }} 项"
    }

    fun requestConnect(forAuto: Boolean = false, launch: (Set<String>) -> Unit) = action("健康连接授权") {
        if (forAuto && mutable.value.readyMetrics().isEmpty()) return@action "请先在两端授权至少一项相同指标"
        val request = engine.connect.requested(mutable.value.selected, forAuto || mutable.value.auto)
        if (forAuto && HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND !in request)
            return@action "此设备不支持后台读取，请手动同步"
        val missing = request - engine.connect.granted()
        if (missing.isEmpty() && forAuto) {
            inspect()
            if (!mutable.value.background || mutable.value.readyMetrics().isEmpty()) return@action "自动同步未开启，请检查权限"
            schedule(true, mutable.value.minutes)
            return@action "已开启自动同步"
        }
        if (missing.isNotEmpty()) launch(missing)
        if (missing.isEmpty()) "所选权限已授予" else "请在系统窗口确认权限"
    }

    fun sync(repair: Boolean) = startSync(repair, false)

    fun firstSync() = startSync(false, true)

    private fun startSync(repair: Boolean, onlyGranted: Boolean) = action(if (repair) "补同步" else "立即同步") {
        inspect()
        val types = if (onlyGranted) mutable.value.readyMetrics() else mutable.value.selected
        if (types.isEmpty()) return@action "请先为同一项指标完成两端授权"
        if (Metric.STEPS in types) mutable.update { it.copy(source = null, checked = null) }
        val results = engine.sync(types, repair,
            progress = { label -> mutable.update { it.copy(title = label) } },
            today = { steps -> mutable.update { it.copy(source = steps) } },
            todayVerified = { steps -> mutable.update { it.copy(checked = steps) } })
        val ok = results.count { it.result == "OK" }
        val empty = results.count { it.result == "EMPTY" }
        "已核对 $ok 项 · 无数据 $empty · 异常 ${results.size - ok - empty}"
    }

    fun verify() = action("验证今日步数") {
        mutable.update { it.copy(checked = null) }
        val count = engine.connect.checkToday()
        mutable.update { it.copy(checked = count) }
        "与今日同步快照一致"
    }

    fun read() = action("读取今日步数") {
        mutable.update { it.copy(source = null) }
        engine.samsung.requireRead(Metric.STEPS)
        val data = engine.samsung.steps(Window(Day.today().start, Instant.ofEpochMilli(System.currentTimeMillis())))
            ?: throw Problem("SOURCE_EMPTY", "今日没有三星步数。")
        mutable.update { it.copy(source = data.total) }
        "已读取今日步数"
    }

    fun heart() = action("独立心率诊断") {
        engine.diagnoseHeart()
        "心率诊断已返回，未写入"
    }

    fun clear() = action("清理所选数据") {
        if (state.value.auto) schedule(false, state.value.minutes)
        withContext(Dispatchers.IO) {
            setAdviceWork(app, null)
            coach.eraseBrief()
        }
        engine.clear(state.value.selected)
        mutable.update { it.copy(checked = null, source = null) }
        "已清理所选项目 · 自动同步已暂停"
    }

    fun export(uri: Uri) = action("日志导出") {
        val s = state.value
        val report = buildString {
            appendLine("HealthLink ${BuildConfig.VERSION_NAME} / API ${Build.VERSION.SDK_INT}")
            appendLine("Samsung ${s.version} · ${s.sdk} / HC ${s.hc} · background=${s.background}")
            statuses.value.forEach {
                appendLine("${it.metric} ${it.result}")
                // Keep useful empty-response evidence but never export arbitrary SDK error text.
                if (it.metric.startsWith("HEART") && it.result == "EMPTY" && "dataList=[]" in it.diagnostic)
                    appendLine("readData HEART_RATE dataList=[]")
            }
            events.value.forEach { appendLine("${it.action} ${it.code}") }
        }
        withContext(Dispatchers.IO) {
            val stream = app.contentResolver.openOutputStream(uri, "wt")
                ?: throw Problem("EXPORT_IO", "请换一个可写的本地目录。")
            stream.bufferedWriter().use { it.write(report) }
        }
        "脱敏日志已保存"
    }
}
