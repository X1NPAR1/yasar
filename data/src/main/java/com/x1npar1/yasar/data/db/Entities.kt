package com.x1npar1.yasar.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    /** Conversation the message belongs to; the id is the start time of that conversation. */
    @ColumnInfo(defaultValue = "0") val conversationId: Long = 0,
)

/** One row of the conversation list. */
data class ConversationSummary(
    val conversationId: Long,
    val startedAt: Long,
    val lastAt: Long,
    val title: String,
    val count: Int,
)

@Entity(tableName = "task_log")
data class TaskLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val command: String,
    val steps: Int,
    val success: Boolean,
    val summary: String,
    val durationMs: Long,
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "macros")
data class MacroEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trigger: String,
    val instructions: String,
    val enabled: Boolean = true,
)

@Entity(tableName = "aliases")
data class AliasEntity(
    @PrimaryKey val alias: String,
    val contactName: String,
    val phone: String? = null,
)

@Entity(tableName = "memory")
data class MemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fact: String,
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "usage_events")
data class UsageEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val provider: String,
    val model: String,
    val inputTokens: Int,
    val outputTokens: Int,
    val success: Boolean,
    val error: String? = null,
    val failoverFrom: String? = null,
    val screenLayer: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
)

@Dao
interface MessageDao {
    @Query("SELECT * FROM messages ORDER BY timestamp DESC LIMIT :limit")
    fun recent(limit: Int = 200): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp DESC LIMIT :limit")
    fun inConversation(
        conversationId: Long,
        limit: Int = 200,
    ): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestamp DESC LIMIT :limit")
    suspend fun lastOf(
        conversationId: Long,
        limit: Int,
    ): List<MessageEntity>

    @Query("SELECT MAX(conversationId) FROM messages")
    suspend fun latestConversation(): Long?

    @Query(
        """SELECT conversationId, MIN(timestamp) AS startedAt, MAX(timestamp) AS lastAt, COUNT(*) AS count,
           (SELECT m2.text FROM messages m2 WHERE m2.conversationId = messages.conversationId AND m2.role = 'user'
            ORDER BY m2.timestamp LIMIT 1) AS title
           FROM messages GROUP BY conversationId ORDER BY lastAt DESC LIMIT 100""",
    )
    fun conversations(): Flow<List<ConversationSummary>>

    @Query("DELETE FROM messages WHERE conversationId = :conversationId")
    suspend fun deleteConversation(conversationId: Long)

    @Insert
    suspend fun insert(m: MessageEntity)

    @Query("DELETE FROM messages WHERE timestamp < :before")
    suspend fun deleteOlderThan(before: Long)

    @Query("DELETE FROM messages")
    suspend fun clear()
}

@Dao
interface TaskLogDao {
    @Query("SELECT * FROM task_log ORDER BY timestamp DESC LIMIT 100")
    fun recent(): Flow<List<TaskLogEntity>>

    @Insert
    suspend fun insert(t: TaskLogEntity)

    @Query("DELETE FROM task_log")
    suspend fun clear()
}

@Dao
interface MacroDao {
    @Query("SELECT * FROM macros ORDER BY trigger")
    fun all(): Flow<List<MacroEntity>>

    @Query("SELECT * FROM macros WHERE enabled = 1")
    suspend fun enabled(): List<MacroEntity>

    @Upsert
    suspend fun upsert(m: MacroEntity)

    @Query("DELETE FROM macros WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface AliasDao {
    @Query("SELECT * FROM aliases ORDER BY alias")
    fun all(): Flow<List<AliasEntity>>

    @Query("SELECT * FROM aliases WHERE alias = :alias LIMIT 1")
    suspend fun find(alias: String): AliasEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(a: AliasEntity)

    @Query("DELETE FROM aliases WHERE alias = :alias")
    suspend fun delete(alias: String)
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory ORDER BY timestamp DESC")
    suspend fun all(): List<MemoryEntity>

    @Query("SELECT * FROM memory ORDER BY timestamp DESC")
    fun observe(): Flow<List<MemoryEntity>>

    @Insert
    suspend fun insert(m: MemoryEntity)

    @Query("DELETE FROM memory WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM memory")
    suspend fun clear()
}

@Dao
interface UsageDao {
    @Insert
    suspend fun insert(e: UsageEventEntity)

    @Query("SELECT * FROM usage_events WHERE timestamp >= :since ORDER BY timestamp DESC")
    fun since(since: Long): Flow<List<UsageEventEntity>>

    @Query("SELECT COUNT(*) FROM usage_events WHERE timestamp >= :since")
    suspend fun countSince(since: Long): Int

    @Query("DELETE FROM usage_events")
    suspend fun clear()
}
