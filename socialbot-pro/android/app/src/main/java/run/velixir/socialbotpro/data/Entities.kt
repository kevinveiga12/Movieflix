package run.velixir.socialbotpro.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * ── MODELOS DO SOCIAL BOT PRO ───────────────────────────────────────────────
 *
 * Tudo em Room (SQLite local). Nenhum dado é inventado: os contadores do
 * dashboard saem daqui, e o que não existe fica em zero.
 */

/** Contato importado dos seguidores do Instagram. */
@Entity(tableName = "contacts")
data class Contact(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Nome de usuário do Instagram (sem @). */
    val username: String,
    /** Nome exibido, quando o arquivo traz. */
    val displayName: String? = null,
    /** Categoria: Novo contato, Interessado, Conversando, Cliente, Não interessado, Não contatar. */
    val category: String = "Novo contato",
    /** Origem da importação (nome do arquivo). */
    val source: String? = null,
    /** Não receber mensagens (opt-out). */
    val doNotContact: Boolean = false,
    val importedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

/** Modelo de mensagem (central de mensagens). */
@Entity(tableName = "message_templates")
data class MessageTemplate(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val body: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

/** Automação configurável. */
@Entity(tableName = "automations")
data class Automation(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Tipo: auto_reply, welcome, comment_reply, campaign. */
    val type: String,
    val enabled: Boolean = false,
    /** Intervalo de verificação em segundos. */
    val intervalSeconds: Int = 60,
    /** Horário inicial/final no formato HH:mm. */
    val startTime: String = "08:00",
    val endTime: String = "22:00",
    /** Dias da semana: 1=seg … 7=dom, separados por vírgula. */
    val daysOfWeek: String = "1,2,3,4,5,6,7",
    /** Limite de tarefas por execução. */
    val maxTasks: Int = 20,
    /** Modelo de mensagem usado pela automação. */
    val templateId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

/** Agendamento de uma automação. */
@Entity(tableName = "schedules")
data class Schedule(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val automationId: Long,
    val runAt: Long,
    val status: String = "PENDENTE",
    val createdAt: Long = System.currentTimeMillis(),
)

/** Histórico de atividades. */
@Entity(tableName = "history")
data class HistoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val account: String,
    val activity: String,
    val result: String,
    val error: String? = null,
    val pauseReason: String? = null,
)

/** Notificações internas do app. */
@Entity(tableName = "notifications")
data class AppNotification(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String,
    val timestamp: Long = System.currentTimeMillis(),
    val read: Boolean = false,
)

/** Conta do Instagram conectada (pode haver várias). */
@Entity(tableName = "accounts")
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val igUserId: String,
    val username: String,
    val accessToken: String,
    val connectedAt: Long = System.currentTimeMillis(),
    val expiresAt: Long = 0L,
    val active: Boolean = true,
)
