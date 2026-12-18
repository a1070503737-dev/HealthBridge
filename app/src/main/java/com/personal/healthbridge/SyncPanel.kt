package com.personal.healthbridge

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

internal enum class SyncSection(val label: String) {
    CONFIG("同步配置"),
    LOGS("记录与诊断")
}

private fun syncPeriodText(mins: Int) = if (mins < 60) "$mins 分钟" else "${mins / 60} 小时"
private fun Long?.syncStepsText() = this?.let { "%,d".format(java.util.Locale.CHINA, it) } ?: "—"

@Composable
private fun SyncSectionSwitcher(section: SyncSection, onSelect: (SyncSection) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .glassPanel()
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        SyncSection.entries.forEach { item ->
            val selected = section == item
            Surface(
                onClick = { onSelect(item) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(18.dp),
                color = if (selected) colors.primary else Color.Transparent,
                contentColor = if (selected) {
                    if (dark) Color(0xff003833) else Color.White
                } else colors.onSurfaceVariant
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painterResource(if (item == SyncSection.CONFIG) R.drawable.adjust else R.drawable.history),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = item.label,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
internal fun SyncHub(
    state: State,
    rows: List<SyncStatus>,
    events: List<Event>,
    section: SyncSection,
    onSectionChange: (SyncSection) -> Unit,
    onRequestSamsung: () -> Unit,
    onRequestConnect: () -> Unit,
    onDetect: () -> Unit,
    onSchedule: (Boolean, Int) -> Unit,
    onSync: (Boolean) -> Unit,
    onEnableMetric: (Metric, Boolean) -> Unit,
    onReadSteps: () -> Unit,
    onVerifySteps: () -> Unit,
    onProbeHeart: () -> Unit,
    onExportLog: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val fonts = MaterialTheme.typography
    val ready = !state.busy
    val active = ready && state.selected.isNotEmpty()
    val statusByMetric = remember(rows) { rows.associateBy { it.metric } }
    val probe = remember(rows) { rows.find { it.metric == "HEART_PROBE" } }
    val checks = remember(state.selected, statusByMetric) {
        state.selected.associateWith { checkFor(statusByMetric[it.name]?.result) }
    }
    val lastSync = remember(state.selected, statusByMetric) {
        state.selected.mapNotNull { statusByMetric[it.name]?.attempted }.maxOrNull()
    }
    var filter by rememberSaveable(state.selected) { mutableStateOf<Check?>(null) }
    LaunchedEffect(checks) {
        if (filter == Check.PENDING && Check.PENDING !in checks.values) filter = null
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SyncOverviewCard(
            checks = checks.values.toList(),
            filter = filter,
            last = lastSync,
            enabled = active,
            choose = { picked ->
                filter = picked
                if (picked != null && section != SyncSection.LOGS) {
                    onSectionChange(SyncSection.LOGS)
                }
            },
            sync = { onSync(false) }
        )

        SyncSectionSwitcher(section, onSectionChange)

        if (section == SyncSection.CONFIG) {
            val missingSamsung = state.selected.count { it !in state.shRead }
            val missingConnect = state.selected.count { it !in state.hcAccess }
            if (missingSamsung + missingConnect > 0 || (state.auto && !state.background)) {
                Panel("完成授权") {
                    Text("请在两个来源中选择相同指标，避免同时开启其他步数同步工具。",
                        style = fonts.bodySmall, color = colors.onSurfaceVariant)
                    if (missingSamsung > 0) Action("连接三星健康 · $missingSamsung 项待授权", active, onRequestSamsung)
                    if (missingConnect > 0 || (state.auto && !state.background))
                        Action(if (missingConnect == 0) "允许后台读取" else "连接 Health Connect · $missingConnect 项待授权",
                            active, onRequestConnect)
                }
            }
            Column(Modifier.fillMaxWidth().glassPanel().animateContentSize().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("自动同步", fontWeight = FontWeight.SemiBold)
                        Text(if (state.auto) "约每 ${syncPeriodText(state.minutes)}，系统节电可能延后" else "开启后约每 ${syncPeriodText(state.minutes)} 同步一次",
                            style = fonts.bodySmall, color = colors.onSurfaceVariant)
                    }
                    Switch(state.auto, { onSchedule(it, state.minutes) }, enabled = ready && (state.auto || active))
                }
                if (state.auto) {
                    if (!state.background) Text("还需后台读取权限，未授权时请手动同步。", color = colors.error, style = fonts.bodySmall)
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        TextButton({ menu = true }, enabled = ready) { Text("调整间隔  ·  ${syncPeriodText(state.minutes)}  ▾") }
                        DropdownMenu(menu, { menu = false }) {
                            Options.intervals.forEach { mins ->
                                DropdownMenuItem(text = { Text(syncPeriodText(mins)) }, onClick = {
                                    onSchedule(true, mins)
                                    menu = false
                                })
                            }
                        }
                    }
                }
            }
            WatchCard(state, ready, onDetect)
            Fold(R.drawable.adjust, "同步指标", "已选择 ${state.selected.size} 项 · ${state.readyMetrics().size} 项已就绪") {
                Text(
                    "开关控制同步与看板显示。关闭不会删除已写入的记录。",
                    style = fonts.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Metric.entries.forEach { type ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MetricIcon(type)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(type.label, fontWeight = FontWeight.SemiBold)
                            Text(
                                "三星 ${if (type in state.shRead) "已授权" else "待授权"}  ·  健康连接 ${if (type in state.hcAccess) "已授权" else "待授权"}",
                                style = fonts.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Switch(type in state.selected, { onEnableMetric(type, it) }, enabled = ready)
                    }
                }
            }
            Fold(R.drawable.history, "历史补写与权限", "补写最近 30 天 · 检查连接") {
                Action("核对并补写最近 30 天", active) { onSync(true) }
                Field("三星健康", state.version)
                Field("三星 SDK", state.sdk)
                Field("Health Connect", state.hc)
                Field("后台读取", if (state.background) "已授权" else "未授权或不可用")
                Action("三星健康授权", active, onRequestSamsung)
                Action("Health Connect 授权", active, onRequestConnect)
                TextButton(onDetect, enabled = ready) { Text("重新检测运行环境") }
            }
        } else {
            val filteredMetrics = remember(filter, state.selected, statusByMetric) {
                if (filter == null) Metric.entries
                else state.selected.filter { checkFor(statusByMetric[it.name]?.result) == filter }
            }
            var expandedMetric by remember { mutableStateOf<String?>(null) }

            Panel(if (filter == null) "指标同步状态" else "指标同步状态 · ${filter?.text}") {
                if (filter != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "已按上方筛选显示 ${filteredMetrics.size} 项",
                            style = fonts.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton({ filter = null }) { Text("显示全部") }
                    }
                }
                if (filteredMetrics.isEmpty()) {
                    Text("没有符合该状态的指标。", style = fonts.bodyMedium, color = colors.onSurfaceVariant)
                } else {
                    filteredMetrics.forEachIndexed { index, type ->
                        val row = statusByMetric[type.name]
                        val check = checkFor(row?.result)
                        val paused = type !in state.selected
                        val isOpen = expandedMetric == type.name || (check == Check.FAILED && expandedMetric == null)
                        if (index > 0) HorizontalDivider(color = colors.onSurface.copy(alpha = .07f))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    expandedMetric = if (expandedMetric == type.name) "" else type.name
                                }
                                .animateContentSize()
                                .padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                MetricIcon(type)
                                Column(Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(type.label, fontWeight = FontWeight.SemiBold)
                                        if (paused) {
                                            Text(
                                                "已暂停",
                                                style = fonts.labelSmall,
                                                color = colors.onSurfaceVariant,
                                                modifier = Modifier
                                                    .background(colors.onSurface.copy(alpha = .07f), RoundedCornerShape(6.dp))
                                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    val sub = if (row == null) "尚未同步"
                                    else "${shortTime(row.attempted)}  ·  写 ${row.written} / 跳 ${row.skipped}"
                                    Text(
                                        sub,
                                        style = fonts.bodySmall,
                                        color = colors.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                CheckLabel(check)
                            }
                            if (isOpen && row != null) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(colors.surface.copy(alpha = .45f), RoundedCornerShape(12.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Field("最近执行", time(row.attempted))
                                    Field("最近核对", time(row.cursor.takeIf { it > 0 }))
                                    val ok = row.result == "OK" || row.result == "EMPTY"
                                    Text(
                                        (if (ok) checkFor(row.result).text else row.result) + " · " + row.detail,
                                        style = fonts.bodySmall,
                                        color = if (ok) colors.primary else colors.error
                                    )
                                    if (row.diagnostic.isNotEmpty()) {
                                        SelectionContainer {
                                            Text(row.diagnostic, style = fonts.bodySmall, color = colors.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            var showAllEvents by rememberSaveable { mutableStateOf(false) }
            Panel("最近操作") {
                if (events.isEmpty()) {
                    Text("暂无操作记录", style = fonts.bodyMedium, color = colors.onSurfaceVariant)
                } else {
                    val shown = if (showAllEvents) events else events.take(5)
                    shown.forEachIndexed { index, event ->
                        if (index > 0) HorizontalDivider(color = colors.onSurface.copy(alpha = .07f))
                        Column(
                            modifier = Modifier.padding(vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                "${time(event.at)}  ${event.action}  ${event.code}",
                                style = fonts.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                            if (event.diagnostic.isNotEmpty()) {
                                SelectionContainer {
                                    Text(event.diagnostic, style = fonts.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    if (events.size > 5) {
                        TextButton(
                            onClick = { showAllEvents = !showAllEvents },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(if (showAllEvents) "收起记录" else "展开全部 ${events.size} 条记录")
                        }
                    }
                }
            }

            var diagExpanded by rememberSaveable { mutableStateOf(false) }
            Surface(
                color = Color.Transparent,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().glassPanel()
            ) {
                Column(
                    modifier = Modifier.animateContentSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { diagExpanded = !diagExpanded }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("诊断与核验工具", fontWeight = FontWeight.SemiBold, style = fonts.titleMedium)
                            Text(
                                "步数核验、心率原始读取与脱敏日志导出",
                                style = fonts.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Text(
                            if (diagExpanded) "收起" else "展开",
                            style = fonts.labelLarge,
                            color = colors.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (diagExpanded) {
                        HorizontalDivider(color = colors.onSurface.copy(alpha = .08f))
                        Text("今日步数核验", fontWeight = FontWeight.SemiBold, style = fonts.titleSmall)
                        Field("三星健康", state.source.syncStepsText())
                        Field("HealthLink 回读", state.checked.syncStepsText())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onReadSteps,
                                enabled = ready,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                            ) { Text("读三星步数") }
                            OutlinedButton(
                                onClick = onVerifySteps,
                                enabled = ready,
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                            ) { Text("验证今日步数") }
                        }

                        HorizontalDivider(color = colors.onSurface.copy(alpha = .08f))
                        Text("心率诊断", fontWeight = FontWeight.SemiBold, style = fonts.titleSmall)
                        Text(
                            "单独读取最近 24 小时，检查三星原始返回，无需健康连接权限。",
                            style = fonts.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        Action("仅读三星心率", ready, onProbeHeart)
                        if (probe != null) {
                            Text(time(probe.attempted), style = fonts.labelSmall, color = colors.onSurfaceVariant)
                            SelectionContainer {
                                Text(probe.diagnostic, style = fonts.bodySmall)
                            }
                        }

                        HorizontalDivider(color = colors.onSurface.copy(alpha = .08f))
                        Text("诊断日志", fontWeight = FontWeight.SemiBold, style = fonts.titleSmall)
                        Text(
                            "仅导出版本、状态与脱敏错误代码，原始心率错误留在本机。",
                            style = fonts.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        Action("导出脱敏诊断日志", ready, onExportLog)
                    }
                }
            }
        }
    }
}
