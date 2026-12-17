package com.personal.healthbridge

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Entity
data class Mapping(
    @PrimaryKey val clientId: String,
    val day: String,
    val zone: String,
    val startMs: Long,
    val endMs: Long,
    val steps: Long,
    val version: Long,
    val verifiedAt: Long
) {
    fun entry() = Entry(Slot(Instant.ofEpochMilli(startMs), Instant.ofEpochMilli(endMs), steps), version)
}

@Entity
data class Event(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long = System.currentTimeMillis(),
    val action: String,
    val code: String
)

@Dao
interface Ledger {
    @Query("SELECT * FROM Mapping WHERE day = :date OR (startMs < :end AND endMs > :start)")
    suspend fun find(date: String, start: Long, end: Long): List<Mapping>

    @Query("SELECT MAX(verifiedAt) FROM Mapping")
    fun lastVerified(): Flow<Long?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(rows: List<Mapping>)

    @Query("DELETE FROM Mapping")
    suspend fun reset()

    @Insert
    suspend fun add(event: Event)

    @Query("DELETE FROM Event WHERE id NOT IN (SELECT id FROM Event ORDER BY id DESC LIMIT 50)")
    suspend fun trim()

    @Query("SELECT * FROM Event ORDER BY id DESC LIMIT 50")
    fun events(): Flow<List<Event>>
}

@Database(entities = [Mapping::class, Event::class], version = 1)
abstract class BridgeDatabase : RoomDatabase() {
    abstract fun ledger(): Ledger
    companion object {
        @Volatile private var instance: BridgeDatabase? = null
        fun get(context: Context): BridgeDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, BridgeDatabase::class.java,
                "bridge.db").build().also { instance = it }
        }
    }
}
