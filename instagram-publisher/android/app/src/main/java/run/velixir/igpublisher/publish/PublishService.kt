package run.velixir.igpublisher.publish

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import run.velixir.igpublisher.MainActivity
import run.velixir.igpublisher.R
import run.velixir.igpublisher.data.ItemStatus
import run.velixir.igpublisher.data.QueueItem
import run.velixir.igpublisher.data.summary

/**
 * ── SERVIÇO EM PRIMEIRO PLANO DA FILA ────────────────────────────────────────
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * POR QUE ISTO É NECESSÁRIO
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * `QueueEngine` tem escopo próprio, então a fila sobrevive à tela. Mas o Android
 * ainda pode matar o PROCESSO quando o app vai para segundo plano — e matar o
 * processo mata o escopo junto.
 *
 * Um serviço em primeiro plano é a única forma legítima de dizer ao sistema
 * "estou fazendo trabalho que o usuário pediu, não me mate". É exatamente o
 * caso: publicar 20 Reels leva minutos e o usuário não pode ser obrigado a
 * manter a tela acesa.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * O QUE ELE NÃO FAZ
 * ══════════════════════════════════════════════════════════════════════════════
 *
 *   • Não publica nada: quem publica é o `QueueEngine`. O serviço só mantém o
 *     processo vivo e mostra o progresso.
 *   • Não guarda token: a sessão é passada ao motor, que já a recebeu.
 *   • Não roda para sempre: `stopSelf()` quando a fila termina.
 *
 * ══════════════════════════════════════════════════════════════════════════════
 * TIPO DE SERVIÇO — `dataSync`
 * ══════════════════════════════════════════════════════════════════════════════
 *
 * No Android 14+ todo serviço em primeiro plano precisa declarar um tipo. O
 * adequado aqui é `dataSync`: é transferência de dados iniciada pelo usuário,
 * com duração limitada. `mediaProcessing` seria errado (não processamos mídia
 * localmente) e `mediaPlayback` também (não é reprodução).
 */
class PublishService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        QueueEngine.attach(applicationContext)
        QueueEngine.onStateChanged = { items, running -> updateNotification(items, running) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        /*
          `startForeground` precisa ser chamado em poucos segundos após o
          serviço começar, senão o sistema derruba o app com
          `ForegroundServiceDidNotStartInTimeException`. Por isso a notificação
          inicial é publicada antes de qualquer outra coisa.
        */
        startForegroundCompat(buildNotification("Preparando a fila…", 0, 0))

        // Reflete o estado atual (a fila pode já estar rodando quando o serviço sobe).
        updateNotification(QueueEngine.queue.value, QueueEngine.running.value)

        /*
          `START_NOT_STICKY`: se o sistema matar o serviço, não queremos que ele
          reinicie sozinho e tente publicar sem sessão válida em memória. A fila
          está em disco; o administrador reabre o app e retoma com contexto.
        */
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        QueueEngine.onStateChanged = null
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Publicação de Reels",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Progresso da fila de publicação em lote no Instagram."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String, done: Int, total: Int): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Publicador de Reels")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (total > 0) {
            builder.setProgress(total, done, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    /**
     * Redesenha a notificação com o estado atual.
     *
     * Quando a fila termina, o serviço se encerra: manter um serviço em primeiro
     * plano sem trabalho é o tipo de coisa que o Android pune (e que consome
     * bateria à toa).
     */
    private fun updateNotification(items: List<QueueItem>, running: Boolean) {
        val manager = getSystemService(NotificationManager::class.java) ?: return

        if (!running) {
            val s = items.summary()
            if (items.isEmpty()) {
                stopSelf()
                return
            }
            val text = when {
                s.failed > 0 -> "${s.published} publicado(s), ${s.failed} com erro."
                s.published > 0 -> "${s.published} Reel(s) publicado(s)."
                else -> "Fila parada."
            }
            manager.notify(
                NOTIFICATION_ID,
                buildNotification(text, s.done, s.total).let { n ->
                    NotificationCompat.Builder(this, CHANNEL_ID)
                        .setContentTitle("Publicador de Reels")
                        .setContentText(text)
                        .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                        .setOngoing(false)
                        .setAutoCancel(true)
                        .setOnlyAlertOnce(true)
                        .build()
                },
            )
            stopSelf()
            return
        }

        val s = items.summary()
        val current = items.getOrNull(s.currentIndex)
        val text = when {
            current == null -> "Publicando…"
            current.status == ItemStatus.UPLOADING ->
                "Enviando ${current.video.displayName} (${current.progress.coerceAtLeast(0)}%)"
            current.status == ItemStatus.PROCESSING ->
                "Instagram processando ${current.video.displayName}…"
            else -> "Publicando…"
        }
        manager.notify(NOTIFICATION_ID, buildNotification(text, s.done, s.total))
    }

    companion object {
        private const val CHANNEL_ID = "ig_publish_queue"
        private const val NOTIFICATION_ID = 4201

        /** Sobe o serviço. Chamado quando a fila começa. */
        fun start(context: Context) {
            val intent = Intent(context, PublishService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        /** Encerra o serviço. Chamado quando a fila termina ou é cancelada. */
        fun stop(context: Context) {
            context.stopService(Intent(context, PublishService::class.java))
        }
    }
}
