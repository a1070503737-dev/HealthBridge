package com.personal.healthbridge

import android.content.Context
import androidx.health.connect.client.permission.HealthPermission
import androidx.work.*
import kotlinx.coroutines.*
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit

internal fun AdvicePlan.permissions() = metrics.map { HealthPermission.getReadPermission(it.target) }.toSet() +
    HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND

internal fun AdvicePlan.permitted(enabled: Collection<Metric>, granted: Set<String>) =
    enabled.containsAll(metrics) && granted.containsAll(permissions())

private const val WORK_NAME = "healthlink.scheduled.advice"

private fun AdvicePlan.baseBuilder() =
    PeriodicWorkRequestBuilder<AdviceWorker>(periodDays, TimeUnit.DAYS)
        .setId(UUID.fromString(id))
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())

// Initial enqueue uses CANCEL_AND_REENQUEUE to replace any previous UUID, which WorkManager
// rejects when combined with setNextScheduleTimeOverride; use initialDelay for the first slot.
internal fun AdvicePlan.initialRequest(now: Instant = Instant.now()): PeriodicWorkRequest =
    baseBuilder()
        .setInitialDelay((firstAt - now.toEpochMilli()).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
        .build()

internal fun AdvicePlan.nextRequest(nextTime: Long): PeriodicWorkRequest =
    baseBuilder()
        .setNextScheduleTimeOverride(nextTime)
        .build()

// Invoked on IO. Store the new consent before allowing the corresponding worker to run.
// Neither health data nor credentials are placed in WorkManager's database.
internal fun setAdviceWork(context: Context, plan: AdvicePlan?, recipient: ChatTarget? = null) {
    val settings = CoachSettings(context)
    val work = WorkManager.getInstance(context)
    settings.setPlan(plan, recipient)
    if (plan == null) {
        work.cancelUniqueWork(WORK_NAME).result.get()
    } else {
        try {
            work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
                plan.initialRequest()).result.get()
        } catch (_: Exception) {
            settings.setPlan(null)
            throw CoachError("无法启动定时分析，请稍后重试。")
        }
    }
}

class AdviceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = CoachSettings(applicationContext)
        val job = id.toString()
        if (!settings.active(job)) return@withContext Result.success()
        try {
            val plan = settings.plan()?.takeIf { it.id == job } ?: return@withContext Result.success()
            val now = Instant.now()
            // Reset to the next Shanghai wall-clock slot, even after a delayed execution.
            WorkManager.getInstance(applicationContext).updateWork(plan.nextRequest(plan.next(now))).get()
            val slot = plan.dueSlot(now) ?: return@withContext Result.success()
            val recipient = settings.target() ?: return@withContext Result.success()
            val connect = Connect(applicationContext, BridgeDatabase.get(applicationContext).ledger())
            val options = Options(applicationContext)
            suspend fun allowed(): Set<String> {
                val granted = connect.granted()
                if (!plan.permitted(options.selected(), granted))
                    throw CoachError("指标已停用或缺少后台读取权限，请检查定时设置。")
                return granted
            }
            val date = now.atZone(SHANGHAI).toLocalDate()
            val preview = buildAdvicePreview(date, plan.period, plan.metrics, plan.goal, "", allowed(), connect::readWindow)
            if (preview.included.isEmpty()) throw CoachError("没有可分析的数据，请先同步。")
            val token = settings.token(recipient)
            allowed()
            ensureActive()
            if (LocalDate.now(SHANGHAI) != date) return@withContext Result.success()
            if (!settings.claim(job, slot, if (plan.period == AdviceRange.YESTERDAY) date.toEpochDay() else null)) return@withContext Result.success()
            val answer = withTimeout(120_000L) { ChatApi().request(recipient, token, preview) }
            ensureActive()
            settings.saveBrief(Brief(System.currentTimeMillis(), date, plan.period, plan.goal, true, answer), recipient, job)
        } catch (_: TimeoutCancellationException) {
            settings.notice(job, "定时分析超时，未自动重发。")
        } catch (e: CancellationException) { throw e }
        catch (e: CoachError) { settings.notice(job, e.hint) }
        catch (_: Exception) { settings.notice(job, "定时分析失败，请检查权限及模型连接。") }
        Result.success()
    }
}
