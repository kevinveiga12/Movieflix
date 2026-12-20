package run.velixir.shortsuploader.publish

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
import run.velixir.shortsuploader.MainActivity
import run.velixir.shortsuploader.data.ItemStatus
import run.velixir.shortsuploader.data.QueueItem
import run.velixir.shortsuploader.data.summary

/**
 * Servico em primeiro plano: mantem o processo vivo enquanto a fila publica
 * (tela apagada / outro app aberto) e mostra o progresso na notificacao.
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
        startForegroundCompat(buildNotification("Preparando a fila…", 0, 0))
        updateNotification(QueueEngine.queue.value, QueueEngine.running.value)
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
            "Publicacao de Shorts",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Progresso da fila de publicacao no YouTube."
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
            .setContentTitle("MovieFlix Shorts Uploader")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (total > 0) builder.setProgress(total, done, false) else builder.setProgress(0, 0, true)
        return builder.build()
    }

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
                s.published > 0 -> "${s.published} Short(s) publicado(s)."
                else -> "Fila parada."
            }
            manager.notify(
                NOTIFICATION_ID,
                NotificationCompat.Builder(this, CHANNEL_ID)
                    .setContentTitle("MovieFlix Shorts Uploader")
                    .setContentText(text)
                    .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(true)
                    .build(),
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
            else -> "Publicando…"
        }
        manager.notify(NOTIFICATION_ID, buildNotification(text, s.done, s.total))
    }

    companion object {
        private const val CHANNEL_ID = "shorts_publish_queue"
        private const val NOTIFICATION_ID = 5201

        fun start(context: Context) {
            val intent = Intent(context, PublishService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PublishService::class.java))
        }
    }
}
