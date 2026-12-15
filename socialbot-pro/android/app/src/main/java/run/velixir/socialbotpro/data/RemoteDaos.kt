package run.velixir.socialbotpro.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface IgAccountDao {
    @Query("SELECT * FROM ig_account WHERE id = 'active' LIMIT 1")
    fun active(): Flow<IgAccount?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: IgAccount)

    @Query("DELETE FROM ig_account")
    suspend fun clear()
}

@Dao
interface IgPostDao {
    @Query("SELECT * FROM ig_posts ORDER BY timestamp DESC")
    fun all(): Flow<List<IgPost>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(posts: List<IgPost>)

    @Query("DELETE FROM ig_posts")
    suspend fun clear()
}

@Dao
interface RemoteAutomationDao {
    @Query("SELECT * FROM remote_automations ORDER BY updatedAt DESC")
    fun all(): Flow<List<RemoteAutomation>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<RemoteAutomation>)

    @Query("DELETE FROM remote_automations")
    suspend fun clear()
}

@Dao
interface RemoteQueueDao {
    @Query("SELECT * FROM remote_queues ORDER BY updatedAt DESC")
    fun all(): Flow<List<RemoteQueue>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(queue: RemoteQueue)

    @Query("DELETE FROM remote_queues WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM remote_queues")
    suspend fun clear()
}

@Dao
interface RemoteScheduleDao {
    @Query("SELECT * FROM remote_schedules ORDER BY runAt ASC")
    fun all(): Flow<List<RemoteSchedule>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<RemoteSchedule>)

    @Query("DELETE FROM remote_schedules")
    suspend fun clear()
}

@Dao
interface RemoteHistoryDao {
    @Query("SELECT * FROM remote_history ORDER BY timestamp DESC LIMIT 500")
    fun all(): Flow<List<RemoteHistory>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<RemoteHistory>)

    @Query("DELETE FROM remote_history")
    suspend fun clear()
}
