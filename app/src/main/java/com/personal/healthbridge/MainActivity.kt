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
import androidx.compose.foundation.text.selection.SelectionContainer
import java.time.format.DateTimeFormatter

private fun time(ms: Long?) = ms?.let {
    Instant.ofEpochMilli(it).atZone(SHANGHAI).format(DateTimeFormatter.ofPattern("MM-dd HH:mm:ss"))
} ?: "暂无"
private fun period(mins: Int) = if (mins < 60) "$mins 分钟" else "${mins / 60} 小时"
private fun Long?.steps() = this?.let { "%,d".format(it) } ?: "—"

@Composable
private fun BridgeTheme(dynamic: Boolean = false, tab: Int = 0, select: ((Int) -> Unit)? = null, content: @Composable () -> Unit) {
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
            Column(Modifier.safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                val scroll = List(4) { rememberScrollState() }
                Column(Modifier.weight(1f).widthIn(max = 600.dp).fillMaxWidth().verticalScroll(scroll[tab])
                    .padding(horizontal = 18.dp, vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    content()
                }
                if (select != null) NavigationBar(windowInsets = WindowInsets(0, 0, 0, 0)) {
                    val icons = listOf(R.drawable.home, R.drawable.adjust, R.drawable.history, R.drawable.settings)
                    listOf("首页", "同步管理", "同步记录", "设置").forEachIndexed { index, label ->
                        NavigationBarItem(selected = tab == index, onClick = { select(index) },
                            icon = { Icon(painterResource(icons[index]), null, Modifier.size(23.dp)) }, label = { Text(label) })
                    }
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
            val rows by model.statuses.collectAsStateWithLifecycle()
            val events by model.events.collectAsStateWithLifecycle()
            val hc = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
                model.detect()
            }
            val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
                it?.let(model::export)
            }
            var confirm by rememberSaveable { mutableIntStateOf(0) }
            var tab by rememberSaveable { mutableIntStateOf(0) }
            val prefs = remember { getSharedPreferences("theme", MODE_PRIVATE) }
            var dynamic by remember { mutableStateOf(prefs.getBoolean("dynamic", false)) }
            val ready = !s.busy
            val active = ready && s.selected.isNotEmpty()
            val probe = rows.find { it.metric == "HEART_PROBE" }
            BridgeTheme(dynamic, tab, { tab = it }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    Image(painterResource(R.drawable.bridge), null, Modifier.size(48.dp))
                    Column {
                        Text(listOf("健康桥", "同步管理", "同步记录", "设置")[tab], fontSize = 29.sp, fontWeight = FontWeight.Bold)
                        Text("Health Bridge    /    Asia · Shanghai", style = MaterialTheme.typography.labelLarge)
                    }
                }
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(28.dp)) {
                    Column(Modifier.fillMaxWidth().animateContentSize().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(11.dp)) {
                        if (tab == 0) Text("三星健康   →   健康桥   →   Health Connect", style = MaterialTheme.typography.labelLarge)
                        Text(s.title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        if (s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (s.detail.isNotEmpty()) SelectionContainer { Text(s.detail, style = MaterialTheme.typography.bodyMedium) }
                        if (tab == 0) {
                            Field("今日步数 · 三星", s.source.steps())
                            Field("今日步数 · 健康桥回读", s.checked.steps())
                            val latest = rows.maxOfOrNull { it.cursor }?.takeIf { it > 0 }
                            Text("最近核对   ${time(latest)}", style = MaterialTheme.typography.bodySmall)
                            Button({ model.sync(false) }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = active) {
                                Text("立即同步  ·  ${s.selected.size} 项")
                            }
                        }
                    }
                }
                if (tab == 0 || tab == 1) {
                    Panel("权限与数据源") {
                        Field("三星健康", s.version)
                        Field("三星 SDK", s.sdk)
                        Field("Health Connect", s.hc)
                        Field("后台读取", if (s.background) "已授权" else "未授权或不可用")
                        Action("请求三星健康授权", active) { model.samsungPermission(this@MainActivity) }
                        Action("请求 Health Connect 授权", active) {
                            model.requestConnect { hc.launch(it) }
                        }
                        TextButton(model::detect, enabled = ready) { Text("重新检测运行环境") }
                    }
                }
                if (tab == 0) {
                    Panel("首次同步前") {
                        Text("在「同步管理」选择指标，再授权两端。首次回溯 30 天，后续自动补查最近两天。首次同步请保持应用在前台。")
                        Text("请避免同时开启三星原生步数同步。体重和体脂会检查 Fitdays 等其他来源。")
                        Action("读取今日三星步数", ready, model::read)
                        Action("验证今日步数", ready, model::verify)
                        Action("查看各项同步结果", true) { tab = 2 }
                    }
                }
                if (tab == 0 || tab == 2) {
                    Panel("心率诊断") {
                        Text("单独读取最近 24 小时，检查三星原始返回，无需健康连接权限。")
                        Action("仅读三星心率", ready, model::heart)
                        if (probe != null) {
                            Text(time(probe.attempted), style = MaterialTheme.typography.labelSmall)
                            SelectionContainer { Text(probe.diagnostic, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                if (tab == 1) {
                    Panel("定时同步") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("自动同步", Modifier.weight(1f))
                            Switch(s.auto, { model.schedule(it, s.minutes) }, enabled = ready)
                        }
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            Action("同步周期   ${period(s.minutes)}   ▾", ready) { menu = true }
                            DropdownMenu(menu, { menu = false }) {
                                Options.intervals.forEach { mins ->
                                    DropdownMenuItem(text = { Text(period(mins)) }, onClick = {
                                        model.schedule(s.auto, mins)
                                        menu = false
                                    })
                                }
                            }
                        }
                        if (s.auto && !s.background) Text("请重新请求 Health Connect 授权，允许后台读取。系统不支持时请手动同步。", color = MaterialTheme.colorScheme.error)
                        Text("系统可能延迟执行。若受 One UI 限制，请在应用信息的电池设置中允许后台活动。")
                        Action("重新核对并补写最近 30 天", active) { model.sync(true) }
                    }
                    Panel("选择同步指标") {
                        Text("开关仅控制同步。关闭不会删除已写入的记录。")
                        Metric.entries.forEach { type ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(type.label)
                                    Text("三星 ${if (type in s.shRead) "已授权" else "待授权"}  ·  健康连接 ${if (type in s.hcAccess) "已授权" else "待授权"}",
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                Switch(type in s.selected, { model.enable(type, it) }, enabled = ready)
                            }
                        }
                    }
                }
                if (tab == 2) {
                    Metric.entries.forEach { type ->
                        val row = rows.find { it.metric == type.name }
                        Panel(type.label + if (type in s.selected) "" else "  ·  暂停") {
                            if (row == null) Text("尚未同步")
                            else {
                                Field("最近执行", time(row.attempted))
                                Field("最近核对", time(row.cursor.takeIf { it > 0 }))
                                Field("本次写入 / 跳过", "${row.written} / ${row.skipped} 条")
                                val ok = row.result == "OK"
                                Text((if (ok) "已核对" else row.result) + " · " + row.detail,
                                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                                if (row.diagnostic.isNotEmpty()) SelectionContainer {
                                    Text(row.diagnostic, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    Panel("最近操作") {
                        events.forEach { event ->
                            Text("${time(event.at)}  ${event.action}  ${event.code}", style = MaterialTheme.typography.bodySmall)
                            if (event.diagnostic.isNotEmpty()) SelectionContainer {
                                Text(event.diagnostic, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                if (tab == 3) {
                    Panel("本地数据与隐私") {
                        Text("原始心率错误只保留在本机诊断页。导出仅包含版本、状态和错误代码，请选择本地目录。")
                        Action("导出脱敏诊断日志", ready) { export.launch("health-bridge.txt") }
                        Text("清理范围为同步管理中选中的指标，包含全部日期。清理会暂停自动同步。")
                        TextButton({ confirm = 1 }, enabled = active, modifier = Modifier.fillMaxWidth()) {
                            Text("清除健康桥写入的数据", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Panel("关于健康桥") {
                        if (Build.VERSION.SDK_INT >= 31) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("使用系统动态颜色", Modifier.weight(1f))
                            Switch(dynamic, { dynamic = it; prefs.edit { putBoolean("dynamic", it) } })
                        }
                        Text("v${BuildConfig.VERSION_NAME}   ·   Samsung Health Data SDK 1.1.0")
                        Text("本地单向同步，跟随系统深色模式。")
                    }
                }
                if (confirm > 0) AlertDialog(onDismissRequest = { confirm = 0 },
                    title = { Text(if (confirm == 1) "清理所选指标？" else "确认永久清除？") },
                    text = { Text("全部日期的${s.selected.joinToString("、") { it.label }}。仅清除健康桥写入的记录及相应映射，其他应用不受影响。") },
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
                    Text("应用读取所选的心率、睡眠、步数、距离、消耗、基础代谢、血氧、运动、体重、体脂、血压和血糖，以原始时间写入 Health Connect。")
                    Text("读取目标用于去重、核对和补写。体重与体脂会比对其他来源。开启定时任务后需要后台读取。历史读取用于恢复过去 30 天的记录。")
                    Text("不联网。步数映射、同步状态与诊断仅保存在本机。可在设置中删除健康桥写入的数据，或在系统与三星健康撤销权限。")
                    Button({ finish() }) { Text("返回") }
                }
            }
        }
    }
}
