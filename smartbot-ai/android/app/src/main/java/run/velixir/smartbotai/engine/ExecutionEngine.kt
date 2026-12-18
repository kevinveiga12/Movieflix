package run.velixir.smartbotai.engine

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import run.velixir.smartbotai.data.HistoryEntry
import run.velixir.smartbotai.data.Store
import run.velixir.smartbotai.data.TaskConfig
import run.velixir.smartbotai.service.ExecutionService
import run.velixir.smartbotai.service.VisionBridge
import java.util.UUID

enum class RunState { IDLE, RUNNING, PAUSED, STOPPED, DONE, ERROR }

data class RunStatus(
    val state: RunState = RunState.IDLE,
    val taskName: String = "",
    val step: String = "",
    val action: String = "",
    val progress: Int = 0,
    val total: Int = 0,
    val lastScreen: String = "",
    val lastError: String = "",
    val attempts: Int = 0,
)

/**
 * Executa uma tarefa configurada passo a passo, sempre confirmando a tela
 * antes de agir. Pausa/continua/para com segurança. Registra histórico.
 */
class ExecutionEngine(
    private val context: Context,
    private val store: Store,
    private val scope: CoroutineScope,
) {
    private val _status = MutableStateFlow(RunStatus())
    val status: StateFlow<RunStatus> = _status.asStateFlow()

    private var job: Job? = null
    @Volatile private var paused = false
    @Volatile private var stopped = false

    fun start(task: TaskConfig) {
        if (job?.isActive == true) return
        paused = false
        stopped = false
        _status.value = RunStatus(RunState.RUNNING, task.name, "Iniciando", "", 0, task.quantity.coerceAtLeast(1))
        ExecutionService.start(context)
        job = scope.launch(Dispatchers.IO) { runTask(task) }
    }

    fun pause() {
        if (_status.value.state == RunState.RUNNING) {
            paused = true
            _status.value = _status.value.copy(state = RunState.PAUSED, step = "Pausado pelo usuário")
        }
    }

    fun resume() {
        if (_status.value.state == RunState.PAUSED) {
            paused = false
            _status.value = _status.value.copy(state = RunState.RUNNING, step = "Retomando")
        }
    }

    fun stop() {
        stopped = true
        paused = false
        job?.cancel()
        _status.value = _status.value.copy(state = RunState.STOPPED, step = "Parado pelo usuário")
        ExecutionService.stop(context)
        record(_status.value.taskName, "STOP", "Execução interrompida pelo usuário", "PARADO")
    }

    private suspend fun runTask(task: TaskConfig) {
        val limits = Limits()
        val recent = ArrayList<Long>(store.recentActions())
        var attempts = 0
        var hasTarget = false
        var hasMessage = false
        var commented = false
        var sent = false
        val total = task.quantity.coerceAtLeast(1)
        var done = 0

        try {
            while (!stopped && done < total) {
                while (paused && !stopped) delay(300)
                if (stopped) break

                val elements = VisionBridge.elements.value
                val texts = elements.map { it.label }
                val screen = ScreenDetector.detect(texts)
                val blocker = Recovery.classify(
                    texts, VisionBridge.isEnabledInSettings(context),
                    VisionBridge.isInstagramInstalled(context), attempts, limits,
                )
                if (blocker.kind != BlockerKind.NONE) {
                    val decision = Recovery.decide(blocker, attempts, limits)
                    _status.value = _status.value.copy(lastError = blocker.detail, lastScreen = screen.label)
                    when (decision.action) {
                        RecoveryAction.WAIT -> { delay(decision.waitMs); continue }
                        RecoveryAction.BACK -> { VisionBridge.pressBack(); attempts++; delay(1200); continue }
                        RecoveryAction.RETRY -> { delay(800); continue }
                        RecoveryAction.STOP, RecoveryAction.ASK_USER -> {
                            _status.value = _status.value.copy(state = RunState.ERROR, step = blocker.detail)
                            record(task.name, "ERROR", blocker.detail, "ERRO")
                            return
                        }
                    }
                }

                val guard = Guard.check(System.currentTimeMillis(), recent, limits)
                if (!guard.allowed) {
                    _status.value = _status.value.copy(step = guard.reason ?: "Aguardando intervalo")
                    delay(guard.waitMs.coerceAtMost(30_000L))
                    continue
                }

                val action = Planner.next(task.kind, screen, hasTarget, hasMessage, attempts, limits, commented, sent)
                _status.value = _status.value.copy(
                    lastScreen = screen.label, action = action.name, attempts = attempts,
                    progress = done, total = total,
                )

                val ok = when (action) {
                    Action.OPEN_APP -> VisionBridge.openInstagram(context)
                    Action.TAP_SEARCH -> VisionBridge.findClickable(listOf("pesquisar", "search"))?.let { VisionBridge.click(it) } ?: false
                    Action.TYPE_TARGET -> {
                        val node = VisionBridge.findEditable()
                        val r = node != null && VisionBridge.setText(node, task.target)
                        if (r) hasTarget = true
                        r
                    }
                    Action.TAP_PROFILE -> VisionBridge.findClickable(listOf(task.target, "perfil", "profile"))?.let { VisionBridge.click(it) } ?: false
                    Action.TAP_MESSAGE -> VisionBridge.findClickable(listOf("mensagem", "message", "enviar mensagem"))?.let { VisionBridge.click(it) } ?: false
                    Action.TYPE_MESSAGE -> {
                        val node = VisionBridge.findEditable()
                        val r = node != null && VisionBridge.setText(node, task.message)
                        if (r) hasMessage = true
                        r
                    }
                    Action.TAP_SEND -> {
                        val r = VisionBridge.findClickable(listOf("enviar", "send"))?.let { VisionBridge.click(it) } ?: false
                        if (r) sent = true
                        r
                    }
                    Action.TAP_FOLLOWERS -> VisionBridge.findClickable(listOf("seguidores", "followers"))?.let { VisionBridge.click(it) } ?: false
                    Action.TAP_ACTIVITY -> VisionBridge.findClickable(listOf("atividade", "activity"))?.let { VisionBridge.click(it) } ?: false
                    Action.TAP_REELS -> VisionBridge.findClickable(listOf("reels", "clipes"))?.let { VisionBridge.click(it) } ?: false
                    Action.TAP_POST -> VisionBridge.findClickable(listOf("publicacao", "publicação", "post"))?.let { VisionBridge.click(it) } ?: false
                    Action.TAP_COMMENT -> {
                        val r = VisionBridge.findClickable(listOf("comentar", "comment"))?.let { VisionBridge.click(it) } ?: false
                        if (r) commented = true
                        r
                    }
                    Action.TAP_COMPOSER -> VisionBridge.findClickable(listOf("criar", "create", "nova publicacao", "new post", "+"))?.let { VisionBridge.click(it) } ?: false
                    Action.BACK -> VisionBridge.pressBack()
                    Action.WAIT -> true
                    Action.DONE -> {
                        done++
                        hasTarget = false
                        hasMessage = false
                        commented = false
                        sent = false
                        attempts = 0
                        _status.value = _status.value.copy(progress = done, step = "Etapa concluída ($done/$total)")
                        record(task.name, "OK", "Tarefa concluída: ${task.kind.label}", "CONCLUIDA")
                        if (done < total) delay(task.intervalSeconds.coerceAtLeast(1) * 1000L)
                        continue
                    }
                    Action.FAIL -> {
                        val msg = Planner.describeFailure(screen, attempts, limits)
                        _status.value = _status.value.copy(state = RunState.ERROR, step = msg, lastError = msg)
                        record(task.name, "ERROR", msg, "ERRO")
                        return
                    }
                }

                if (ok) {
                    recent.add(System.currentTimeMillis())
                    store.saveRecentActions(recent)
                    VisionBridge.setLastAction("${action.name} em ${screen.label}")
                    attempts = 0
                } else {
                    attempts++
                    _status.value = _status.value.copy(attempts = attempts, step = "Elemento não encontrado (tentativa $attempts)")
                }
                delay(1200)
            }
            if (!stopped) {
                _status.value = _status.value.copy(state = RunState.DONE, step = "Tarefa concluída", progress = done)
            }
            ExecutionService.stop(context)
        } catch (e: Exception) {
            ExecutionService.stop(context)
            if (!stopped) {
                _status.value = _status.value.copy(state = RunState.ERROR, lastError = e.message ?: "Erro desconhecido")
                record(task.name, "ERROR", e.message ?: "Erro desconhecido", "ERRO")
            }
        }
    }

    private fun record(taskName: String, kind: String, detail: String, status: String) {
        store.addHistory(
            HistoryEntry(UUID.randomUUID().toString(), taskName, kind, "", detail, status, System.currentTimeMillis()),
        )
    }
}
