package com.personal.healthbridge

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.*
import android.os.Build
import android.os.SystemClock
import androidx.health.services.client.*
import androidx.health.services.client.data.*
import androidx.work.*
import java.io.*
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal val heartPermission = if (Build.VERSION.SDK_INT >= 36)
    "android.permission.health.READ_HEART_RATE" else Manifest.permission.BODY_SENSORS
internal val backgroundPermission = if (Build.VERSION.SDK_INT >= 36)
    "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND" else Manifest.permission.BODY_SENSORS_BACKGROUND
internal fun Context.allowed(permission: String) = checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
internal val bpmType = DataType.HEART_RATE_BPM
internal val linkLock = Mutex()
internal val Context.settings get() = LinkPrefs(this).prefs
internal fun Context.note(message: String) = settings.edit().putString("status", message).apply()
internal fun Context.background(on: Boolean, message: String) =
    settings.edit().putBoolean("passive", on).putString("sensor", message).apply()

internal fun DataPointContainer.pulses(): List<Pulse> {
    val boot = Instant.ofEpochMilli(System.currentTimeMillis() - SystemClock.elapsedRealtime())
    return getData(bpmType).mapNotNull { point ->
        val status = (point.accuracy as? HeartRateAccuracy)?.sensorStatus
        if (status == HeartRateAccuracy.SensorStatus.NO_CONTACT ||
            status == HeartRateAccuracy.SensorStatus.UNRELIABLE || point.value !in 1.0..300.0) null
        else Pulse(point.getTimeInstant(boot).toEpochMilli(), point.value.roundToInt())
    }
}

internal fun Context.enqueueSend(manual: Boolean = false) {
    val task = OneTimeWorkRequestBuilder<SendPulses>()
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build()
    WorkManager.getInstance(this).enqueueUniqueWork("send-heart",
        if (manual) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, task)
}

internal fun Context.cache(points: List<Pulse>) {
    val latest = points.maxByOrNull { it.ms } ?: return
    val prefs = settings
    if (latest.ms >= prefs.getLong("at", 0)) {
        prefs.edit().putLong("at", latest.ms).putInt("bpm", latest.bpm).apply()
    }
    if (LinkPrefs(this).address == null) return
    PulseStore(this).use { it.put(points, System.currentTimeMillis() - PulseWire.WEEK) }
    note("已暂存 · 等待手机核验")
    enqueueSend()
}

@SuppressLint("MissingPermission")
internal suspend fun BluetoothDevice.exchange(operation: (DataInputStream, DataOutputStream) -> Unit) =
    withContext(Dispatchers.IO) {
        require(bondState == BluetoothDevice.BOND_BONDED)
        createRfcommSocketToServiceRecord(PulseWire.service).use { socket ->
            val timeout = launch {
                delay(45_000)
                runCatching { socket.close() }
            }
            try {
                socket.connect()
                operation(DataInputStream(socket.inputStream), DataOutputStream(socket.outputStream.buffered()))
            } finally { timeout.cancel() }
        }
    }

class SendPulses(ctx: Context, args: WorkerParameters) : CoroutineWorker(ctx, args) {
    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val prefs = LinkPrefs(ctx)
        linkLock.withLock {
            val address = prefs.address ?: return@withLock Result.success()
            val key = prefs.key ?: return@withLock Result.success()
            if (!ctx.allowed(Manifest.permission.BLUETOOTH_CONNECT)) {
                ctx.note("请允许附近设备权限")
                return@withLock Result.failure()
            }
            try {
                val device = ctx.getSystemService(BluetoothManager::class.java).adapter.getRemoteDevice(address)
                PulseStore(ctx).use { db ->
                    val now = System.currentTimeMillis()
                    db.put(emptyList(), now - PulseWire.WEEK)
                    repeat(5) {
                        val batch = db.read(0, Long.MAX_VALUE, PulseWire.LIMIT)
                        if (batch.isEmpty()) {
                            if (it == 0 && ctx.settings.getString("status", "") == "正在检查待传数据")
                                ctx.note("没有待传数据")
                            return@withLock Result.success()
                        }
                        device.exchange { input, out -> PulseWire.send(input, out, key, batch) }
                        db.ack(batch)
                        ctx.note("手机已确认 · 本批 ${batch.size} 点")
                    }
                    if (db.read(0, Long.MAX_VALUE, 1).isNotEmpty()) Result.retry() else Result.success()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                ctx.note("未确认 · 请检查手机接收和蓝牙\n${e.javaClass.simpleName} · 稍后重试")
                Result.retry()
            }
        }
    }
}

class PulseListener : PassiveListenerService() {
    override fun onNewDataPointsReceived(dataPoints: DataPointContainer) {
        if (!settings.getBoolean("passive", false) || !allowed(heartPermission) || !allowed(backgroundPermission)) return
        try { cache(dataPoints.pulses()) }
        catch (e: Exception) { note("保存失败 · ${e.javaClass.simpleName}") }
    }
    override fun onPermissionLost() = background(false, "后台权限已撤销")
}

internal fun Context.register(enable: Boolean) {
    if (!enable) background(false, "正在停止")
    else background(true, "正在注册")
    val manager = WorkManager.getInstance(this)
    manager.enqueueUniqueWork("listen", ExistingWorkPolicy.APPEND_OR_REPLACE,
        OneTimeWorkRequestBuilder<RegisterWatch>().build())
    if (enable) {
        // Also pick up a point that arrived just as the one-time worker finished.
        manager.enqueueUniquePeriodicWork("drain", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SendPulses>(1, TimeUnit.HOURS).build())
    } else manager.cancelUniqueWork("drain")
}

class WatchBoot : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && context.settings.getBoolean("passive", false))
            context.register(true)
    }
}

class RegisterWatch(ctx: Context, args: WorkerParameters) : CoroutineWorker(ctx, args) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        try {
            val client = HealthServices.getClient(ctx).passiveMonitoringClient
            if (!ctx.settings.getBoolean("passive", false)) {
                client.clearPassiveListenerService()
                ctx.settings.edit().putString("sensor", "后台采集已关闭").apply()
            } else if (!ctx.allowed(backgroundPermission) || !ctx.allowed(heartPermission)) {
                ctx.background(false, "缺少后台心率权限")
            } else if (bpmType !in client.getCapabilities().supportedDataTypesPassiveMonitoring) {
                ctx.background(false, "此手表不提供后台心率")
            } else {
                client.setPassiveListenerService(PulseListener::class.java,
                    PassiveListenerConfig.builder().setDataTypes(setOf(bpmType)).build())
                ctx.settings.edit().putString("sensor", "后台已开启 · 系统分批采样").apply()
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            if (runAttemptCount < 2) return Result.retry()
            ctx.background(false, "后台注册异常 · ${e.javaClass.simpleName}")
            WorkManager.getInstance(ctx).cancelUniqueWork("drain")
        }
        return Result.success()
    }
}
