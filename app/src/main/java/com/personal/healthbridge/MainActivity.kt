package com.personal.healthbridge

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.edit
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun time(ms: Long?) = ms?.let {
    Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM-dd HH:mm:ss"))
} ?: "暂无"
private fun Boolean?.label() = when (this) { true -> "已授权"; false -> "未授权"; null -> "待检测" }
private fun Long?.steps() = this?.let { "%,d".format(it) } ?: "—"

@Composable
private fun BridgeTheme(dynamic: Boolean = false, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        dynamic && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Color(0xff8dd6c9), onPrimary = Color(0xff003833),
            primaryContainer = Color(0xff164d48), onPrimaryContainer = Color(0xffccf7ef),
            surface = Color(0xff1c2525), background = Color(0xff101616), onSurface = Color(0xffedf5f3))
        else -> lightColorScheme(primary = Color(0xff106b65), onPrimary = Color.White,
            primaryContainer = Color(0xffd3eee8), onPrimaryContainer = Color(0xff103f3c),
            surface = Color.White, background = Color(0xfff1f5f6), onSurface = Color(0xff192e30))
    }
    MaterialTheme(colorScheme = colors) {
        Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
            Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun Panel(name: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.animateContentSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Text(name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Field(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.Medium, modifier = Modifier.widthIn(max = 185.dp))
    }
}

@Composable
private fun Action(label: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled) { Text(label) }
}

class MainActivity : ComponentActivity() {
    private val model: BridgeModel by viewModels()
    override fun onResume() {
        super.onResume()
        model.checkDate()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val s by model.state.collectAsStateWithLifecycle()
            val last by model.last.collectAsStateWithLifecycle()
            val events by model.events.collectAsStateWithLifecycle()
            val hc = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
                model.connectResult()
            }
            val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
                it?.let(model::export)
            }
            var confirm by rememberSaveable { mutableIntStateOf(0) }
            val prefs = remember { getSharedPreferences("theme", MODE_PRIVATE) }
            var dynamic by remember { mutableStateOf(prefs.getBoolean("dynamic", false)) }
            val ready = !s.busy
            BridgeTheme(dynamic) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    Image(painterResource(R.drawable.bridge), null, Modifier.size(48.dp))
                    Column {
                        Text("健康桥", fontSize = 29.sp, fontWeight = FontWeight.Bold)
                        Text("Health Bridge   /   步数验证", style = MaterialTheme.typography.labelLarge)
                    }
                }
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(30.dp)) {
                    Column(Modifier.fillMaxWidth().animateContentSize().padding(21.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("三星健康   →   健康桥   →   Health Connect", style = MaterialTheme.typography.labelLarge)
                        Text(s.title, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        if (s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (s.code.isNotEmpty()) Text(s.code, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                        if (s.detail.isNotEmpty()) Text(s.detail, style = MaterialTheme.typography.bodyMedium)
                        Row(Modifier.fillMaxWidth()) {
                            Column(Modifier.weight(1f)) {
                                Text("三星今日步数")
                                Text(s.snapshot?.total.steps(), fontSize = 28.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f)) {
                                Text("健康桥今日回读")
                                Text(s.checked.steps(), fontSize = 28.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text("最近同步并核验   ${time(last)}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Panel("01    运行环境与权限") {
                    Field("三星健康", s.installed)
                    Field("应用版本", s.version)
                    Field("三星 SDK", s.sdk)
                    Field("步数读取", s.shRead.label())
                    Action("请求三星健康授权", ready) { model.samsungPermission(this@MainActivity) }
                    HorizontalDivider()
                    Field("Health Connect", s.hc)
                    Field("步数写入", s.hcWrite.label())
                    Field("回读验证", s.hcRead.label())
                    Action("请求 Health Connect 授权", ready) {
                        model.requestConnect { hc.launch(Connect.permissions) }
                    }
                    TextButton(model::detect, Modifier.fillMaxWidth(), enabled = ready) { Text("重新检测运行环境") }
                }
                Panel("02    今日单向同步") {
                    Text("只同步三星健康生成的步数。若已开启三星原生同步，请勿同时使用两个来源。",
                        style = MaterialTheme.typography.bodyMedium)
                    Action("读取三星健康数据", ready, model::read)
                    Button(model::sync, Modifier.fillMaxWidth().heightIn(min = 54.dp), enabled = ready) {
                        Text("执行单次同步", fontWeight = FontWeight.Bold)
                    }
                    Action("验证写入结果", ready, model::verify)
                    Field("本次写入步数", s.written.steps())
                    Text(s.syncResult, fontWeight = FontWeight.Medium)
                    Text("写入数包含更新区间的完整步数。跳过不变的区间，重复同步不会累加。破折号表示尚无已核验的结果。",
                        style = MaterialTheme.typography.bodySmall)
                    if (s.code.isNotEmpty()) Text("${s.code} · ${s.detail}", color = MaterialTheme.colorScheme.error)
                }
                Panel("03    诊断与隐私") {
                    events.take(4).forEach { event ->
                        Text("${time(event.at)}   ${event.action}   ${event.code}", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("导出仅含版本、权限状态、操作名和结果代码。请选择手机本地目录。",
                        style = MaterialTheme.typography.bodyMedium)
                    Action("导出脱敏诊断日志", ready) { export.launch("health-bridge.txt") }
                    if (Build.VERSION.SDK_INT >= 31) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("使用系统动态颜色", Modifier.weight(1f))
                        Switch(dynamic, { dynamic = it; prefs.edit { putBoolean("dynamic", it) } })
                    }
                    TextButton({ confirm = 1 }, enabled = ready, modifier = Modifier.fillMaxWidth()) {
                        Text("清除健康桥写入的数据", color = MaterialTheme.colorScheme.error)
                    }
                    Text("Health Bridge   v${BuildConfig.VERSION_NAME}   ·   Samsung SDK 1.1.0",
                        style = MaterialTheme.typography.labelSmall)
                }
                if (confirm > 0) AlertDialog(onDismissRequest = { confirm = 0 },
                    title = { Text(if (confirm == 1) "清理健康桥数据？" else "确认永久清除？") },
                    text = { Text("将删除 Health Connect 中健康桥写入的全部步数和本地映射。三星健康和其他应用的记录不受影响。操作无法撤销。") },
                    confirmButton = { TextButton({
                        if (confirm == 1) confirm = 2 else { confirm = 0; model.clear() }
                    }) { Text(if (confirm == 1) "继续" else "永久清除") } },
                    dismissButton = { TextButton({ confirm = 0 }) { Text("取消") } })
            }
        }
    }
}

class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BridgeTheme {
                Panel("健康桥 · 数据与隐私") {
                    Text("健康桥在你手动操作时读取三星健康今天的步数，按小时写入 Health Connect。步数读取权限仅用于检查健康桥自己的记录、去重和回读。")
                    Text("已核验的时间、步数、版本和同步映射保存在本机私有数据库。应用不联网，不上传个人数据。诊断日志仅在手动导出时写入你选择的位置。")
                    Text("可在系统设置中撤销授权。卸载前可通过健康桥的清理功能删除已写入的步数，也可在 Health Connect 内管理。")
                    Button({ finish() }) { Text("返回") }
                }
            }
        }
    }
}
