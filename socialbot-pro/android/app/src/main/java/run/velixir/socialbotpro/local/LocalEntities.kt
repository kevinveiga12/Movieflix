package run.velixir.socialbotpro.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * ── MODELOS DO MODO INSTAGRAM LOCAL ─────────────────────────────────────────
 *
 * Tarefas e histórico ficam no Room local do aparelho. Nenhum dado é enviado
 * ao servidor e nenhuma credencial do Instagram é armazenada aqui.
 */

@Entity(tableName = "local_tasks")
data class LocalTask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val targetUsername: String = "",
    val message: String = "",
    val status: String = LocalTaskStatus.PENDENTE.name,
    val requiresConfirmation: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val startedAt: Long = 0L,
    val finishedAt: Long = 0L,
    val error: String? = null,
    val attempts: Int = 0,
)

@Entity(tableName = "local_action_log")
data class LocalActionLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val action: String,
    val result: String,
    val detail: String? = null,
)

/** Perfil capturado da tela do Instagram (dados visíveis, nunca inventados). */
@Entity(tableName = "local_profile")
data class LocalProfile(
    @PrimaryKey val id: Int = 1,
    val username: String? = null,
    val fullName: String? = null,
    val followers: Int? = null,
    val following: Int? = null,
    val posts: Int? = null,
    val bio: String? = null,
    val profilePicUrl: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** Lista de seguidores/seguindo capturada da tela (snapshot para comparação). */
@Entity(tableName = "local_follower_snapshots")
data class LocalFollowerSnapshot(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** "followers" ou "following". */
    val kind: String,
    val usernamesJson: String,
    val count: Int,
    val capturedAt: Long = System.currentTimeMillis(),
)

/** Registro de mensagens preparadas/enviadas pelo modo local. */
@Entity(tableName = "local_message_log")
data class LocalMessageLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val username: String,
    val body: String,
    /** PREPARADA, ENVIADA, FALHA, CANCELADA. */
    val status: String = "PREPARADA",
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface LocalProfileDao {
    @Query("SELECT * FROM local_profile WHERE id = 1 LIMIT 1")
    fun get(): Flow<LocalProfile?>

    @Query("SELECT * FROM local_profile WHERE id = 1 LIMIT 1")
    suspend fun getOnce(): LocalProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: LocalProfile)
}

@Dao
interface LocalFollowerSnapshotDao {
    @Query("SELECT * FROM local_follower_snapshots WHERE kind = :kind ORDER BY capturedAt DESC LIMIT 20")
    fun byKind(kind: String): Flow<List<LocalFollowerSnapshot>>

    @Query("SELECT * FROM local_follower_snapshots WHERE kind = :kind ORDER BY capturedAt DESC LIMIT 1")
    suspend fun latest(kind: String): LocalFollowerSnapshot?

    @Insert
    suspend fun insert(snapshot: LocalFollowerSnapshot): Long

    @Query("DELETE FROM local_follower_snapshots WHERE kind = :kind")
    suspend fun clearKind(kind: String)
}

@Dao
interface LocalMessageLogDao {
    @Query("SELECT * FROM local_message_log ORDER BY createdAt DESC LIMIT 300")
    fun all(): Flow<List<LocalMessageLog>>

    @Insert
    suspend fun insert(log: LocalMessageLog): Long

    @Query("UPDATE local_message_log SET status = :status, error = :error WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, error: String?)

    @Query("DELETE FROM local_message_log")
    suspend fun clear()
}

@Dao
interface LocalTaskDao {
    @Query("SELECT * FROM local_tasks ORDER BY createdAt DESC LIMIT 200")
    fun all(): Flow<List<LocalTask>>

    @Query("SELECT * FROM local_tasks WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): LocalTask?

    @Query("SELECT * FROM local_tasks WHERE status IN ('PENDENTE','CONFIRMADA') ORDER BY createdAt ASC LIMIT 1")
    suspend fun nextPending(): LocalTask?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: LocalTask): Long

    @Query("UPDATE local_tasks SET status = :status, error = :error, finishedAt = :finishedAt WHERE id = :id")
    suspend fun setStatus(id: Long, status: String, error: String?, finishedAt: Long)

    @Query("UPDATE local_tasks SET status = :status WHERE id = :id")
    suspend fun setStatusOnly(id: Long, status: String)

    @Query("UPDATE local_tasks SET attempts = attempts + 1 WHERE id = :id")
    suspend fun bumpAttempts(id: Long)

    @Query("DELETE FROM local_tasks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM local_tasks")
    suspend fun clear()
}

@Dao
interface LocalActionLogDao {
    @Query("SELECT * FROM local_action_log ORDER BY timestamp DESC LIMIT 500")
    fun all(): Flow<List<LocalActionLog>>

    @Query("SELECT timestamp FROM local_action_log WHERE result = 'SUCESSO' ORDER BY timestamp DESC LIMIT 200")
    suspend fun recentSuccessTimestamps(): List<Long>

    @Insert
    suspend fun insert(log: LocalActionLog): Long

    @Query("DELETE FROM local_action_log")
    suspend fun clear()
}
