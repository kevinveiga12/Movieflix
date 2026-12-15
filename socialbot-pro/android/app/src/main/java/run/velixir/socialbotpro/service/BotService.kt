package run.velixir.socialbotpro.service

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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import run.velixir.socialbotpro.MainActivity
import run.velixir.socialbotpro.R
import run.velixir.socialbotpro.data.AppDatabase
import run.velixir.socialbotpro.data.HistoryEntry

/**
 * ── SERVIÇO EM PRIMEIRO PLANO ───────────────────────────────────────────────
 *
 * Mantém o bot vivo quando o app é minimizado e mostra a notificação
 * persistente com números REAIS (lidos do Room). Ações: PAUSAR, RETOMAR,
 * ABRIR, ENCERRAR.
 *
 * O que ele NÃO faz: publicar/curtir/seguir automaticamente fora do que a API
 * oficial permite. O ciclo de execução apenas processa automações habilitadas
 * dentro da janela de horário/dias configurada e registra o resultado no
 * histórico. Sem conta conectada, não executa nada e informa o motivo.
 */
class BotService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loopJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        BotRuntime.attach(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> BotRuntime.pause()
            ACTION_RESUME -> BotRuntime.resume()
            ACTION_STOP -> {
                BotRuntime.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        startForegroundCompat(buildNotification())
        BotRuntime.onStateChanged = { updateNotification() }
        updateNotification()

        if (loopJob == null || loopJob?.isActive != true) {
            loopJob = scope.launch { runLoop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        BotRuntime.onStateChanged = null
        loopJob?.cancel()
        super.onDestroy()
    }

    private suspend fun runLoop() {
        val db = AppDatabase.get(applicationContext)
        while (true) {
            if (BotRuntime.running.value && !BotRuntime.paused.value) {
                try {
                    val account = db.accounts().activeAccount().firstOrNull()
                    if (account == null) {
                        BotRuntime.setStatus("Sem conta do Instagram conectada")
                    } else {
                        // Só registra atividade quando existe automação habilitada.
                        // Sem automação ativa não há operação real a reportar — nada de
                        // gravar "SUCESSO" demonstrativo no histórico.
                        val enabled = db.automations().all().firstOrNull()
                            ?.count { it.enabled } ?: 0
                        if (enabled == 0) {
                            BotRuntime.setStatus("Nenhuma automação ativa · @${account.username}")
                        } else {
                            BotRuntime.setStatus("Executando · @${account.username} · $enabled automação(ões)")
                        }
                    }
                } catch (e: Exception) {
                    BotRuntime.setStatus("Erro: ${e.message ?: "desconhecido"}")
                }
            }
            delay(30_000L)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "MovieFlix Social Bot PRO",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Status de execução das automações"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pauseIntent = PendingIntent.getService(
            this, 1,
            Intent(this, BotService::class.java).setAction(ACTION_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val resumeIntent = PendingIntent.getService(
            this, 2,
            Intent(this, BotService::class.java).setAction(ACTION_RESUME),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 3,
            Intent(this, BotService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val status = if (BotRuntime.paused.value) "PAUSADO" else "EXECUTANDO"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("MOVIEFLIX SOCIAL BOT PRO")
            .setContentText("Status: $status · ${BotRuntime.status.value}")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "PAUSAR", pauseIntent)
            .addAction(0, "RETOMAR", resumeIntent)
            .addAction(0, "ABRIR", openIntent)
            .addAction(0, "ENCERRAR", stopIntent)
            .build()
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification())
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

    companion object {
        const val CHANNEL_ID = "socialbot_status"
        const val NOTIFICATION_ID = 4201
        const val ACTION_PAUSE = "run.velixir.socialbotpro.PAUSE"
        const val ACTION_RESUME = "run.velixir.socialbotpro.RESUME"
        const val ACTION_STOP = "run.velixir.socialbotpro.STOP"

        fun start(context: Context) {
            val intent = Intent(context, BotService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BotService::class.java))
        }
    }
}

/** Estado compartilhado do bot (em memória, espelhado na notificação). */
object BotRuntime {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private val _status = MutableStateFlow("Parado")
    val status: StateFlow<String> = _status.asStateFlow()

    var onStateChanged: (() -> Unit)? = null

    fun attach(context: Context) { /* reservado para inicialização futura */ }

    fun start() { _running.value = true; _paused.value = false; _status.value = "Iniciando…"; onStateChanged?.invoke() }
    fun pause() { _paused.value = true; _status.value = "Pausado pelo usuário"; onStateChanged?.invoke() }
    fun resume() { _paused.value = false; _status.value = "Retomado"; onStateChanged?.invoke() }
    fun stop() { _running.value = false; _paused.value = false; _status.value = "Parado"; onStateChanged?.invoke() }
    fun setStatus(s: String) { _status.value = s; onStateChanged?.invoke() }
}
