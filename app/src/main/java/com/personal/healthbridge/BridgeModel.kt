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

import java.util.concurrent.ConcurrentHashMap

data class State(
    val busy: Boolean = false, val title: String = "正在检测", val detail: String = "",
    val version: String = "待检测", val sdk: String = "待检测", val hc: String = "待检测",
    val shRead: Set<Metric> = emptySet(), val hcAccess: Set<Metric> = emptySet(),
    val background: Boolean = false, val selected: List<Metric> = emptyList(),
    val auto: Boolean = false, val minutes: Int = 60,
    val source: Long? = null, val checked: Long? = null
)

class BridgeModel(private val app: Application) : AndroidViewModel(app) {
    private val engine = SyncEngine(app)
    private val db = engine.ledger
    private val options = Options(app)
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

    // Called from a foreground-only Compose effect. Leaving this screen cancels the read.
    suspend fun readBoard(day: java.time.LocalDate, selected: List<Metric>): Board = withContext(Dispatchers.IO) {
        val range = day.dayRange()
        val historyFloor = Instant.now().minusSeconds(30L * 86400)
        fun failure(e: Exception): Reading {
            val issue = e.problem()
            return Reading(caption = "读取失败", error = "${issue.code} · ${issue.help}")
        }
        val grants = try {
            engine.connect.granted()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            return@withContext Board(day, selected.associateWith { failure(e) }, false)
        }
        val hasHistory = HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY in grants
        val data = selected.associateWith { type ->
            ensureActive()
            try {
                if (HealthPermission.getReadPermission(type.target) !in grants) {
                    Reading(caption = "待授权", error = "请在同步管理中授予 Health Connect 读取权限。")
                } else {
                    val rawQuery = if (type == Metric.SLEEP) Window(day.minusDays(1).dayRange().start, range.end) else range
                    if (type.scale && !hasHistory && rawQuery.end <= historyFloor) {
                        Reading(caption = "需历史权限", error = "查看 30 天前的体重或体脂需授予 Health Connect 历史读取权限。")
                    } else {
                        val query = if (type.scale && !hasHistory && rawQuery.start < historyFloor) {
                            Window(historyFloor, rawQuery.end)
                        } else rawQuery
                        summarize(type, range, engine.connect.readWindow(type, query), ::resolveAppLabel)
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { failure(e) }
        }
        Board(day, data, false)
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
        mutable.update { it.copy(version = version, shRead = emptySet(), hcAccess = emptySet(), background = false) }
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
                background = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in granted) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val issue = e.problem()
            errors += issue.help
            mutable.update { it.copy(hc = issue.code) }
        }
        mutable.update { it.copy(detail = errors.joinToString("\n")) }
    }

    fun detect() = action("检测运行环境") {
        inspect()
        val s = state.value
        val ready = s.selected.count { it in s.shRead && it in s.hcAccess }
        "已就绪 $ready / ${s.selected.size} 项"
    }

    fun enable(type: Metric, value: Boolean) {
        options.enable(type, value)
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

    fun requestConnect(launch: (Set<String>) -> Unit) = action("健康连接授权") {
        val request = engine.connect.requested(state.value.selected, state.value.auto)
        val missing = request - engine.connect.granted()
        if (missing.isNotEmpty()) launch(missing)
        if (missing.isEmpty()) "所选权限已授予" else "请在系统窗口确认权限"
    }

    fun sync(repair: Boolean) = action(if (repair) "补同步" else "立即同步") {
        inspect()
        if (Metric.STEPS in state.value.selected) mutable.update { it.copy(source = null, checked = null) }
        val results = engine.sync(state.value.selected, repair,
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
