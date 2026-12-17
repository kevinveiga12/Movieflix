package run.velixir.socialbotpro.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import run.velixir.socialbotpro.local.LocalTask
import run.velixir.socialbotpro.local.LocalActionLog
import run.velixir.socialbotpro.local.LocalTaskDao
import run.velixir.socialbotpro.local.LocalActionLogDao
import run.velixir.socialbotpro.local.LocalProfile
import run.velixir.socialbotpro.local.LocalFollowerSnapshot
import run.velixir.socialbotpro.local.LocalMessageLog
import run.velixir.socialbotpro.local.LocalProfileDao
import run.velixir.socialbotpro.local.LocalFollowerSnapshotDao
import run.velixir.socialbotpro.local.LocalMessageLogDao
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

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
        LocalProfile::class,
        LocalFollowerSnapshot::class,
        LocalMessageLog::class,
    ],
    version = 4,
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
    abstract fun localProfile(): LocalProfileDao
    abstract fun localFollowerSnapshots(): LocalFollowerSnapshotDao
    abstract fun localMessageLog(): LocalMessageLogDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        /** 3 → 4: tabelas novas do Social Bot PRO 2.0 (perfil, snapshots, mensagens). */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `local_profile` (" +
                        "`id` INTEGER NOT NULL, `username` TEXT, `fullName` TEXT, " +
                        "`followers` INTEGER, `following` INTEGER, `posts` INTEGER, " +
                        "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `local_follower_snapshots` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `kind` TEXT NOT NULL, " +
                        "`usernamesJson` TEXT NOT NULL, `count` INTEGER NOT NULL, " +
                        "`capturedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `local_message_log` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `username` TEXT NOT NULL, " +
                        "`body` TEXT NOT NULL, `status` TEXT NOT NULL, `error` TEXT, " +
                        "`createdAt` INTEGER NOT NULL)",
                )
            }
        }

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "socialbot.db",
                ).addMigrations(MIGRATION_3_4).build().also { instance = it }
            }
    }
}
