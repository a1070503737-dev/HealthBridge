package com.personal.healthbridge

import android.app.Activity
import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class State(
    val busy: Boolean = false, val title: String = "准备检测", val detail: String = "",
    val code: String = "", val installed: String = "未检测", val version: String = "—",
    val sdk: String = "未检测", val shRead: Boolean? = null, val hc: String = "未检测",
    val hcRead: Boolean? = null, val hcWrite: Boolean? = null,
    val snapshot: Snapshot? = null, val checked: Long? = null, val written: Long? = null,
    val syncResult: String = "尚未执行"
)

class BridgeModel(private val app: Application) : AndroidViewModel(app) {
    private val samsung = Samsung(app)
    private val db = BridgeDatabase.get(app).ledger()
    private val connect = Connect(app, db)
    private val mutable = MutableStateFlow(State())
    val state = mutable.asStateFlow()
    val last = db.lastVerified().stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val events = db.events().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private var displayedDay = Day.today()
    init { detect() }

    fun checkDate() {
        if (!displayedDay.current() && !state.value.busy) {
            displayedDay = Day.today()
            mutable.update { it.copy(snapshot = null, checked = null, written = null, syncResult = "尚未执行") }
            detect()
        }
    }

    private fun action(name: String, body: suspend () -> String) {
        if (state.value.busy) return
        mutable.update { it.copy(busy = true, title = name, detail = "", code = "") }
        viewModelScope.launch {
            try {
                val message = if (name == "三星授权") body() else {
                    withTimeoutOrNull(60_000) { body() }
                        ?: throw Problem("TIMEOUT", "等待超过一分钟，请检查两端状态。若已提交写入，请重新同步核验。")
                }
                mutable.update { it.copy(title = message) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val problem = if (Build.VERSION.SDK_INT >= 34 && e is android.health.connect.HealthConnectException)
                    Problem("HC_${e.errorCode}", "${e.message.orEmpty()}\n请检查系统健康连接服务和读写权限。")
                else e.problem()
                mutable.update { old ->
                    old.copy(title = "$name · 未完成", detail = problem.help, code = problem.code,
                        syncResult = if (name == "单次同步") "未通过核验 · ${problem.code}" else old.syncResult)
                }
            } finally {
                val code = state.value.code.ifEmpty { "OK" }
                mutable.update { it.copy(busy = false) }
                try {
                    db.add(Event(action = name, code = code))
                    db.trim()
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { mutable.update { it.copy(detail = it.detail + "\n本地诊断记录保存失败。") } }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun inspectPackage() {
        val info = try { app.packageManager.getPackageInfo("com.sec.android.app.shealth", 0) }
        catch (_: PackageManager.NameNotFoundException) { null }
        mutable.update { it.copy(installed = when {
            info == null -> "未发现"
            info.applicationInfo?.enabled == false -> "已停用"
            else -> "已安装"
        }, version = info?.versionName ?: "—") }
    }

    private suspend fun inspectSamsung() {
        inspectPackage()
        mutable.update { it.copy(shRead = null, sdk = "查询中") }
        try {
            val permission = samsung.allowed()
            mutable.update { it.copy(sdk = "已连接", shRead = permission,
                snapshot = if (permission) it.snapshot else null) }
        } catch (e: Exception) {
            mutable.update { it.copy(sdk = "失败 · ${e.problem().code}", snapshot = null) }
            throw e
        }
    }

    private suspend fun inspectConnect() {
        mutable.update { it.copy(hc = "未检测", hcRead = null, hcWrite = null) }
        try {
            connect.requireProvider()
            mutable.update { it.copy(hc = "可用") }
            val grant = connect.granted()
            mutable.update { it.copy(hcRead = Connect.read in grant, hcWrite = Connect.write in grant) }
        } catch (e: Exception) {
            mutable.update { it.copy(hc = "异常 · ${e.problem().code}") }
            throw e
        }
    }

    fun detect() = action("环境检测") {
        mutable.update { it.copy(snapshot = null, checked = null, written = null) }
        val errors = mutableListOf<Problem>()
        for (check in listOf(::inspectSamsung, ::inspectConnect)) {
            try { check() } catch (e: CancellationException) { throw e }
            catch (e: Exception) { errors.add(e.problem()) }
        }
        if (errors.isNotEmpty()) throw Problem(errors.joinToString(" / ") { it.code }, errors.joinToString("\n") { it.help })
        val s = state.value
        if (s.shRead == true && s.hcRead == true && s.hcWrite == true) "已授权，等待读取" else "检测完成，请检查授权"
    }

    fun samsungPermission(activity: Activity) = action("三星授权") {
        inspectSamsung()
        samsung.authorize(activity)
        inspectSamsung()
        "三星步数读取已授权"
    }

    fun requestConnect(launch: () -> Unit) = action("请求健康连接授权") {
        connect.requireProvider()
        launch()
        "请在系统窗口确认权限"
    }

    fun connectResult() = action("健康连接授权") {
        inspectConnect()
        ensure(state.value.hcRead == true && state.value.hcWrite == true,
            "HC_DENIED", "未获得完整步数读写权限。请在系统健康连接的应用权限中检查健康桥。")
        "Health Connect 读写已授权"
    }

    fun read() = action("读取步数") {
        mutable.update { it.copy(snapshot = null) }
        inspectSamsung()
        val data = samsung.today()
        mutable.update { it.copy(snapshot = data) }
        "三星读取完成 · ${data.slots.size} 个区间"
    }

    fun sync() = action("单次同步") {
        mutable.update { it.copy(snapshot = null, written = null, checked = null, syncResult = "正在核验") }
        inspectSamsung()
        inspectConnect()
        val p = connect.sync(samsung) { data -> mutable.update { it.copy(snapshot = data) } }
        mutable.update { it.copy(checked = p.expected.sumOf { e -> e.slot.count },
            written = p.changes.sumOf { e -> e.slot.count },
            syncResult = "新增 ${p.added} · 更新 ${p.updated} · 跳过 ${p.skipped}") }
        if (p.changes.isEmpty()) "内容未变，回读一致" else "同步完成，回读一致"
    }

    fun verify() = action("验证写入") {
        mutable.update { it.copy(checked = null) }
        inspectConnect()
        val count = connect.checkToday()
        mutable.update { it.copy(checked = count) }
        "与今日最近一次同步快照一致"
    }

    fun clear() = action("数据清理") {
        connect.clear()
        mutable.update { it.copy(checked = null, written = null, snapshot = null, syncResult = "已清理") }
        "已清除健康桥写入的步数及映射"
    }

    fun export(uri: Uri) = action("日志导出") {
        val s = state.value
        val report = buildString {
            appendLine("Health Bridge ${BuildConfig.VERSION_NAME} / API ${Build.VERSION.SDK_INT}")
            appendLine("Samsung Health ${s.installed} ${s.version.filter { it.isDigit() || it == '.' }}")
            appendLine("SDK 1.1.0 ${s.sdk} / read=${s.shRead}")
            appendLine("HC ${s.hc} / read=${s.hcRead} write=${s.hcWrite}")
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
