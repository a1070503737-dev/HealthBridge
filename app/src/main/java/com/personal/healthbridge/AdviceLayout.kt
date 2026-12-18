package com.personal.healthbridge

/** This is presentation only. The encrypted source text remains untouched. */
internal enum class Topic(val title: String) {
    CAUTION("先留意"), MOVE("运动"), FOOD("饮食与补水"), REST("恢复与睡眠"),
    EVIDENCE("观察与局限"), OTHER("分析内容")
}

internal data class AdviceBlock(val topic: Topic, val summary: String?, val lines: List<String>)
internal data class AdviceLayout(val blocks: List<AdviceBlock>)

private val headers = mapOf(
    Topic.CAUTION to listOf("安全提醒", "风险与应对", "风险提示", "风险与建议", "注意事项", "安全提示", "安全建议"),
    Topic.MOVE to listOf("下一次运动", "下次运动", "运动建议", "今日运动", "运动安排", "运动计划", "运动"),
    Topic.FOOD to listOf("下一餐与补水", "下一餐及补水", "下一餐搭配与补水", "下一餐", "饮食与补水", "饮食建议", "饮食"),
    Topic.REST to listOf("恢复与睡眠", "恢复与作息", "恢复建议", "作息建议", "恢复"),
    Topic.EVIDENCE to listOf("观察与局限", "观察和局限", "数据观察与局限", "数据解读", "分析依据", "数据观察", "局限性")
).flatMap { (topic, names) -> names.map { it to topic } }.toMap()

private val prefix = Regex("""^(?:#{1,6}\s*|[-•·*]\s+|[0-9一二三四五六七八九]{1,2}(?:[.](?![0-9])|[、)）])\s*)""")
private val heading = Regex("""^(?:【([^】]{1,14})】|([^｜|：:]{1,14})(?=[｜|：:]|$))\s*[｜|：:]?\s*(.*)$""")
private val splitSentence = Regex("""(?<=[。！？])""")
private val attention = Regex("急救|就医|求医|复测|复查|胸痛|胸闷|气短|呼吸困难|晕厥|头晕|急诊|专业评估|暂停运动|停止高强度|立即停止|避免运动|不宜运动|禁止运动|风险提示")
private val evidenceStart = Regex("^(?:昨天|昨日|今天|今日|当天|过去|近[0-9七]|步数|活动|睡眠|心率|体重|体脂|没有摄入|缺少|基础代谢|数据|记录|饮食记录)")

private fun cleanLine(line: String) = line.trim().replace("**", "").replace("__", "")
    .replaceFirst(prefix, "").trim()

private fun headingOf(text: String): Pair<Topic,String>? {
    val m = heading.matchEntire(text) ?: return null
    val name = m.groupValues[1].ifEmpty { m.groupValues[2] }.trim()
    val topic = headers[name] ?: return null
    return topic to m.groupValues[3].trim()
}

internal fun adviceLayout(answer: String): AdviceLayout {
    val lines = answer.lineSequence().map(::cleanLine).filter(String::isNotBlank).toList()
    val summaries = briefLines(answer)
    val short = summaries.associate { (key, value) -> headers.getValue(key) to value }
    val sections = mutableMapOf<Topic, MutableList<String>>()
    var current = Topic.OTHER
    fun add(topic: Topic, line: String) {
        if (line.isNotBlank() && line != short[topic])
            sections.getOrPut(topic) { mutableListOf() }.add(line)
    }
    for (line in lines.drop(summaries.size)) {
        val head = headingOf(line)
        if (head != null && head.first != Topic.CAUTION) current = head.first
        val text = head?.second ?: line
        if (head?.first == Topic.CAUTION && text.isEmpty()) {
            current = Topic.CAUTION
            continue
        }
        // Older replies put a labelled warning and the entire day's observations
        // on the same line. Keep the warning and its conditions together.
        var warning = head?.first == Topic.CAUTION
        val sentences = text.split(splitSentence).map(String::trim).filter(String::isNotEmpty)
        for ((index, sentence) in sentences.withIndex()) {
            if (warning && index > 0 && evidenceStart.containsMatchIn(sentence)) warning = false
            val target = if (warning || attention.containsMatchIn(sentence)) Topic.CAUTION else current
            add(target, sentence)
        }
    }
    val blocks = Topic.entries.mapNotNull { topic ->
        val summary = short[topic]
        val body = sections[topic].orEmpty()
        if (summary == null && body.isEmpty()) null else AdviceBlock(topic, summary, body)
    }
    return AdviceLayout(blocks.ifEmpty { listOf(AdviceBlock(Topic.OTHER, null, listOf(answer))) })
}
