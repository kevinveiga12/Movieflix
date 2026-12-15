package run.velixir.socialbotpro.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * ── MODELOS REMOTOS (espelho local do backend) ───────────────────────────────
 *
 * Guardam o que o backend devolve para que a interface funcione offline e
 * reflita o estado real. Nada é preenchido com dados fictícios.
 */

@Entity(tableName = "ig_account")
data class IgAccount(
    @PrimaryKey val id: String = "active",
    val igUserId: String = "",
    val username: String = "",
    val name: String? = null,
    val profilePictureUrl: String? = null,
    val followersCount: Int? = null,
    val followsCount: Int? = null,
    val mediaCount: Int? = null,
    val connectedAt: String = "",
    val expiresAt: Long = 0L,
    val tokenStatus: String = "unknown",
    val lastSyncAt: String? = null,
    val lastSyncError: String? = null,
)

@Entity(tableName = "ig_posts")
data class IgPost(
    @PrimaryKey val id: String,
    val caption: String? = null,
    val mediaType: String? = null,
    val mediaUrl: String? = null,
    val thumbnailUrl: String? = null,
    val permalink: String? = null,
    val timestamp: String? = null,
    val likeCount: Int? = null,
    val commentsCount: Int? = null,
)

@Entity(tableName = "remote_automations")
data class RemoteAutomation(
    @PrimaryKey val id: String,
    val name: String,
    val type: String,
    val enabled: Boolean,
    val keywords: String,
    val matchMode: String,
    val replyText: String,
    val privateReplyText: String,
    val intervalSeconds: Int,
    val startTime: String,
    val endTime: String,
    val maxTasks: Int,
    val updatedAt: String,
)

@Entity(tableName = "remote_queues")
data class RemoteQueue(
    @PrimaryKey val id: String,
    val name: String,
    val captionMode: String,
    val singleCaption: String,
    val captionBank: String,
    val status: String,
    val currentIndex: Int,
    val itemsJson: String,
    val updatedAt: String,
)

@Entity(tableName = "remote_schedules")
data class RemoteSchedule(
    @PrimaryKey val id: String,
    val name: String,
    val automationId: String? = null,
    val queueId: String? = null,
    val mediaUrl: String? = null,
    val mediaType: String? = null,
    val caption: String? = null,
    val runAt: Long,
    val status: String,
    val updatedAt: String,
)

@Entity(tableName = "remote_history")
data class RemoteHistory(
    @PrimaryKey val id: String,
    val timestamp: String,
    val account: String,
    val operation: String,
    val result: String,
    val status: String? = null,
    val httpStatus: Int? = null,
    val metaCode: String? = null,
    val externalId: String? = null,
    val error: String? = null,
    val detail: String? = null,
)
