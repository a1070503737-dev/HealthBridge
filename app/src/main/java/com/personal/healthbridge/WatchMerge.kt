package com.personal.healthbridge

import androidx.health.connect.client.records.HeartRateRecord
import java.time.Instant

// Samsung can report the same beat with a different sub-second timestamp.
// Keep all Samsung points unchanged. Fill uncovered seconds from Health Services.
internal fun withWatch(primary: List<Candidate>, watch: List<Pulse>): List<Candidate> {
    if (watch.isEmpty()) return primary
    val samples = sortedMapOf<Instant, Long>()
    val occupied = hashSetOf<Long>()
    primary.forEach { bucket ->
        (bucket.record(0) as HeartRateRecord).samples.forEach {
            samples[it.time] = it.beatsPerMinute
            occupied.add(it.time.epochSecond)
        }
    }
    for (point in watch.sortedBy { it.ms }) {
        val time = Instant.ofEpochMilli(point.ms)
        if (occupied.add(time.epochSecond)) samples[time] = point.bpm.toLong()
    }
    return heartBuckets(samples)
}

internal fun mergeWatchHour(hour: Instant, saved: HeartRateRecord?, batch: List<Pulse>): List<Candidate> {
    val until = hour.plusSeconds(3600)
    require(batch.isNotEmpty() && batch.all { Instant.ofEpochMilli(it.ms) in Window(hour, until) })
    val samples = saved?.samples.orEmpty()
    ensure(samples.all { it.time >= hour && it.time < until }, "HC_HOUR", "旧心率小时边界异常，已暂停。")
    return withWatch(heartBuckets(samples.associate { it.time to it.beatsPerMinute }), batch)
}
