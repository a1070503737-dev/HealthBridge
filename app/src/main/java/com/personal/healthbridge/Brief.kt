package com.personal.healthbridge

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Instant
import java.time.LocalDate

internal const val MORNING_MINUTE = 8 * 60

// 0.4.1 stored only a Boolean. Keep its existing consent scope and historical labels.
private fun JsonObject.readPeriod(): AdviceRange = when {
    has("period") -> AdviceRange.valueOf(get("period").asString)
    get("week").asBoolean -> AdviceRange.WEEK
    else -> AdviceRange.TODAY
}

internal data class Brief(
    val created: Long, val day: LocalDate, val period: AdviceRange, val goal: Goal,
    val automatic: Boolean, val answer: String
) {
    val range: String get() {
        val days = analysisDays(day, period)
        return if (days.size == 1) days.single().toString() else "${days.first()} 至 ${days.last()}"
    }
    val heading: String get() = if (period == AdviceRange.YESTERDAY)
        "${day.monthValue}月${day.dayOfMonth}日建议" else "AI 简报"

    fun encode() = JsonObject().apply {
        addProperty("created", created)
        addProperty("day", day.toString())
        addProperty("period", period.name)
        addProperty("goal", goal.name)
        addProperty("auto", automatic)
        addProperty("answer", answer)
    }.toString()

    companion object {
        fun decode(json: String) = JsonParser.parseString(json).asJsonObject.run {
            Brief(get("created").asLong, LocalDate.parse(get("day").asString), readPeriod(),
                Goal.valueOf(get("goal").asString), get("auto").asBoolean, get("answer").asString)
        }
    }
}

// A nonconforming answer stays plain text. Never assign guessed categories to medical advice.
internal fun briefLines(answer: String): List<Pair<String, String>> {
    val line = Regex("""^(运动|饮食|恢复)\s*[｜|：:]\s*(.+)$""")
    val parts = answer.lineSequence().map { it.trim().trimStart('-', '#', '•', ' ').replace("**", "") }
        .filter { it.isNotBlank() }.take(3).mapNotNull { text ->
            val match = line.matchEntire(text) ?: return@mapNotNull null
            match.groupValues[1] to match.groupValues[2].trim()
        }.toList()
    return if (parts.map { it.first } == listOf("运动", "饮食", "恢复") && parts.none { it.second.isBlank() })
        parts else emptyList()
}

// weekday is ISO 1..7 or zero for daily. The analysis range is independent of the cadence.
internal data class AdvicePlan(
    val id: String, val weekday: Int, val minutes: Int, val period: AdviceRange, val goal: Goal,
    val metrics: Set<Metric>, val firstAt: Long
) {
    init {
        require(weekday in 0..7 && minutes in 0..1439 && metrics.isNotEmpty())
    }
    val periodDays get() = if (weekday == 0) 1L else 7L
    val label get() = cadenceLabel(weekday, minutes)
    val range get() = period.scope

    fun next(now: Instant): Long = nextAnalysis(now, weekday, minutes)
    fun dueSlot(now: Instant): Long? {
        val slot = Instant.ofEpochMilli(next(now)).atZone(SHANGHAI).minusDays(periodDays).toInstant().toEpochMilli()
        // Do not turn a delayed prior-day morning job into an extra request before breakfast.
        if (period == AdviceRange.YESTERDAY &&
            Instant.ofEpochMilli(slot).atZone(SHANGHAI).toLocalDate() != now.atZone(SHANGHAI).toLocalDate()) return null
        return slot.takeIf { it >= firstAt && it <= now.toEpochMilli() }
    }

    fun encode() = JsonObject().apply {
        addProperty("id", id)
        addProperty("weekday", weekday)
        addProperty("minutes", minutes)
        addProperty("period", period.name)
        addProperty("goal", goal.name)
        addProperty("metrics", metrics.joinToString(",") { it.name })
        addProperty("first", firstAt)
    }.toString()

    companion object {
        fun decode(json: String) = JsonParser.parseString(json).asJsonObject.run {
            AdvicePlan(get("id").asString, get("weekday").asInt, get("minutes").asInt,
                readPeriod(), Goal.valueOf(get("goal").asString),
                get("metrics").asString.split(',').map { Metric.valueOf(it) }.toSet(), get("first").asLong)
        }
    }
}

internal fun cadenceLabel(weekday: Int, minutes: Int): String {
    val days = if (weekday == 0) "每天" else "每周${"一二三四五六日"[weekday - 1]}"
    return "$days %02d:%02d".format(java.util.Locale.ROOT, minutes / 60, minutes % 60)
}

internal fun nextAnalysis(now: Instant, weekday: Int, minutes: Int): Long {
    require(weekday in 0..7 && minutes in 0..1439)
    var next = now.atZone(SHANGHAI).toLocalDate().atStartOfDay(SHANGHAI).plusMinutes(minutes.toLong())
    if (!next.toInstant().isAfter(now)) next = next.plusDays(1)
    if (weekday != 0) next = next.plusDays(((weekday - next.dayOfWeek.value + 7) % 7).toLong())
    return next.toInstant().toEpochMilli()
}

internal data class BriefState(val brief: Brief? = null, val plan: AdvicePlan? = null, val notice: String = "")

internal fun maySendSlot(active: String?, job: String, previous: Long, slot: Long) =
    active == job && slot > previous

internal fun morningAlreadyAttempted(previousDay: Long, requestedDay: Long?) =
    requestedDay != null && previousDay >= requestedDay
