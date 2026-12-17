package com.personal.healthbridge

import java.time.*

class Problem(val code: String, val help: String) : IllegalStateException(code)
fun ensure(ok: Boolean, code: String, reason: String) {
    if (!ok) throw Problem(code, reason)
}

data class Day(val date: LocalDate, val zone: ZoneId) {
    val start: Instant = date.atStartOfDay(zone).toInstant()
    val end: Instant = date.plusDays(1).atStartOfDay(zone).toInstant()
    val key = date.toString()
    fun current() = zone == ZoneId.systemDefault() && date == LocalDate.now(zone)

    // Samsung TOTAL only accepts wall time. A repeated clock hour is ambiguous.
    fun checkClock() {
        val change = zone.rules.nextTransition(start.minusMillis(1))
        ensure(change == null || change.instant >= end, "CLOCK_TRANSITION",
            "今天有时区偏移变化，三星本地小时无法安全区分。已暂停今日写入。")
    }
    companion object {
        fun today(): Day = ZoneId.systemDefault().let { Day(LocalDate.now(it), it) }
    }
}

data class Slot(val start: Instant, val end: Instant, val count: Long) {
    val id get() = "hb.steps.v1.${start.toEpochMilli()}"
}

data class Snapshot(val day: Day, val slots: List<Slot>) {
    val total get() = slots.sumOf { it.count }
}

data class Entry(val slot: Slot, val version: Long)
data class Plan(val expected: List<Entry>, val changes: List<Entry>, val added: Int) {
    val updated get() = changes.size - added
    val skipped get() = expected.size - changes.size
}

fun validate(day: Day, now: Instant, slots: List<Slot>): Snapshot {
    day.checkClock()
    val ordered = slots.sortedBy { it.start }
    var previous = day.start
    for (s in ordered) {
        ensure(s.start >= previous && s.start < s.end && s.end <= minOf(now, day.end) &&
            s.start.atZone(day.zone).toLocalTime().toNanoOfDay() % Duration.ofHours(1).toNanos() == 0L &&
            Duration.between(s.start, s.end) <= Duration.ofHours(1) && s.count in 0L..1_000_000L,
            "SOURCE_RANGE", "三星返回了重叠、越界或无法识别的小时区间。已停止写入，请检查系统时间与时区。")
        previous = s.end
    }
    ensure(ordered.isNotEmpty(), "SOURCE_EMPTY", "三星未返回有效步数。请确认手表已同步到手机，并打开三星健康查看今天的数据。")
    return Snapshot(day, ordered)
}

fun plan(snapshot: Snapshot, remote: List<Entry>, local: List<Entry>): Plan {
    val slots = snapshot.slots.filter { it.count > 0 }
    val ids = slots.map { it.id }.toSet()
    val old = remote.associateBy { it.slot.id }
    val saved = local.associateBy { it.slot.id }
    ensure(old.size == remote.size && ids.size == slots.size, "DUPLICATE_ID", "发现重复区间，请检查健康桥记录。")
    ensure(ids.containsAll(old.keys + saved.keys), "SOURCE_GAP",
        "先前写入的区间现在缺失或为零，已保留原记录并暂停。请核对三星数据，必要时清理健康桥记录后重试。")
    ensure(slots.isNotEmpty(), "NO_STEPS", "今天还没有正步数，未执行写入。")
    val changes = mutableListOf<Entry>()
    val expected = slots.map { s ->
        val before = old[s.id]
        val last = saved[s.id]
        if (before != null && before.slot.count == s.count && before.slot.end <= s.end) before else {
            val v = maxOf(before?.version ?: 0, last?.version ?: 0)
            ensure(v < Long.MAX_VALUE, "VERSION_LIMIT", "版本号越界，已停止写入。")
            Entry(s, v + 1).also { changes += it }
        }
    }
    return Plan(expected, changes, changes.count { it.slot.id !in old })
}

fun verify(expected: List<Entry>, actual: List<Entry>): Long {
    ensure(expected.isNotEmpty() && expected.size == actual.size &&
        expected.sortedBy { it.slot.start } == actual.sortedBy { it.slot.start },
        "READBACK_MISMATCH", "健康桥记录的数量、时间、版本或步数不一致。可能已有部分写入，请重新同步并核验。")
    return actual.sumOf { it.slot.count }
}

// Interval primitive for later sleep sessions. Never split at a fixed 24-hour offset.
fun splitByDay(start: Instant, end: Instant, zone: ZoneId): List<Pair<Instant, Instant>> {
    require(start < end)
    return buildList {
        var cursor = start
        while (cursor < end) {
            val next = minOf(end, cursor.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant())
            add(cursor to next)
            cursor = next
        }
    }
}
