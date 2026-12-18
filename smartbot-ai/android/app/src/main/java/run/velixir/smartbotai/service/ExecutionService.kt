package run.velixir.smartbotai.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder

/** Serviço em primeiro plano: mantém a notificação de execução visível. */
class ExecutionService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Execução de tarefas", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notif: Notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL)
                .setContentTitle("Smart Bot AI Instagram")
                .setContentText("Tarefa em execução — abra o app para acompanhar")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Smart Bot AI Instagram")
                .setContentText("Tarefa em execução")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .build()
        }
        startForeground(1001, notif)
        return START_NOT_STICKY
    }

    companion object {
        const val CHANNEL = "smartbot_execution"
        fun start(context: Context) {
            val i = Intent(context, ExecutionService::class.java)
            try { context.startForegroundService(i) } catch (_: Exception) {}
        }
        fun stop(context: Context) {
            try { context.stopService(Intent(context, ExecutionService::class.java)) } catch (_: Exception) {}
        }
    }
}
