package com.personal.healthbridge

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.*
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.services.client.*
import androidx.health.services.client.data.*
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val mint = Color(0xff6bf1cd)
private val coral = Color(0xffff7385)

@SuppressLint("MissingPermission")
class WatchActivity : ComponentActivity() {
    private var revision by mutableIntStateOf(0)
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
    private var devices by mutableStateOf<List<BluetoothDevice>>(emptyList())
    private var pending by mutableStateOf<Pair<String, ByteArray>?>(null)
    private var busy by mutableStateOf(false)
    private var forgetting by mutableStateOf(false)
    private var measuring: Job? = null
    private val bluetooth = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) choose() else note("请允许附近设备权限")
    }
    private val heart = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) measure() else note("请在设置中允许心率读取")
    }
    private val back = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) register(true) else background(false, "请在权限设置中允许后台读取")
    }

    override fun onResume() { super.onResume(); revision++ }
    override fun onStop() { measuring?.cancel(); super.onStop() }
    override fun onDestroy() {
        settings.unregisterOnSharedPreferenceChangeListener(changed)
        super.onDestroy()
    }

    private fun choose() {
        if (!allowed(Manifest.permission.BLUETOOTH_CONNECT)) {
            bluetooth.launch(Manifest.permission.BLUETOOTH_CONNECT)
            return
        }
        devices = getSystemService(BluetoothManager::class.java).adapter?.bondedDevices.orEmpty()
            .filter { it.type != BluetoothDevice.DEVICE_TYPE_LE }
            .sortedByDescending { it.bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.PHONE }
        if (devices.isEmpty()) note("未找到经典蓝牙设备，请检查手机配对和蓝牙")
    }

    private fun pair(device: BluetoothDevice) {
        busy = true
        devices = emptyList()
        note("连接中 · 请保持手机接收开启")
        lifecycleScope.launch {
            try {
                val key = PulseWire.secret()
                device.exchange { input, out -> PulseWire.request(input, out, key) }
                pending = device.address to key
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { note("连接失败 · ${e.javaClass.simpleName}\n请打开手机接收，检查蓝牙或先解除旧绑定") }
            finally { busy = false }
        }
    }

    private fun measure() {
        if (!allowed(heartPermission)) { heart.launch(heartPermission); return }
        if (busy) return
        busy = true
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        note("请贴紧手腕，保持静止")
        measuring = lifecycleScope.launch {
            try {
                val client = HealthServices.getClient(this@WatchActivity).measureClient
                val result = CompletableDeferred<Pulse>()
                val callback = object : MeasureCallback {
                    override fun onAvailabilityChanged(dataType: DeltaDataType<*, *>, availability: Availability) = Unit
                    override fun onRegistrationFailed(throwable: Throwable) { result.completeExceptionally(throwable) }
                    override fun onDataReceived(data: DataPointContainer) {
                        data.pulses().maxByOrNull { it.ms }?.let { result.complete(it) }
                    }
                }
                val point = withTimeoutOrNull(40_000L) {
                    check(bpmType in client.getCapabilities().supportedDataTypesMeasure)
                    client.registerMeasureCallback(bpmType, callback)
                    try { result.await() }
                    finally { withContext(NonCancellable) { withTimeoutOrNull(3000) { client.unregisterMeasureCallback(bpmType, callback) } } }
                }
                if (point == null) note("未取得有效心率，请戴紧后重试")
                else {
                    note("已测量 · 仅保存在手表")
                    withContext(Dispatchers.IO) { cache(listOf(point)) }
                }
            } catch (e: CancellationException) { note("本次测量已停止"); throw e }
            catch (e: Exception) { note("请检查 Health Services 和心率权限\n${e.javaClass.simpleName}") }
            finally {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                busy = false
            }
        }
    }

    @Composable
    private fun Label(text: String, color: Color = Color.LightGray, size: Int = 12) {
        Text(text, color = color, fontSize = size.sp, lineHeight = (size + 3).sp, textAlign = TextAlign.Center)
    }
    @Composable
    private fun Tap(text: String, primary: Boolean = false, click: () -> Unit) {
        Button(click, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            contentPadding = PaddingValues(6.dp),
            colors = ButtonDefaults.buttonColors(if (primary) mint else Color(0xff1a2b32))) {
            Label(text, if (primary) Color.Black else Color.White, 14)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings.registerOnSharedPreferenceChangeListener(changed)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = mint)) {
                val scroll = rememberScrollState()
                val candidate = pending
                val bound = remember(revision) { LinkPrefs(this).address != null }
                val passive = settings.getBoolean("passive", false)
                LaunchedEffect(candidate, devices, bound, forgetting) { scroll.scrollTo(0) }
                Column(Modifier.fillMaxSize().background(Color.Black).verticalScroll(scroll)
                    .padding(horizontal = 24.dp, vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Label("♥  HealthLink", coral, 14)
                    when {
                        candidate != null -> {
                            Label("请先在手机核对并确认")
                            Label(PulseWire.code(candidate.second), mint, 24)
                            Tap("一致，绑定手机", true) {
                                LinkPrefs(this@WatchActivity).bind(candidate.first, candidate.second)
                                pending = null
                                note("已保存绑定 · 测一次验证传输")
                            }
                            Tap("取消") { pending = null; note("已取消") }
                        }
                        devices.isNotEmpty() -> {
                            Label("选择已开启接收的手机")
                            devices.forEach { device ->
                                Tap(device.name ?: device.address.takeLast(5)) { pair(device) }
                            }
                            Tap("返回") { devices = emptyList() }
                        }
                        forgetting -> {
                            Label("将停止采集并清空手表缓存，手机记录不变")
                            Tap("确认解除") {
                                register(false)
                                androidx.work.WorkManager.getInstance(this@WatchActivity).cancelUniqueWork("send-heart")
                                busy = true
                                lifecycleScope.launch {
                                    withContext(Dispatchers.IO) {
                                        linkLock.lock()
                                        try {
                                            settings.edit().clear().commit()
                                            PulseStore(this@WatchActivity).use { it.clear() }
                                        } finally { linkLock.unlock() }
                                    }
                                    busy = false
                                    forgetting = false
                                }
                            }
                            Tap("返回") { forgetting = false }
                        }
                        else -> {
                            val at = settings.getLong("at", 0)
                            Text(if (at == 0L) "—" else settings.getInt("bpm", 0).toString(),
                                fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Label(if (at == 0L) "等待采样" else "次/分 · " + DateTimeFormatter.ofPattern("MM-dd HH:mm")
                                .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(at)))
                            if (!bound) Tap("连接手机", true) { choose() }
                            if (!bound) Label("先在手机「同步」页开启手表直连")
                            Label(settings.getString("status", "").orEmpty(), mint)
                            Tap(if (busy) "请稍候…" else "测一次", bound) { measure() }
                            if (bound) {
                                Label(settings.getString("sensor", "后台关闭 · 可按需开启").orEmpty())
                                Tap(if (passive) "关闭后台采集" else "开启后台采集") {
                                    when {
                                        passive -> register(false)
                                        !allowed(heartPermission) -> note("请先测一次，允许读取心率")
                                        !allowed(backgroundPermission) -> back.launch(backgroundPermission)
                                        else -> register(true)
                                    }
                                }
                                Label("分批直传手机，未确认的数据最多暂存 7 天")
                                Tap("重发待传数据") {
                                    note("正在检查待传数据")
                                    if (!allowed(Manifest.permission.BLUETOOTH_CONNECT)) {
                                        note("请在权限设置中允许附近设备")
                                        return@Tap
                                    }
                                    enqueueSend(true)
                                }
                                Tap("解除绑定") { forgetting = true }
                            }
                            Tap("权限设置") {
                                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                            }
                        }
                    }
                }
            }
        }
    }
}
