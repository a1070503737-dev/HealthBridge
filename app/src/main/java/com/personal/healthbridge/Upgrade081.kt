package com.personal.healthbridge

import android.content.Context
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

// 0.8.0 used a private staging database and a separate pairing file.
// Run on Room's opening thread, including when the first launch is a worker.
internal class Upgrade081(private val app: Context) : RoomDatabase.Callback() {
    override fun onOpen(db: SupportSQLiteDatabase) {
        val state = app.getSharedPreferences("upgrade-081", Context.MODE_PRIVATE)
        if (state.getBoolean("finished", false)) return
        val old = app.getSharedPreferences("watch-link", Context.MODE_PRIVATE)
        val last = old.getLong("latest", 0L)
        if (last > 0 && !state.edit().putLong("through", last).commit()) return
        db.execSQL("DELETE FROM SyncStatus WHERE metric = 'WATCH'")
        val cache = "pulses.db"
        app.deleteDatabase(cache)
        if (app.deleteSharedPreferences("watch-link") && !app.getDatabasePath(cache).exists()) {
            state.edit().putBoolean("finished", true).apply()
        }
    }
}

// Protect already verified samples in mixed 0.8.0 hours. Only amend a matching
// HealthLink record being refreshed from Samsung. Never import another origin
// or recreate a missing record from a cache. Samsung corrections win by second.
internal fun protectHistory(incoming: List<Candidate>, own: Map<String, Record>, through: Long): List<Candidate> {
    if (through <= 0L) return incoming
    return incoming.map { item ->
        val old = own[item.id] as? HeartRateRecord ?: return@map item
        if (old.startTime.toEpochMilli() > through) return@map item
        val next = item.record(0) as HeartRateRecord
        val hour = next.startTime.epochSecond / 3600
        val seconds = next.samples.mapTo(hashSetOf()) { it.time.epochSecond }
        val keep = old.samples.filter {
            it.time.toEpochMilli() <= through && it.time.epochSecond / 3600 == hour &&
                it.time.epochSecond !in seconds
        }
        if (keep.isEmpty()) item
        else heartBuckets((next.samples + keep).associate { it.time to it.beatsPerMinute }).single()
    }
}
