package com.regentslabs.mobile.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/**
 * Encrypted chat thread envelope stored in Room. The `encryptedPayload` column is sealed
 * via Tink Android Keystore AEAD before persistence so SQLite never stores plaintext chats.
 */
@Entity(tableName = "chat_threads")
data class ChatThreadEntity(
    @PrimaryKey val id: String,
    val encryptedPayload: String,
    val pinned: Boolean,
    val updatedAtEpochMs: Long,
)

/**
 * Local private memory markdown files (`USER.md` and `MEMORY.md`), matching Regents iOS 3.0.
 */
@Entity(tableName = "local_memory_docs")
data class LocalMemoryEntity(
    @PrimaryKey val key: String, // "USER.md" | "MEMORY.md"
    val encryptedContent: String,
    val updatedAtEpochMs: Long,
)

/**
 * Plaintext payload structure serialized and Tink-encrypted before storing inside [RampSubmissionEntity].
 */
@Serializable
data class RampSubmissionPayload(
    val rampId: String,
    val direction: String,
    val amountMicroUnits: Long,
    val status: String,
    val txHash: String?,
)

/**
 * Encrypted onramp / offramp session receipt cache for offline reconciliation.
 * Sensitive financial fields (`direction`, `amountMicroUnits`, `status`, `txHash`) are sealed
 * with Tink AEAD inside `encryptedPayload` so SQLite never stores plaintext financial metadata.
 */
@Entity(tableName = "ramp_submissions")
data class RampSubmissionEntity(
    @PrimaryKey val rampId: String,
    val encryptedPayload: String,
    val updatedAtEpochMs: Long,
)

/**
 * Historical Android process exit diagnostics (`ApplicationExitInfo` / OOM / LMK events).
 */
@Entity(tableName = "exit_diagnostics")
data class ExitDiagnosticEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMs: Long,
    val reasonCode: Int,
    val reasonLabel: String,
    val pssKb: Long,
    val rssKb: Long,
    val description: String,
)

@Dao
interface ChatThreadDao {
    @Query("SELECT * FROM chat_threads ORDER BY pinned DESC, updatedAtEpochMs DESC")
    fun observeAll(): Flow<List<ChatThreadEntity>>

    @Query("SELECT * FROM chat_threads ORDER BY pinned DESC, updatedAtEpochMs DESC")
    suspend fun getAll(): List<ChatThreadEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ChatThreadEntity)

    @Query("DELETE FROM chat_threads WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM chat_threads")
    suspend fun clearAll()
}

@Dao
interface LocalMemoryDao {
    @Query("SELECT * FROM local_memory_docs")
    fun observeAll(): Flow<List<LocalMemoryEntity>>

    @Query("SELECT * FROM local_memory_docs WHERE `key` = :key LIMIT 1")
    suspend fun getByKey(key: String): LocalMemoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LocalMemoryEntity)
}

@Dao
interface RampSubmissionDao {
    @Query("SELECT * FROM ramp_submissions ORDER BY updatedAtEpochMs DESC LIMIT 50")
    fun observeRecent(): Flow<List<RampSubmissionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RampSubmissionEntity)
}

@Dao
interface ExitDiagnosticDao {
    @Query("SELECT * FROM exit_diagnostics ORDER BY timestampMs DESC LIMIT 30")
    fun observeRecent(): Flow<List<ExitDiagnosticEntity>>

    @Query("SELECT COUNT(*) FROM exit_diagnostics WHERE timestampMs = :timestampMs AND reasonCode = :reasonCode")
    suspend fun countMatching(timestampMs: Long, reasonCode: Int): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entity: ExitDiagnosticEntity)

    @Query("DELETE FROM exit_diagnostics")
    suspend fun clearAll()
}

@Database(
    entities = [
        ChatThreadEntity::class,
        LocalMemoryEntity::class,
        RampSubmissionEntity::class,
        ExitDiagnosticEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class RegentsDatabase : RoomDatabase() {
    abstract fun chatThreadDao(): ChatThreadDao
    abstract fun localMemoryDao(): LocalMemoryDao
    abstract fun rampSubmissionDao(): RampSubmissionDao
    abstract fun exitDiagnosticDao(): ExitDiagnosticDao

    companion object {
        /**
         * Safe non-destructive migration from schema v1 -> v2:
         * preserves all encrypted `chat_threads`, `local_memory_docs`, and `exit_diagnostics` tables,
         * and replaces plaintext `ramp_submissions` cache columns with the Tink-sealed `encryptedPayload` schema.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ramp_submissions_v2` (
                        `rampId` TEXT NOT NULL,
                        `encryptedPayload` TEXT NOT NULL,
                        `updatedAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`rampId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE IF EXISTS `ramp_submissions`")
                db.execSQL("ALTER TABLE `ramp_submissions_v2` RENAME TO `ramp_submissions`")
            }
        }

        fun build(context: Context): RegentsDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                RegentsDatabase::class.java,
                "regents_mobile_v3.db",
            )
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
