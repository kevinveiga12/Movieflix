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
import run.velixir.reelsai.brain.AiClient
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
 * Estado de cada item (etapa, legenda digitada, compartilhar tocado) e
 * persistido na fila, permitindo pausar/retomar sem reiniciar a publicacao
 * e sem publicar o mesmo Reel duas vezes.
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
        updateNotification("Retomando...")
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
        while (AutomationState.running.value) {
            val settings = AutomationState.settings.value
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

            val result = publishOne(idx, item, settings.defaultCaption, settings.speed, settings)
            val now = System.currentTimeMillis()
            val cur = AutomationState.queue.value
            when (result) {
                null -> {
                    AutomationState.queue.value = ReelQueue.markPublished(cur, idx, now)
                    Store.addHistory(this, item.copy(publishedAtMs = now))
                    AutomationState.addLog("Publicado: ${item.name}")
                }
                is PublishResult.Uncertain -> {
                    AutomationState.queue.value = ReelQueue.markUncertain(cur, idx, result.reason)
                    AutomationState.addLog("Incerto em ${item.name}: ${result.reason}")
                }
                is PublishResult.Failed -> {
                    val failed = ReelQueue.markError(cur, idx, result.reason)
                    val attempts = failed.getOrNull(idx)?.attempts ?: 0
                    if (attempts < 3) {
                        // Recuperacao automatica: reinicia SOMENTE este video do inicio do fluxo
                        AutomationState.queue.value = ReelQueue.markProgress(
                            failed, idx, ReelStatus.QUEUED, "", false, false,
                            "recuperando (tentativa ${attempts + 1}): ${result.reason}",
                        )
                        AutomationState.addLog("Recuperando ${item.name} (tentativa ${attempts + 1}): ${result.reason}")
                    } else {
                        AutomationState.queue.value = failed
                        AutomationState.addLog("Erro em ${item.name}: ${result.reason}")
                    }
                }
                is PublishResult.Paused -> {
                    // Mantem o item pausado com o progresso salvo; retoma do mesmo ponto
                    AutomationState.queue.value = ReelQueue.markProgress(
                        cur, idx, ReelStatus.PAUSED, result.stage, result.captionTyped,
                        result.shareTapped, result.reason,
                    )
                    AutomationState.addLog("Pausado em ${item.name}: ${result.reason}")
                    AutomationState.paused.value = true
                    AutomationState.statusText.value = "Pausado — ${result.reason}"
                    updateNotification("Pausado — ${result.reason}")
                    // Espera o usuario retomar ou parar
                    while (AutomationState.running.value && AutomationState.paused.value) delay(500)
                    if (!AutomationState.running.value) break
                    // Retoma o mesmo item a partir do estado salvo
                    AutomationState.queue.value = ReelQueue.markProgress(
                        AutomationState.queue.value, idx, ReelStatus.PUBLISHING, result.stage,
                        result.captionTyped, result.shareTapped, "retomando",
                    )
                    Store.saveQueue(this, AutomationState.queue.value)
                    continue
                }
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

    private sealed class PublishResult {
        data class Failed(val reason: String) : PublishResult()
        data class Uncertain(val reason: String) : PublishResult()
        data class Paused(
            val reason: String, val stage: String,
            val captionTyped: Boolean, val shareTapped: Boolean,
        ) : PublishResult()
    }

    /** Retorna null em sucesso, ou o resultado de falha/incerteza/pausa. */
    private suspend fun publishOne(
        index: Int, item: ReelItem, defaultCaption: String, speed: Int,
        settings: run.velixir.reelsai.data.ReelSettings,
    ): PublishResult? {
        val svc = ReelsAccessibilityService.instance
            ?: return PublishResult.Failed("Servico de acessibilidade nao esta ativo")
        val caption = ReelQueue.captionFor(item, defaultCaption)
        if (caption.isBlank()) {
            return PublishResult.Paused(
                "Legenda vazia \u2014 configure a legenda do video no Reels IA", item.stage.ifBlank { "LAUNCHED" },
                item.captionTyped, item.shareTapped,
            )
        }

        // 1) Se o item ainda nao foi iniciado, abre o compositor do Instagram com o video.
        //    Se ja tem etapa salva (retomada), nao reenvia o video: continua da tela atual.
        if (item.stage.isBlank()) {
            // Fluxo real: abre o Instagram e a IA navega Perfil -> Criar (+) -> Reel -> Galeria -> video
            val launch = packageManager.getLaunchIntentForPackage(ScreenBrain.IG_PACKAGE)
                ?: return PublishResult.Failed("Instagram nao instalado neste aparelho")
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                startActivity(launch)
            } catch (e: Exception) {
                return PublishResult.Failed("Nao foi possivel abrir o Instagram: ${e.message}")
            }
            delay(if (speed == 2) 1500L else 2500L)
            saveProgress(index, ReelStatus.PREPARING, "LAUNCHED", false, false, "Instagram aberto")
        }

        // 2) Loop do cerebro ate concluir, pausar ou esgotar tentativas
        var captionTyped = item.captionTyped
        var shareTapped = item.shareTapped
        var attempts = 0
        var steps = 0
        val maxSteps = 60
        val history = ArrayList<String>()
        while (steps < maxSteps) {
            if (!AutomationState.running.value) return PublishResult.Failed("Automacao interrompida")
            while (AutomationState.paused.value) delay(500)

            val snap = svc.snapshot()
            val stage = ScreenBrain.classify(snap)
            val ctx = BrainContext(
                stage = stage, caption = caption, captionTyped = captionTyped,
                shareTapped = shareTapped, attempts = attempts,
                videoName = item.name,
                queuePosition = index + 1,
                queueTotal = AutomationState.queue.value.size,
            )
            // Cerebro de IA (OpenAI) quando configurado; validado contra a tela.
            // Envia a captura de tela (visao) quando habilitado e disponivel.
            // Sem chave, sem creditos, sem rede ou resposta invalida -> cerebro local.
            val shot = if (settings.aiEnabled && settings.aiVision) svc.captureScreenshotBase64() else null
            val aiAction = if (settings.aiEnabled) {
                AiClient.decide(snap, ctx, stage, settings, shot, history)
            } else null
            val action = aiAction ?: ScreenBrain.decide(snap, ctx)
            history.add("${stage.name}:${action.javaClass.simpleName}")
            if (history.size > 12) history.removeAt(0)
            steps++

            when (action) {
                is BrainAction.TapNode -> {
                    svc.tapNode(action.node)
                    val lbl = action.node.label.lowercase()
                    val isShare = stage == Stage.SHARE && (
                        lbl.contains("compartilhar") || lbl.contains("share") || lbl.contains("publicar")
                        ) && !lbl.contains("perfil")
                    if (isShare) {
                        shareTapped = true
                        saveProgress(index, ReelStatus.PUBLISHING, stage.name, captionTyped, true, action.reason)
                    } else {
                        val st = when (stage) {
                            Stage.EDIT_NEXT -> ReelStatus.EDITING
                            Stage.CAPTION -> if (captionTyped) ReelStatus.CAPTION_INSERTED else ReelStatus.EDITING
                            Stage.SHARE -> ReelStatus.READY_TO_PUBLISH
                            Stage.PICK_MEDIA -> ReelStatus.SELECTED
                            else -> ReelStatus.PREPARING
                        }
                        saveProgress(index, st, stage.name, captionTyped, shareTapped, action.reason)
                    }
                    delay(if (speed == 2) 700L else 1200L)
                }
                is BrainAction.Tap -> {
                    svc.tap(action.x.toFloat(), action.y.toFloat())
                    delay(1000)
                }
                is BrainAction.TypeText -> {
                    val ok = svc.typeText(action.node, action.text)
                    if (!ok) {
                        svc.tapNode(action.node)
                        delay(500)
                        svc.typeText(action.node, action.text)
                    }
                    captionTyped = true
                    saveProgress(index, ReelStatus.CAPTION_INSERTED, Stage.CAPTION.name, true, shareTapped, "legenda inserida")
                    delay(800)
                }
                is BrainAction.Back -> {
                    svc.pressBack()
                    delay(if (speed == 2) 600L else 1000L)
                }
                is BrainAction.OpenApp -> {
                    val launch = packageManager.getLaunchIntentForPackage(action.packageName)
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(launch)
                    }
                    delay(if (speed == 2) 1200L else 2000L)
                }
                is BrainAction.Swipe -> {
                    svc.swipe(
                        action.fromX.toFloat(), action.fromY.toFloat(),
                        action.toX.toFloat(), action.toY.toFloat(),
                    )
                    delay(if (speed == 2) 500L else 900L)
                }
                is BrainAction.Wait -> {
                    // Envio/processamento em andamento: aguardar sem contar como tentativa
                    if (stage == Stage.UPLOAD) {
                        delay(action.ms)
                        continue
                    }
                    attempts++
                    // Se ja tocamos em Compartilhar e a tela nao confirma, nao repetir:
                    // apos algumas tentativas, marcar como incerto.
                    if (shareTapped && attempts >= 6) {
                        return PublishResult.Uncertain(
                            "Publicacao nao confirmada apos tocar em Compartilhar \u2014 verifique manualmente",
                        )
                    }
                    delay(action.ms)
                }
                is BrainAction.Pause -> {
                    return PublishResult.Paused(
                        action.reason, stage.name, captionTyped, shareTapped,
                    )
                }
                is BrainAction.Done -> return null
            }
        }
        return if (shareTapped) {
            PublishResult.Uncertain("Publicacao nao confirmada (limite de passos) — verifique manualmente")
        } else {
            PublishResult.Failed("Nao foi possivel confirmar a publicacao (limite de passos)")
        }
    }

    private fun saveProgress(
        index: Int, status: ReelStatus, stage: String,
        captionTyped: Boolean, shareTapped: Boolean, lastAction: String,
    ) {
        val q = AutomationState.queue.value
        AutomationState.queue.value = ReelQueue.markProgress(
            q, index, status, stage, captionTyped, shareTapped, lastAction,
        )
        Store.saveQueue(this, AutomationState.queue.value)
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