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
    val code: String,
    @ColumnInfo(defaultValue = "''") val diagnostic: String = ""
)

@Entity
data class SyncStatus(
    @PrimaryKey val metric: String,
    val attempted: Long,
    val cursor: Long,
    val written: Int,
    val skipped: Int,
    val result: String,
    val detail: String,
    val diagnostic: String
)

@Dao
interface Ledger {
    @Query("SELECT * FROM SyncStatus")
    fun statuses(): Flow<List<SyncStatus>>

    @Query("SELECT * FROM SyncStatus WHERE metric = :metric")
    suspend fun previous(metric: String): SyncStatus?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun report(item: SyncStatus)

    @Query("DELETE FROM SyncStatus WHERE metric = :metric")
    suspend fun forget(metric: String)

    @Query("SELECT * FROM Mapping WHERE day = :date OR (startMs < :end AND endMs > :start)")
    suspend fun find(date: String, start: Long, end: Long): List<Mapping>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(rows: List<Mapping>)

    @Query("DELETE FROM Mapping")
    suspend fun reset()

    @Insert
    suspend fun add(event: Event)

    @Query("DELETE FROM Event WHERE id NOT IN (SELECT id FROM Event ORDER BY id DESC LIMIT 50)")
    suspend fun trim()

    @Transaction
    suspend fun log(event: Event) {
        add(event)
        trim()
    }

    @Query("SELECT * FROM Event ORDER BY id DESC LIMIT 50")
    fun events(): Flow<List<Event>>
}

@Database(entities = [Mapping::class, Event::class, SyncStatus::class], version = 2)
abstract class BridgeDatabase : RoomDatabase() {
    abstract fun ledger(): Ledger
    companion object {
        @Volatile private var instance: BridgeDatabase? = null
        fun get(context: Context): BridgeDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, BridgeDatabase::class.java,
                "bridge.db").addMigrations(object : androidx.room.migration.Migration(1, 2) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE Event ADD COLUMN diagnostic TEXT NOT NULL DEFAULT ''")
                        db.execSQL("""CREATE TABLE IF NOT EXISTS SyncStatus (
                            metric TEXT NOT NULL PRIMARY KEY, attempted INTEGER NOT NULL,
                            cursor INTEGER NOT NULL, written INTEGER NOT NULL, skipped INTEGER NOT NULL,
                            result TEXT NOT NULL, detail TEXT NOT NULL, diagnostic TEXT NOT NULL)""")
                    }
                }).addCallback(Upgrade081(context.applicationContext)).build().also { instance = it }
        }
    }
}
