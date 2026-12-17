package com.personal.healthbridge

import android.os.Build
import android.os.Bundle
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

internal fun time(ms: Long?) = ms?.let {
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
            secondaryContainer = Color(0xff17534c), onSecondaryContainer = Color(0xffb6f6e7),
            surfaceContainerLowest = Color(0xff182322), surfaceContainerLow = Color(0xff1e302e),
            primaryContainer = Color(0xff164d48), onPrimaryContainer = Color(0xffccf7ef),
            surface = Color(0xff1c2525), background = Color(0xff101616), onSurface = Color(0xffedf5f3))
        else -> lightColorScheme(primary = Color(0xff106b65), onPrimary = Color.White,
            secondaryContainer = Color(0xffceeee6), onSecondaryContainer = Color(0xff10483e),
            surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xffe5f2f2),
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
                if (select != null) NavigationBar(containerColor = colors.surface, windowInsets = WindowInsets(0, 0, 0, 0)) {
                    val icons = listOf(R.drawable.home, R.drawable.adjust, R.drawable.history, R.drawable.settings)
                    listOf("看板", "同步管理", "同步记录", "设置").forEachIndexed { index, label ->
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
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.animateContentSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Text(name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
internal fun Field(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.Medium, modifier = Modifier.widthIn(max = 185.dp))
    }
}

@Composable
internal fun Action(label: String, enabled: Boolean, onClick: () -> Unit) {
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Image(painterResource(R.drawable.bridge), null, Modifier.size(46.dp))
                    Column(Modifier.weight(1f)) {
                        Text(listOf("健康看板", "同步管理", "同步记录", "设置")[tab], fontSize = 27.sp, fontWeight = FontWeight.Bold)
                        Text(listOf("健康桥   ·   本机数据   /   上海时间", "三星健康   →   Health Connect",
                            "最近结果与本机诊断", "外观、隐私与数据管理")[tab], style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (s.busy || s.detail.isNotEmpty() || tab == 1 || tab == 2 ||
                    (tab == 3 && (s.title.contains("清理") || s.title.contains("日志")))) {
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.fillMaxWidth().animateContentSize().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(s.title, fontWeight = FontWeight.SemiBold)
                            if (s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                            if (s.detail.isNotEmpty()) SelectionContainer { Text(s.detail, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
                if (tab == 0) Dashboard(model, s, rows) { tab = 1 }
                if (tab == 1) {
                    Panel("权限与数据源") {
                        Text("先在下方选择指标，再授权两端。首次同步请保持前台，避免同时开启三星原生步数同步。",
                            style = MaterialTheme.typography.bodyMedium)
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
                if (tab == 2) {
                    Panel("今日步数核验") {
                        Field("三星健康", s.source.steps())
                        Field("健康桥回读", s.checked.steps())
                        Action("读取今日三星步数", ready, model::read)
                        Action("验证今日步数", ready, model::verify)
                    }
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
                        Text("开关控制同步和看板显示。关闭不会删除已写入的记录。")
                        Metric.entries.forEach { type ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                MetricIcon(type)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(type.label, fontWeight = FontWeight.SemiBold)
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
                                val ok = row.result == "OK" || row.result == "EMPTY"
                                Text((if (ok) checkFor(row.result).text else row.result) + " · " + row.detail,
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
                    Panel("外观") {
                        Field("深色模式", "跟随系统")
                        if (Build.VERSION.SDK_INT >= 31) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("使用系统动态颜色", Modifier.weight(1f))
                            Switch(dynamic, { dynamic = it; prefs.edit { putBoolean("dynamic", it) } })
                        }
                    }
                    Panel("本地数据与隐私") {
                        Field("应用内截图", "已允许")
                        Text("截图和录屏可能包含健康数据。分享前请遮盖个人信息。", style = MaterialTheme.typography.bodyMedium)
                        HorizontalDivider()
                        Text("诊断日志", fontWeight = FontWeight.Medium)
                        Text("导出只包含版本、状态与错误代码，原始心率错误留在本机。请选择本地目录。", style = MaterialTheme.typography.bodyMedium)
                        Action("导出脱敏诊断日志", ready) { export.launch("health-bridge.txt") }
                    }
                    Panel("数据清理") {
                        Text("清理会暂停自动同步，删除已选指标下健康桥写入的全部日期记录。其他应用的数据保留。",
                            style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton({ confirm = 1 }, enabled = active, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("清除健康桥写入的数据", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Panel("关于健康桥") {
                        Field("应用版本", "v${BuildConfig.VERSION_NAME}")
                        Field("Samsung Health Data SDK", "1.1.0")
                        Field("时区", "Asia/Shanghai")
                        Text("三星健康   →   健康桥   →   Health Connect", style = MaterialTheme.typography.bodySmall)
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
                    Text("读取目标用于本地看板、去重、核对和补写。体重与体脂会比对其他来源。开启定时任务后需要后台读取。历史读取用于恢复过去 30 天的记录。")
                    Text("不联网。步数映射、同步状态与诊断仅保存在本机。可在设置中删除健康桥写入的数据，或在系统与三星健康撤销权限。")
                    Button({ finish() }) { Text("返回") }
                }
            }
        }
    }
}
