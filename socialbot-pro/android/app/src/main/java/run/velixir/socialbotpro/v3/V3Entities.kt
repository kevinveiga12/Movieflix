package run.velixir.socialbotpro.v3

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * ── SOCIAL BOT PRO 3.0 — ENTIDADES ROOM (versão 7) ──────────────────────────
 *
 * Tabelas novas, sem tocar nas existentes. Migração 6→7 apenas cria tabelas.
 */

@Entity(tableName = "v3_session_state")
data class InstagramSessionStateEntity(
    @PrimaryKey val id: Int = 1,
    val state: String = SessionState.NAO_CONECTADO.name,
    val username: String? = null,
    val fullName: String? = null,
    val profilePicUrl: String? = null,
    val detail: String? = null,
    val lastUpdate: Long = 0L,
)

@Entity(tableName = "v3_automations")
data class AutomationV3Entity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val kind: String = V3AutomationKind.PREPARAR_PUBLICACOES.name,
    val category: String = "",
    val settingsJson: String = "",
    val state: String = V3AutomationState.PARADA.name,
    val currentTaskId: Long = 0,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "v3_tasks")
data class AutomationTaskV3Entity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val automationId: Long,
    val position: Int,
    val title: String = "",
    val target: String = "",
    val payload: String = "",
    val status: String = V3TaskStatus.PENDENTE.name,
    val result: String? = null,
    val error: String? = null,
    val attempts: Int = 0,
    val startedAt: Long = 0L,
    val finishedAt: Long = 0L,
)

@Entity(tableName = "v3_events")
data class AutomationEventV3Entity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val automationId: Long,
    val automationName: String,
    val action: String,
    val result: String,
    val detail: String? = null,
    val durationMs: Long = 0L,
)

@Entity(tableName = "v3_media_items")
data class MediaItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    val fileName: String = "",
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val caption: String = "",
    val hashtags: String = "",
    val position: Int = 0,
    val state: String = MediaState.AGUARDANDO.name,
    val result: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "v3_publication_drafts")
data class PublicationDraftEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaItemId: Long,
    val caption: String = "",
    val hashtags: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "v3_publication_queue")
data class PublicationQueueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaItemId: Long,
    val position: Int = 0,
    val state: String = MediaState.AGUARDANDO.name,
    val result: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "v3_message_templates")
data class MessageTemplateV3Entity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val body: String,
    val category: String = "Geral",
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "v3_profile_collections")
data class ProfileCollectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val usernamesJson: String = "[]",
    val note: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
)

@Dao
interface V3SessionDao {
    @Query("SELECT * FROM v3_session_state WHERE id = 1 LIMIT 1")
    fun flow(): Flow<InstagramSessionStateEntity?>

    @Query("SELECT * FROM v3_session_state WHERE id = 1 LIMIT 1")
    suspend fun get(): InstagramSessionStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(state: InstagramSessionStateEntity)
}

@Dao
interface V3AutomationDao {
    @Query("SELECT * FROM v3_automations ORDER BY updatedAt DESC")
    fun all(): Flow<List<AutomationV3Entity>>

    @Query("SELECT * FROM v3_automations WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): AutomationV3Entity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(a: AutomationV3Entity): Long

    @Query("UPDATE v3_automations SET state = :state, currentTaskId = :currentTaskId, lastError = :lastError, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setState(id: Long, state: String, currentTaskId: Long, lastError: String?, updatedAt: Long)

    @Query("DELETE FROM v3_automations WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface V3TaskDao {
    @Query("SELECT * FROM v3_tasks WHERE automationId = :automationId ORDER BY position ASC")
    fun byAutomation(automationId: Long): Flow<List<AutomationTaskV3Entity>>

    @Query("SELECT * FROM v3_tasks WHERE automationId = :automationId ORDER BY position ASC")
    suspend fun byAutomationOnce(automationId: Long): List<AutomationTaskV3Entity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(t: AutomationTaskV3Entity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<AutomationTaskV3Entity>)

    @Query("UPDATE v3_tasks SET status = :status, result = :result, error = :error, finishedAt = :finishedAt WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, result: String?, error: String?, finishedAt: Long)

    @Query("UPDATE v3_tasks SET status = :status, startedAt = :startedAt WHERE id = :id")
    suspend fun setStarted(id: Long, status: String, startedAt: Long)

    @Query("UPDATE v3_tasks SET attempts = attempts + 1 WHERE id = :id")
    suspend fun bumpAttempts(id: Long)

    @Query("DELETE FROM v3_tasks WHERE automationId = :automationId")
    suspend fun deleteByAutomation(automationId: Long)

    @Query("DELETE FROM v3_tasks WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface V3EventDao {
    @Query("SELECT * FROM v3_events ORDER BY timestamp DESC LIMIT 2000")
    fun all(): Flow<List<AutomationEventV3Entity>>

    @Query("SELECT * FROM v3_events ORDER BY timestamp DESC LIMIT 2000")
    suspend fun allOnce(): List<AutomationEventV3Entity>

    @Insert
    suspend fun insert(e: AutomationEventV3Entity): Long

    @Query("DELETE FROM v3_events")
    suspend fun clear()
}

@Dao
interface V3MediaDao {
    @Query("SELECT * FROM v3_media_items ORDER BY position ASC, id ASC")
    fun all(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM v3_media_items ORDER BY position ASC, id ASC")
    suspend fun allOnce(): List<MediaItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(m: MediaItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<MediaItemEntity>)

    @Query("UPDATE v3_media_items SET state = :state, result = :result WHERE id = :id")
    suspend fun setState(id: Long, state: String, result: String?)

    @Query("UPDATE v3_media_items SET caption = :caption, hashtags = :hashtags WHERE id = :id")
    suspend fun setCaption(id: Long, caption: String, hashtags: String)

    @Query("UPDATE v3_media_items SET position = :position WHERE id = :id")
    suspend fun setPosition(id: Long, position: Int)

    @Query("DELETE FROM v3_media_items WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM v3_media_items")
    suspend fun clear()
}

@Dao
interface V3DraftDao {
    @Query("SELECT * FROM v3_publication_drafts ORDER BY updatedAt DESC")
    fun all(): Flow<List<PublicationDraftEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(d: PublicationDraftEntity): Long
}

@Dao
interface V3PublicationQueueDao {
    @Query("SELECT * FROM v3_publication_queue ORDER BY position ASC")
    fun all(): Flow<List<PublicationQueueEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(q: PublicationQueueEntity): Long

    @Query("UPDATE v3_publication_queue SET state = :state, result = :result, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setState(id: Long, state: String, result: String?, updatedAt: Long)
}

@Dao
interface V3MessageTemplateDao {
    @Query("SELECT * FROM v3_message_templates ORDER BY updatedAt DESC")
    fun all(): Flow<List<MessageTemplateV3Entity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(t: MessageTemplateV3Entity): Long

    @Query("DELETE FROM v3_message_templates WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface V3ProfileCollectionDao {
    @Query("SELECT * FROM v3_profile_collections ORDER BY updatedAt DESC")
    fun all(): Flow<List<ProfileCollectionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(c: ProfileCollectionEntity): Long

    @Query("DELETE FROM v3_profile_collections WHERE id = :id")
    suspend fun delete(id: Long)
}
