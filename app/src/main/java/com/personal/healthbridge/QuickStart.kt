package com.personal.healthbridge

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class SetupStep(val title: String, val action: String) {
    SELECT("选择想看的健康数据", "选择指标"),
    SAMSUNG("连接三星健康", "允许读取三星健康"),
    CONNECT("连接 Health Connect", "允许读写 Health Connect"),
    SYNC("同步到本机看板", "开始首次同步")
}

internal fun State.readyMetrics() = selected.filter { it in shRead && it in hcAccess }

internal fun State.setupStep(): SetupStep = when {
    selected.isEmpty() -> SetupStep.SELECT
    selected.none { it in shRead } -> SetupStep.SAMSUNG
    readyMetrics().isEmpty() -> SetupStep.CONNECT
    else -> SetupStep.SYNC
}

internal fun needsSetup(selected: List<Metric>, rows: List<SyncStatus>): Boolean =
    selected.isEmpty() || rows.none { row ->
        (selected.any { it.name == row.metric } || (row.metric == "WATCH" && Metric.HEART in selected)) && row.result in setOf("OK", "EMPTY")
    }

@Composable
internal fun QuickStart(state: State, samsung: () -> Unit, connect: () -> Unit,
                        sync: () -> Unit, configure: () -> Unit, detect: () -> Unit) {
    val step = state.setupStep()
    val colors = MaterialTheme.colorScheme
    val available = state.readyMetrics().size
    val n = state.selected.size
    val stepNumber = step.ordinal.coerceAtLeast(1)
    val unavailable = when (step) {
        SetupStep.SAMSUNG -> state.sdk != "已连接"
        SetupStep.CONNECT -> state.hc != "可用"
        else -> false
    }
    Surface(Modifier.fillMaxWidth().glassPanel(true), color = Color.Transparent, shape = RoundedCornerShape(30.dp)) {
        Column(Modifier.animateContentSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
            Text("开始使用   ·   第 $stepNumber 步，共 3 步", color = colors.primary,
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) {
                    Box(Modifier.weight(1f).height(5.dp).background(
                        if (it < stepNumber) colors.primary else colors.primary.copy(.14f), CircleShape))
                }
            }
            Text(step.title, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
            Text(when (step) {
                SetupStep.SELECT -> "先选择至少一项指标，稍后也可以更改。"
                SetupStep.SAMSUNG -> when {
                    state.version == "未发现" -> "请先在这台手机上安装并打开三星健康，再回来检测。"
                    state.sdk in setOf("SH_1002", "SH_2003") -> "三星健康未允许读取，请在同步页检查接入资格和权限。"
                    state.sdk == "SH_3001" -> "请先更新三星健康，然后回来重新检测。"
                    unavailable -> "请先打开三星健康，确认可以看到手表记录，然后重新检测。"
                    else -> "从手机上的三星健康读取你选的指标。已有其他步数同步工具时，请只保留一个来源。"
                }
                SetupStep.CONNECT -> if (unavailable) "请先在系统设置中检查健康连接是否可用。"
                    else "选择与三星健康相同的指标。HealthLink 会写入健康连接，再读回核对，供看板显示。"
                SetupStep.SYNC -> "已就绪 $available / $n 项。首次会同步最近 30 天，请保持应用在前台。"
            }, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (!state.busy && !state.title.startsWith("已就绪") &&
                (state.detail.isNotBlank() || state.title.contains("异常"))) {
                Text("上次操作未完成。打开同步页可查看原因和解决方法。",
                    style = MaterialTheme.typography.bodySmall, color = colors.error)
            }
            if (n > 0) {
                Text("三星健康  ${state.selected.count { it in state.shRead }}/$n    →    Health Connect  ${state.selected.count { it in state.hcAccess }}/$n",
                    style = MaterialTheme.typography.labelMedium, color = colors.primary)
            }
            Primary(if (unavailable) "重新检测" else if (step == SetupStep.SYNC && available < n)
                "同步已授权的 $available 项" else step.action, !state.busy,
                if (unavailable) detect else when (step) {
                    SetupStep.SELECT -> configure
                    SetupStep.SAMSUNG -> samsung
                    SetupStep.CONNECT -> connect
                    SetupStep.SYNC -> sync
                })
            if (n > 0) TextButton(configure, Modifier.align(Alignment.CenterHorizontally), enabled = !state.busy) {
                Text("管理 $n 项指标和权限")
            }
        }
    }
    Text("同步和看板只用本机数据。AI 分析可选，需另行授权。", style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
}

@Composable
internal fun SettingsRow(icon: Int, title: String, subtitle: String, onClick: () -> Unit,
                         enabled: Boolean = true, expanded: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(18.dp), color = Color.Transparent) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, tint = c.primary,
                modifier = Modifier.size(38.dp).background(c.primary.copy(.10f), CircleShape).padding(9.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            if (expanded) Text("收起", color = c.primary, style = MaterialTheme.typography.labelMedium)
            else Icon(painterResource(R.drawable.ic_right), null, Modifier.size(16.dp), tint = c.outline)
        }
    }
}

@Composable
internal fun Fold(icon: Int, title: String, summary: String, body: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().glassPanel().animateContentSize().padding(horizontal = 14.dp, vertical = 6.dp)) {
        SettingsRow(icon, title, summary, { expanded = !expanded }, expanded = expanded)
        if (expanded) Column(Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), content = body)
    }
}
