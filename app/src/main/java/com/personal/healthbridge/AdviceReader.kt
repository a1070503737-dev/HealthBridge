package com.personal.healthbridge

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun AdviceReader(brief: Brief) {
    val layout = remember(brief.answer) { adviceLayout(brief.answer) }
    var original by remember(brief) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AdviceCover(brief, original) { original = !original }
        if (original) {
            SelectionContainer {
                Text(brief.answer, Modifier.fillMaxWidth().glassPanel().padding(18.dp),
                    fontSize = 16.sp, lineHeight = 26.sp, color = colors.onSurface)
            }
        } else {
            layout.blocks.forEach { block ->
                key(brief.created, block.topic) { AdviceTile(block) }
            }
        }
        Text("AI 生成，仅供参考，不能替代医疗评估。", Modifier.padding(horizontal = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun AdviceCover(brief: Brief, original: Boolean, toggle: () -> Unit) {
    val date = "${brief.day.monthValue}月${brief.day.dayOfMonth}日"
    val title = when (brief.period) {
        AdviceRange.YESTERDAY -> "${date}建议"
        AdviceRange.TODAY -> "${date}分析"
        AdviceRange.WEEK -> "近 7 天分析"
    }
    val kind = if (brief.automatic) "定时" else "手动"
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(
        Brush.linearGradient(listOf(Color(0xff103943),Color(0xff16635f), Color(0xff418e87))))) {
        Hills(Modifier.matchParentSize())
        Column(Modifier.padding(start = 19.dp, end = 14.dp, top = 9.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_sparkle), null, Modifier.size(18.dp), tint = Color(0xffbaffe9))
                Spacer(Modifier.width(6.dp))
                Text("AI  ·  ${brief.goal.label}", Modifier.weight(1f),
                    color = Color(0xffcbffed), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Box(Modifier.heightIn(min = 48.dp).clip(CircleShape)
                    .clickable(role = Role.Button, onClick = toggle), contentAlignment = Alignment.Center) {
                    Text(if (original) "看卡片" else "看原文",
                        Modifier.background(Color(0x7720444e), CircleShape)
                            .border(1.dp, Color.White.copy(.34f), CircleShape)
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
            Text(title, color = Color.White, fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(7.dp))
            Text("数据  ${brief.range}", color = Color(0xffe4f8f7), fontSize = 13.sp, lineHeight = 19.sp)
            Text("${kind}生成  ${shortTime(brief.created)}", color = Color(0xffd0edee), fontSize = 12.sp, lineHeight = 18.sp)
        }
    }
}

// Draw the landscape at the trailing edge so the text stays legible on narrow screens.
@Composable
private fun Hills(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val sun = Offset(w*.80f, h*.55f)
        val radius = minOf(w*.061f,h*.155f)
        drawCircle(Brush.radialGradient(listOf(Color(0x88ffdea0),Color.Transparent),sun, radius*3.3f),
            radius*3.3f, sun)
        drawCircle(Color(0xffffe6ab), radius, sun)
        drawCircle(Color(0x55fffbd8), radius*1.27f, sun, style = Stroke(1.dp.toPx()))
        fun peak(color: Color, vararg p: Float) {
            drawPath(Path().apply {
                moveTo(w*.37f,h)
                cubicTo(w*p[0],h*p[1],w*p[2],h*p[3],w*p[4],h*p[5])
                cubicTo(w*p[6],h*p[7],w*p[8],h*p[9],w,h*p[10])
                lineTo(w,h)
                close()
            },color)
        }
        peak(Color(0xff76c6b0), .55f,.94f,.60f,.47f,.75f,.62f, .86f,.75f,.91f,.38f,.45f)
        peak(Color(0xff429d94), .52f,.89f,.60f,.59f,.72f,.70f, .84f,.80f,.92f,.54f,.57f)
        peak(Color(0xff28787b), .59f,.79f,.65f,.90f,.81f,.75f, .88f,.70f,.95f,.72f,.78f)
        peak(Color(0xff185a69), .61f,.85f,.68f,1.04f,.84f,.86f, .90f,.79f,.94f,.81f,.87f)
        drawRect(Brush.horizontalGradient(0f to Color(0xff103943),.49f to Color(0xff155653),
            .77f to Color.Transparent))
        drawRect(Brush.verticalGradient(0.44f to Color.Transparent,1f to Color(0x65103645)))
        for ((x,y) in listOf(.60f to .26f,.68f to .39f,.56f to .46f)) {
            val center = Offset(w*x,h*y)
            drawCircle(Color(0xbbdbfff3),1.1.dp.toPx(),center)
        }
    }
}

private fun Topic.icon() = when (this) {
    Topic.CAUTION -> R.drawable.ic_caution
    Topic.MOVE -> R.drawable.ic_exercise
    Topic.FOOD -> R.drawable.ic_meal
    Topic.REST -> R.drawable.ic_sleep
    Topic.EVIDENCE -> R.drawable.stats
    Topic.OTHER -> R.drawable.ic_sparkle
}

@Composable
private fun Topic.tint(dark: Boolean) = when (this) {
    Topic.CAUTION -> if (dark) Color(0xffffc373) else Color(0xff994709)
    Topic.MOVE -> if (dark) Color(0xff70e7c6) else Color(0xff007962)
    Topic.FOOD -> if (dark) Color(0xffffa590) else Color(0xffb4462e)
    Topic.REST -> if (dark) Color(0xffc1b5ff) else Color(0xff6248bc)
    else -> MaterialTheme.colorScheme.primary
}

private val quantity = Regex("""[0-9]+(?:[.,][0-9]+)*(?:\s*[-–—~～至]\s*[0-9]+(?:[.][0-9]+)?)?\s*(?:%|％|分钟|小时|分|次/分|千卡|公里|千米|千克|公斤|毫升|克|步|kg|ml|km)""", RegexOption.IGNORE_CASE)

private fun numbers(text: String, accent: Color) = buildAnnotatedString {
    append(text)
    for (m in quantity.findAll(text))
        addStyle(SpanStyle(accent, fontWeight = FontWeight.Bold), m.range.first, m.range.last + 1)
}

@Composable
private fun AdviceTile(block: AdviceBlock) {
    val topic = block.topic
    val dark = isSystemInDarkTheme()
    val accent = topic.tint(dark)
    val colors = MaterialTheme.colorScheme
    val alert = topic == Topic.CAUTION
    val evidence = topic == Topic.EVIDENCE
    val action = topic == Topic.MOVE || topic == Topic.FOOD || topic == Topic.REST
    val main = block.summary ?: if (action) block.lines.firstOrNull() else null
    val more = if (action && block.summary == null) block.lines.drop(1) else block.lines
    val canToggle = more.isNotEmpty() && (action || evidence)
    var expanded by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (expanded) -90f else 90f, label = "建议详情")
    val surface = if (alert) Modifier.background(if (dark) Color(0xff3c2e21) else Color(0xfffff4df))
        .border(1.dp, accent.copy(.19f), RoundedCornerShape(22.dp)) else Modifier.glassPanel()
    val click = if (!canToggle) Modifier else Modifier
        .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
        .clickable(role = Role.Button, onClickLabel = if (expanded) "收起详情" else "展开详情") { expanded = !expanded }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).then(surface)) {
        Row(Modifier.fillMaxWidth().then(click).padding(horizontal = 16.dp, vertical = if (alert) 12.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(if (alert) 30.dp else 44.dp).background(accent.copy(.115f),CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(topic.icon()),null, Modifier.size(if (alert) 19.dp else 24.dp), tint = accent)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(topic.title, color = accent, fontSize = if (main == null) 16.sp else 13.sp,
                    fontWeight = FontWeight.Bold, lineHeight = 20.sp)
                if (main != null) Text(numbers(main, accent), fontSize = 17.sp, lineHeight = 24.sp,
                    fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                if (evidence && !expanded) Text("查看建议依据", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
            if (canToggle) Icon(painterResource(R.drawable.ic_right), null,
                Modifier.size(19.dp).rotate(rotation), tint = colors.onSurfaceVariant)
        }
        if (more.isNotEmpty()) AnimatedVisibility(!canToggle || expanded) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                if (canToggle) HorizontalDivider(color = colors.onSurface.copy(.1f))
                more.forEach { sentence ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!alert && more.size > 1) Box(Modifier.padding(top = 9.dp).size(5.dp)
                            .background(accent.copy(.72f),CircleShape))
                        Text(numbers(sentence,accent), color = if (alert)
                            (if (dark) Color(0xffffe4c7) else Color(0xff593419)) else colors.onSurface,
                            fontSize = 15.sp, lineHeight = 23.sp)
                    }
                }
            }
        }
    }
}
