package run.velixir.socialbotpro.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import run.velixir.socialbotpro.local.LocalTask
import run.velixir.socialbotpro.local.LocalActionLog
import run.velixir.socialbotpro.local.LocalTaskDao
import run.velixir.socialbotpro.local.LocalActionLogDao

@Database(
    entities = [
        Contact::class,
        MessageTemplate::class,
        Automation::class,
        Schedule::class,
        HistoryEntry::class,
        AppNotification::class,
        Account::class,
        IgAccount::class,
        IgPost::class,
        RemoteAutomation::class,
        RemoteQueue::class,
        RemoteSchedule::class,
        RemoteHistory::class,
        LocalTask::class,
        LocalActionLog::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun contacts(): ContactDao
    abstract fun templates(): TemplateDao
    abstract fun automations(): AutomationDao
    abstract fun schedules(): ScheduleDao
    abstract fun history(): HistoryDao
    abstract fun notifications(): NotificationDao
    abstract fun accounts(): AccountDao
    abstract fun igAccount(): IgAccountDao
    abstract fun igPosts(): IgPostDao
    abstract fun remoteAutomations(): RemoteAutomationDao
    abstract fun remoteQueues(): RemoteQueueDao
    abstract fun remoteSchedules(): RemoteScheduleDao
    abstract fun remoteHistory(): RemoteHistoryDao
    abstract fun localTasks(): LocalTaskDao
    abstract fun localActionLog(): LocalActionLogDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "socialbot.db",
                ).fallbackToDestructiveMigration().build().also { instance = it }
            }
    }
}
