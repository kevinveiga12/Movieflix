package run.velixir.socialbotpro.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY username COLLATE NOCASE ASC")
    fun all(): Flow<List<Contact>>

    @Query("SELECT COUNT(*) FROM contacts")
    fun count(): Flow<Int>

    @Query("SELECT COUNT(*) FROM contacts WHERE category = :category")
    fun countByCategory(category: String): Flow<Int>

    @Query("SELECT * FROM contacts WHERE username = :username LIMIT 1")
    suspend fun findByUsername(username: String): Contact?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<Contact>): List<Long>

    @Update
    suspend fun update(contact: Contact)

    @Query("DELETE FROM contacts")
    suspend fun clear()

    @Query("SELECT DISTINCT username FROM contacts")
    suspend fun usernames(): List<String>
}

@Dao
interface TemplateDao {
    @Query("SELECT * FROM message_templates ORDER BY updatedAt DESC")
    fun all(): Flow<List<MessageTemplate>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(template: MessageTemplate): Long

    @Query("DELETE FROM message_templates WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface AutomationDao {
    @Query("SELECT * FROM automations ORDER BY updatedAt DESC")
    fun all(): Flow<List<Automation>>

    @Query("SELECT COUNT(*) FROM automations WHERE enabled = 1")
    fun activeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(automation: Automation): Long

    @Query("DELETE FROM automations WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM automations WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): Automation?
}

@Dao
interface ScheduleDao {
    @Query("SELECT * FROM schedules ORDER BY runAt ASC")
    fun all(): Flow<List<Schedule>>

    @Query("SELECT COUNT(*) FROM schedules WHERE status = 'PENDENTE'")
    fun pendingCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(schedule: Schedule): Long

    @Query("UPDATE schedules SET status = :status WHERE id = :id")
    suspend fun setStatus(id: Long, status: String)

    @Query("DELETE FROM schedules WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY timestamp DESC LIMIT 500")
    fun all(): Flow<List<HistoryEntry>>

    @Query("SELECT COUNT(*) FROM history WHERE result = 'SUCESSO'")
    fun successCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM history WHERE result = 'ERRO'")
    fun errorCount(): Flow<Int>

    @Insert
    suspend fun insert(entry: HistoryEntry): Long

    @Query("DELETE FROM history")
    suspend fun clear()
}

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications ORDER BY timestamp DESC LIMIT 200")
    fun all(): Flow<List<AppNotification>>

    @Query("SELECT COUNT(*) FROM notifications WHERE read = 0")
    fun unreadCount(): Flow<Int>

    @Insert
    suspend fun insert(notification: AppNotification): Long

    @Query("UPDATE notifications SET read = 1")
    suspend fun markAllRead()
}

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY connectedAt DESC")
    fun all(): Flow<List<Account>>

    @Query("SELECT * FROM accounts WHERE active = 1 ORDER BY connectedAt DESC LIMIT 1")
    fun activeAccount(): Flow<Account?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: Account): Long

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun delete(id: Long)
}
