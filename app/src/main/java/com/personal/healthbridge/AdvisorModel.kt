package com.personal.healthbridge

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.health.connect.client.permission.HealthPermission
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.time.LocalDate

internal enum class CoachPage { SETUP, OPTIONS, PREVIEW, ANSWER }

internal class AdvisorModel(app: Application) : AndroidViewModel(app) {
    private val settings = CoachSettings(app)
    private val options = Options(app)
    private val connect = Connect(app, BridgeDatabase.get(app).ledger())
    val available = options.selected()
    var picked by mutableStateOf(defaultAdviceMetrics.intersect(available.toSet()))
    var week by mutableStateOf(true)
    var goal by mutableStateOf(Goal.HEALTH)
    var note by mutableStateOf("")
    var target by mutableStateOf<ChatTarget?>(null)
        private set
    var page by mutableStateOf(CoachPage.OPTIONS)
        private set
    var preview by mutableStateOf<AdvicePreview?>(null)
        private set
    var answer by mutableStateOf("")
        private set
    var status by mutableStateOf("")
        private set
    var error by mutableStateOf("")
        private set
    var busy by mutableStateOf("")
        private set
    var testFeedback by mutableStateOf(false)
        private set
    private var task: Job? = null

    init {
        run("读取配置") {
            page = CoachPage.SETUP
            target = withContext(Dispatchers.IO) { settings.target() }
            if (target != null) page = CoachPage.OPTIONS
        }
    }

    private fun run(label: String, action: suspend () -> Unit) {
        if (busy.isNotEmpty()) return
        testFeedback = label == "测试连接中"
        busy = label
        status = ""
        error = ""
        task = viewModelScope.launch {
            try {
                action()
            } catch (_: TimeoutCancellationException) {
                error = "操作超时。若已发送，服务方可能已收到请求。"
            } catch (e: CancellationException) { throw e }
            catch (e: CoachError) { error = e.hint }
            catch (_: Exception) { error = "操作未完成，请检查本机权限或重新配置接口。" }
            finally { busy = "" }
        }
    }

    fun cancel() {
        task?.cancel()
        status = "已取消等待，已送达服务方的内容无法撤回。"
    }

    fun go(next: CoachPage) {
        if (busy.isNotEmpty()) return
        page = next
        error = ""
        status = ""
        preview = null
        answer = ""
    }

    fun save(address: String, model: String, secret: String) = run("正在安全保存") {
        val value = ChatTarget.parse(address, model)
        withContext(Dispatchers.IO) { settings.save(value, secret.trim()) }
        target = value
        page = CoachPage.OPTIONS
        status = "已保存在本机，尚未发起请求。"
    }

    fun clear() = run("正在清除配置") {
        withContext(Dispatchers.IO) { settings.clear() }
        target = null
        note = ""
        preview = null
        answer = ""
        page = CoachPage.SETUP
        status = "本机接口配置已删除。"
    }

    fun prepare() = run("正在读取本机记录") {
        val types = picked.intersect(options.selected().toSet())
        if (types.isEmpty()) throw CoachError("请先启用并选择健康指标。")
        val today = LocalDate.now(SHANGHAI)
        val snapshot = withContext(Dispatchers.IO) {
            val granted = try { connect.granted() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { throw CoachError("无法读取 Health Connect，请在同步管理检查授权。") }
            buildAdvicePreview(today, week, types, goal, note, granted, connect::readWindow)
        }
        if (snapshot.included.isEmpty())
            throw CoachError("没有可供分析的记录，未联网。请先同步或切换时段。\n" + snapshot.skipped.joinToString("、"))
        preview = snapshot
        page = CoachPage.PREVIEW
    }

    fun test() {
        if (page == CoachPage.OPTIONS) submit(null)
    }

    fun confirm() {
        val snapshot = preview ?: return
        if (page == CoachPage.PREVIEW) submit(snapshot)
    }

    private fun submit(snapshot: AdvicePreview?) = run(if (snapshot == null) "测试连接中" else "正在生成建议") {
        val recipient = target ?: throw CoachError("请先配置接口。")
        val result = withTimeout(120_000L) {
            withContext(Dispatchers.IO) {
                if (snapshot != null) {
                    val allowed = connect.granted()
                    if (!options.selected().containsAll(snapshot.included) ||
                        snapshot.included.any { HealthPermission.getReadPermission(it.target) !in allowed })
                        throw CoachError("指标选择或读取权限已变化，请返回并重新预览。")
                }
                val token = settings.token(recipient)
                ensureActive()
                ChatApi().request(recipient, token, snapshot)
            }
        }
        if (snapshot == null) status = "接口已返回有效正文。测试未携带健康数据。"
        else {
            answer = result
            page = CoachPage.ANSWER
            preview = null
        }
    }
}
