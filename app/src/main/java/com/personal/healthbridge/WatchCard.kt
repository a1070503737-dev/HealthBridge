package com.personal.healthbridge

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import java.time.Instant
import java.time.format.DateTimeFormatter

@Composable
internal fun WatchCard(state: State, ready: Boolean, detect: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { LinkPrefs(ctx) }
    val running by WatchReceiver.listening.collectAsState()
    val result by WatchReceiver.message.collectAsState()
    val offer by WatchReceiver.offer.collectAsState()
    var bound by remember { mutableStateOf(prefs.address != null) }
    var error by remember { mutableStateOf("") }
    var unbind by remember { mutableStateOf(false) }
    val heart = Metric.HEART in state.selected
    val hc = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { detect() }
    fun start() {
        try {
            error = ""
            ctx.startForegroundService(Intent(ctx, WatchReceiver::class.java))
        } catch (e: Exception) { error = "接收未启动 · ${e.javaClass.simpleName}" }
    }
    val bluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Build.VERSION.SDK_INT < 31 || ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED) start()
        else error = "请在系统权限中允许附近设备"
    }
    Panel("手表心率直连") {
        val latest = prefs.prefs.getLong("latest", 0)
        if (latest > 0L) Field("最近采样", DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
            .withZone(SHANGHAI).format(Instant.ofEpochMilli(latest)))
        if (running) {
            Text(if (bound) "手表已绑定 · 等待蓝牙传输" else "打开手表 HealthLink，点「连接手机」并选择本机。")
        } else {
            Text("可选 · 用蓝牙接收 Wear OS 手表心率，直接写入健康连接。开启时显示常驻通知。心率会计入看板及已授权的心率分析摘要。",
                style = MaterialTheme.typography.bodySmall)
        }
        if (error.isNotBlank() || result.isNotBlank()) Text(error.ifBlank { result },
            style = MaterialTheme.typography.bodySmall)
        val candidate = offer
        if (candidate != null && running) {
            Text("核对手表上的配对码")
            Text(PulseWire.code(candidate.key), style = MaterialTheme.typography.headlineMedium)
            Button({
                WatchReceiver.approve(ctx, candidate)
                bound = prefs.address != null
            }) { Text("一致，允许此手表") }
            TextButton({ WatchReceiver.offer.compareAndSet(candidate, null) }) { Text("拒绝") }
        }
        when {
            running -> Action("停止接收", true) { WatchReceiver.stop(ctx) }
            !heart -> Text("请先在下方「同步指标」打开心率")
            Metric.HEART !in state.hcAccess || !state.background ->
                Action("允许心率读写和后台读取", ready) {
                    runCatching {
                        hc.launch(Metric.HEART.access + HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND)
                    }.onFailure { error = "请检查健康连接及后台读取支持" }
                }
            else -> Action(if (bound) "恢复接收" else "开启接收并配对", ready) {
                val ask = buildList {
                    if (Build.VERSION.SDK_INT >= 31) add(Manifest.permission.BLUETOOTH_CONNECT)
                    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                }.filter { ctx.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
                if (ask.isEmpty()) start() else bluetooth.launch(ask.toTypedArray())
            }
        }
        if (bound) TextButton({ unbind = true }) { Text("解除手表绑定") }
        if (unbind) AlertDialog(onDismissRequest = { unbind = false },
            title = { Text("解除绑定并停止接收？") },
            text = { Text("已同步的心率会保留。请同时在手表上解除绑定，清除待发送的数据。") },
            confirmButton = { TextButton({
                WatchReceiver.stop(ctx)
                prefs.prefs.edit().remove("peer").remove("secret").apply()
                bound = false
                unbind = false
            }) { Text("解除绑定") } },
            dismissButton = { TextButton({ unbind = false }) { Text("取消") } })
    }
}
