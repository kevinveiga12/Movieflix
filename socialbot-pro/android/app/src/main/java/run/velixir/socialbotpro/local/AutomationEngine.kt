package run.velixir.socialbotpro.local

/**
 * ── MOTOR DE AUTOMAÇÕES (lógica pura) ────────────────────────────────────────
 *
 * Kotlin puro (sem Android) para ser testado em JVM por
 * `scripts/test-socialbot-local.sh`.
 *
 * O motor trabalha em cima de ESTADOS REAIS:
 *  - cada automação tem configuração própria, fila de itens e estado;
 *  - antes de agir, confirma a tela atual (nunca age às cegas);
 *  - detecta erros (login, CAPTCHA/desafio, sem conexão, tela inesperada);
 *  - tenta recuperação limitada (nunca ciclo infinito);
 *  - pausar preserva a posição; parar encerra e salva o histórico.
 *
 * Nada aqui inventa resultado: uma ação só é SUCESSO quando a verificação
 * confirma que ela aconteceu.
 */

enum class AutomationType(val label: String) {
    INTERACT("Interações"),
    MESSAGE("Mensagens"),
    FOLLOWERS("Seguidores"),
    PROFILE("Perfil"),
    PUBLISH("Publicações"),
}

enum class AutomationState {
    PARADA,
    EXECUTANDO,
    PAUSADA,
    ERRO,
    CONCLUIDA,
}

enum class ItemStatus {
    PENDENTE,
    EXECUTANDO,
    CONCLUIDA,
    FALHA,
    CANCELADA,
}

/** Motivo de interrupção detectado na interface. */
enum class BlockerKind {
    NENHUM,
    LOGIN,
    DESAFIO_SEGURANCA,
    SEM_CONEXAO,
    TELA_INESPERADA,
    ELEMENTO_AUSENTE,
    LIMITE_FREQUENCIA,
    APP_INDISPONIVEL,
    ACESSIBILIDADE_INATIVA,
}

data class Blocker(
    val kind: BlockerKind,
    val detail: String,
    val recoverable: Boolean,
)

/** Configuração de uma automação (persistida no Room). */
data class AutomationConfig(
    val id: Long = 0,
    val name: String,
    val type: AutomationType,
    /** Ordem: "lista" (como cadastrada) ou "aleatoria". */
    val orderMode: String = "lista",
    val maxItems: Int = 20,
    val intervalSeconds: Int = 15,
    val maxPerHour: Int = 20,
    val maxPerDay: Int = 60,
    val stopOnError: Boolean = false,
    val messageTemplate: String = "",
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
)

/** Item da fila de uma automação. */
data class AutomationItem(
    val id: Long = 0,
    val automationId: Long,
    val position: Int,
    val targetUsername: String = "",
    val contentRef: String = "",
    val message: String = "",
    val status: ItemStatus = ItemStatus.PENDENTE,
    val result: String? = null,
    val error: String? = null,
    val attempts: Int = 0,
    val startedAt: Long = 0,
    val finishedAt: Long = 0,
)

/** Progresso calculado a partir da fila (nunca inventado). */
data class AutomationProgress(
    val total: Int,
    val done: Int,
    val failed: Int,
    val pending: Int,
    val currentTarget: String?,
    val nextStep: String,
    val percent: Int,
)

object AutomationProgressCalculator {
    fun compute(items: List<AutomationItem>, state: AutomationState): AutomationProgress {
        val total = items.size
        val done = items.count { it.status == ItemStatus.CONCLUIDA }
        val failed = items.count { it.status == ItemStatus.FALHA }
        val pending = items.count { it.status == ItemStatus.PENDENTE || it.status == ItemStatus.EXECUTANDO }
        val current = items.firstOrNull { it.status == ItemStatus.EXECUTANDO }
            ?: items.firstOrNull { it.status == ItemStatus.PENDENTE }
        val percent = if (total == 0) 0 else ((done + failed) * 100) / total
        val next = when {
            state == AutomationState.PAUSADA -> "Retomar para continuar de onde parou"
            state == AutomationState.ERRO -> "Corrigir o problema e retomar"
            state == AutomationState.CONCLUIDA -> "Fila concluída"
            current == null -> "Aguardando itens na fila"
            current.status == ItemStatus.EXECUTANDO -> "Executando @${current.targetUsername.ifBlank { "—" }}"
            else -> "Próximo: @${current.targetUsername.ifBlank { "—" }}"
        }
        return AutomationProgress(
            total = total,
            done = done,
            failed = failed,
            pending = pending,
            currentTarget = current?.targetUsername?.takeIf { it.isNotBlank() },
            nextStep = next,
            percent = percent,
        )
    }
}

/** Monitoramento contínuo: classifica o que está na tela. */
object ScreenMonitor {

    private val DESAFIO = listOf(
        "confirme que é você", "confirm it's you", "verificação de segurança", "security check",
        "captcha", "desafio", "challenge", "tente novamente mais tarde", "try again later",
        "atividade suspeita", "suspicious activity", "conta bloqueada", "account suspended",
        "verifique sua conta", "verify your account", "two-factor", "autenticação em dois fatores",
    )
    private val SEM_CONEXAO = listOf(
        "sem conexão", "no connection", "sem internet", "no internet",
        "não foi possível conectar", "couldn't connect", "erro de rede", "network error",
        "verifique sua conexão", "check your connection",
    )
    private val CARREGANDO = listOf(
        "carregando", "loading", "aguarde", "please wait",
    )

    /** Detecta um bloqueio a partir dos textos visíveis e da tela reconhecida. */
    fun detectBlocker(screen: LocalScreen, texts: List<String>): Blocker {
        val joined = texts.joinToString(" | ")
        if (LocalText.containsAny(joined, DESAFIO)) {
            return Blocker(
                BlockerKind.DESAFIO_SEGURANCA,
                "O Instagram pediu verificação de segurança. O app não contorna desafios: resolva manualmente no Instagram e retome.",
                recoverable = false,
            )
        }
        if (LocalText.containsAny(joined, SEM_CONEXAO)) {
            return Blocker(
                BlockerKind.SEM_CONEXAO,
                "Sem conexão com a internet no aparelho.",
                recoverable = true,
            )
        }
        if (screen == LocalScreen.LOGIN) {
            return Blocker(
                BlockerKind.LOGIN,
                "O Instagram está na tela de login. Entre manualmente no app oficial e retome.",
                recoverable = false,
            )
        }
        return Blocker(BlockerKind.NENHUM, "", recoverable = false)
    }

    fun isLoading(texts: List<String>): Boolean =
        texts.isNotEmpty() && LocalText.containsAny(texts.joinToString(" | "), CARREGANDO) &&
            texts.size <= 6

    /** A tela atual é a esperada para o tipo de automação? */
    fun isExpectedScreen(type: AutomationType, screen: LocalScreen): Boolean = when (type) {
        AutomationType.INTERACT -> screen in setOf(
            LocalScreen.PERFIL, LocalScreen.PUBLICACAO, LocalScreen.STORY,
            LocalScreen.INICIO, LocalScreen.PESQUISA, LocalScreen.SEGUIDORES,
            LocalScreen.SEGUINDO, LocalScreen.EXPLORAR, LocalScreen.REELS,
        )
        AutomationType.MESSAGE -> screen in setOf(
            LocalScreen.CONVERSA, LocalScreen.PERFIL, LocalScreen.PESQUISA,
            LocalScreen.INICIO, LocalScreen.LISTA_MENSAGENS,
        )
        AutomationType.FOLLOWERS -> screen in setOf(
            LocalScreen.SEGUIDORES, LocalScreen.SEGUINDO, LocalScreen.PERFIL,
            LocalScreen.PESQUISA, LocalScreen.INICIO,
        )
        AutomationType.PROFILE -> screen in setOf(
            LocalScreen.PERFIL, LocalScreen.PESQUISA, LocalScreen.INICIO,
        )
        AutomationType.PUBLISH -> screen in setOf(
            LocalScreen.INICIO, LocalScreen.PERFIL, LocalScreen.PUBLICACAO,
        )
    }
}

/** Política de recuperação: limitada, sem ciclos infinitos. */
data class RecoveryDecision(
    val action: RecoveryAction,
    val reason: String,
)

enum class RecoveryAction {
    CONTINUAR,
    VOLTAR_E_TENTAR,
    REABRIR_APP,
    PAUSAR,
    FALHAR_ITEM,
}

object RecoveryPolicy {

    const val MAX_RECOVERY_ATTEMPTS = 2

    /**
     * Decide o que fazer diante de um bloqueio.
     * `recoveryAttempts` é quantas vezes este item já tentou recuperar.
     */
    fun decide(blocker: Blocker, recoveryAttempts: Int, screen: LocalScreen): RecoveryDecision {
        if (blocker.kind == BlockerKind.NENHUM) {
            return RecoveryDecision(RecoveryAction.CONTINUAR, "Tela esperada confirmada.")
        }
        if (!blocker.recoverable) {
            return RecoveryDecision(RecoveryAction.PAUSAR, blocker.detail)
        }
        if (recoveryAttempts >= MAX_RECOVERY_ATTEMPTS) {
            return RecoveryDecision(
                RecoveryAction.FALHAR_ITEM,
                "Recuperação esgotada após $recoveryAttempts tentativas: ${blocker.detail}",
            )
        }
        return when (blocker.kind) {
            BlockerKind.SEM_CONEXAO ->
                RecoveryDecision(RecoveryAction.VOLTAR_E_TENTAR, "Aguardar conexão e tentar novamente.")
            BlockerKind.TELA_INESPERADA ->
                RecoveryDecision(RecoveryAction.VOLTAR_E_TENTAR, "Voltar para a tela esperada.")
            BlockerKind.ELEMENTO_AUSENTE ->
                RecoveryDecision(RecoveryAction.VOLTAR_E_TENTAR, "Rolar/voltar e procurar o elemento.")
            BlockerKind.APP_INDISPONIVEL ->
                RecoveryDecision(RecoveryAction.REABRIR_APP, "Reabrir o Instagram pelo mecanismo oficial.")
            BlockerKind.ACESSIBILIDADE_INATIVA ->
                RecoveryDecision(RecoveryAction.PAUSAR, "Serviço de acessibilidade inativo.")
            BlockerKind.LIMITE_FREQUENCIA ->
                RecoveryDecision(RecoveryAction.PAUSAR, "Limite de frequência atingido.")
            else -> RecoveryDecision(RecoveryAction.PAUSAR, blocker.detail)
        }
    }
}

/** Verificação de resultado: a ação só é SUCESSO se a tela confirmar. */
object ActionVerifier {

    /** Textos que confirmam cada ação depois de executada. */
    fun confirmed(type: LocalTaskType, before: List<String>, after: List<String>): Boolean {
        val b = before.joinToString(" | ")
        val a = after.joinToString(" | ")
        if (a.isBlank()) return false
        return when (type) {
            LocalTaskType.FOLLOW -> LocalText.containsAny(a, listOf("seguindo", "following", "solicitado", "requested"))
            LocalTaskType.UNFOLLOW -> LocalText.containsAny(a, listOf("seguir", "follow")) &&
                !LocalText.containsAny(a, listOf("seguindo", "following"))
            LocalTaskType.LIKE_POST, LocalTaskType.LIKE_STORY ->
                LocalText.containsAny(a, listOf("curtido", "liked", "curtir", "like")) && a != b
            LocalTaskType.COMMENT -> LocalText.containsAny(a, listOf("comentário", "comment", "publicado", "posted")) || a != b
            LocalTaskType.SEND_DM -> a != b || LocalText.containsAny(a, listOf("enviado", "sent", "entregue", "delivered"))
            LocalTaskType.OPEN_FOLLOWERS -> LocalText.containsAny(a, listOf("seguidores", "followers"))
            LocalTaskType.OPEN_FOLLOWING -> LocalText.containsAny(a, listOf("seguindo", "following"))
            LocalTaskType.OPEN_ACTIVITY -> LocalText.containsAny(a, listOf("sua atividade", "your activity", "atividade", "activity"))
            LocalTaskType.OPEN_NOTIFICATIONS -> LocalText.containsAny(a, listOf("notificações", "notifications", "atividade recente", "recent activity"))
            LocalTaskType.OPEN_EXPLORE -> LocalText.containsAny(a, listOf("explorar", "explore", "descobrir", "discover"))
            LocalTaskType.OPEN_REELS -> LocalText.containsAny(a, listOf("reels", "clipes", "clips"))
            LocalTaskType.OPEN_SEARCH -> LocalText.containsAny(a, listOf("pesquisar", "search", "recentes", "recent"))
            LocalTaskType.OPEN_PROFILE -> LocalText.containsAny(a, listOf("publicações", "publicacoes", "posts", "seguidores", "followers"))
            LocalTaskType.OPEN_DM -> LocalText.containsAny(a, listOf("mensagem", "message", "enviar", "send"))
            LocalTaskType.OPEN_HOME -> LocalText.containsAny(a, listOf("início", "inicio", "home", "reels"))
        }
    }
}

/** Planejador de passos da automação: dado o tipo e a tela, qual ação tomar. */
object AutomationPlanner {

    /** Converte o tipo da automação no tipo de tarefa local correspondente. */
    fun taskTypeFor(type: AutomationType, item: AutomationItem): LocalTaskType = when (type) {
        AutomationType.INTERACT -> when {
            item.contentRef.startsWith("story") -> LocalTaskType.LIKE_STORY
            item.message.isNotBlank() -> LocalTaskType.COMMENT
            else -> LocalTaskType.LIKE_POST
        }
        AutomationType.MESSAGE -> LocalTaskType.SEND_DM
        AutomationType.FOLLOWERS -> when (item.contentRef) {
            "following" -> LocalTaskType.OPEN_FOLLOWING
            "activity" -> LocalTaskType.OPEN_ACTIVITY
            "notifications" -> LocalTaskType.OPEN_NOTIFICATIONS
            else -> LocalTaskType.OPEN_FOLLOWERS
        }
        AutomationType.PROFILE -> LocalTaskType.OPEN_PROFILE
        AutomationType.PUBLISH -> LocalTaskType.OPEN_PROFILE
    }

    /** Próxima ação para o item, considerando a tela atual e o progresso. */
    fun nextAction(
        type: AutomationType,
        item: AutomationItem,
        screen: LocalScreen,
        hasTarget: Boolean,
        hasMessage: Boolean,
        attempts: Int,
    ): LocalAction {
        val taskType = taskTypeFor(type, item)
        return LocalPlanner.next(taskType, screen, hasTarget, hasMessage, attempts)
    }

    /** Ordena a fila conforme o modo escolhido (determinístico para "aleatoria" com seed). */
    fun order(items: List<AutomationItem>, orderMode: String, seed: Long = 0L): List<AutomationItem> {
        if (orderMode != "aleatoria") return items.sortedBy { it.position }
        val rnd = java.util.Random(seed)
        val copy = items.sortedBy { it.position }.toMutableList()
        for (i in copy.indices.reversed()) {
            val j = rnd.nextInt(i + 1)
            val tmp = copy[i]; copy[i] = copy[j]; copy[j] = tmp
        }
        return copy
    }
}

/** Relatório: agrega eventos reais por período, automação e erro. */
data class AutomationEventRow(
    val timestamp: Long,
    val automationId: Long,
    val automationName: String,
    val action: String,
    val result: String,
    val detail: String?,
    val durationMs: Long,
    val recoveryAttempts: Int,
)

data class AutomationReport(
    val total: Int,
    val success: Int,
    val failures: Int,
    val successRate: Int,
    val byAutomation: Map<String, Int>,
    val byAction: Map<String, Int>,
    val errors: List<AutomationEventRow>,
    val totalDurationMs: Long,
    val totalRecoveries: Int,
)

object AutomationReportBuilder {

    fun build(rows: List<AutomationEventRow>, fromMs: Long, toMs: Long): AutomationReport {
        val inRange = rows.filter { it.timestamp in fromMs..toMs }
        val success = inRange.count { it.result == "SUCESSO" }
        val failures = inRange.count { it.result == "ERRO" || it.result == "FALHA" }
        val total = inRange.size
        val rate = if (total == 0) 0 else (success * 100) / total
        return AutomationReport(
            total = total,
            success = success,
            failures = failures,
            successRate = rate,
            byAutomation = inRange.groupingBy { it.automationName }.eachCount(),
            byAction = inRange.groupingBy { it.action }.eachCount(),
            errors = inRange.filter { it.result == "ERRO" || it.result == "FALHA" },
            totalDurationMs = inRange.sumOf { it.durationMs },
            totalRecoveries = inRange.sumOf { it.recoveryAttempts },
        )
    }

    /** Relatório em texto para exportação/compartilhamento. */
    fun toText(report: AutomationReport, title: String, periodLabel: String): String {
        val sb = StringBuilder()
        sb.appendLine("MovieFlix Social Bot PRO — $title")
        sb.appendLine("Período: $periodLabel")
        sb.appendLine("Execuções: ${report.total} | Sucessos: ${report.success} | Falhas: ${report.failures} | Taxa: ${report.successRate}%")
        sb.appendLine("Duração total: ${report.totalDurationMs / 1000}s | Recuperações: ${report.totalRecoveries}")
        sb.appendLine("Por automação: " + report.byAutomation.entries.joinToString(", ") { "${it.key}=${it.value}" })
        sb.appendLine("Por ação: " + report.byAction.entries.joinToString(", ") { "${it.key}=${it.value}" })
        if (report.errors.isNotEmpty()) {
            sb.appendLine("Erros:")
            report.errors.take(50).forEach { e ->
                sb.appendLine("  - ${e.automationName} · ${e.action} · ${e.detail ?: "sem detalhe"}")
            }
        }
        return sb.toString()
    }
}

/** Estatísticas simples de ações locais (usadas no relatório). */
object ReportCalculator {
    data class LogRow(val timestamp: Long, val action: String, val result: String)
    data class Stats(val total: Int, val success: Int, val failures: Int, val successRate: Int)

    fun stats(rows: List<LogRow>, fromMs: Long, toMs: Long): Stats {
        val inRange = rows.filter { it.timestamp in fromMs..toMs }
        val success = inRange.count { it.result == "SUCESSO" }
        val failures = inRange.count { it.result != "SUCESSO" }
        val total = inRange.size
        return Stats(total, success, failures, if (total == 0) 0 else (success * 100) / total)
    }
}
