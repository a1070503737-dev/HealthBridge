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

internal enum class CoachPage { SETUP, OPTIONS, SCHEDULE, PREVIEW, ANSWER }

internal class AdvisorModel(app: Application) : AndroidViewModel(app) {
    private val settings = CoachSettings(app)
    private val options = Options(app)
    private val connect = Connect(app, BridgeDatabase.get(app).ledger())
    val available = options.selected()
    var picked by mutableStateOf(defaultAdviceMetrics.intersect(available.toSet()))
    var period by mutableStateOf(AdviceRange.YESTERDAY)
    var morningPreset by mutableStateOf(false)
        private set
    var goal by mutableStateOf(Goal.HEALTH)
    var note by mutableStateOf("")
    var target by mutableStateOf<ChatTarget?>(null)
        private set
    var page by mutableStateOf(CoachPage.OPTIONS)
        private set
    var preview by mutableStateOf<AdvicePreview?>(null)
        private set
    var resultBrief by mutableStateOf<Brief?>(null)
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

    var plan by mutableStateOf<AdvicePlan?>(null)
        private set
    private var preparedDay = LocalDate.now(SHANGHAI)
    private val appContext = app

    fun permissionResult() {
        status = "授权窗口已关闭。请核对发送范围并再次确认开启。"
    }

    fun schedule(weekday: Int, minutes: Int, request: (Set<String>) -> Unit) = run("检查定时分析权限") {
        val recipient = target ?: throw CoachError("请先配置接口。")
        if (picked.isEmpty() || !options.selected().containsAll(picked)) throw CoachError("请检查已选指标。")
        val planToSet = AdvicePlan(java.util.UUID.randomUUID().toString(), weekday, minutes, period, goal, picked,
            nextAnalysis(java.time.Instant.now(), weekday, minutes))
        val missing = withContext(Dispatchers.IO) {
            val granted = connect.granted()
            if (HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND !in granted &&
                !connect.supports(androidx.health.connect.client.HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND))
                throw CoachError("此设备不支持健康连接后台读取，请使用手动分析。")
            planToSet.permissions() - granted
        }
        if (missing.isNotEmpty()) {
            request(missing)
            return@run
        }
        withContext(Dispatchers.IO) { setAdviceWork(appContext, planToSet, recipient) }
        plan = planToSet
        status = "已开启定时分析，首次计划于 ${time(planToSet.firstAt)}。"
        page = CoachPage.OPTIONS
    }

    fun stop() = run("正在关闭定时分析") {
        withContext(Dispatchers.IO) { setAdviceWork(appContext, null) }
        plan = null
        status = "定时分析已关闭。"
    }

    init {
        run("读取配置") {
            page = CoachPage.SETUP
            target = withContext(Dispatchers.IO) { settings.target() }
            if (target != null) {
                page = CoachPage.OPTIONS
                plan = withContext(Dispatchers.IO) { settings.plan() }
                plan?.let {
                    period = it.period
                    goal = it.goal
                    picked = it.metrics.intersect(available.toSet())
                }
            }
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

    fun morning() {
        if (busy.isNotEmpty()) return
        go(CoachPage.SCHEDULE)
        period = AdviceRange.YESTERDAY
        morningPreset = true
    }

    fun go(next: CoachPage) {
        if (busy.isNotEmpty()) return
        morningPreset = false
        page = next
        error = ""
        status = ""
        preview = null
        resultBrief = null
    }

    fun save(address: String, model: String, secret: String) = run("正在安全保存") {
        val value = ChatTarget.parse(address, model)
        if (!validToken(secret.trim())) throw CoachError("请核对 API 密钥格式。")
        withContext(Dispatchers.IO) {
            settings.save(value, secret.trim())
            setAdviceWork(appContext, null)
        }
        plan = null
        target = value
        page = CoachPage.OPTIONS
        status = "已保存在本机，尚未发起请求。"
    }

    fun clear() = run("正在清除配置") {
        withContext(Dispatchers.IO) {
            setAdviceWork(appContext, null)
            settings.clear()
        }
        plan = null
        target = null
        note = ""
        preview = null
        resultBrief = null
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
            buildAdvicePreview(today, period, types, goal, note, granted, connect::readWindow)
        }
        if (snapshot.included.isEmpty())
            throw CoachError("没有可供分析的记录，未联网。请先同步或切换时段。\n" + snapshot.skipped.joinToString("、"))
        preparedDay = today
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
                    if (preparedDay != LocalDate.now(SHANGHAI))
                        throw CoachError("日期已变化，请返回重新预览。")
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
            val report = Brief(System.currentTimeMillis(), preparedDay, period, goal, false, result)
            try {
                withContext(Dispatchers.IO) { settings.saveBrief(report, recipient) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "建议已返回，但未能保存到看板。" }
            resultBrief = report
            page = CoachPage.ANSWER
            preview = null
        }
    }
}
