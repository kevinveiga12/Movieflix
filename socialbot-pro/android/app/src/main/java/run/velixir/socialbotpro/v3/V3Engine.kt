package run.velixir.socialbotpro.v3

import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import run.velixir.socialbotpro.data.AppDatabase
import org.json.JSONObject

/**
 * ── SESSÃO: gerencia o estado da sessão do Instagram WebView ────────────────
 */
object InstagramSessionManager {

    private val _snapshot = MutableStateFlow(SessionSnapshot(SessionState.NAO_CONECTADO))
    val snapshot: StateFlow<SessionSnapshot> = _snapshot.asStateFlow()

    private val _username = MutableStateFlow<String?>(null)
    val username: StateFlow<String?> = _username.asStateFlow()

    private val _fullName = MutableStateFlow<String?>(null)
    val fullName: StateFlow<String?> = _fullName.asStateFlow()

    private val _profilePic = MutableStateFlow<String?>(null)
    val profilePic: StateFlow<String?> = _profilePic.asStateFlow()

    /** Reavalia a sessão com as evidências atuais da WebView. */
    fun refresh(context: Context) {
        val snap = SessionStateMachine.evaluate(
            url = InstagramWebViewManager.currentUrl.value,
            hasSessionCookie = InstagramWebViewManager.hasSessionCookie(),
            pageTexts = InstagramWebViewManager.pageTexts.value,
            username = _username.value,
            fullName = _fullName.value,
            profilePicUrl = _profilePic.value,
            now = System.currentTimeMillis(),
            loadError = InstagramWebViewManager.loadError.value,
        )
        _snapshot.value = snap
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                AppDatabase.get(context.applicationContext).v3Session().save(
                    InstagramSessionStateEntity(
                        state = snap.state.name,
                        username = snap.username,
                        fullName = snap.fullName,
                        profilePicUrl = snap.profilePicUrl,
                        detail = snap.detail,
                        lastUpdate = snap.lastUpdate,
                    ),
                )
            }
        }
    }

    /** Extrai o @usuário da página atual (dados visíveis, nunca inventados). */
    fun captureProfileFromPage() {
        val texts = InstagramWebViewManager.pageTexts.value
        val handle = texts.firstOrNull { it.startsWith("@") && it.length in 2..40 }
            ?.removePrefix("@")?.trim()
        if (!handle.isNullOrBlank()) {
            _username.value = handle
            _fullName.value = texts.firstOrNull { it.length in 2..60 && !it.startsWith("@") && it != handle }
        }
    }

    fun logout(context: Context) {
        InstagramWebViewManager.logout()
        _username.value = null
        _fullName.value = null
        _profilePic.value = null
        _snapshot.value = SessionSnapshot(SessionState.NAO_CONECTADO, lastUpdate = System.currentTimeMillis())
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                AppDatabase.get(context.applicationContext).v3Session().save(
                    InstagramSessionStateEntity(state = SessionState.NAO_CONECTADO.name, lastUpdate = System.currentTimeMillis()),
                )
            }
        }
    }
}

/**
 * ── MOTOR DE EXECUÇÃO 3.0 ───────────────────────────────────────────────────
 *
 * Independente da interface. Processa a fila de UMA automação por vez:
 *  - sequencial, com pausa/retomada/encerramento reais;
 *  - estado persistido no Room (sobrevive a fechar o app);
 *  - não repete tarefas já CONCLUIDA;
 *  - respeita janela de horário, limites por execução/hora/dia e duração máxima;
 *  - exige confirmação quando configurado (AGUARDANDO_CONFIRMACAO);
 *  - registra cada evento no histórico real.
 *
 * As tarefas são de PREPARAÇÃO/ORGANIZAÇÃO: abrem o conteúdo na WebView para
 * revisão e confirmação do usuário. Não executa interações sociais em massa.
 */
object AutomationEngineV3 {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private val _runningId = MutableStateFlow<Long?>(null)
    val runningId: StateFlow<Long?> = _runningId.asStateFlow()

    private val _state = MutableStateFlow(V3AutomationState.PARADA)
    val state: StateFlow<V3AutomationState> = _state.asStateFlow()

    private val _status = MutableStateFlow("Parado")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _currentTask = MutableStateFlow<String?>(null)
    val currentTask: StateFlow<String?> = _currentTask.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private fun log(line: String) {
        _log.value = (_log.value + line).takeLast(80)
    }

    fun settingsOf(entity: AutomationV3Entity): V3AutomationSettings {
        if (entity.settingsJson.isBlank()) return V3AutomationSettings()
        return runCatching {
            val o = JSONObject(entity.settingsJson)
            V3AutomationSettings(
                maxItems = o.optInt("maxItems", 20),
                orderMode = o.optString("orderMode", "lista"),
                startDate = o.optString("startDate", ""),
                startTime = o.optString("startTime", ""),
                endTime = o.optString("endTime", ""),
                daysOfWeek = o.optString("daysOfWeek", "1,2,3,4,5,6,7"),
                intervalSeconds = o.optInt("intervalSeconds", 15),
                maxPerRun = o.optInt("maxPerRun", 20),
                maxPerHour = o.optInt("maxPerHour", 20),
                maxPerDay = o.optInt("maxPerDay", 60),
                maxDurationMinutes = o.optInt("maxDurationMinutes", 60),
                pauseOnError = o.optBoolean("pauseOnError", false),
                requireConfirmation = o.optBoolean("requireConfirmation", true),
                continueAfterDone = o.optBoolean("continueAfterDone", true),
                stopAtMaxItems = o.optBoolean("stopAtMaxItems", true),
            )
        }.getOrDefault(V3AutomationSettings())
    }

    fun settingsJson(s: V3AutomationSettings): String = JSONObject().apply {
        put("maxItems", s.maxItems)
        put("orderMode", s.orderMode)
        put("startDate", s.startDate)
        put("startTime", s.startTime)
        put("endTime", s.endTime)
        put("daysOfWeek", s.daysOfWeek)
        put("intervalSeconds", s.intervalSeconds)
        put("maxPerRun", s.maxPerRun)
        put("maxPerHour", s.maxPerHour)
        put("maxPerDay", s.maxPerDay)
        put("maxDurationMinutes", s.maxDurationMinutes)
        put("pauseOnError", s.pauseOnError)
        put("requireConfirmation", s.requireConfirmation)
        put("continueAfterDone", s.continueAfterDone)
        put("stopAtMaxItems", s.stopAtMaxItems)
    }.toString()

    fun start(context: Context, automationId: Long) {
        if (_runningId.value != null) return
        _runningId.value = automationId
        _state.value = V3AutomationState.EXECUTANDO
        _status.value = "Iniciando…"
        job = scope.launch { run(context.applicationContext, automationId) }
    }

    fun pause(context: Context) {
        val id = _runningId.value ?: return
        _state.value = V3AutomationState.PAUSADA
        _status.value = "Pausado pelo usuário"
        scope.launch {
            runCatching {
                AppDatabase.get(context.applicationContext).v3Automations()
                    .setState(id, V3AutomationState.PAUSADA.name, 0, null, System.currentTimeMillis())
            }
        }
    }

    fun resume(context: Context) {
        val id = _runningId.value ?: return
        if (_state.value == V3AutomationState.PAUSADA) {
            _state.value = V3AutomationState.EXECUTANDO
            _status.value = "Retomado"
            scope.launch {
                runCatching {
                    AppDatabase.get(context.applicationContext).v3Automations()
                        .setState(id, V3AutomationState.EXECUTANDO.name, 0, null, System.currentTimeMillis())
                }
            }
        }
    }

    fun stop(context: Context) {
        val id = _runningId.value
        job?.cancel()
        job = null
        _runningId.value = null
        _state.value = V3AutomationState.PARADA
        _status.value = "Parado"
        _currentTask.value = null
        if (id != null) {
            scope.launch {
                runCatching {
                    val db = AppDatabase.get(context.applicationContext)
                    db.v3Automations().setState(id, V3AutomationState.PARADA.name, 0, null, System.currentTimeMillis())
                    db.v3Events().insert(
                        AutomationEventV3Entity(
                            automationId = id, automationName = "Automação #$id",
                            action = "ENCERRAR", result = "CANCELADO", detail = "Interrompida pelo usuário",
                        ),
                    )
                }
            }
        }
    }

    private suspend fun run(context: Context, automationId: Long) {
        val db = AppDatabase.get(context)
        val entity = db.v3Automations().byId(automationId) ?: run {
            _state.value = V3AutomationState.ERRO
            _status.value = "Automação não encontrada"
            _runningId.value = null
            return
        }
        val settings = settingsOf(entity)
        val name = entity.name

        suspend fun finish(state: V3AutomationState, status: String, error: String? = null) {
            _state.value = state
            _status.value = status
            runCatching {
                db.v3Automations().setState(automationId, state.name, 0, error, System.currentTimeMillis())
            }
            _runningId.value = null
            _currentTask.value = null
        }

        val cal = java.util.Calendar.getInstance()
        if (!V3QueuePlanner.withinWindow(
                settings, cal.get(java.util.Calendar.HOUR_OF_DAY),
                cal.get(java.util.Calendar.MINUTE), cal.get(java.util.Calendar.DAY_OF_WEEK),
            )
        ) {
            finish(V3AutomationState.PARADA, "Fora da janela de horário configurada")
            return
        }

        val startedAt = System.currentTimeMillis()
        val maxDurationMs = settings.maxDurationMinutes.coerceAtLeast(1) * 60_000L
        var processed = 0

        while (true) {
            if (_runningId.value != automationId) return
            while (_state.value == V3AutomationState.PAUSADA) {
                if (_runningId.value != automationId) return
                delay(500)
            }
            if (System.currentTimeMillis() - startedAt > maxDurationMs) {
                finish(V3AutomationState.PARADA, "Tempo máximo de execução atingido")
                return
            }
            if (processed >= settings.maxPerRun) {
                finish(V3AutomationState.PARADA, "Limite por execução atingido ($processed)")
                return
            }

            val tasks = db.v3Tasks().byAutomationOnce(automationId).map { it.toModel() }
            val next = V3QueuePlanner.nextTask(tasks, settings.orderMode, automationId) ?: break

            if (settings.requireConfirmation && next.status == V3TaskStatus.PENDENTE) {
                db.v3Tasks().setStatus(next.id, V3TaskStatus.AGUARDANDO_CONFIRMACAO.name, null, null, 0)
                db.v3Events().insert(
                    AutomationEventV3Entity(
                        automationId = automationId, automationName = name,
                        action = "CONFIRMAR", result = "AGUARDANDO_CONFIRMACAO",
                        detail = "Tarefa '${next.title.ifBlank { next.target }}' aguarda confirmação do usuário.",
                    ),
                )
                finish(V3AutomationState.PARADA, "Aguardando confirmação do usuário")
                return
            }

            _currentTask.value = next.title.ifBlank { next.target }
            val t0 = System.currentTimeMillis()
            db.v3Tasks().setStarted(next.id, V3TaskStatus.EXECUTANDO.name, t0)
            db.v3Tasks().bumpAttempts(next.id)
            db.v3Automations().setState(automationId, V3AutomationState.EXECUTANDO.name, next.id, null, t0)

            // Execução real da tarefa: abre o conteúdo na WebView para revisão.
            val outcome = executeTask(context, entity, next)
            val duration = System.currentTimeMillis() - t0

            when (outcome.first) {
                V3TaskStatus.CONCLUIDA -> {
                    db.v3Tasks().setStatus(next.id, V3TaskStatus.CONCLUIDA.name, outcome.second, null, System.currentTimeMillis())
                    db.v3Events().insert(
                        AutomationEventV3Entity(
                            automationId = automationId, automationName = name,
                            action = next.title.ifBlank { "TAREFA" }, result = "SUCESSO",
                            detail = outcome.second, durationMs = duration,
                        ),
                    )
                    log("SUCESSO: ${next.title.ifBlank { next.target }}")
                }
                V3TaskStatus.FALHA -> {
                    db.v3Tasks().setStatus(next.id, V3TaskStatus.FALHA.name, null, outcome.second, System.currentTimeMillis())
                    db.v3Events().insert(
                        AutomationEventV3Entity(
                            automationId = automationId, automationName = name,
                            action = next.title.ifBlank { "TAREFA" }, result = "ERRO",
                            detail = outcome.second, durationMs = duration,
                        ),
                    )
                    log("FALHA: ${outcome.second}")
                    if (settings.pauseOnError) {
                        finish(V3AutomationState.ERRO, "Pausada por erro", outcome.second)
                        return
                    }
                }
                else -> {
                    db.v3Tasks().setStatus(next.id, V3TaskStatus.PENDENTE.name, null, outcome.second, 0)
                    finish(V3AutomationState.PAUSADA, "Pausado: ${outcome.second}", outcome.second)
                    return
                }
            }
            processed++
            if (settings.stopAtMaxItems && processed >= settings.maxItems) break
            delay(settings.intervalSeconds.coerceAtLeast(1) * 1000L)
        }

        val remaining = db.v3Tasks().byAutomationOnce(automationId)
            .count { it.status == V3TaskStatus.PENDENTE.name || it.status == V3TaskStatus.EXECUTANDO.name }
        if (remaining == 0) finish(V3AutomationState.CONCLUIDA, "Fila concluída")
        else finish(V3AutomationState.PARADA, "Parado · $remaining itens restantes")
    }

    /**
     * Executa uma tarefa de preparação: abre o alvo na WebView do Instagram
     * (perfil ou conteúdo) para revisão do usuário. Só marca CONCLUIDA quando
     * a WebView realmente carregou o alvo.
     */
    private suspend fun executeTask(
        context: Context,
        entity: AutomationV3Entity,
        task: V3Task,
    ): Pair<V3TaskStatus, String> {
        val target = task.target.trim().removePrefix("@")
        if (target.isBlank()) {
            return V3TaskStatus.FALHA to "Tarefa sem alvo (usuário/conteúdo)."
        }
        val url = when {
            target.startsWith("http") -> target
            else -> "https://www.instagram.com/$target/"
        }
        withContext(Dispatchers.Main) { InstagramWebViewManager.load(url) }
        delay(2500)
        val loaded = InstagramWebViewManager.currentUrl.value.contains(target, ignoreCase = true)
        return if (loaded) {
            V3TaskStatus.CONCLUIDA to "Conteúdo aberto na WebView para revisão: $url"
        } else {
            V3TaskStatus.FALHA to "A WebView não confirmou o carregamento de $url"
        }
    }
}

/**
 * ── GERENCIADOR DE PUBLICAÇÕES E MÍDIAS ─────────────────────────────────────
 *
 * Fila persistente de mídias (imagens/vídeos) com legenda e hashtags.
 * A publicação é ASSISTIDA: prepara o item, abre o fluxo oficial do Instagram
 * na WebView e só marca PUBLICADA_CONFIRMADA quando o usuário confirma.
 */
object MediaQueueManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun addMedia(context: Context, items: List<MediaQueueItem>) {
        scope.launch {
            runCatching {
                val db = AppDatabase.get(context.applicationContext)
                val existing = db.v3Media().allOnce()
                var pos = existing.maxOfOrNull { it.position } ?: 0
                val toAdd = items.mapNotNull { item ->
                    val err = MediaQueuePlanner.validate(item.mimeType, item.sizeBytes)
                    if (err != null) return@mapNotNull null
                    pos++
                    MediaItemEntity(
                        uri = item.uri, fileName = item.fileName, mimeType = item.mimeType,
                        sizeBytes = item.sizeBytes, durationMs = item.durationMs,
                        caption = item.caption, hashtags = item.hashtags,
                        position = pos, state = MediaState.PRONTA.name,
                    )
                }
                if (toAdd.isNotEmpty()) db.v3Media().upsertAll(toAdd)
            }
        }
    }

    fun updateCaption(context: Context, id: Long, caption: String, hashtags: String) {
        scope.launch {
            runCatching { AppDatabase.get(context.applicationContext).v3Media().setCaption(id, caption, hashtags) }
        }
    }

    fun remove(context: Context, id: Long) {
        scope.launch { runCatching { AppDatabase.get(context.applicationContext).v3Media().delete(id) } }
    }

    fun clear(context: Context) {
        scope.launch { runCatching { AppDatabase.get(context.applicationContext).v3Media().clear() } }
    }

    fun move(context: Context, items: List<MediaQueueItem>, from: Int, to: Int) {
        scope.launch {
            runCatching {
                val db = AppDatabase.get(context.applicationContext)
                MediaQueuePlanner.reorder(items, from, to).forEach { db.v3Media().setPosition(it.id, it.position) }
            }
        }
    }

    /** Prepara o próximo item e abre o Instagram para publicação assistida. */
    fun prepareNext(context: Context) {
        scope.launch {
            runCatching {
                val db = AppDatabase.get(context.applicationContext)
                val items = db.v3Media().allOnce().map { it.toModel() }
                val next = MediaQueuePlanner.next(items) ?: return@launch
                db.v3Media().setState(next.id, MediaState.AGUARDANDO_CONFIRMACAO.name, "Aguardando confirmação do usuário")
                withContext(Dispatchers.Main) { InstagramWebViewManager.load("https://www.instagram.com/") }
            }
        }
    }

    fun confirmPublished(context: Context, id: Long) {
        scope.launch {
            runCatching {
                AppDatabase.get(context.applicationContext).v3Media()
                    .setState(id, MediaState.PUBLICADA_CONFIRMADA.name, "Confirmada pelo usuário")
            }
        }
    }

    fun markUnconfirmed(context: Context, id: Long) {
        scope.launch {
            runCatching {
                AppDatabase.get(context.applicationContext).v3Media()
                    .setState(id, MediaState.RESULTADO_NAO_CONFIRMADO.name, "Sem confirmação do Instagram")
            }
        }
    }
}

// ── Conversões Entity ↔ Model ───────────────────────────────────────────────

fun AutomationTaskV3Entity.toModel() = V3Task(
    id = id, automationId = automationId, position = position, title = title,
    target = target, payload = payload,
    status = runCatching { V3TaskStatus.valueOf(status) }.getOrDefault(V3TaskStatus.PENDENTE),
    result = result, error = error, attempts = attempts, startedAt = startedAt, finishedAt = finishedAt,
)

fun MediaItemEntity.toModel() = MediaQueueItem(
    id = id, uri = uri, fileName = fileName, mimeType = mimeType, sizeBytes = sizeBytes,
    durationMs = durationMs, caption = caption, hashtags = hashtags, position = position,
    state = runCatching { MediaState.valueOf(state) }.getOrDefault(MediaState.AGUARDANDO),
    result = result, createdAt = createdAt,
)
