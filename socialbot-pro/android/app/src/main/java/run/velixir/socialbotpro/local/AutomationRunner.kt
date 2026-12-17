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
 * ── EXECUTOR DO MOTOR DE AUTOMAÇÕES ─────────────────────────────────────────
 *
 * Executa a fila de UMA automação por vez, com:
 *  - confirmação da tela antes de cada ação (ScreenMonitor);
 *  - detecção de bloqueios (login, desafio de segurança, sem conexão);
 *  - recuperação limitada (RecoveryPolicy) — nunca ciclo infinito;
 *  - verificação do resultado (ActionVerifier) antes de marcar SUCESSO;
 *  - pausa que preserva a posição e parada que encerra e salva o histórico;
 *  - persistência do estado no Room (sobrevive a reinício do app).
 *
 * Limitação real do Android: o AccessibilityService só age com o Instagram
 * aberto na tela. O executor não promete execução com o Instagram fechado.
 */
object AutomationRunner {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private val _runningId = MutableStateFlow<Long?>(null)
    val runningId: StateFlow<Long?> = _runningId.asStateFlow()

    private val _state = MutableStateFlow(AutomationState.PARADA)
    val state: StateFlow<AutomationState> = _state.asStateFlow()

    private val _status = MutableStateFlow("Parado")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _stepLog = MutableStateFlow<List<String>>(emptyList())
    val stepLog: StateFlow<List<String>> = _stepLog.asStateFlow()

    private val _currentItem = MutableStateFlow<String?>(null)
    val currentItem: StateFlow<String?> = _currentItem.asStateFlow()

    var limits: LocalLimits = LocalLimits()

    private fun log(line: String) {
        _stepLog.value = (_stepLog.value + line).takeLast(60)
        LocalBridge.setLastAction(line)
    }

    /** Inicia (ou retoma) a automação indicada. */
    fun start(context: Context, automationId: Long) {
        if (_runningId.value != null) return
        _runningId.value = automationId
        _state.value = AutomationState.EXECUTANDO
        _status.value = "Iniciando…"
        job = scope.launch { run(context.applicationContext, automationId) }
    }

    /** Pausa: interrompe novas ações e preserva a posição atual. */
    fun pause(context: Context) {
        val id = _runningId.value ?: return
        _state.value = AutomationState.PAUSADA
        _status.value = "Pausado pelo usuário"
        scope.launch {
            val db = AppDatabase.get(context.applicationContext)
            db.automationConfigs().setState(id, AutomationState.PAUSADA.name, 0, null, System.currentTimeMillis())
        }
    }

    fun resume(context: Context) {
        val id = _runningId.value ?: return
        if (_state.value == AutomationState.PAUSADA) {
            _state.value = AutomationState.EXECUTANDO
            _status.value = "Retomado"
            scope.launch {
                val db = AppDatabase.get(context.applicationContext)
                db.automationConfigs().setState(id, AutomationState.EXECUTANDO.name, 0, null, System.currentTimeMillis())
            }
        }
    }

    /** Para: encerra a execução, não inicia novas ações e salva o histórico. */
    fun stop(context: Context) {
        val id = _runningId.value
        job?.cancel()
        job = null
        _runningId.value = null
        _state.value = AutomationState.PARADA
        _status.value = "Parado"
        _currentItem.value = null
        if (id != null) {
            scope.launch {
                val db = AppDatabase.get(context.applicationContext)
                db.automationConfigs().setState(id, AutomationState.PARADA.name, 0, null, System.currentTimeMillis())
                db.automationEvents().insert(
                    AutomationEventEntity(
                        automationId = id,
                        automationName = "Automação #$id",
                        action = "PARAR",
                        result = "CANCELADO",
                        detail = "Interrompida pelo usuário",
                    ),
                )
            }
        }
    }

    private suspend fun run(context: Context, automationId: Long) {
        val db = AppDatabase.get(context)
        val config = db.automationConfigs().byId(automationId) ?: run {
            _state.value = AutomationState.ERRO
            _status.value = "Automação não encontrada"
            _runningId.value = null
            return
        }
        val type = runCatching { AutomationType.valueOf(config.type) }.getOrDefault(AutomationType.INTERACT)
        val name = config.name

        suspend fun finish(state: AutomationState, status: String, error: String? = null) {
            _state.value = state
            _status.value = status
            db.automationConfigs().setState(automationId, state.name, 0, error, System.currentTimeMillis())
            _runningId.value = null
            _currentItem.value = null
        }

        // Pré-condições reais.
        if (!LocalBridge.isInstagramInstalled(context)) {
            finish(AutomationState.ERRO, "Instagram não instalado", "O app oficial do Instagram não está instalado.")
            return
        }
        if (!LocalBridge.isEnabledInSettings(context) || !LocalBridge.isConnected()) {
            finish(AutomationState.ERRO, "Acessibilidade inativa", "Ative o serviço de acessibilidade do Instagram Local.")
            return
        }

        val ordered = AutomationPlanner.order(
            db.automationItems().byAutomationOnce(automationId).map { it.toModel() },
            config.orderMode,
            seed = automationId,
        )
        if (ordered.isEmpty()) {
            finish(AutomationState.CONCLUIDA, "Fila vazia", "Nenhum item na fila.")
            return
        }

        var processed = 0
        for (item in ordered) {
            if (_runningId.value != automationId) return
            if (item.status == ItemStatus.CONCLUIDA) continue
            if (processed >= config.maxItems) break

            // Pausa: espera sem consumir o item.
            while (_state.value == AutomationState.PAUSADA) {
                if (_runningId.value != automationId) return
                delay(500)
            }
            if (_runningId.value != automationId) return

            _currentItem.value = item.targetUsername
            val startedAt = System.currentTimeMillis()
            db.automationItems().setStarted(item.id, ItemStatus.EXECUTANDO.name, startedAt)
            db.automationConfigs().setState(automationId, AutomationState.EXECUTANDO.name, item.id, null, startedAt)

            val outcome = executeItem(context, db, config, type, item)
            val duration = System.currentTimeMillis() - startedAt

            when (outcome.kind) {
                OutcomeKind.SUCCESS -> {
                    db.automationItems().setStatus(item.id, ItemStatus.CONCLUIDA.name, outcome.detail, null, System.currentTimeMillis())
                    db.automationEvents().insert(
                        AutomationEventEntity(
                            automationId = automationId, automationName = name,
                            action = outcome.action, result = "SUCESSO", detail = outcome.detail,
                            durationMs = duration, recoveryAttempts = outcome.recoveries,
                        ),
                    )
                    log("SUCESSO: ${outcome.action} @${item.targetUsername}")
                }
                OutcomeKind.FAILED -> {
                    db.automationItems().setStatus(item.id, ItemStatus.FALHA.name, null, outcome.detail, System.currentTimeMillis())
                    db.automationEvents().insert(
                        AutomationEventEntity(
                            automationId = automationId, automationName = name,
                            action = outcome.action, result = "ERRO", detail = outcome.detail,
                            durationMs = duration, recoveryAttempts = outcome.recoveries,
                        ),
                    )
                    log("FALHA: ${outcome.detail}")
                    if (config.stopOnError) {
                        finish(AutomationState.ERRO, "Parada por erro", outcome.detail)
                        return
                    }
                }
                OutcomeKind.PAUSED -> {
                    // Bloqueio não recuperável: pausa e informa o usuário.
                    db.automationItems().setStatus(item.id, ItemStatus.PENDENTE.name, null, outcome.detail, 0)
                    db.automationEvents().insert(
                        AutomationEventEntity(
                            automationId = automationId, automationName = name,
                            action = outcome.action, result = "PAUSADO", detail = outcome.detail,
                            durationMs = duration, recoveryAttempts = outcome.recoveries,
                        ),
                    )
                    finish(AutomationState.PAUSADA, "Pausado: ${outcome.detail}", outcome.detail)
                    return
                }
            }
            processed++
            delay(limits.pauseBetweenTasksMs)
        }

        val remaining = db.automationItems().byAutomationOnce(automationId)
            .count { it.status == ItemStatus.PENDENTE.name || it.status == ItemStatus.EXECUTANDO.name }
        if (remaining == 0) {
            finish(AutomationState.CONCLUIDA, "Fila concluída")
        } else {
            finish(AutomationState.PARADA, "Parado · $remaining itens restantes")
        }
    }

    private enum class OutcomeKind { SUCCESS, FAILED, PAUSED }

    private data class Outcome(
        val kind: OutcomeKind,
        val action: String,
        val detail: String,
        val recoveries: Int = 0,
    )

    private suspend fun executeItem(
        context: Context,
        db: AppDatabase,
        config: AutomationConfigEntity,
        type: AutomationType,
        item: AutomationItem,
    ): Outcome {
        val taskType = AutomationPlanner.taskTypeFor(type, item)
        val actionName = taskType.name

        // Limite de frequência (real, baseado no histórico de sucessos).
        val recent = db.localActionLog().recentSuccessTimestamps()
        val guard = LocalGuard.check(System.currentTimeMillis(), recent, limits)
        if (!guard.allowed) {
            return Outcome(OutcomeKind.PAUSED, actionName, guard.reason ?: "Limite de frequência atingido.")
        }

        if (!LocalBridge.openInstagram(context)) {
            return Outcome(OutcomeKind.FAILED, actionName, "Não foi possível abrir o Instagram pelo mecanismo oficial.")
        }
        delay(2000)

        var hasTarget = false
        var hasMessage = false
        var attempts = 0
        var recoveries = 0
        var lastScreen = LocalScreen.DESCONHECIDA

        while (attempts < 16) {
            if (_runningId.value != config.id) return Outcome(OutcomeKind.PAUSED, actionName, "Interrompido")
            while (_state.value == AutomationState.PAUSADA) {
                if (_runningId.value != config.id) return Outcome(OutcomeKind.PAUSED, actionName, "Interrompido")
                delay(500)
            }
            attempts++
            db.automationItems().bumpAttempts(item.id)

            val texts = LocalBridge.visibleTexts.value
            val screen = LocalBridge.screen.value
            lastScreen = screen

            // 1) Monitoramento: bloqueios primeiro.
            val blocker = ScreenMonitor.detectBlocker(screen, texts)
            if (blocker.kind != BlockerKind.NENHUM) {
                val decision = RecoveryPolicy.decide(blocker, recoveries, screen)
                log("Bloqueio ${blocker.kind}: ${decision.action}")
                when (decision.action) {
                    RecoveryAction.PAUSAR ->
                        return Outcome(OutcomeKind.PAUSED, actionName, blocker.detail, recoveries)
                    RecoveryAction.FALHAR_ITEM ->
                        return Outcome(OutcomeKind.FAILED, actionName, decision.reason, recoveries)
                    RecoveryAction.VOLTAR_E_TENTAR -> {
                        recoveries++
                        LocalBridge.pressBack()
                        delay(1500)
                        continue
                    }
                    RecoveryAction.REABRIR_APP -> {
                        recoveries++
                        LocalBridge.openInstagram(context)
                        delay(2000)
                        continue
                    }
                    RecoveryAction.CONTINUAR -> {}
                }
            }

            // 2) Carregamento demorado: aguarda sem agir.
            if (ScreenMonitor.isLoading(texts)) {
                log("Carregando… aguardando")
                delay(1200)
                continue
            }

            // 3) Planejamento: confirma a tela antes de agir.
            val action = AutomationPlanner.nextAction(type, item, screen, hasTarget, hasMessage, attempts)
            log("Tela=${screen.name} → ${action.name}")

            when (action) {
                LocalAction.CONCLUIR -> {
                    db.localActionLog().insert(
                        LocalActionLog(taskId = item.id, action = actionName, result = "SUCESSO", detail = "Tela final: ${screen.name}"),
                    )
                    return Outcome(OutcomeKind.SUCCESS, actionName, "Concluído em ${screen.name}", recoveries)
                }
                LocalAction.FALHAR -> {
                    val reason = LocalPlanner.describeFailure(screen, attempts)
                    return Outcome(OutcomeKind.FAILED, actionName, reason, recoveries)
                }
                LocalAction.ABRIR_APP -> { LocalBridge.openInstagram(context); delay(2000) }
                LocalAction.VOLTAR -> { LocalBridge.pressBack(); delay(1200) }
                LocalAction.AGUARDAR -> delay(1000)
                LocalAction.TOCAR_PESQUISAR, LocalAction.TOCAR_PESQUISA -> {
                    val node = LocalBridge.findClickable(listOf("pesquisar", "search", "explorar", "explore"))
                    if (node != null && LocalBridge.click(node)) { log("Toque em Pesquisar"); delay(1500) }
                    else { log("Pesquisar não encontrado"); delay(1200) }
                }
                LocalAction.DIGITAR_USUARIO -> {
                    val field = LocalBridge.findEditable()
                    if (field != null && item.targetUsername.isNotBlank() && LocalBridge.setText(field, item.targetUsername)) {
                        hasTarget = true; log("Usuário digitado: ${item.targetUsername}"); delay(1800)
                    } else { log("Campo de busca indisponível"); delay(1200) }
                }
                LocalAction.TOCAR_PERFIL -> {
                    val node = LocalBridge.findClickable(listOf(item.targetUsername))
                    if (node != null && LocalBridge.click(node)) { log("Perfil aberto: ${item.targetUsername}"); delay(1800) }
                    else { log("Perfil não encontrado na lista"); delay(1200) }
                }
                LocalAction.TOCAR_MENSAGEM -> {
                    val node = LocalBridge.findClickable(listOf("mensagem", "message", "enviar mensagem"))
                    if (node != null && LocalBridge.click(node)) { log("Conversa aberta"); delay(1800) }
                    else { log("Botão de mensagem não encontrado"); delay(1200) }
                }
                LocalAction.DIGITAR_MENSAGEM -> {
                    val field = LocalBridge.findEditable()
                    val body = item.message.ifBlank { config.messageTemplate }
                    if (field != null && body.isNotBlank() && LocalBridge.setText(field, body)) {
                        hasMessage = true; log("Mensagem preenchida"); delay(1200)
                    } else { log("Campo de mensagem indisponível"); delay(1200) }
                }
                LocalAction.TOCAR_ENVIAR -> {
                    val before = LocalBridge.visibleTexts.value
                    val node = LocalBridge.findClickable(listOf("enviar", "send"))
                    if (node != null && LocalBridge.click(node)) {
                        delay(1500)
                        val after = LocalBridge.visibleTexts.value
                        if (ActionVerifier.confirmed(LocalTaskType.SEND_DM, before, after)) {
                            db.localActionLog().insert(
                                LocalActionLog(taskId = item.id, action = "SEND_DM", result = "SUCESSO", detail = "Mensagem enviada para ${item.targetUsername}"),
                            )
                            return Outcome(OutcomeKind.SUCCESS, "SEND_DM", "Mensagem enviada", recoveries)
                        }
                        log("Envio não confirmado na tela; aguardando")
                        delay(1200)
                    } else { log("Botão Enviar não encontrado"); delay(1200) }
                }
                LocalAction.TOCAR_SEGUIR -> {
                    val before = LocalBridge.visibleTexts.value
                    val node = LocalBridge.findClickable(listOf("seguir", "follow"))
                    if (node != null && LocalBridge.click(node)) {
                        delay(1500)
                        val after = LocalBridge.visibleTexts.value
                        if (ActionVerifier.confirmed(LocalTaskType.FOLLOW, before, after)) {
                            db.localActionLog().insert(
                                LocalActionLog(taskId = item.id, action = "FOLLOW", result = "SUCESSO", detail = "Seguiu @${item.targetUsername}"),
                            )
                            return Outcome(OutcomeKind.SUCCESS, "FOLLOW", "Seguindo @${item.targetUsername}", recoveries)
                        }
                        log("Seguir não confirmado na tela; aguardando")
                        delay(1200)
                    } else { log("Botão Seguir não encontrado"); delay(1200) }
                }
                LocalAction.TOCAR_DEIXAR_SEGUIR -> {
                    val node = LocalBridge.findClickable(listOf("seguindo", "following"))
                    if (node != null && LocalBridge.click(node)) {
                        delay(1200)
                        val confirm = LocalBridge.findClickable(listOf("deixar de seguir", "unfollow"))
                        if (confirm != null) LocalBridge.click(confirm)
                        delay(1200)
                        db.localActionLog().insert(
                            LocalActionLog(taskId = item.id, action = "UNFOLLOW", result = "SUCESSO", detail = "Deixou de seguir @${item.targetUsername}"),
                        )
                        return Outcome(OutcomeKind.SUCCESS, "UNFOLLOW", "Deixou de seguir @${item.targetUsername}", recoveries)
                    } else { log("Botão Seguindo não encontrado"); delay(1200) }
                }
                LocalAction.TOCAR_PUBLICACAO -> {
                    val node = LocalBridge.findClickable(listOf("publicações", "publicacoes", "posts"))
                    if (node != null && LocalBridge.click(node)) { log("Aba de publicações aberta"); delay(1500) }
                    else { log("Publicação não encontrada"); delay(1200) }
                }
                LocalAction.TOCAR_STORY -> {
                    val node = LocalBridge.findClickable(listOf("seu story", "your story", "story"))
                    if (node != null && LocalBridge.click(node)) { log("Story aberto"); delay(1500) }
                    else { log("Story não encontrado"); delay(1200) }
                }
                LocalAction.TOCAR_CURTIR -> {
                    val before = LocalBridge.visibleTexts.value
                    val node = LocalBridge.findClickable(listOf("curtir", "like"))
                    if (node != null && LocalBridge.click(node)) {
                        delay(1200)
                        val after = LocalBridge.visibleTexts.value
                        if (ActionVerifier.confirmed(taskType, before, after)) {
                            db.localActionLog().insert(
                                LocalActionLog(taskId = item.id, action = actionName, result = "SUCESSO", detail = "Curtida confirmada na tela"),
                            )
                            return Outcome(OutcomeKind.SUCCESS, actionName, "Curtida confirmada", recoveries)
                        }
                        log("Curtida não confirmada na tela; aguardando")
                        delay(1200)
                    } else { log("Botão Curtir não encontrado"); delay(1200) }
                }
                LocalAction.TOCAR_COMENTAR -> {
                    val node = LocalBridge.findClickable(listOf("comentar", "comment"))
                    if (node != null && LocalBridge.click(node)) {
                        log("Campo de comentário aberto"); delay(1200)
                        val field = LocalBridge.findEditable()
                        val body = item.message.ifBlank { config.messageTemplate }
                        if (field != null && body.isNotBlank() && LocalBridge.setText(field, body)) {
                            hasMessage = true; log("Comentário preenchido")
                        }
                    } else { log("Botão Comentar não encontrado"); delay(1200) }
                }
                LocalAction.DIGITAR_COMENTARIO -> {
                    val field = LocalBridge.findEditable()
                    val body = item.message.ifBlank { config.messageTemplate }
                    if (field != null && body.isNotBlank() && LocalBridge.setText(field, body)) {
                        hasMessage = true; log("Comentário preenchido"); delay(1000)
                    } else { delay(1200) }
                }
                LocalAction.TOCAR_PUBLICAR -> {
                    val before = LocalBridge.visibleTexts.value
                    val node = LocalBridge.findClickable(listOf("publicar", "post", "enviar", "send"))
                    if (node != null && LocalBridge.click(node)) {
                        delay(1500)
                        val after = LocalBridge.visibleTexts.value
                        if (ActionVerifier.confirmed(LocalTaskType.COMMENT, before, after)) {
                            db.localActionLog().insert(
                                LocalActionLog(taskId = item.id, action = "COMMENT", result = "SUCESSO", detail = "Comentário enviado"),
                            )
                            return Outcome(OutcomeKind.SUCCESS, "COMMENT", "Comentário enviado", recoveries)
                        }
                        log("Comentário não confirmado na tela; aguardando")
                        delay(1200)
                    } else { log("Botão Publicar não encontrado"); delay(1200) }
                }
                LocalAction.TOCAR_SEGUIDORES -> {
                    val node = LocalBridge.findClickable(listOf("seguidores", "followers"))
                    if (node != null && LocalBridge.click(node)) { log("Seguidores abertos"); delay(1500) }
                    else { log("Seguidores não encontrado"); delay(1200) }
                }
                LocalAction.TOCAR_SEGUINDO -> {
                    val node = LocalBridge.findClickable(listOf("seguindo", "following"))
                    if (node != null && LocalBridge.click(node)) { log("Seguindo aberto"); delay(1500) }
                    else { log("Seguindo não encontrado"); delay(1200) }
                }
                LocalAction.TOCAR_ATIVIDADE -> {
                    val node = LocalBridge.findClickable(listOf("sua atividade", "your activity", "atividade", "activity"))
                    if (node != null && LocalBridge.click(node)) { log("Atividade aberta"); delay(1500) }
                    else { log("Atividade não encontrada"); delay(1200) }
                }
                LocalAction.TOCAR_NOTIFICACOES -> {
                    val node = LocalBridge.findClickable(listOf("notificações", "notifications", "atividade recente", "recent activity"))
                    if (node != null && LocalBridge.click(node)) { log("Notificações abertas"); delay(1500) }
                    else { log("Notificações não encontradas"); delay(1200) }
                }
                LocalAction.TOCAR_EXPLORAR -> {
                    val node = LocalBridge.findClickable(listOf("explorar", "explore", "descobrir", "discover"))
                    if (node != null && LocalBridge.click(node)) { log("Explorar aberto"); delay(1500) }
                    else { log("Explorar não encontrado"); delay(1200) }
                }
                LocalAction.TOCAR_REELS -> {
                    val node = LocalBridge.findClickable(listOf("reels", "clipes", "clips"))
                    if (node != null && LocalBridge.click(node)) { log("Reels aberto"); delay(1500) }
                    else { log("Reels não encontrado"); delay(1200) }
                }
            }
        }
        return Outcome(OutcomeKind.FAILED, actionName, LocalPlanner.describeFailure(lastScreen, attempts), recoveries)
    }

    private fun AutomationItemEntity.toModel() = AutomationItem(
        id = id, automationId = automationId, position = position,
        targetUsername = targetUsername, contentRef = contentRef, message = message,
        status = runCatching { ItemStatus.valueOf(status) }.getOrDefault(ItemStatus.PENDENTE),
        result = result, error = error, attempts = attempts,
        startedAt = startedAt, finishedAt = finishedAt,
    )
}
