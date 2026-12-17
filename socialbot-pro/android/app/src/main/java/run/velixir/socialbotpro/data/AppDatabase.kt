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
import run.velixir.socialbotpro.local.AutomationConfigEntity
import run.velixir.socialbotpro.local.AutomationItemEntity
import run.velixir.socialbotpro.local.AutomationEventEntity
import run.velixir.socialbotpro.local.AutomationConfigDao
import run.velixir.socialbotpro.local.AutomationItemDao
import run.velixir.socialbotpro.local.AutomationEventDao
import run.velixir.socialbotpro.v3.InstagramSessionStateEntity
import run.velixir.socialbotpro.v3.AutomationV3Entity
import run.velixir.socialbotpro.v3.AutomationTaskV3Entity
import run.velixir.socialbotpro.v3.AutomationEventV3Entity
import run.velixir.socialbotpro.v3.MediaItemEntity
import run.velixir.socialbotpro.v3.PublicationDraftEntity
import run.velixir.socialbotpro.v3.PublicationQueueEntity
import run.velixir.socialbotpro.v3.MessageTemplateV3Entity
import run.velixir.socialbotpro.v3.ProfileCollectionEntity
import run.velixir.socialbotpro.v3.V3SessionDao
import run.velixir.socialbotpro.v3.V3AutomationDao
import run.velixir.socialbotpro.v3.V3TaskDao
import run.velixir.socialbotpro.v3.V3EventDao
import run.velixir.socialbotpro.v3.V3MediaDao
import run.velixir.socialbotpro.v3.V3DraftDao
import run.velixir.socialbotpro.v3.V3PublicationQueueDao
import run.velixir.socialbotpro.v3.V3MessageTemplateDao
import run.velixir.socialbotpro.v3.V3ProfileCollectionDao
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
        AutomationConfigEntity::class,
        AutomationItemEntity::class,
        AutomationEventEntity::class,
        InstagramSessionStateEntity::class,
        AutomationV3Entity::class,
        AutomationTaskV3Entity::class,
        AutomationEventV3Entity::class,
        MediaItemEntity::class,
        PublicationDraftEntity::class,
        PublicationQueueEntity::class,
        MessageTemplateV3Entity::class,
        ProfileCollectionEntity::class,
    ],
    version = 7,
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
    abstract fun automationConfigs(): AutomationConfigDao
    abstract fun automationItems(): AutomationItemDao
    abstract fun automationEvents(): AutomationEventDao
    abstract fun v3Session(): V3SessionDao
    abstract fun v3Automations(): V3AutomationDao
    abstract fun v3Tasks(): V3TaskDao
    abstract fun v3Events(): V3EventDao
    abstract fun v3Media(): V3MediaDao
    abstract fun v3Drafts(): V3DraftDao
    abstract fun v3PublicationQueue(): V3PublicationQueueDao
    abstract fun v3MessageTemplates(): V3MessageTemplateDao
    abstract fun v3ProfileCollections(): V3ProfileCollectionDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        /**
         * 1 → 2: tabelas remotas (espelho do backend) e conta do Instagram.
         * Antes da 2.0 o banco usava fallbackToDestructiveMigration(); quem
         * atualizava de 1.x para 2.x perdia o caminho de migração e o Room
         * lançava IllegalStateException ao abrir o banco (app fechava na hora).
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ig_account` (" +
                        "`id` TEXT NOT NULL, `igUserId` TEXT NOT NULL, `username` TEXT NOT NULL, " +
                        "`name` TEXT, `profilePictureUrl` TEXT, `followersCount` INTEGER, " +
                        "`followsCount` INTEGER, `mediaCount` INTEGER, `connectedAt` TEXT NOT NULL, " +
                        "`expiresAt` INTEGER NOT NULL, `tokenStatus` TEXT NOT NULL, " +
                        "`lastSyncAt` TEXT, `lastSyncError` TEXT, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ig_posts` (" +
                        "`id` TEXT NOT NULL, `caption` TEXT, `mediaType` TEXT, `mediaUrl` TEXT, " +
                        "`thumbnailUrl` TEXT, `permalink` TEXT, `timestamp` TEXT, " +
                        "`likeCount` INTEGER, `commentsCount` INTEGER, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `remote_automations` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `type` TEXT NOT NULL, " +
                        "`enabled` INTEGER NOT NULL, `keywords` TEXT NOT NULL, `matchMode` TEXT NOT NULL, " +
                        "`replyText` TEXT NOT NULL, `privateReplyText` TEXT NOT NULL, " +
                        "`intervalSeconds` INTEGER NOT NULL, `startTime` TEXT NOT NULL, " +
                        "`endTime` TEXT NOT NULL, `maxTasks` INTEGER NOT NULL, " +
                        "`updatedAt` TEXT NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `remote_queues` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `captionMode` TEXT NOT NULL, " +
                        "`singleCaption` TEXT NOT NULL, `captionBank` TEXT NOT NULL, " +
                        "`status` TEXT NOT NULL, `currentIndex` INTEGER NOT NULL, " +
                        "`itemsJson` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `remote_schedules` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `automationId` TEXT, " +
                        "`queueId` TEXT, `mediaUrl` TEXT, `mediaType` TEXT, `caption` TEXT, " +
                        "`runAt` INTEGER NOT NULL, `status` TEXT NOT NULL, " +
                        "`updatedAt` TEXT NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `remote_history` (" +
                        "`id` TEXT NOT NULL, `timestamp` TEXT NOT NULL, `account` TEXT NOT NULL, " +
                        "`operation` TEXT NOT NULL, `result` TEXT NOT NULL, `status` TEXT, " +
                        "`httpStatus` INTEGER, `metaCode` TEXT, `externalId` TEXT, " +
                        "`error` TEXT, `detail` TEXT, PRIMARY KEY(`id`))",
                )
            }
        }

        /** 2 → 3: modo INSTAGRAM LOCAL (tarefas e histórico de ações). */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `local_tasks` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, " +
                        "`targetUsername` TEXT NOT NULL, `message` TEXT NOT NULL, " +
                        "`status` TEXT NOT NULL, `requiresConfirmation` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `startedAt` INTEGER NOT NULL, " +
                        "`finishedAt` INTEGER NOT NULL, `error` TEXT, `attempts` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `local_action_log` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER NOT NULL, " +
                        "`timestamp` INTEGER NOT NULL, `action` TEXT NOT NULL, " +
                        "`result` TEXT NOT NULL, `detail` TEXT)",
                )
            }
        }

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

        /** 4 → 5: motor de automações (configuração, fila, eventos). */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `automation_configs` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`type` TEXT NOT NULL, `orderMode` TEXT NOT NULL, `maxItems` INTEGER NOT NULL, " +
                        "`intervalSeconds` INTEGER NOT NULL, `maxPerHour` INTEGER NOT NULL, " +
                        "`maxPerDay` INTEGER NOT NULL, `stopOnError` INTEGER NOT NULL, " +
                        "`messageTemplate` TEXT NOT NULL, `state` TEXT NOT NULL, " +
                        "`currentItemId` INTEGER NOT NULL, `lastError` TEXT, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `automation_items` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `automationId` INTEGER NOT NULL, " +
                        "`position` INTEGER NOT NULL, `targetUsername` TEXT NOT NULL, " +
                        "`contentRef` TEXT NOT NULL, `message` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                        "`result` TEXT, `error` TEXT, `attempts` INTEGER NOT NULL, " +
                        "`startedAt` INTEGER NOT NULL, `finishedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `automation_events` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                        "`automationId` INTEGER NOT NULL, `automationName` TEXT NOT NULL, " +
                        "`action` TEXT NOT NULL, `result` TEXT NOT NULL, `detail` TEXT, " +
                        "`durationMs` INTEGER NOT NULL, `recoveryAttempts` INTEGER NOT NULL)",
                )
            }
        }

        /** 5 → 6: bio e foto no perfil local. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `local_profile` ADD COLUMN `bio` TEXT")
                db.execSQL("ALTER TABLE `local_profile` ADD COLUMN `profilePicUrl` TEXT")
            }
        }

        /** 6 → 7: Social Bot PRO 3.0 (WebView, automações, mídias, relatórios). */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `v3_session_state` (" +
                        "`id` INTEGER NOT NULL, `state` TEXT NOT NULL, `username` TEXT, " +
                        "`fullName` TEXT, `profilePicUrl` TEXT, `detail` TEXT, " +
                        "`lastUpdate` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `v3_automations` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`description` TEXT NOT NULL, `kind` TEXT NOT NULL, `category` TEXT NOT NULL, " +
                        "`settingsJson` TEXT NOT NULL, `state` TEXT NOT NULL, " +
                        "`currentTaskId` INTEGER NOT NULL, `lastError` TEXT, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `v3_tasks` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `automationId` INTEGER NOT NULL, " +
                        "`position` INTEGER NOT NULL, `title` TEXT NOT NULL, `target` TEXT NOT NULL, " +
                        "`payload` TEXT NOT NULL, `status` TEXT NOT NULL, `result` TEXT, `error` TEXT, " +
                        "`attempts` INTEGER NOT NULL, `startedAt` INTEGER NOT NULL, `finishedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `v3_events` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                        "`automationId` INTEGER NOT NULL, `automationName` TEXT NOT NULL, " +
                        "`action` TEXT NOT NULL, `result` TEXT NOT NULL, `detail` TEXT, " +
                        "`durationMs` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `v3_media_items` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uri` TEXT NOT NULL, " +
                        "`fileName` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, " +
                        "`durationMs` INTEGER NOT NULL, `caption` TEXT NOT NULL, `hashtags` TEXT NOT NULL, " +
                        "`position` INTEGER NOT NULL, `state` TEXT NOT NULL, `result` TEXT, " +
                        "`createdAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `v3_publication_drafts` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `mediaItemId` INTEGER NOT NULL, " +
                        "`caption` TEXT NOT NULL, `hashtags` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `v3_publication_queue` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `mediaItemId` INTEGER NOT NULL, " +
                        "`position` INTEGER NOT NULL, `state` TEXT NOT NULL, `result` TEXT, " +
                        "`updatedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `v3_message_templates` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`body` TEXT NOT NULL, `category` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `v3_profile_collections` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`usernamesJson` TEXT NOT NULL, `note` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL)",
                )
            }
        }

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "socialbot.db",
                ).addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                ).build().also { instance = it }
            }
    }
}
