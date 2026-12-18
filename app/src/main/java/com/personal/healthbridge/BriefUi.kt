package com.personal.healthbridge

import android.app.TimePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BriefCard(state: BriefState, open: () -> Unit, erase: () -> Unit, ready: Boolean) {
    val brief = state.brief
    val colors = MaterialTheme.colorScheme
    var expanded by remember(brief) { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    Surface(onClick = { if (brief != null) expanded = true else open() },
        shape = RoundedCornerShape(24.dp), color = Color.Transparent, modifier = Modifier.fillMaxWidth().glassPanel()) {
        Column(Modifier.animateContentSize().padding(horizontal = 16.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(painterResource(R.drawable.ic_sparkle), null, Modifier.size(20.dp), tint = colors.primary)
                Text(brief?.heading ?: "AI 简报", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(if (brief == null) "设置分析" else shortTime(brief.created), color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium)
                Icon(painterResource(R.drawable.ic_right), "查看", Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            }
            if (brief != null) {
                val rows = remember(brief) { briefLines(brief.answer) }
                if (rows.isEmpty()) Text(brief.answer, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium)
                for ((label, text) in rows) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                        val tint = when (label) {
                            "饮食" -> colors.tertiary
                            "恢复" -> colors.secondary
                            else -> colors.primary
                        }
                        Text(label, Modifier.background(tint.copy(.11f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium,
                            color = tint, fontWeight = FontWeight.SemiBold)
                        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else if (state.plan == null) {
                Text("生成运动、饮食和恢复建议，可选定时更新。", style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant)
            }
            state.plan?.let { plan ->
                Text("计划  ·  ${plan.label}  ·  ${plan.range}",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (state.notice.isNotBlank()) Text(state.notice, style = MaterialTheme.typography.bodySmall,
                color = if (state.notice.startsWith("正在")) colors.primary else colors.error)
        }
    }
    if (expanded && brief != null) ModalBottomSheet(onDismissRequest = { expanded = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp).padding(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("AI 健康简报", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("${brief.goal.label}  ·  ${if (brief.automatic) "定时" else "手动"}  ·  ${time(brief.created)}")
            Text("数据范围  ${brief.range}", style = MaterialTheme.typography.bodySmall)
            if (brief.period == AdviceRange.YESTERDAY)
                Text("建议适用日期  ${brief.day}", color = colors.primary, fontWeight = FontWeight.Medium)
            Text("由模型生成，仅供参考，不能替代医疗评估。", style = MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            SelectionContainer { Text(brief.answer, lineHeight = 26.sp) }
            Action("分析与定时设置", ready) { expanded = false; open() }
            TextButton({ deleting = true }, enabled = ready) { Text("清除这份简报", color = colors.error) }
        }
        if (deleting) AlertDialog(onDismissRequest = { deleting = false },
            title = { Text("清除本机简报？") },
            text = { Text("健康数据和定时计划将保留。此操作无法撤回已发送的内容。") },
            confirmButton = { TextButton({ deleting = false; expanded = false; erase() }) { Text("清除") } },
            dismissButton = { TextButton({ deleting = false }) { Text("取消") } })
    }
}

@Composable
internal fun ScheduleAccess(vm: AdvisorModel) {
    val plan = vm.plan
    val ready = vm.busy.isEmpty()
    Panel("定时分析") {
        if (plan != null) {
            Text("${plan.label}  ·  ${plan.range}  ·  ${plan.goal.label}", fontWeight = FontWeight.Medium)
            Text(plan.metrics.joinToString("、") { it.label }, style = MaterialTheme.typography.bodySmall)
        } else Text("尚未开启。晨报每天分析昨天的记录，给出今天的运动、饮食和恢复建议。",
            style = MaterialTheme.typography.bodyMedium)
        if (plan == null || plan.weekday != 0 || plan.period != AdviceRange.YESTERDAY) {
            Primary("设置每日晨报  ·  08:00", ready, vm::morning)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ vm.go(CoachPage.SCHEDULE) }, Modifier.weight(1f), enabled = ready) {
                Text(if (plan == null) "自定义计划" else "修改计划")
            }
            if (plan != null) TextButton(vm::stop, enabled = ready) { Text("关闭定时") }
        }
        if (!vm.testFeedback && vm.status.isNotBlank()) Text(vm.status, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun SchedulePane(vm: AdvisorModel) {
    val target = vm.target ?: return
    val context = LocalContext.current
    val ready = vm.busy.isEmpty()
    var weekday by rememberSaveable { mutableIntStateOf(if (vm.morningPreset) 0 else vm.plan?.weekday ?: 0) }
    var minutes by rememberSaveable { mutableIntStateOf(when {
        vm.morningPreset -> MORNING_MINUTE
        vm.plan != null -> vm.plan!!.minutes
        vm.period == AdviceRange.TODAY -> 1260
        else -> MORNING_MINUTE
    }) }
    var menu by remember { mutableStateOf(false) }
    val permissions = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        vm.permissionResult()
    }
    val morning = vm.period == AdviceRange.YESTERDAY && weekday == 0 && minutes < 720
    Panel(if (morning) "每日晨报" else "定时生成简报") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(weekday == 0, { weekday = 0 }, label = { Text("每天") }, enabled = ready)
            FilterChip(weekday != 0, { if (weekday == 0) weekday = 1 }, label = { Text("每周") }, enabled = ready)
            if (weekday != 0) Box {
                TextButton({ menu = true }, enabled = ready) { Text("周${"一二三四五六日"[weekday - 1]} ▾") }
                DropdownMenu(menu, { menu = false }) {
                    for (i in 1..7) DropdownMenuItem(text = { Text("星期${"一二三四五六日"[i - 1]}") },
                        onClick = { weekday = i; menu = false })
                }
            }
        }
        Action("${cadenceLabel(weekday, minutes)}  ·  修改时间", ready) {
            TimePickerDialog(context, { _, h, m -> minutes = h * 60 + m }, minutes / 60, minutes % 60, true).show()
        }
        Text("上海时间。需要联网和 Health Connect 后台读取权限，系统节电可能推迟执行。只读已同步的记录，无数据时跳过。",
            style = MaterialTheme.typography.bodySmall)
    }
    Panel("自动发送授权") {
        Text(target.model, fontWeight = FontWeight.SemiBold)
        Text(target.endpoint, style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()
        Field("目标", vm.goal.label)
        Field("范围", vm.period.scope)
        if (vm.period == AdviceRange.YESTERDAY)
            Text("仅用昨天的记录给出今天的建议。睡眠以昨天醒来为准。每个自然日最多自动发送一次，不随同步重复调用。",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        Text(vm.picked.joinToString("、") { it.label }.ifEmpty { "尚未选择指标" })
        Text("每次自动发送上述指标的每日摘要、目标和分析指令，不再逐次确认。不会发送手填补充，包括过敏说明。服务商可能留存或计费。")
        Text("只在本机加密保留最新回复。可随时关闭，已发请求无法撤回。", style = MaterialTheme.typography.bodySmall)
        Feedback(vm)
        Primary(if (vm.plan == null) "确认并开启自动发送" else "确认并替换原计划", ready && vm.picked.isNotEmpty()) {
            vm.schedule(weekday, minutes) { permissions.launch(it) }
        }
        Action("返回选择指标与目标", ready) { vm.go(CoachPage.OPTIONS) }
    }
}
