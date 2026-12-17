package run.velixir.socialbotpro.local

/**
 * ── LÓGICA PURA DO MODO INSTAGRAM LOCAL ─────────────────────────────────────
 *
 * Este arquivo NÃO importa nada do Android: é Kotlin puro para poder ser
 * compilado e testado em JVM (`scripts/test-socialbot-local.sh`), sem SDK nem
 * emulador.
 *
 * O modo INSTAGRAM LOCAL usa o Instagram já conectado no aparelho, através de
 * um AccessibilityService próprio e voluntário. Ele NUNCA pede senha, NUNCA lê
 * cookies/tokens/sessão interna e só interage com elementos visíveis da tela.
 */

enum class LocalTaskType(val label: String) {
    OPEN_HOME("Abrir início"),
    OPEN_PROFILE("Abrir perfil"),
    OPEN_DM("Abrir conversa"),
    SEND_DM("Enviar mensagem"),
    FOLLOW("Seguir"),
    UNFOLLOW("Deixar de seguir"),
    LIKE_POST("Curtir publicação"),
    LIKE_STORY("Curtir story"),
    COMMENT("Comentar"),
    OPEN_FOLLOWERS("Abrir seguidores"),
    OPEN_FOLLOWING("Abrir seguindo"),
    OPEN_ACTIVITY("Abrir atividade"),
    OPEN_NOTIFICATIONS("Abrir notifica\u00e7\u00f5es"),
    OPEN_EXPLORE("Abrir explorar"),
    OPEN_REELS("Abrir reels"),
    OPEN_SEARCH("Abrir pesquisa"),
}

enum class LocalTaskStatus {
    PENDENTE,
    AGUARDANDO_CONFIRMACAO,
    CONFIRMADA,
    EXECUTANDO,
    CONCLUIDA,
    FALHA,
    CANCELADA,
}

/** Tela reconhecida a partir dos textos visíveis. */
enum class LocalScreen {
    DESCONHECIDA,
    LOGIN,
    INICIO,
    PESQUISA,
    PERFIL,
    LISTA_MENSAGENS,
    CONVERSA,
    PUBLICACAO,
    STORY,
    SEGUIDORES,
    SEGUINDO,
    ATIVIDADE,
    NOTIFICACOES,
    EXPLORAR,
    REELS,
    CONFIGURACOES,
}

/** Próxima ação que o controlador deve tentar. */
enum class LocalAction {
    ABRIR_APP,
    TOCAR_PESQUISAR,
    DIGITAR_USUARIO,
    TOCAR_PERFIL,
    TOCAR_MENSAGEM,
    DIGITAR_MENSAGEM,
    TOCAR_ENVIAR,
    TOCAR_SEGUIR,
    TOCAR_DEIXAR_SEGUIR,
    TOCAR_PUBLICACAO,
    TOCAR_STORY,
    TOCAR_CURTIR,
    TOCAR_COMENTAR,
    DIGITAR_COMENTARIO,
    TOCAR_PUBLICAR,
    TOCAR_SEGUIDORES,
    TOCAR_SEGUINDO,
    TOCAR_ATIVIDADE,
    TOCAR_NOTIFICACOES,
    TOCAR_EXPLORAR,
    TOCAR_REELS,
    TOCAR_PESQUISA,
    VOLTAR,
    AGUARDAR,
    CONCLUIR,
    FALHAR,
}

/** Limites de frequência e pausas — nunca contornam limites do Instagram. */
data class LocalLimits(
    val minIntervalMs: Long = 8_000L,
    val maxPerHour: Int = 20,
    val maxPerDay: Int = 60,
    val pauseBetweenTasksMs: Long = 5_000L,
    val stepTimeoutMs: Long = 12_000L,
)

data class GuardDecision(
    val allowed: Boolean,
    val reason: String? = null,
    val waitMs: Long = 0L,
)

/** Resultado de uma tentativa de execução de um passo. */
data class StepResult(
    val action: LocalAction,
    val ok: Boolean,
    val detail: String,
)

object LocalText {
    /** Normaliza para comparação: minúsculas, sem acentos, espaços colapsados. */
    fun norm(s: String): String {
        val lower = s.lowercase()
        val sb = StringBuilder(lower.length)
        for (ch in lower) {
            val d = when (ch) {
                'á', 'à', 'â', 'ã', 'ä' -> 'a'
                'é', 'è', 'ê', 'ë' -> 'e'
                'í', 'ì', 'î', 'ï' -> 'i'
                'ó', 'ò', 'ô', 'õ', 'ö' -> 'o'
                'ú', 'ù', 'û', 'ü' -> 'u'
                'ç' -> 'c'
                'ñ' -> 'n'
                else -> ch
            }
            sb.append(d)
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    fun containsAny(haystack: String, needles: List<String>): Boolean {
        val h = norm(haystack)
        return needles.any { h.contains(norm(it)) }
    }
}

object LocalScreenDetector {

    private val LOGIN = listOf(
        "entrar", "log in", "login", "senha", "password",
        "criar nova conta", "create new account", "esqueceu a senha", "forgot password",
    )
    private val INICIO = listOf(
        "inicio", "home", "reels", "pesquisar", "search", "explorar", "explore",
    )
    private val PESQUISA = listOf(
        "pesquisar", "search", "recentes", "recent", "limpar tudo", "clear all",
    )
    private val PERFIL = listOf(
        "publicacoes", "posts", "seguidores", "followers", "seguindo", "following",
        "editar perfil", "edit profile", "compartilhar perfil", "share profile",
    )
    private val LISTA_MENSAGENS = listOf(
        "mensagens", "messages", "caixa de entrada", "inbox",
        "solicitacoes", "requests", "nova mensagem", "new message",
    )
    private val CONVERSA = listOf(
        "mensagem...", "message...", "enviar", "send", "digite uma mensagem", "type a message",
    )
    private val PUBLICACAO = listOf(
        "curtir", "like", "comentar", "comment", "compartilhar", "share",
    )
    private val SEGUIDORES = listOf(
        "seguidores", "followers", "seguidores em comum", "mutual followers",
    )
    private val SEGUINDO = listOf(
        "seguindo", "following", "contas seguidas",
    )
    private val ATIVIDADE = listOf(
        "sua atividade", "your activity", "atividade", "activity",
        "tempo de uso", "time spent",
    )
    private val NOTIFICACOES = listOf(
        "notifica\u00e7\u00f5es", "notifications", "atividade recente", "recent activity",
    )
    private val EXPLORAR = listOf(
        "explorar", "explore", "descobrir", "discover",
    )
    private val REELS = listOf(
        "reels", "clipes", "clips",
    )
    private val CONFIGURACOES = listOf(
        "configura\u00e7\u00f5es", "settings", "editar perfil", "edit profile",
    )
    private val STORY = listOf(
        "seu story", "your story", "adicionar ao story", "add to story",
        "enviar mensagem", "send message", "responder", "reply",
    )

    /**
     * Classifica a tela a partir dos textos visíveis.
     *
     * A ordem importa: LOGIN tem prioridade (nunca agir numa tela de login),
     * depois CONVERSA (tem campo de mensagem), depois PERFIL, LISTA_MENSAGENS,
     * PESQUISA e INICIO.
     */
    fun detect(texts: List<String>): LocalScreen {
        val joined = texts.joinToString(" | ")
        if (joined.isBlank()) return LocalScreen.DESCONHECIDA
        if (LocalText.containsAny(joined, LOGIN)) return LocalScreen.LOGIN
        if (LocalText.containsAny(joined, STORY)) return LocalScreen.STORY
        if (LocalText.containsAny(joined, CONVERSA)) return LocalScreen.CONVERSA
        if (LocalText.containsAny(joined, PUBLICACAO)) return LocalScreen.PUBLICACAO
        val perfilForte = LocalText.containsAny(joined, listOf("publicacoes", "publicações", "posts", "editar perfil", "edit profile", "compartilhar perfil", "share profile"))
        if (perfilForte) return LocalScreen.PERFIL
        if (LocalText.containsAny(joined, SEGUIDORES)) return LocalScreen.SEGUIDORES
        if (LocalText.containsAny(joined, SEGUINDO)) return LocalScreen.SEGUINDO
        if (LocalText.containsAny(joined, NOTIFICACOES)) return LocalScreen.NOTIFICACOES
        if (LocalText.containsAny(joined, ATIVIDADE)) return LocalScreen.ATIVIDADE
        if (LocalText.containsAny(joined, PERFIL)) return LocalScreen.PERFIL
        if (LocalText.containsAny(joined, CONFIGURACOES)) return LocalScreen.CONFIGURACOES
        if (LocalText.containsAny(joined, LISTA_MENSAGENS)) return LocalScreen.LISTA_MENSAGENS
        if (LocalText.containsAny(joined, PESQUISA)) return LocalScreen.PESQUISA
        if (LocalText.containsAny(joined, INICIO)) return LocalScreen.INICIO
        return LocalScreen.DESCONHECIDA
    }
}

object LocalGuard {

    /**
     * Decide se uma nova ação pode rodar agora.
     *
     * `recent` são os timestamps (ms) das ações já executadas. A regra é
     * conservadora de propósito: intervalo mínimo entre ações, teto por hora e
     * teto por dia. Nunca há tentativa de contornar limite do Instagram.
     */
    fun check(now: Long, recent: List<Long>, limits: LocalLimits): GuardDecision {
        val last = recent.maxOrNull()
        if (last != null) {
            val elapsed = now - last
            if (elapsed < limits.minIntervalMs) {
                return GuardDecision(
                    allowed = false,
                    reason = "Intervalo mínimo entre ações ainda não passou.",
                    waitMs = limits.minIntervalMs - elapsed,
                )
            }
        }
        val hourAgo = now - 3_600_000L
        val perHour = recent.count { it >= hourAgo }
        if (perHour >= limits.maxPerHour) {
            val oldestInWindow = recent.filter { it >= hourAgo }.minOrNull() ?: now
            return GuardDecision(
                allowed = false,
                reason = "Limite de ${limits.maxPerHour} ações por hora atingido.",
                waitMs = (oldestInWindow + 3_600_000L) - now,
            )
        }
        val dayAgo = now - 86_400_000L
        val perDay = recent.count { it >= dayAgo }
        if (perDay >= limits.maxPerDay) {
            val oldestInWindow = recent.filter { it >= dayAgo }.minOrNull() ?: now
            return GuardDecision(
                allowed = false,
                reason = "Limite de ${limits.maxPerDay} ações por dia atingido.",
                waitMs = (oldestInWindow + 86_400_000L) - now,
            )
        }
        return GuardDecision(allowed = true)
    }
}

object LocalPlanner {

    /**
     * Próximo passo para uma tarefa, dado o tipo e a tela atual.
     *
     * `hasTarget` indica se o usuário-alvo já foi digitado na busca;
     * `hasMessage` indica se o texto da mensagem já foi preenchido.
     */
    fun next(
        type: LocalTaskType,
        screen: LocalScreen,
        hasTarget: Boolean = false,
        hasMessage: Boolean = false,
        attempts: Int = 0,
    ): LocalAction {
        if (attempts > 12) return LocalAction.FALHAR
        if (screen == LocalScreen.LOGIN) return LocalAction.FALHAR

        return when (type) {
            LocalTaskType.OPEN_HOME -> when (screen) {
                LocalScreen.INICIO -> LocalAction.CONCLUIR
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.OPEN_PROFILE -> when (screen) {
                LocalScreen.PERFIL -> LocalAction.CONCLUIR
                LocalScreen.PESQUISA -> if (hasTarget) LocalAction.TOCAR_PERFIL else LocalAction.DIGITAR_USUARIO
                LocalScreen.INICIO -> LocalAction.TOCAR_PESQUISAR
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.OPEN_DM -> when (screen) {
                LocalScreen.CONVERSA -> LocalAction.CONCLUIR
                LocalScreen.PERFIL -> LocalAction.TOCAR_MENSAGEM
                LocalScreen.PESQUISA -> if (hasTarget) LocalAction.TOCAR_PERFIL else LocalAction.DIGITAR_USUARIO
                LocalScreen.INICIO -> LocalAction.TOCAR_PESQUISAR
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.SEND_DM -> when (screen) {
                LocalScreen.CONVERSA -> when {
                    !hasMessage -> LocalAction.DIGITAR_MENSAGEM
                    else -> LocalAction.TOCAR_ENVIAR
                }
                LocalScreen.PERFIL -> LocalAction.TOCAR_MENSAGEM
                LocalScreen.PESQUISA -> if (hasTarget) LocalAction.TOCAR_PERFIL else LocalAction.DIGITAR_USUARIO
                LocalScreen.INICIO -> LocalAction.TOCAR_PESQUISAR
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.FOLLOW -> when (screen) {
                LocalScreen.PERFIL -> LocalAction.TOCAR_SEGUIR
                LocalScreen.PESQUISA -> if (hasTarget) LocalAction.TOCAR_PERFIL else LocalAction.DIGITAR_USUARIO
                LocalScreen.INICIO -> LocalAction.TOCAR_PESQUISAR
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.UNFOLLOW -> when (screen) {
                LocalScreen.PERFIL -> LocalAction.TOCAR_DEIXAR_SEGUIR
                LocalScreen.PESQUISA -> if (hasTarget) LocalAction.TOCAR_PERFIL else LocalAction.DIGITAR_USUARIO
                LocalScreen.INICIO -> LocalAction.TOCAR_PESQUISAR
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.LIKE_POST -> when (screen) {
                LocalScreen.PUBLICACAO -> LocalAction.TOCAR_CURTIR
                LocalScreen.PERFIL -> LocalAction.TOCAR_PUBLICACAO
                LocalScreen.PESQUISA -> if (hasTarget) LocalAction.TOCAR_PERFIL else LocalAction.DIGITAR_USUARIO
                LocalScreen.INICIO -> LocalAction.TOCAR_PESQUISAR
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.LIKE_STORY -> when (screen) {
                LocalScreen.STORY -> LocalAction.TOCAR_CURTIR
                LocalScreen.INICIO -> LocalAction.TOCAR_STORY
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.OPEN_FOLLOWERS -> when (screen) {
                LocalScreen.SEGUIDORES -> LocalAction.CONCLUIR
                LocalScreen.PERFIL -> LocalAction.TOCAR_SEGUIDORES
                LocalScreen.PESQUISA -> if (hasTarget) LocalAction.TOCAR_PERFIL else LocalAction.DIGITAR_USUARIO
                LocalScreen.INICIO -> LocalAction.TOCAR_PESQUISAR
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.OPEN_FOLLOWING -> when (screen) {
                LocalScreen.SEGUINDO -> LocalAction.CONCLUIR
                LocalScreen.PERFIL -> LocalAction.TOCAR_SEGUINDO
                LocalScreen.PESQUISA -> if (hasTarget) LocalAction.TOCAR_PERFIL else LocalAction.DIGITAR_USUARIO
                LocalScreen.INICIO -> LocalAction.TOCAR_PESQUISAR
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.OPEN_ACTIVITY -> when (screen) {
                LocalScreen.ATIVIDADE -> LocalAction.CONCLUIR
                LocalScreen.PERFIL -> LocalAction.TOCAR_ATIVIDADE
                LocalScreen.INICIO -> LocalAction.TOCAR_PESQUISAR
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.OPEN_NOTIFICATIONS -> when (screen) {
                LocalScreen.NOTIFICACOES -> LocalAction.CONCLUIR
                LocalScreen.INICIO -> LocalAction.TOCAR_NOTIFICACOES
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.OPEN_EXPLORE -> when (screen) {
                LocalScreen.EXPLORAR -> LocalAction.CONCLUIR
                LocalScreen.INICIO -> LocalAction.TOCAR_EXPLORAR
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.OPEN_REELS -> when (screen) {
                LocalScreen.REELS -> LocalAction.CONCLUIR
                LocalScreen.INICIO -> LocalAction.TOCAR_REELS
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.OPEN_SEARCH -> when (screen) {
                LocalScreen.PESQUISA -> LocalAction.CONCLUIR
                LocalScreen.INICIO -> LocalAction.TOCAR_PESQUISAR
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }

            LocalTaskType.COMMENT -> when (screen) {
                LocalScreen.PUBLICACAO -> when {
                    !hasMessage -> LocalAction.TOCAR_COMENTAR
                    else -> LocalAction.TOCAR_PUBLICAR
                }
                LocalScreen.PERFIL -> LocalAction.TOCAR_PUBLICACAO
                LocalScreen.PESQUISA -> if (hasTarget) LocalAction.TOCAR_PERFIL else LocalAction.DIGITAR_USUARIO
                LocalScreen.INICIO -> LocalAction.TOCAR_PESQUISAR
                LocalScreen.DESCONHECIDA -> LocalAction.ABRIR_APP
                else -> LocalAction.VOLTAR
            }
        }
    }

    /** Mensagem de erro legível para o histórico. */
    fun describeFailure(screen: LocalScreen, attempts: Int): String = when {
        screen == LocalScreen.LOGIN ->
            "O Instagram está na tela de login. Entre manualmente no app oficial e tente de novo."
        attempts > 12 ->
            "Não foi possível encontrar o elemento esperado na tela (${screen.name})."
        else ->
            "Tela inesperada (${screen.name}). Ação interrompida sem alterar nada."
    }
}
