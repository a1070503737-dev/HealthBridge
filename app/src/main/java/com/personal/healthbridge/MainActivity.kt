package com.personal.healthbridge

import android.content.Intent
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val fullTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss", Locale.CHINA).withZone(SHANGHAI)
private val shortTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.CHINA).withZone(SHANGHAI)
internal fun time(ms: Long?) = ms?.let { fullTimeFormatter.format(Instant.ofEpochMilli(it)) } ?: "暂无"
internal fun shortTime(ms: Long?) = ms?.let { shortTimeFormatter.format(Instant.ofEpochMilli(it)) } ?: "暂无"

@Composable
internal fun BridgeTheme(
    dynamic: Boolean = false,
    tab: Int = 0,
    select: ((Int) -> Unit)? = null,
    overlay: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit
) {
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
            val backdrop = if (select != null) rememberGlassBackdrop() else null
            val listState = if (select != null) {
                List(4) { rememberLazyListState() }[tab]
            } else {
                rememberLazyListState()
            }
            val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            Box(Modifier.fillMaxSize().bridgeBackground()) {
                Box(Modifier.fillMaxSize().recordPage(backdrop), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.widthIn(max = 600.dp).fillMaxSize().displayCutoutPadding().imePadding(),
                        contentPadding = PaddingValues(
                            start = 18.dp,
                            end = 18.dp,
                            top = statusTop + 20.dp,
                            bottom = navBottom + if (select == null) 24.dp else 110.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        content = content
                    )
                }
                if (select != null) GlassDock(
                    tab = tab,
                    select = select,
                    backdrop = backdrop,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                        .padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
                    scrollSignal = { listState.firstVisibleItemIndex * 100_000 + listState.firstVisibleItemScrollOffset }
                )
            }
        }
        overlay()
    }
}

@Composable
internal fun Panel(name: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = Color.Transparent, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().glassPanel()) {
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
    private val updater: UpdateModel by viewModels()
    private val model: BridgeModel by viewModels()
    override fun onResume() {
        super.onResume()
        model.checkDate()
        updater.onForeground()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val s by model.state.collectAsStateWithLifecycle()
            val rows by model.statuses.collectAsStateWithLifecycle()
            val events by model.events.collectAsStateWithLifecycle()
            val targets by model.targets.collectAsStateWithLifecycle()
            val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
            val hc = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
                model.detect()
            }
            val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
                it?.let(model::export)
            }
            var confirm by rememberSaveable { mutableIntStateOf(0) }
            var tab by rememberSaveable { mutableIntStateOf(0) }
            var today by remember { mutableStateOf(LocalDate.now(SHANGHAI)) }
            var dayEpoch by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
            var statsMode by rememberSaveable { mutableStateOf(PeriodMode.DAY) }
            var syncSection by rememberSaveable { mutableStateOf(SyncSection.CONFIG) }
            var editingGoals by rememberSaveable { mutableStateOf(false) }
            val prefs = remember { getSharedPreferences("theme", MODE_PRIVATE) }
            var dynamic by remember { mutableStateOf(prefs.getBoolean("dynamic", false)) }
            val openCoach = { startActivity(Intent(this, AdvisorActivity::class.java)) }
            val ready = !s.busy
            val active = ready && s.selected.isNotEmpty()

            LaunchedEffect(lifecycle) {
                while (lifecycle == Lifecycle.State.RESUMED) {
                    val now = LocalDate.now(SHANGHAI)
                    if (today != now) {
                        if (dayEpoch == today.toEpochDay()) dayEpoch = now.toEpochDay()
                        today = now
                        model.checkDate()
                    }
                    delay(30_000)
                }
            }

            BridgeTheme(
                dynamic = dynamic,
                tab = tab,
                select = { tab = it },
                overlay = {
                    if (confirm > 0) AlertDialog(onDismissRequest = { confirm = 0 },
                        title = { Text(if (confirm == 1) "清理所选指标？" else "确认永久清除？") },
                        text = { Text("全部日期的${s.selected.joinToString("、") { it.label }}。同时清除 AI 简报并关闭定时分析。仅清除 HealthLink 写入的记录及相应映射，其他应用不受影响。") },
                        confirmButton = { TextButton({
                            if (confirm == 1) confirm = 2 else { confirm = 0; model.clear() }
                        }) { Text(if (confirm == 1) "继续" else "永久清除") } },
                        dismissButton = { TextButton({ confirm = 0 }) { Text("取消") } })
                    if (editingGoals) GoalSettingsSheet(
                        targets = targets,
                        onSave = model::updateTargets,
                        onDismiss = { editingGoals = false }
                    )
                }
            ) {
                item(key = "header") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Image(painterResource(R.drawable.bridge), null, Modifier.size(42.dp))
                        Column(Modifier.weight(1f)) {
                            Text(listOf("健康看板", "统计看板", "同步与记录", "设置")[tab], fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            Text(listOf("今日概览   ·   上海时间", "活动目标   ·   日 / 周 / 月评分",
                                "三星健康   →   Health Connect", "更新、外观、AI 与隐私")[tab],
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (tab == 0) {
                            FilledTonalIconButton(onClick = { model.sync(false) }, enabled = active) {
                                Icon(painterResource(R.drawable.ic_sync), "立即同步", Modifier.size(20.dp))
                            }
                            FilledTonalButton(onClick = openCoach, enabled = ready,
                                contentPadding = PaddingValues(horizontal = 13.dp, vertical = 10.dp)) {
                                Icon(painterResource(R.drawable.ic_sparkle), null, Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("AI 分析")
                            }
                        }
                        if (tab == 1) {
                            FilledTonalButton(onClick = { editingGoals = true }, enabled = ready,
                                contentPadding = PaddingValues(horizontal = 13.dp, vertical = 10.dp)) {
                                Icon(painterResource(R.drawable.adjust), null, Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("目标")
                            }
                        }
                    }
                }
                if (s.busy || s.detail.isNotEmpty() || tab == 2 ||
                    (tab == 3 && (s.title.contains("清理") || s.title.contains("日志")))) {
                    item(key = "banner") {
                        Surface(Modifier.glassPanel(), color = Color.Transparent, shape = RoundedCornerShape(24.dp)) {
                            Column(Modifier.fillMaxWidth().animateContentSize().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(s.title, fontWeight = FontWeight.SemiBold)
                                if (s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                if (s.detail.isNotEmpty()) SelectionContainer { Text(s.detail, style = MaterialTheme.typography.bodyMedium) }
                            }
                        }
                    }
                }
                if (tab == 0) {
                    item(key = "upgrade") {
                        val update by updater.state.collectAsStateWithLifecycle()
                        (update.verified ?: update.release?.version)?.let { version ->
                            Action("HealthLink v$version 可更新  ·  前往设置", true) { tab = 3 }
                        }
                    }
                    item(key = "brief") {
                        val latest by model.briefing.collectAsStateWithLifecycle()
                        BriefCard(latest, openCoach, model::clearBrief, ready)
                    }
                    item(key = "dashboard") {
                        Dashboard(
                            model = model,
                            state = s,
                            rows = rows,
                            today = today,
                            dayEpoch = dayEpoch,
                            onDayChange = { dayEpoch = it },
                            onOpenStats = {
                                statsMode = PeriodMode.DAY
                                tab = 1
                            },
                            onOpenSync = { tab = 2 }
                        )
                    }
                }
                if (tab == 1) {
                    item(key = "stats") {
                        StatsScreen(
                            model = model,
                            state = s,
                            rows = rows,
                            today = today,
                            dayEpoch = dayEpoch,
                            onDayChange = { dayEpoch = it },
                            mode = statsMode,
                            onModeChange = { statsMode = it },
                            onEditGoals = { editingGoals = true },
                            onOpenDashboardDay = { chosen ->
                                dayEpoch = chosen.toEpochDay()
                                tab = 0
                            },
                            onOpenSync = {
                                syncSection = SyncSection.CONFIG
                                tab = 2
                            }
                        )
                    }
                }
                if (tab == 2) {
                    item(key = "sync_hub") {
                        SyncHub(
                            state = s,
                            rows = rows,
                            events = events,
                            section = syncSection,
                            onSectionChange = { syncSection = it },
                            onRequestSamsung = { lifecycleScope.launch { model.samsungPermission(this@MainActivity) } },
                            onRequestConnect = { model.requestConnect { hc.launch(it) } },
                            onDetect = model::detect,
                            onSchedule = model::schedule,
                            onSync = model::sync,
                            onEnableMetric = model::enable,
                            onReadSteps = model::read,
                            onVerifySteps = model::verify,
                            onProbeHeart = model::heart,
                            onExportLog = { export.launch("HealthLink.txt") }
                        )
                    }
                }
                if (tab == 3) {
                    item(key = "updates") { UpdatePanel(updater) }
                    item(key = "appearance") {
                        Panel("偏好与外观") {
                            Field("深色模式", "跟随系统")
                            if (Build.VERSION.SDK_INT >= 31) Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("使用系统动态颜色", Modifier.weight(1f))
                                Switch(dynamic, { dynamic = it; prefs.edit { putBoolean("dynamic", it) } })
                            }
                            HorizontalDivider()
                            Field("活动目标达标线", "${targets.passScore} 分 · 已启 ${targets.enabledKinds().size}/4 项")
                            Action("调整活动目标与达标线", ready) { editingGoals = true }
                        }
                    }
                    item(key = "coach") {
                        Panel("AI 运动与饮食建议") {
                            Text("手动分析逐次确认。定时分析需单独开启，启用后会自动发送已授权的指标摘要。", style = MaterialTheme.typography.bodyMedium)
                            Action("配置接口与分析", ready, openCoach)
                        }
                    }
                    item(key = "privacy_data") {
                        Panel("隐私与数据管理") {
                            Field("应用内截图", "已允许")
                            Text("截图和录屏可能包含健康数据，分享前请遮盖个人信息。", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            HorizontalDivider()
                            Text("诊断日志", fontWeight = FontWeight.Medium)
                            Text("导出只包含版本、状态与脱敏错误代码，原始心率错误留在本机。", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Action("导出脱敏诊断日志", ready) { export.launch("HealthLink.txt") }
                            HorizontalDivider()
                            Text("数据清理", fontWeight = FontWeight.Medium)
                            Text("清理会暂停自动同步、关闭定时分析并清除 AI 简报，删除已选指标下 HealthLink 写入的全部日期记录，其他应用的数据保留。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedButton({ confirm = 1 }, enabled = active, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text("清除 HealthLink 写入的数据", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    item(key = "about") {
                        Panel("关于 HealthLink") {
                            Field("应用版本", "v${BuildConfig.VERSION_NAME}")
                            Field("Samsung Health Data SDK", "1.1.0")
                            Field("时区", "Asia/Shanghai")
                            Text("三星健康   →   HealthLink   →   Health Connect", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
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
                item {
                    Panel("HealthLink · 数据与隐私") {
                        Text("应用读取所选的心率、睡眠、步数、距离、消耗、基础代谢、血氧、运动、体重、体脂、血压和血糖，以原始时间写入 Health Connect。")
                        Text("读取目标用于本地看板、去重、核对和补写。体重与体脂会比对其他来源。开启定时任务后需要后台读取。历史读取用于恢复过去 30 天的记录。")
                        Text("同步与看板在本机运行。手动 AI 分析须预览并确认。定时分析默认关闭，单独授权后会自动向选定模型发送所选指标的每日摘要，不包含手填补充。服务方可能留存或计费。最新回复加密保存在本机，可在看板清除。测试连接仅发送固定测试语句。API 密钥由 Android Keystore 加密保护，配置可在 AI 分析页删除。")
                        Text("应用更新访问 GitHub 的正式发行信息及安装包，不发送健康数据或 API 密钥。自动检查默认关闭，下载和安装均需手动确认。")
                        Text("步数映射、同步状态与诊断仅保存在本机。可在设置中删除 HealthLink 写入的数据，或在系统与三星健康撤销权限。")
                        Button({ finish() }) { Text("返回") }
                    }
                }
            }
        }
    }
}
