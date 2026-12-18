package com.personal.healthbridge

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.Base64

// Watch: unsent values. Phone: watch-only provenance for later Samsung corrections.
internal class PulseStore(context: Context) : SQLiteOpenHelper(context, "pulses.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE pulses(ms INTEGER PRIMARY KEY, bpm INTEGER NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    fun put(items: List<Pulse>, cutoff: Long) = writableDatabase.run {
        beginTransaction()
        try {
            compileStatement("INSERT OR REPLACE INTO pulses VALUES(?,?)").use { sql ->
                for (p in items) {
                    sql.bindLong(1, p.ms)
                    sql.bindLong(2, p.bpm.toLong())
                    sql.executeInsert()
                }
            }
            delete("pulses", "ms < ?", arrayOf(cutoff.toString()))
            setTransactionSuccessful()
        } finally { endTransaction() }
    }

    fun read(start: Long, end: Long, limit: Int = Int.MAX_VALUE): List<Pulse> =
        readableDatabase.rawQuery("SELECT ms,bpm FROM pulses WHERE ms>=? AND ms<? ORDER BY ms LIMIT ?",
            arrayOf(start.toString(), end.toString(), limit.toString())).use { rows ->
            buildList { while (rows.moveToNext()) add(Pulse(rows.getLong(0), rows.getInt(1))) }
        }

    fun ack(batch: List<Pulse>) = writableDatabase.run {
        beginTransaction()
        try {
            compileStatement("DELETE FROM pulses WHERE ms=? AND bpm=?").use { sql ->
                for (p in batch) {
                    sql.bindLong(1, p.ms)
                    sql.bindLong(2, p.bpm.toLong())
                    sql.executeUpdateDelete()
                }
            }
            setTransactionSuccessful()
        } finally { endTransaction() }
    }

    fun clear() { writableDatabase.delete("pulses", null, null) }
}

internal class LinkPrefs(ctx: Context) {
    val prefs = ctx.getSharedPreferences("watch-link", Context.MODE_PRIVATE)
    val address get() = prefs.getString("peer", null)
    val key get() = prefs.getString("secret", null)?.let { Base64.getDecoder().decode(it) }
    fun bind(peer: String, secret: ByteArray) {
        check(prefs.edit().putString("peer", peer)
            .putString("secret", Base64.getEncoder().encodeToString(secret)).commit())
    }
}
