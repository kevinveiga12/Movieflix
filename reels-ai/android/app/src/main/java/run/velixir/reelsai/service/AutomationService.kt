package run.velixir.reelsai.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import run.velixir.reelsai.MainActivity
import run.velixir.reelsai.R
import run.velixir.reelsai.brain.BrainAction
import run.velixir.reelsai.brain.BrainContext
import run.velixir.reelsai.brain.ScreenBrain
import run.velixir.reelsai.brain.Stage
import run.velixir.reelsai.data.ReelItem
import run.velixir.reelsai.data.ReelQueue
import run.velixir.reelsai.data.ReelStatus
import run.velixir.reelsai.data.Store

/**
 * Servico em primeiro plano que executa a fila de Reels.
 *
 * Para cada video: envia o arquivo ao Instagram oficial via intent de
 * compartilhamento (abre o compositor de Reel com o video), depois usa o
 * cerebro (acessibilidade + reconhecimento de tela) para avancar edicao,
 * legenda e publicacao, e so marca como PUBLICADO quando a tela confirma.
 */
class AutomationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start()
            ACTION_PAUSE -> pause()
            ACTION_RESUME -> resume()
            ACTION_STOP -> stopAll()
            ACTION_SKIP -> skipCurrent()
        }
        return START_STICKY
    }

    private fun start() {
        if (job?.isActive == true) return
        AutomationState.running.value = true
        AutomationState.paused.value = false
        startForeground(NOTIF_ID, buildNotification("Iniciando automacao..."))
        job = scope.launch { runQueue() }
    }

    private fun pause() {
        AutomationState.paused.value = true
        AutomationState.statusText.value = "Pausado"
        AutomationState.addLog("Automacao pausada")
        updateNotification("Pausado")
    }

    private fun resume() {
        AutomationState.paused.value = false
        AutomationState.statusText.value = "Retomando..."
        AutomationState.addLog("Automacao retomada")
    }

    private fun stopAll() {
        job?.cancel()
        job = null
        AutomationState.running.value = false
        AutomationState.paused.value = false
        AutomationState.statusText.value = "Parado"
        AutomationState.addLog("Automacao parada")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun skipCurrent() {
        val idx = AutomationState.currentIndex.value
        val q = AutomationState.queue.value
        if (idx in q.indices) {
            AutomationState.queue.value = ReelQueue.markSkipped(q, idx)
            Store.saveQueue(this, AutomationState.queue.value)
            AutomationState.addLog("Video ignorado: ${q[idx].name}")
        }
    }

    private suspend fun runQueue() {
        val settings = AutomationState.settings.value
        while (AutomationState.running.value) {
            val q = AutomationState.queue.value
            val idx = ReelQueue.nextIndex(q)
            if (idx < 0) {
                AutomationState.statusText.value = "Fila concluida"
                AutomationState.addLog("Fila concluida")
                break
            }
            AutomationState.currentIndex.value = idx
            val item = q[idx]
            AutomationState.queue.value = ReelQueue.markPublishing(q, idx)
            Store.saveQueue(this, AutomationState.queue.value)
            AutomationState.statusText.value = "Publicando ${idx + 1}/${q.size}: ${item.name}"
            updateNotification(AutomationState.statusText.value)

            val result = publishOne(item, settings.defaultCaption, settings.speed)
            val now = System.currentTimeMillis()
            val cur = AutomationState.queue.value
            if (result == null) {
                AutomationState.queue.value = ReelQueue.markPublished(cur, idx, now)
                Store.addHistory(this, item.copy(publishedAtMs = now))
                AutomationState.addLog("Publicado: ${item.name}")
            } else {
                AutomationState.queue.value = ReelQueue.markError(cur, idx, result)
                AutomationState.addLog("Erro em ${item.name}: $result")
            }
            Store.saveQueue(this, AutomationState.queue.value)

            // Espera o intervalo configurado, respeitando pausa/parada
            var waited = 0
            val total = settings.intervalSeconds * 1000
            while (waited < total && AutomationState.running.value) {
                if (AutomationState.paused.value) {
                    delay(500)
                    continue
                }
                delay(500)
                waited += 500
            }
        }
        AutomationState.running.value = false
        AutomationState.statusText.value = "Parado"
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Retorna null em sucesso, ou a mensagem de erro. */
    private suspend fun publishOne(item: ReelItem, defaultCaption: String, speed: Int): String? {
        val svc = ReelsAccessibilityService.instance
            ?: return "Servico de acessibilidade nao esta ativo"
        val caption = ReelQueue.captionFor(item, defaultCaption)

        // 1) Abre o compositor do Instagram com o video (intent oficial)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "video/*"
            putExtra(Intent.EXTRA_STREAM, Uri.parse(item.uri))
            if (caption.isNotBlank()) putExtra(Intent.EXTRA_TEXT, caption)
            setPackage(ScreenBrain.IG_PACKAGE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(send)
        } catch (e: Exception) {
            return "Instagram nao encontrado ou nao aceitou o video: ${e.message}"
        }
        delay(if (speed == 2) 1500L else 2500L)

        // 2) Loop do cerebro ate concluir, pausar ou esgotar tentativas
        var ctx = BrainContext(stage = Stage.EDIT_NEXT, caption = caption, captionTyped = false)
        var steps = 0
        val maxSteps = 40
        while (steps < maxSteps) {
            if (!AutomationState.running.value) return "Automacao interrompida"
            while (AutomationState.paused.value) delay(500)

            val snap = svc.snapshot()
            val action = ScreenBrain.decide(snap, ctx)
            steps++
            when (action) {
                is BrainAction.TapNode -> {
                    svc.tapNode(action.node)
                    delay(if (speed == 2) 700L else 1200L)
                }
                is BrainAction.Tap -> {
                    svc.tap(action.x.toFloat(), action.y.toFloat())
                    delay(1000)
                }
                is BrainAction.TypeText -> {
                    val ok = svc.typeText(action.node, action.text)
                    if (!ok) {
                        // fallback: toca o campo e tenta de novo
                        svc.tapNode(action.node)
                        delay(500)
                        svc.typeText(action.node, action.text)
                    }
                    ctx = ctx.copy(captionTyped = true)
                    delay(800)
                }
                is BrainAction.Swipe -> delay(600)
                is BrainAction.Wait -> {
                    ctx = ctx.copy(attempts = ctx.attempts + 1)
                    delay(action.ms)
                }
                is BrainAction.Pause -> return action.reason
                is BrainAction.Done -> return null
            }
        }
        return "Nao foi possivel confirmar a publicacao (limite de passos)"
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Reels IA", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Reels IA")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "reels_ai_automation"
        const val NOTIF_ID = 4201
        const val ACTION_START = "run.velixir.reelsai.START"
        const val ACTION_PAUSE = "run.velixir.reelsai.PAUSE"
        const val ACTION_RESUME = "run.velixir.reelsai.RESUME"
        const val ACTION_STOP = "run.velixir.reelsai.STOP"
        const val ACTION_SKIP = "run.velixir.reelsai.SKIP"

        fun send(ctx: Context, action: String) {
            val i = Intent(ctx, AutomationService::class.java).setAction(action)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i) else ctx.startService(i)
        }
    }
}
