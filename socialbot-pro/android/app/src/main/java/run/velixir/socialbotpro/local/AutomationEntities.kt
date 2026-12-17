package run.velixir.socialbotpro.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * ── ENTIDADES DO MOTOR DE AUTOMAÇÕES (Room) ─────────────────────────────────
 *
 * Persistência local: configuração, fila, estado e histórico de cada automação.
 * Nada é enviado ao servidor.
 */

@Entity(tableName = "automation_configs")
data class AutomationConfigEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String,
    val orderMode: String = "lista",
    val maxItems: Int = 20,
    val intervalSeconds: Int = 15,
    val maxPerHour: Int = 20,
    val maxPerDay: Int = 60,
    val stopOnError: Boolean = false,
    val messageTemplate: String = "",
    /** Estado persistido: PARADA, EXECUTANDO, PAUSADA, ERRO, CONCLUIDA. */
    val state: String = AutomationState.PARADA.name,
    /** Posição preservada ao pausar (id do item atual). */
    val currentItemId: Long = 0,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "automation_items")
data class AutomationItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val automationId: Long,
    val position: Int,
    val targetUsername: String = "",
    val contentRef: String = "",
    val message: String = "",
    val status: String = ItemStatus.PENDENTE.name,
    val result: String? = null,
    val error: String? = null,
    val attempts: Int = 0,
    val startedAt: Long = 0,
    val finishedAt: Long = 0,
)

@Entity(tableName = "automation_events")
data class AutomationEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val automationId: Long,
    val automationName: String,
    val action: String,
    val result: String,
    val detail: String? = null,
    val durationMs: Long = 0,
    val recoveryAttempts: Int = 0,
)

@Dao
interface AutomationConfigDao {
    @Query("SELECT * FROM automation_configs ORDER BY updatedAt DESC")
    fun all(): Flow<List<AutomationConfigEntity>>

    @Query("SELECT * FROM automation_configs WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): AutomationConfigEntity?

    @Query("SELECT * FROM automation_configs WHERE id = :id LIMIT 1")
    fun byIdFlow(id: Long): Flow<AutomationConfigEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(config: AutomationConfigEntity): Long

    @Query("UPDATE automation_configs SET state = :state, currentItemId = :currentItemId, lastError = :lastError, updatedAt = :updatedAt WHERE id = :id")
    suspend fun setState(id: Long, state: String, currentItemId: Long, lastError: String?, updatedAt: Long)

    @Query("DELETE FROM automation_configs WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface AutomationItemDao {
    @Query("SELECT * FROM automation_items WHERE automationId = :automationId ORDER BY position ASC")
    fun byAutomation(automationId: Long): Flow<List<AutomationItemEntity>>

    @Query("SELECT * FROM automation_items WHERE automationId = :automationId ORDER BY position ASC")
    suspend fun byAutomationOnce(automationId: Long): List<AutomationItemEntity>

    @Query("SELECT * FROM automation_items WHERE automationId = :automationId AND status IN ('PENDENTE','EXECUTANDO') ORDER BY position ASC LIMIT 1")
    suspend fun nextPending(automationId: Long): AutomationItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: AutomationItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<AutomationItemEntity>)

    @Query("UPDATE automation_items SET status = :status, result = :result, error = :error, finishedAt = :finishedAt WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, result: String?, error: String?, finishedAt: Long)

    @Query("UPDATE automation_items SET status = :status, startedAt = :startedAt WHERE id = :id")
    suspend fun setStarted(id: Long, status: String, startedAt: Long)

    @Query("UPDATE automation_items SET attempts = attempts + 1 WHERE id = :id")
    suspend fun bumpAttempts(id: Long)

    @Query("UPDATE automation_items SET status = 'PENDENTE', result = NULL, error = NULL, finishedAt = 0 WHERE automationId = :automationId AND status IN ('FALHA','CANCELADA')")
    suspend fun resetFailed(automationId: Long)

    @Query("DELETE FROM automation_items WHERE automationId = :automationId")
    suspend fun deleteByAutomation(automationId: Long)

    @Query("DELETE FROM automation_items WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface AutomationEventDao {
    @Query("SELECT * FROM automation_events ORDER BY timestamp DESC LIMIT 1000")
    fun all(): Flow<List<AutomationEventEntity>>

    @Query("SELECT * FROM automation_events ORDER BY timestamp DESC LIMIT 1000")
    suspend fun allOnce(): List<AutomationEventEntity>

    @Insert
    suspend fun insert(event: AutomationEventEntity): Long

    @Query("DELETE FROM automation_events")
    suspend fun clear()
}
