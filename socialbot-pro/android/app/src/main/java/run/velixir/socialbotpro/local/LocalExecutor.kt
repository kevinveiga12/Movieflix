package run.velixir.socialbotpro.local

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import run.velixir.socialbotpro.data.AppDatabase

/**
 * ── EXECUTOR DO MODO INSTAGRAM LOCAL ────────────────────────────────────────
 *
 * Executa UMA tarefa por vez, passo a passo, com:
 *  - confirmação explícita do usuário antes de ações relevantes;
 *  - limites de frequência (intervalo mínimo, teto por hora e por dia);
 *  - pausa entre tarefas e interrupção imediata;
 *  - registro de cada ação e resultado no histórico local;
 *  - tratamento de erro, mudança de tela e elemento indisponível.
 *
 * IMPORTANTE: o Android não permite que um AccessibilityService aja com o app
 * em segundo plano. A execução só acontece com o Instagram aberto na tela e o
 * serviço de acessibilidade ativo. O executor NÃO promete o contrário.
 */
object LocalRunner {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private val _status = MutableStateFlow("Parado")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _currentTaskId = MutableStateFlow<Long?>(null)
    val currentTaskId: StateFlow<Long?> = _currentTaskId.asStateFlow()

    private val _stepLog = MutableStateFlow<List<String>>(emptyList())
    val stepLog: StateFlow<List<String>> = _stepLog.asStateFlow()

    var limits: LocalLimits = LocalLimits()

    private fun log(line: String) {
        _stepLog.value = (_stepLog.value + line).takeLast(40)
        LocalBridge.setLastAction(line)
    }

    fun start(context: Context) {
        if (_running.value) return
        _running.value = true
        _paused.value = false
        _status.value = "Iniciando…"
        job = scope.launch { loop(context.applicationContext) }
    }

    fun pause() {
        _paused.value = true
        _status.value = "Pausado pelo usuário"
    }

    fun resume() {
        _paused.value = false
        _status.value = "Retomado"
    }

    /** Interrupção imediata: cancela o job e marca a tarefa atual como cancelada. */
    fun stop(context: Context) {
        job?.cancel()
        job = null
        _running.value = false
        _paused.value = false
        _status.value = "Parado"
        val id = _currentTaskId.value
        _currentTaskId.value = null
        if (id != null) {
            scope.launch {
                val db = AppDatabase.get(context.applicationContext)
                db.localTasks().setStatus(id, LocalTaskStatus.CANCELADA.name, "Interrompido pelo usuário", System.currentTimeMillis())
                db.localActionLog().insert(
                    LocalActionLog(taskId = id, action = "INTERROMPER", result = "CANCELADO", detail = "Interrupção imediata pelo usuário"),
                )
            }
        }
    }

    private suspend fun loop(context: Context) {
        val db = AppDatabase.get(context)
        while (_running.value) {
            if (_paused.value) {
                delay(500)
                continue
            }
            val task = db.localTasks().nextPending()
            if (task == null) {
                _status.value = "Aguardando tarefa"
                delay(1500)
                continue
            }
            if (task.requiresConfirmation && task.status == LocalTaskStatus.PENDENTE.name) {
                // Tarefa relevante só roda depois de confirmação explícita.
                db.localTasks().setStatusOnly(task.id, LocalTaskStatus.AGUARDANDO_CONFIRMACAO.name)
                _status.value = "Aguardando confirmação do usuário"
                delay(1000)
                continue
            }
            if (task.status == LocalTaskStatus.AGUARDANDO_CONFIRMACAO.name) {
                // Ainda não confirmada: não executa.
                _status.value = "Aguardando confirmação do usuário"
                delay(1000)
                continue
            }
            execute(context, db, task)
            delay(limits.pauseBetweenTasksMs)
        }
    }

    /** Confirma uma tarefa que estava aguardando confirmação. */
    fun confirm(context: Context, taskId: Long) {
        scope.launch {
            val db = AppDatabase.get(context.applicationContext)
            db.localTasks().setStatusOnly(taskId, LocalTaskStatus.CONFIRMADA.name)
            db.localActionLog().insert(
                LocalActionLog(taskId = taskId, action = "CONFIRMAR", result = "SUCESSO", detail = "Ação confirmada pelo usuário"),
            )
        }
    }

    /** Cancela uma tarefa pendente ou aguardando confirmação. */
    fun cancelTask(context: Context, taskId: Long) {
        scope.launch {
            val db = AppDatabase.get(context.applicationContext)
            db.localTasks().setStatus(taskId, LocalTaskStatus.CANCELADA.name, "Cancelada pelo usuário", System.currentTimeMillis())
            db.localActionLog().insert(
                LocalActionLog(taskId = taskId, action = "CANCELAR", result = "CANCELADO", detail = "Cancelada pelo usuário"),
            )
        }
    }

    private suspend fun execute(context: Context, db: AppDatabase, task: LocalTask) {
        _currentTaskId.value = task.id
        _stepLog.value = emptyList()
        db.localTasks().setStatusOnly(task.id, LocalTaskStatus.EXECUTANDO.name)
        db.localTasks().upsert(task.copy(startedAt = System.currentTimeMillis(), status = LocalTaskStatus.EXECUTANDO.name))

        suspend fun fail(reason: String) {
            db.localTasks().setStatus(task.id, LocalTaskStatus.FALHA.name, reason, System.currentTimeMillis())
            db.localActionLog().insert(
                LocalActionLog(taskId = task.id, action = "FALHA", result = "ERRO", detail = reason),
            )
            _status.value = "Falha: $reason"
            log("FALHA: $reason")
            _currentTaskId.value = null
        }

        // 1) Pré-condições: Instagram instalado, acessibilidade ativa, serviço conectado.
        if (!LocalBridge.isInstagramInstalled(context)) {
            fail("O aplicativo oficial do Instagram não está instalado neste aparelho.")
            return
        }
        if (!LocalBridge.isEnabledInSettings(context) || !LocalBridge.isConnected()) {
            fail("Serviço de acessibilidade do Instagram Local não está ativo. Ative em Configurações do Android.")
            return
        }

        // 2) Limite de frequência.
        val recent = db.localActionLog().recentSuccessTimestamps()
        val guard = LocalGuard.check(System.currentTimeMillis(), recent, limits)
        if (!guard.allowed) {
            fail(guard.reason ?: "Limite de frequência atingido.")
            return
        }

        // 3) Abre o Instagram pelo mecanismo oficial, se ainda não estiver na frente.
        if (!LocalBridge.openInstagram(context)) {
            fail("Não foi possível abrir o Instagram pelo mecanismo oficial do Android.")
            return
        }
        log("Instagram aberto pelo mecanismo oficial")
        delay(2500)

        val type = runCatching { LocalTaskType.valueOf(task.type) }.getOrDefault(LocalTaskType.OPEN_HOME)
        var hasTarget = false
        var hasMessage = false
        var attempts = 0

        while (attempts < 14) {
            if (!_running.value) return
            if (_paused.value) {
                delay(500)
                continue
            }
            attempts++
            db.localTasks().bumpAttempts(task.id)

            val screen = LocalBridge.screen.value
            val action = LocalPlanner.next(type, screen, hasTarget, hasMessage, attempts)
            log("Tela=${screen.name} → ação=${action.name}")

            when (action) {
                LocalAction.CONCLUIR -> {
                    db.localTasks().setStatus(task.id, LocalTaskStatus.CONCLUIDA.name, null, System.currentTimeMillis())
                    db.localActionLog().insert(
                        LocalActionLog(taskId = task.id, action = type.name, result = "SUCESSO", detail = "Tela final: ${screen.name}"),
                    )
                    _status.value = "Tarefa concluída"
                    log("CONCLUÍDA")
                    _currentTaskId.value = null
                    return
                }
                LocalAction.FALHAR -> {
                    fail(LocalPlanner.describeFailure(screen, attempts))
                    return
                }
                LocalAction.ABRIR_APP -> {
                    LocalBridge.openInstagram(context)
                    delay(2000)
                }
                LocalAction.VOLTAR -> {
                    LocalBridge.pressBack()
                    delay(1200)
                }
                LocalAction.AGUARDAR -> delay(1000)
                LocalAction.TOCAR_PESQUISAR -> {
                    val node = LocalBridge.findClickable(listOf("pesquisar", "search", "explorar", "explore"))
                    if (node != null && LocalBridge.click(node)) {
                        log("Toque em Pesquisar")
                        delay(1500)
                    } else {
                        log("Pesquisar não encontrado; aguardando")
                        delay(1200)
                    }
                }
                LocalAction.DIGITAR_USUARIO -> {
                    val field = LocalBridge.findEditable()
                    if (field != null && task.targetUsername.isNotBlank() && LocalBridge.setText(field, task.targetUsername)) {
                        hasTarget = true
                        log("Usuário digitado: ${task.targetUsername}")
                        delay(1800)
                    } else {
                        log("Campo de busca indisponível; aguardando")
                        delay(1200)
                    }
                }
                LocalAction.TOCAR_PERFIL -> {
                    val node = LocalBridge.findClickable(listOf(task.targetUsername))
                    if (node != null && LocalBridge.click(node)) {
                        log("Perfil aberto: ${task.targetUsername}")
                        delay(1800)
                    } else {
                        log("Perfil não encontrado na lista; aguardando")
                        delay(1200)
                    }
                }
                LocalAction.TOCAR_MENSAGEM -> {
                    val node = LocalBridge.findClickable(listOf("mensagem", "message", "enviar mensagem", "message"))
                    if (node != null && LocalBridge.click(node)) {
                        log("Conversa aberta")
                        delay(1800)
                    } else {
                        log("Botão de mensagem não encontrado; aguardando")
                        delay(1200)
                    }
                }
                LocalAction.DIGITAR_MENSAGEM -> {
                    val field = LocalBridge.findEditable()
                    if (field != null && task.message.isNotBlank() && LocalBridge.setText(field, task.message)) {
                        hasMessage = true
                        log("Mensagem preenchida")
                        delay(1200)
                    } else {
                        log("Campo de mensagem indisponível; aguardando")
                        delay(1200)
                    }
                }
                LocalAction.TOCAR_SEGUIR -> {
                    val node = LocalBridge.findClickable(listOf("seguir", "follow"))
                    if (node != null && LocalBridge.click(node)) {
                        log("Toque em Seguir")
                        delay(1500)
                        db.localTasks().setStatus(task.id, LocalTaskStatus.CONCLUIDA.name, null, System.currentTimeMillis())
                        db.localActionLog().insert(
                            LocalActionLog(taskId = task.id, action = "FOLLOW", result = "SUCESSO", detail = "Seguiu @${task.targetUsername}"),
                        )
                        _status.value = "Tarefa concluída"
                        _currentTaskId.value = null
                        return
                    } else {
                        log("Botão Seguir não encontrado; aguardando")
                        delay(1200)
                    }
                }
                LocalAction.TOCAR_DEIXAR_SEGUIR -> {
                    val node = LocalBridge.findClickable(listOf("seguindo", "following"))
                    if (node != null && LocalBridge.click(node)) {
                        log("Toque em Seguindo")
                        delay(1200)
                        val confirm = LocalBridge.findClickable(listOf("deixar de seguir", "unfollow"))
                        if (confirm != null) LocalBridge.click(confirm)
                        delay(1200)
                        db.localTasks().setStatus(task.id, LocalTaskStatus.CONCLUIDA.name, null, System.currentTimeMillis())
                        db.localActionLog().insert(
                            LocalActionLog(taskId = task.id, action = "UNFOLLOW", result = "SUCESSO", detail = "Deixou de seguir @${task.targetUsername}"),
                        )
                        _status.value = "Tarefa concluída"
                        _currentTaskId.value = null
                        return
                    } else {
                        log("Botão Seguindo não encontrado; aguardando")
                        delay(1200)
                    }
                }
                LocalAction.TOCAR_PUBLICACAO -> {
                    val node = LocalBridge.findClickable(listOf("publicações", "posts"))
                    if (node != null && LocalBridge.click(node)) {
                        log("Aba de publicações aberta")
                        delay(1500)
                    } else {
                        log("Publicação não encontrada; aguardando")
                        delay(1200)
                    }
                }
                LocalAction.TOCAR_STORY -> {
                    val node = LocalBridge.findClickable(listOf("seu story", "your story", "story"))
                    if (node != null && LocalBridge.click(node)) {
                        log("Story aberto")
                        delay(1500)
                    } else {
                        log("Story não encontrado; aguardando")
                        delay(1200)
                    }
                }
                LocalAction.TOCAR_CURTIR -> {
                    val node = LocalBridge.findClickable(listOf("curtir", "like"))
                    if (node != null && LocalBridge.click(node)) {
                        log("Toque em Curtir")
                        delay(1200)
                        db.localTasks().setStatus(task.id, LocalTaskStatus.CONCLUIDA.name, null, System.currentTimeMillis())
                        db.localActionLog().insert(
                            LocalActionLog(taskId = task.id, action = type.name, result = "SUCESSO", detail = "Curtida registrada na tela"),
                        )
                        _status.value = "Tarefa concluída"
                        _currentTaskId.value = null
                        return
                    } else {
                        log("Botão Curtir não encontrado; aguardando")
                        delay(1200)
                    }
                }
                LocalAction.TOCAR_COMENTAR -> {
                    val node = LocalBridge.findClickable(listOf("comentar", "comment"))
                    if (node != null && LocalBridge.click(node)) {
                        log("Campo de comentário aberto")
                        delay(1200)
                        val field = LocalBridge.findEditable()
                        if (field != null && task.message.isNotBlank() && LocalBridge.setText(field, task.message)) {
                            hasMessage = true
                            log("Comentário preenchido")
                        }
                    } else {
                        log("Botão Comentar não encontrado; aguardando")
                        delay(1200)
                    }
                }
                LocalAction.DIGITAR_COMENTARIO -> {
                    val field = LocalBridge.findEditable()
                    if (field != null && task.message.isNotBlank() && LocalBridge.setText(field, task.message)) {
                        hasMessage = true
                        log("Comentário preenchido")
                        delay(1000)
                    } else {
                        delay(1200)
                    }
                }
                LocalAction.TOCAR_PUBLICAR -> {
                    val node = LocalBridge.findClickable(listOf("publicar", "post", "enviar", "send"))
                    if (node != null && LocalBridge.click(node)) {
                        log("Comentário publicado")
                        delay(1500)
                        db.localTasks().setStatus(task.id, LocalTaskStatus.CONCLUIDA.name, null, System.currentTimeMillis())
                        db.localActionLog().insert(
                            LocalActionLog(taskId = task.id, action = "COMMENT", result = "SUCESSO", detail = "Comentário enviado"),
                        )
                        _status.value = "Tarefa concluída"
                        _currentTaskId.value = null
                        return
                    } else {
                        log("Botão Publicar não encontrado; aguardando")
                        delay(1200)
                    }
                }
                LocalAction.TOCAR_SEGUIDORES -> {
                    val node = LocalBridge.findClickable(listOf("seguidores", "followers"))
                    if (node != null && LocalBridge.click(node)) { log("Seguidores abertos"); delay(1500) }
                    else { log("Seguidores n\u00e3o encontrado; aguardando"); delay(1200) }
                }
                LocalAction.TOCAR_SEGUINDO -> {
                    val node = LocalBridge.findClickable(listOf("seguindo", "following"))
                    if (node != null && LocalBridge.click(node)) { log("Seguindo aberto"); delay(1500) }
                    else { log("Seguindo n\u00e3o encontrado; aguardando"); delay(1200) }
                }
                LocalAction.TOCAR_ATIVIDADE -> {
                    val node = LocalBridge.findClickable(listOf("sua atividade", "your activity", "atividade", "activity"))
                    if (node != null && LocalBridge.click(node)) { log("Atividade aberta"); delay(1500) }
                    else { log("Atividade n\u00e3o encontrada; aguardando"); delay(1200) }
                }
                LocalAction.TOCAR_NOTIFICACOES -> {
                    val node = LocalBridge.findClickable(listOf("notifica\u00e7\u00f5es", "notifications", "atividade recente", "recent activity"))
                    if (node != null && LocalBridge.click(node)) { log("Notifica\u00e7\u00f5es abertas"); delay(1500) }
                    else { log("Notifica\u00e7\u00f5es n\u00e3o encontradas; aguardando"); delay(1200) }
                }
                LocalAction.TOCAR_EXPLORAR -> {
                    val node = LocalBridge.findClickable(listOf("explorar", "explore", "descobrir", "discover"))
                    if (node != null && LocalBridge.click(node)) { log("Explorar aberto"); delay(1500) }
                    else { log("Explorar n\u00e3o encontrado; aguardando"); delay(1200) }
                }
                LocalAction.TOCAR_REELS -> {
                    val node = LocalBridge.findClickable(listOf("reels", "clipes", "clips"))
                    if (node != null && LocalBridge.click(node)) { log("Reels aberto"); delay(1500) }
                    else { log("Reels n\u00e3o encontrado; aguardando"); delay(1200) }
                }
                LocalAction.TOCAR_PESQUISA -> {
                    val node = LocalBridge.findClickable(listOf("pesquisar", "search"))
                    if (node != null && LocalBridge.click(node)) { log("Pesquisa aberta"); delay(1500) }
                    else { log("Pesquisa n\u00e3o encontrada; aguardando"); delay(1200) }
                }
                LocalAction.TOCAR_ENVIAR -> {
                    val node = LocalBridge.findClickable(listOf("enviar", "send"))
                    if (node != null && LocalBridge.click(node)) {
                        log("Mensagem enviada")
                        delay(1500)
                        db.localTasks().setStatus(task.id, LocalTaskStatus.CONCLUIDA.name, null, System.currentTimeMillis())
                        db.localActionLog().insert(
                            LocalActionLog(taskId = task.id, action = "SEND_DM", result = "SUCESSO", detail = "Mensagem enviada para ${task.targetUsername}"),
                        )
                        _status.value = "Tarefa concluída"
                        _currentTaskId.value = null
                        return
                    } else {
                        log("Botão Enviar não encontrado; aguardando")
                        delay(1200)
                    }
                }
            }
        }
        fail(LocalPlanner.describeFailure(LocalBridge.screen.value, attempts))
    }
}
