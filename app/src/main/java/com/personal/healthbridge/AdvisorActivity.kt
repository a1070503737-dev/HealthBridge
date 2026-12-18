package com.personal.healthbridge

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class AdvisorActivity : ComponentActivity() {
    private val advisor: AdvisorModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val dynamic = getSharedPreferences("theme", MODE_PRIVATE).getBoolean("dynamic", false)
        setContent {
            val vm = advisor
            val back: () -> Unit = {
                when {
                    vm.busy.isNotEmpty() -> vm.cancel()
                    vm.page == CoachPage.OPTIONS || vm.target == null -> finish()
                    else -> vm.go(CoachPage.OPTIONS)
                }
            }
            BackHandler(onBack = back)
            key(vm.page) {
                BridgeTheme(dynamic) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(back) { Icon(painterResource(R.drawable.ic_left), "返回") }
                                Column(Modifier.weight(1f)) {
                                    Text("AI 健康分析", fontWeight = FontWeight.Bold, fontSize = 25.sp)
                                    Text("HealthLink   ·   运动与饮食", style = MaterialTheme.typography.bodySmall)
                                }
                                if (vm.page == CoachPage.OPTIONS && vm.target != null)
                                    TextButton({ vm.go(CoachPage.SETUP) }, enabled = vm.busy.isEmpty()) { Text("接口设置") }
                            }
                            when (vm.page) {
                                CoachPage.SETUP -> Setup(vm)
                                CoachPage.OPTIONS -> OptionsPane(vm)
                                CoachPage.SCHEDULE -> SchedulePane(vm)
                                CoachPage.PREVIEW -> PreviewPane(vm)
                                CoachPage.ANSWER -> {
                                    Panel("分析建议") {
                                        Text("${vm.goal.label}  ·  ${if (vm.period == AdviceRange.YESTERDAY) "根据昨天记录给出今日建议" else vm.period.scope}",
                                            color = MaterialTheme.colorScheme.primary)
                                        Text("由模型生成，仅供生活方式参考，不能代替医疗评估。仅最近一份回复加密保留在看板。", style = MaterialTheme.typography.bodySmall)
                                        Feedback(vm)
                                        HorizontalDivider()
                                        SelectionContainer { Text(vm.answer, lineHeight = 26.sp) }
                                    }
                                    Action("返回分析选项", true, back)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Feedback(vm: AdvisorModel) {
    if (vm.busy.isNotEmpty()) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(vm.busy)
    }
    if (vm.error.isNotEmpty()) Text(vm.error, color = MaterialTheme.colorScheme.error)
    if (vm.status.isNotEmpty()) Text(vm.status, color = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun Primary(text: String, enabled: Boolean, click: () -> Unit) {
    Button(click, Modifier.fillMaxWidth().heightIn(min = 50.dp), enabled = enabled) { Text(text) }
}

@Composable
private fun Setup(vm: AdvisorModel) {
    val ready = vm.busy.isEmpty()
    val target = vm.target
    var address by remember(target) { mutableStateOf(target?.endpoint.orEmpty()) }
    var model by remember(target) { mutableStateOf(target?.model.orEmpty()) }
    // Do not put a token into savedInstanceState or populate it from the encrypted store.
    var token by remember(target) { mutableStateOf("") }
    var removing by remember { mutableStateOf(false) }
    Panel("连接 AI 服务") {
        if (target == null) {
            Text("已有腾讯 TokenHub 密钥？可快速填入服务地址和模型，也可以手动填写其他兼容接口。",
                style = MaterialTheme.typography.bodyMedium)
            FilledTonalButton(onClick = {
                address = "https://tokenhub.tencentmaas.com/v1"
                model = "deepseek/deepseek-flash"
            }, enabled = ready && token.isEmpty()) { Text("填入腾讯 TokenHub · DeepSeek Flash") }
        }
        Text("请核对服务地址。密钥加密保存在本机，保存时不联网。" +
            if (target == null) "" else "重新保存会关闭定时分析并清除简报。", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(address, { address = it.take(500) }, Modifier.fillMaxWidth(),
            enabled = ready, singleLine = true, label = { Text("接口地址") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            placeholder = { Text("https://api.example.com/v1") })
        Text("可填基础地址或完整的 /chat/completions 地址。仅填域名时默认使用 /v1/chat/completions。",
            style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(model, { model = it.take(160) }, Modifier.fillMaxWidth(), enabled = ready,
            label = { Text("模型 ID") }, singleLine = true)
        OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), enabled = ready,
            label = { Text(if (target == null) "API 密钥" else "重新输入 API 密钥") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        Feedback(vm)
        Primary("保存到本机", ready && address.isNotBlank() && model.isNotBlank() && token.isNotBlank()) {
            vm.save(address, model, token)
            token = ""
        }
        if (target != null) {
            Action("使用现有配置", ready) { vm.go(CoachPage.OPTIONS) }
            TextButton({ removing = true }, enabled = ready) {
                Text("删除本机接口与密钥", color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (removing) AlertDialog(onDismissRequest = { removing = false }, title = { Text("删除接口配置？") },
        text = { Text("同时关闭定时分析并删除简报，清除本机的接口配置与密钥，不会撤销服务商签发的密钥，也不会删除健康记录。") },
        confirmButton = { TextButton({ removing = false; vm.clear() }) { Text("删除") } },
        dismissButton = { TextButton({ removing = false }) { Text("取消") } })
}

@Composable
private fun OptionsPane(vm: AdvisorModel) {
    val ready = vm.busy.isEmpty()
    val target = vm.target ?: return
    ScheduleAccess(vm)
    Panel("现在分析") {
        var advanced by remember { mutableStateOf(false) }
        Text("${vm.period.label} · ${vm.goal.label} · ${vm.picked.size} 项指标", fontWeight = FontWeight.Medium)
        Text("先在本机预览，再由你决定是否发送。", style = MaterialTheme.typography.bodySmall)
        TextButton({ advanced = !advanced }, enabled = ready) {
            Text(if (advanced) "收起" else "调整范围、目标或补充饮食")
        }
        if (!advanced && vm.note.isNotBlank()) Text("已添加手动补充，发送前请核对。")
        if (advanced || vm.picked.isEmpty()) {
            Text("时间范围")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AdviceRange.entries.forEach { period ->
                    FilterChip(vm.period == period, { vm.period = period }, enabled = ready,
                        label = { Text(period.label) })
                }
            }
            Text(when (vm.period) {
                AdviceRange.YESTERDAY -> "用昨天的记录规划今天。睡眠按醒来日归类。"
                AdviceRange.TODAY -> "仅分析今天已经同步的记录。"
                AdviceRange.WEEK -> "过去 7 个完整日，截至昨天。"
            }, style = MaterialTheme.typography.bodySmall)
            Text("我的目标")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Goal.entries.forEach { goal ->
                    FilterChip(vm.goal == goal, { vm.goal = goal }, enabled = ready, label = { Text(goal.label) })
                }
            }
            Text("选择指标  ·  ${vm.picked.size} 项")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                vm.available.forEach { metric ->
                    val selected = metric in vm.picked
                    FilterChip(selected, { vm.picked = if (selected) vm.picked - metric else vm.picked + metric },
                        enabled = ready, label = { Text(metric.label) },
                        leadingIcon = if (selected) { { Text("✓") } } else null)
                }
            }
            Text("可选范围跟随同步管理。体重和体脂包含 Fitdays 等其他来源。", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(vm.note, { vm.note = it.take(500) }, Modifier.fillMaxWidth(),
                label = { Text("饮食与训练补充（可选）") }, enabled = ready, minLines = 2, maxLines = 5,
                placeholder = { Text("例如今天吃了什么、食物过敏、每周能训练几次") })
            Text("手填内容仅随手动分析发送。定时分析不含这些内容，也不会读取饮食日志。", style = MaterialTheme.typography.bodySmall)
        }
        if (!vm.testFeedback && vm.status.isBlank()) Feedback(vm)
        Primary("生成本地预览", ready && vm.picked.isNotEmpty(), vm::prepare)
    }
    Fold(R.drawable.adjust, "模型与连接测试", target.model) {
        Text(target.endpoint, style = MaterialTheme.typography.bodySmall)
        Text("测试只发送「请只回复 OK」，服务商可能按次计费。", style = MaterialTheme.typography.bodySmall)
        Action("测试连接", ready, vm::test)
        if (vm.testFeedback) Feedback(vm)
    }
}

@Composable
private fun PreviewPane(vm: AdvisorModel) {
    val snapshot = vm.preview ?: return
    val recipient = vm.target ?: return
    val ready = vm.busy.isEmpty()
    var showInstructions by remember { mutableStateOf(false) }
    Panel("确认发送范围") {
        Text(recipient.model, fontWeight = FontWeight.Bold)
        Text(recipient.endpoint, style = MaterialTheme.typography.bodyMedium)
        Text("下方摘要和分析指令将直接发给此地址。服务商可能保留内容或收取费用。最新回复会加密保存在看板，定时分析需另行开启。")
        if (snapshot.skipped.isNotEmpty())
            Text("未发送 · " + snapshot.skipped.joinToString("、"), style = MaterialTheme.typography.bodySmall)
    }
    Panel("健康摘要  ·  ${snapshot.included.size} 项") {
        SelectionContainer { Text(snapshot.text, lineHeight = 24.sp) }
        TextButton({ showInstructions = !showInstructions }) { Text(if (showInstructions) "收起分析指令" else "查看分析指令") }
        if (showInstructions) Text(COACH_INSTRUCTION, style = MaterialTheme.typography.bodySmall)
        Feedback(vm)
        Primary("确认发送并分析", ready, vm::confirm)
        if (ready) Action("返回修改", true) { vm.go(CoachPage.OPTIONS) }
        else Action("取消等待", true, vm::cancel)
    }
}
