package run.velixir.socialbotpro.v3

/**
 * ── SOCIAL BOT PRO 3.0 — LÓGICA PURA (sem Android) ──────────────────────────
 *
 * Compilada e testada em JVM por scripts/test-socialbot-local.sh.
 * Nada aqui inventa resultado: estados e relatórios saem dos dados reais.
 */

// ── Sessão do Instagram WebView ─────────────────────────────────────────────

enum class SessionState {
    NAO_CONECTADO,
    CARREGANDO,
    CONECTADO,
    SESSAO_EXPIRADA,
    LOGIN_NECESSARIO,
    VERIFICACAO_NECESSARIA,
    ERRO,
    PERFIL_NAO_IDENTIFICADO,
}

data class SessionSnapshot(
    val state: SessionState,
    val username: String? = null,
    val fullName: String? = null,
    val profilePicUrl: String? = null,
    val lastUpdate: Long = 0L,
    val detail: String? = null,
)

object SessionStateMachine {

    private val DESAFIO = listOf(
        "confirme que é você", "confirm it's you", "verificação de segurança", "security check",
        "captcha", "desafio", "challenge", "atividade suspeita", "suspicious activity",
        "conta bloqueada", "account suspended", "verifique sua conta", "verify your account",
        "autenticação em dois fatores", "two-factor", "checkpoint",
    )
    private val LOGIN_TEXTS = listOf(
        "entrar", "log in", "login", "criar nova conta", "create new account",
        "esqueceu a senha", "forgot password", "celular, e-mail ou nome de usuário",
        "phone number, username, or email",
    )

    fun norm(s: String): String {
        val lower = s.lowercase()
        val sb = StringBuilder(lower.length)
        for (ch in lower) {
            sb.append(
                when (ch) {
                    'á', 'à', 'â', 'ã', 'ä' -> 'a'
                    'é', 'è', 'ê', 'ë' -> 'e'
                    'í', 'ì', 'î', 'ï' -> 'i'
                    'ó', 'ò', 'ô', 'õ', 'ö' -> 'o'
                    'ú', 'ù', 'û', 'ü' -> 'u'
                    'ç' -> 'c'
                    'ñ' -> 'n'
                    else -> ch
                },
            )
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun hasAny(text: String, terms: List<String>): Boolean {
        val n = norm(text)
        return terms.any { n.contains(norm(it)) }
    }

    /**
     * Classifica a sessão a partir de evidências reais da WebView:
     * URL atual, presença do cookie de sessão, textos visíveis e perfil lido.
     */
    fun evaluate(
        url: String?,
        hasSessionCookie: Boolean,
        pageTexts: List<String>,
        username: String?,
        fullName: String?,
        profilePicUrl: String?,
        now: Long,
        loadError: String? = null,
    ): SessionSnapshot {
        if (!loadError.isNullOrBlank()) {
            return SessionSnapshot(SessionState.ERRO, detail = loadError, lastUpdate = now)
        }
        if (url.isNullOrBlank()) {
            return SessionSnapshot(SessionState.CARREGANDO, lastUpdate = now)
        }
        val joined = pageTexts.joinToString(" | ")
        if (hasAny(joined, DESAFIO)) {
            return SessionSnapshot(
                SessionState.VERIFICACAO_NECESSARIA,
                detail = "O Instagram pediu verificação. Resolva manualmente na WebView e continue.",
                lastUpdate = now,
            )
        }
        val lowerUrl = url.lowercase()
        val onLoginUrl = lowerUrl.contains("/accounts/login") || lowerUrl.contains("/accounts/emailsignup")
        val looksLikeLogin = onLoginUrl || (hasAny(joined, LOGIN_TEXTS) && !hasSessionCookie)
        if (looksLikeLogin) {
            return SessionSnapshot(
                if (hasSessionCookie) SessionState.SESSAO_EXPIRADA else SessionState.LOGIN_NECESSARIO,
                detail = if (hasSessionCookie) "A sessão expirou. Entre novamente." else "Entre com sua conta na página oficial.",
                lastUpdate = now,
            )
        }
        if (hasSessionCookie) {
            if (!username.isNullOrBlank()) {
                return SessionSnapshot(
                    SessionState.CONECTADO,
                    username = username,
                    fullName = fullName,
                    profilePicUrl = profilePicUrl,
                    lastUpdate = now,
                )
            }
            return SessionSnapshot(
                SessionState.PERFIL_NAO_IDENTIFICADO,
                detail = "Sessão ativa, mas o perfil ainda não foi lido da página.",
                lastUpdate = now,
            )
        }
        return SessionSnapshot(SessionState.NAO_CONECTADO, lastUpdate = now)
    }
}

// ── Central de Automações 3.0 ───────────────────────────────────────────────

enum class V3AutomationKind(val label: String, val description: String) {
    PREPARAR_PUBLICACOES("Preparar publicações", "Prepara a fila de mídias e legendas para publicação assistida."),
    ORGANIZAR_VIDEOS("Organizar vídeos", "Organiza os vídeos selecionados na ordem configurada."),
    PREPARAR_LEGENDAS("Preparar legendas", "Aplica modelos de legenda e hashtags aos itens da fila."),
    ORGANIZAR_PERFIS("Organizar perfis", "Abre os perfis da lista para revisão e organização."),
    PREPARAR_COMENTARIOS("Preparar comentários", "Prepara comentários para revisão manual antes de publicar."),
    ABRIR_CONTEUDOS("Abrir conteúdos para revisão", "Abre cada conteúdo na WebView para revisão do usuário."),
    GERENCIAR_PUBLICACOES("Gerenciar publicações", "Acompanha a fila de publicações e seus estados."),
}

enum class V3AutomationState { PARADA, EXECUTANDO, PAUSADA, CONCLUIDA, ERRO }

enum class V3TaskStatus { PENDENTE, EXECUTANDO, CONCLUIDA, FALHA, CANCELADA, AGUARDANDO_CONFIRMACAO }

data class V3AutomationSettings(
    val maxItems: Int = 20,
    val orderMode: String = "lista",
    val startDate: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val daysOfWeek: String = "1,2,3,4,5,6,7",
    val intervalSeconds: Int = 15,
    val maxPerRun: Int = 20,
    val maxPerHour: Int = 20,
    val maxPerDay: Int = 60,
    val maxDurationMinutes: Int = 60,
    val pauseOnError: Boolean = false,
    val requireConfirmation: Boolean = true,
    val continueAfterDone: Boolean = true,
    val stopAtMaxItems: Boolean = true,
)

data class V3Task(
    val id: Long = 0,
    val automationId: Long,
    val position: Int,
    val title: String = "",
    val target: String = "",
    val payload: String = "",
    val status: V3TaskStatus = V3TaskStatus.PENDENTE,
    val result: String? = null,
    val error: String? = null,
    val attempts: Int = 0,
    val startedAt: Long = 0L,
    val finishedAt: Long = 0L,
)

data class V3Progress(
    val total: Int,
    val done: Int,
    val failed: Int,
    val pending: Int,
    val current: String?,
    val next: String?,
    val percent: Int,
)

object V3QueuePlanner {

    fun order(tasks: List<V3Task>, orderMode: String, seed: Long = 0L): List<V3Task> {
        val sorted = tasks.sortedBy { it.position }
        if (orderMode != "aleatoria") return sorted
        val rnd = java.util.Random(seed)
        val copy = sorted.toMutableList()
        for (i in copy.indices.reversed()) {
            val j = rnd.nextInt(i + 1)
            val tmp = copy[i]; copy[i] = copy[j]; copy[j] = tmp
        }
        return copy
    }

    /** Próxima tarefa elegível: PENDENTE ou EXECUTANDO (retomada após fechamento). */
    fun nextTask(tasks: List<V3Task>, orderMode: String, seed: Long = 0L): V3Task? =
        order(tasks, orderMode, seed).firstOrNull {
            it.status == V3TaskStatus.PENDENTE || it.status == V3TaskStatus.EXECUTANDO
        }

    fun progress(tasks: List<V3Task>, state: V3AutomationState): V3Progress {
        val total = tasks.size
        val done = tasks.count { it.status == V3TaskStatus.CONCLUIDA }
        val failed = tasks.count { it.status == V3TaskStatus.FALHA }
        val pending = tasks.count {
            it.status == V3TaskStatus.PENDENTE || it.status == V3TaskStatus.EXECUTANDO ||
                it.status == V3TaskStatus.AGUARDANDO_CONFIRMACAO
        }
        val current = tasks.firstOrNull { it.status == V3TaskStatus.EXECUTANDO }
        val next = order(tasks, "lista").firstOrNull { it.status == V3TaskStatus.PENDENTE }
        val percent = if (total == 0) 0 else ((done + failed) * 100) / total
        return V3Progress(
            total = total, done = done, failed = failed, pending = pending,
            current = current?.title?.takeIf { it.isNotBlank() } ?: current?.target?.takeIf { it.isNotBlank() },
            next = next?.title?.takeIf { it.isNotBlank() } ?: next?.target?.takeIf { it.isNotBlank() },
            percent = percent,
        )
    }

    /** O horário atual está dentro da janela configurada? (vazio = sempre) */
    fun withinWindow(settings: V3AutomationSettings, hour: Int, minute: Int, dayOfWeek: Int): Boolean {
        val days = settings.daysOfWeek.split(",").mapNotNull { it.trim().toIntOrNull() }
        if (days.isNotEmpty() && dayOfWeek !in days) return false
        val start = parseHm(settings.startTime)
        val end = parseHm(settings.endTime)
        val now = hour * 60 + minute
        if (start != null && now < start) return false
        if (end != null && now > end) return false
        return true
    }

    private fun parseHm(s: String): Int? {
        val parts = s.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }
}

// ── Publicações e mídias ────────────────────────────────────────────────────

enum class MediaState {
    AGUARDANDO, PREPARANDO, PRONTA, AGUARDANDO_CONFIRMACAO,
    PUBLICADA_CONFIRMADA, ERRO, CANCELADA, RESULTADO_NAO_CONFIRMADO,
}

data class MediaQueueItem(
    val id: Long = 0,
    val uri: String,
    val fileName: String = "",
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val caption: String = "",
    val hashtags: String = "",
    val position: Int = 0,
    val state: MediaState = MediaState.AGUARDANDO,
    val result: String? = null,
    val createdAt: Long = 0L,
)

object MediaQueuePlanner {

    fun next(items: List<MediaQueueItem>): MediaQueueItem? =
        items.sortedBy { it.position }.firstOrNull {
            it.state == MediaState.AGUARDANDO || it.state == MediaState.PRONTA ||
                it.state == MediaState.AGUARDANDO_CONFIRMACAO
        }

    fun reorder(items: List<MediaQueueItem>, from: Int, to: Int): List<MediaQueueItem> {
        val sorted = items.sortedBy { it.position }.toMutableList()
        if (from !in sorted.indices || to !in sorted.indices) return sorted
        val moved = sorted.removeAt(from)
        sorted.add(to, moved)
        return sorted.mapIndexed { i, it -> it.copy(position = i + 1) }
    }

    fun counts(items: List<MediaQueueItem>): Map<MediaState, Int> =
        items.groupingBy { it.state }.eachCount()

    /** Validação básica do arquivo escolhido pelo usuário. */
    fun validate(mimeType: String, sizeBytes: Long): String? {
        val ok = mimeType.startsWith("image/") || mimeType.startsWith("video/")
        if (!ok) return "Formato não suportado: $mimeType"
        if (sizeBytes <= 0L) return "Arquivo vazio."
        return null
    }
}

// ── Relatórios 3.0 ──────────────────────────────────────────────────────────

data class V3EventRow(
    val timestamp: Long,
    val automationId: Long,
    val automationName: String,
    val action: String,
    val result: String,
    val detail: String?,
    val durationMs: Long,
)

data class V3Report(
    val total: Int,
    val success: Int,
    val failures: Int,
    val cancelled: Int,
    val pending: Int,
    val confirmedPublications: Int,
    val unconfirmedResults: Int,
    val byAutomation: Map<String, Int>,
    val byResult: Map<String, Int>,
)

object V3ReportBuilder {

    fun build(events: List<V3EventRow>, fromMs: Long, toMs: Long): V3Report {
        val inRange = events.filter { it.timestamp in fromMs..toMs }
        val success = inRange.count { it.result == "SUCESSO" }
        val failures = inRange.count { it.result == "ERRO" || it.result == "FALHA" }
        val cancelled = inRange.count { it.result == "CANCELADO" }
        val pending = inRange.count { it.result == "PENDENTE" || it.result == "AGUARDANDO_CONFIRMACAO" }
        return V3Report(
            total = inRange.size,
            success = success,
            failures = failures,
            cancelled = cancelled,
            pending = pending,
            confirmedPublications = inRange.count { it.result == "PUBLICADA_CONFIRMADA" },
            unconfirmedResults = inRange.count { it.result == "RESULTADO_NAO_CONFIRMADO" },
            byAutomation = inRange.groupingBy { it.automationName }.eachCount(),
            byResult = inRange.groupingBy { it.result }.eachCount(),
        )
    }

    fun toText(report: V3Report, title: String, period: String): String {
        val sb = StringBuilder()
        sb.appendLine("MovieFlix Social Bot PRO — $title")
        sb.appendLine("Período: $period")
        sb.appendLine("Total: ${report.total} | Sucessos: ${report.success} | Falhas: ${report.failures} | Canceladas: ${report.cancelled} | Pendentes: ${report.pending}")
        sb.appendLine("Publicações confirmadas: ${report.confirmedPublications} | Resultados não confirmados: ${report.unconfirmedResults}")
        sb.appendLine("Por automação: " + report.byAutomation.entries.joinToString(", ") { "${it.key}=${it.value}" })
        sb.appendLine("Por resultado: " + report.byResult.entries.joinToString(", ") { "${it.key}=${it.value}" })
        return sb.toString()
    }
}
