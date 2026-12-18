package run.velixir.smartbotai.engine

/**
 * ── SMART VISION ENGINE — LÓGICA PURA ────────────────────────────────────────
 *
 * Kotlin puro (sem Android) para ser compilado e testado em JVM.
 *
 * O motor interpreta o que está na tela (textos e elementos acessíveis),
 * identifica a tela atual, decide a próxima etapa permitida, verifica o
 * resultado e aplica recuperação limitada. Nunca executa clique cego: se a
 * tela não for reconhecida, a etapa é FALHA/AGUARDAR, não um toque adivinhado.
 */

enum class ScreenKind(val label: String) {
    UNKNOWN("Desconhecida"),
    LOGIN("Login"),
    HOME("Início"),
    SEARCH("Pesquisa"),
    PROFILE("Perfil"),
    INBOX("Mensagens"),
    CHAT("Conversa"),
    POST("Publicação"),
    REELS("Reels"),
    FOLLOWERS("Seguidores"),
    FOLLOWING("Seguindo"),
    ACTIVITY("Atividade"),
    EXPLORE("Explorar"),
    SETTINGS("Configurações"),
    COMPOSER("Compositor"),
    SHARE_SHEET("Compartilhar"),
}

enum class TaskKind(val label: String, val description: String) {
    OPEN_HOME("Abrir início", "Abre o Instagram e confirma a tela inicial."),
    OPEN_PROFILE("Abrir perfil", "Pesquisa o usuário e abre o perfil."),
    OPEN_DM("Abrir conversa", "Abre a conversa com o usuário informado."),
    SEND_DM("Preparar mensagem", "Abre a conversa e prepara o texto para envio."),
    OPEN_FOLLOWERS("Abrir seguidores", "Abre a lista de seguidores do perfil."),
    OPEN_ACTIVITY("Abrir atividade", "Abre a tela de atividade/notificações."),
    OPEN_REELS("Abrir Reels", "Abre a aba de Reels."),
    OPEN_SEARCH("Abrir pesquisa", "Abre a pesquisa do Instagram."),
    READ_PROFILE("Ler perfil", "Abre o perfil e registra os textos visíveis."),
    PREPARE_COMMENT("Preparar comentário", "Abre a publicação e prepara o comentário."),
    OPEN_COMPOSER("Preparar conteúdo", "Abre o fluxo de criação de publicação."),
}

enum class Action {
    OPEN_APP,
    TAP_SEARCH,
    TYPE_TARGET,
    TAP_PROFILE,
    TAP_MESSAGE,
    TYPE_MESSAGE,
    TAP_SEND,
    TAP_FOLLOWERS,
    TAP_ACTIVITY,
    TAP_REELS,
    TAP_POST,
    TAP_COMMENT,
    TAP_COMPOSER,
    BACK,
    WAIT,
    DONE,
    FAIL,
}

enum class BlockerKind(val label: String) {
    NONE("Nenhum"),
    LOGIN("Tela de login"),
    CHALLENGE("Desafio de segurança"),
    NO_CONNECTION("Sem conexão"),
    UNEXPECTED_SCREEN("Tela inesperada"),
    ELEMENT_MISSING("Elemento não encontrado"),
    RATE_LIMIT("Limite de frequência"),
    APP_MISSING("Instagram não instalado"),
    ACCESSIBILITY_OFF("Acessibilidade desativada"),
}

data class Blocker(val kind: BlockerKind, val detail: String, val recoverable: Boolean)

enum class RecoveryAction { WAIT, RETRY, BACK, STOP, ASK_USER }

data class RecoveryDecision(val action: RecoveryAction, val reason: String, val waitMs: Long = 0L)

data class Limits(
    val minIntervalMs: Long = 8_000L,
    val maxPerHour: Int = 20,
    val maxPerDay: Int = 60,
    val stepTimeoutMs: Long = 12_000L,
    val maxAttempts: Int = 12,
)

data class GuardDecision(val allowed: Boolean, val reason: String? = null, val waitMs: Long = 0L)

data class UiElement(
    val label: String,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val enabled: Boolean = true,
)

object VisionText {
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

    fun containsAny(haystack: String, needles: List<String>): Boolean {
        val h = norm(haystack)
        return needles.any { h.contains(norm(it)) }
    }
}

object ScreenDetector {
    private val LOGIN = listOf("entrar", "log in", "login", "senha", "password", "criar nova conta", "create new account")
    private val CHALLENGE = listOf("confirme que e voce", "confirm it's you", "verificacao de seguranca", "security check", "captcha", "tente novamente mais tarde")
    private val CHAT = listOf("mensagem...", "message...", "digite uma mensagem", "type a message", "enviar", "send")
    private val POST = listOf("curtir", "like", "comentar", "comment")
    private val COMPOSER = listOf("nova publicacao", "new post", "selecionar", "select", "proximo", "next", "avancar", "next")
    private val SHARE_SHEET = listOf("compartilhar com", "share to", "compartilhar", "share")
    private val PROFILE_STRONG = listOf("publicacoes", "publicações", "posts", "editar perfil", "edit profile", "compartilhar perfil", "share profile")
    private val FOLLOWERS = listOf("seguidores", "followers")
    private val FOLLOWING = listOf("seguindo", "following")
    private val ACTIVITY = listOf("sua atividade", "your activity", "atividade", "activity")
    private val INBOX = listOf("mensagens", "messages", "caixa de entrada", "inbox", "solicitacoes", "requests")
    private val SEARCH = listOf("pesquisar", "search", "recentes", "recent", "limpar tudo", "clear all")
    private val REELS = listOf("reels", "clipes", "clips")
    private val EXPLORE = listOf("explorar", "explore", "descobrir", "discover")
    private val SETTINGS = listOf("configuracoes", "settings")
    private val HOME = listOf("inicio", "home", "reels", "pesquisar", "search", "explorar", "explore")

    fun detect(texts: List<String>): ScreenKind {
        val joined = texts.joinToString(" | ")
        if (joined.isBlank()) return ScreenKind.UNKNOWN
        if (VisionText.containsAny(joined, LOGIN)) return ScreenKind.LOGIN
        if (VisionText.containsAny(joined, CHALLENGE)) return ScreenKind.LOGIN
        if (VisionText.containsAny(joined, CHAT)) return ScreenKind.CHAT
        if (VisionText.containsAny(joined, COMPOSER)) return ScreenKind.COMPOSER
        if (VisionText.containsAny(joined, PROFILE_STRONG)) return ScreenKind.PROFILE
        if (VisionText.containsAny(joined, SHARE_SHEET)) return ScreenKind.SHARE_SHEET
        if (VisionText.containsAny(joined, POST)) return ScreenKind.POST
        if (VisionText.containsAny(joined, FOLLOWERS)) return ScreenKind.FOLLOWERS
        if (VisionText.containsAny(joined, FOLLOWING)) return ScreenKind.FOLLOWING
        if (VisionText.containsAny(joined, ACTIVITY)) return ScreenKind.ACTIVITY
        if (VisionText.containsAny(joined, INBOX)) return ScreenKind.INBOX
        if (VisionText.containsAny(joined, REELS)) return ScreenKind.REELS
        if (VisionText.containsAny(joined, SEARCH)) return ScreenKind.SEARCH
        if (VisionText.containsAny(joined, EXPLORE)) return ScreenKind.EXPLORE
        if (VisionText.containsAny(joined, SETTINGS)) return ScreenKind.SETTINGS
        if (VisionText.containsAny(joined, HOME)) return ScreenKind.HOME
        return ScreenKind.UNKNOWN
    }
}

object ElementFinder {
    /** Melhor elemento clicável cujo rótulo contém um dos termos. */
    fun findClickable(elements: List<UiElement>, terms: List<String>): UiElement? =
        elements.firstOrNull { it.clickable && it.enabled && VisionText.containsAny(it.label, terms) }

    fun findEditable(elements: List<UiElement>): UiElement? =
        elements.firstOrNull { it.editable && it.enabled }

    fun hasText(elements: List<UiElement>, terms: List<String>): Boolean =
        elements.any { VisionText.containsAny(it.label, terms) }
}

object Planner {
    /**
     * Próxima etapa permitida. `attempts` limita o ciclo: acima do teto a
     * tarefa falha em vez de repetir para sempre.
     */
    fun next(
        kind: TaskKind,
        screen: ScreenKind,
        hasTarget: Boolean = false,
        hasMessage: Boolean = false,
        attempts: Int = 0,
        limits: Limits = Limits(),
        commented: Boolean = false,
        sent: Boolean = false,
    ): Action {
        if (attempts > limits.maxAttempts) return Action.FAIL
        if (screen == ScreenKind.LOGIN) return Action.FAIL

        return when (kind) {
            TaskKind.OPEN_HOME -> when (screen) {
                ScreenKind.HOME -> Action.DONE
                ScreenKind.UNKNOWN -> Action.OPEN_APP
                else -> Action.BACK
            }
            TaskKind.OPEN_PROFILE, TaskKind.READ_PROFILE -> when (screen) {
                ScreenKind.PROFILE -> Action.DONE
                ScreenKind.SEARCH -> if (hasTarget) Action.TAP_PROFILE else Action.TYPE_TARGET
                ScreenKind.HOME -> Action.TAP_SEARCH
                ScreenKind.UNKNOWN -> Action.OPEN_APP
                else -> Action.BACK
            }
            TaskKind.OPEN_DM -> when (screen) {
                ScreenKind.CHAT -> Action.DONE
                ScreenKind.PROFILE -> Action.TAP_MESSAGE
                ScreenKind.SEARCH -> if (hasTarget) Action.TAP_PROFILE else Action.TYPE_TARGET
                ScreenKind.HOME -> Action.TAP_SEARCH
                ScreenKind.UNKNOWN -> Action.OPEN_APP
                else -> Action.BACK
            }
            TaskKind.SEND_DM -> when (screen) {
                ScreenKind.CHAT -> when {
                    !hasMessage -> Action.TYPE_MESSAGE
                    !sent -> Action.TAP_SEND
                    else -> Action.DONE
                }
                ScreenKind.PROFILE -> Action.TAP_MESSAGE
                ScreenKind.SEARCH -> if (hasTarget) Action.TAP_PROFILE else Action.TYPE_TARGET
                ScreenKind.HOME -> Action.TAP_SEARCH
                ScreenKind.UNKNOWN -> Action.OPEN_APP
                else -> Action.BACK
            }
            TaskKind.OPEN_FOLLOWERS -> when (screen) {
                ScreenKind.FOLLOWERS -> Action.DONE
                ScreenKind.PROFILE -> Action.TAP_FOLLOWERS
                ScreenKind.SEARCH -> if (hasTarget) Action.TAP_PROFILE else Action.TYPE_TARGET
                ScreenKind.HOME -> Action.TAP_SEARCH
                ScreenKind.UNKNOWN -> Action.OPEN_APP
                else -> Action.BACK
            }
            TaskKind.OPEN_ACTIVITY -> when (screen) {
                ScreenKind.ACTIVITY -> Action.DONE
                ScreenKind.PROFILE -> Action.TAP_ACTIVITY
                ScreenKind.HOME -> Action.TAP_ACTIVITY
                ScreenKind.UNKNOWN -> Action.OPEN_APP
                else -> Action.BACK
            }
            TaskKind.OPEN_REELS -> when (screen) {
                ScreenKind.REELS -> Action.DONE
                ScreenKind.HOME -> Action.TAP_REELS
                ScreenKind.UNKNOWN -> Action.OPEN_APP
                else -> Action.BACK
            }
            TaskKind.OPEN_SEARCH -> when (screen) {
                ScreenKind.SEARCH -> Action.DONE
                ScreenKind.HOME -> Action.TAP_SEARCH
                ScreenKind.UNKNOWN -> Action.OPEN_APP
                else -> Action.BACK
            }
            TaskKind.PREPARE_COMMENT -> when (screen) {
                ScreenKind.POST -> when {
                    !commented -> Action.TAP_COMMENT
                    !hasMessage -> Action.TYPE_MESSAGE
                    else -> Action.DONE
                }
                ScreenKind.PROFILE -> Action.TAP_POST
                ScreenKind.SEARCH -> if (hasTarget) Action.TAP_PROFILE else Action.TYPE_TARGET
                ScreenKind.HOME -> Action.TAP_SEARCH
                ScreenKind.UNKNOWN -> Action.OPEN_APP
                else -> Action.BACK
            }
            TaskKind.OPEN_COMPOSER -> when (screen) {
                ScreenKind.COMPOSER -> Action.DONE
                ScreenKind.HOME -> Action.TAP_COMPOSER
                ScreenKind.UNKNOWN -> Action.OPEN_APP
                else -> Action.BACK
            }
        }
    }

    fun describeFailure(screen: ScreenKind, attempts: Int, limits: Limits = Limits()): String = when {
        screen == ScreenKind.LOGIN ->
            "O Instagram está na tela de login ou de verificação. Entre manualmente no app oficial e tente de novo."
        attempts > limits.maxAttempts ->
            "Não foi possível encontrar o elemento esperado na tela (${screen.label})."
        else -> "Tela inesperada (${screen.label}). Ação interrompida sem alterar nada."
    }
}

object Guard {
    fun check(now: Long, recent: List<Long>, limits: Limits): GuardDecision {
        val last = recent.maxOrNull()
        if (last != null) {
            val elapsed = now - last
            if (elapsed < limits.minIntervalMs) {
                return GuardDecision(false, "Intervalo mínimo entre ações ainda não passou.", limits.minIntervalMs - elapsed)
            }
        }
        val hourAgo = now - 3_600_000L
        val perHour = recent.count { it >= hourAgo }
        if (perHour >= limits.maxPerHour) {
            val oldest = recent.filter { it >= hourAgo }.minOrNull() ?: now
            return GuardDecision(false, "Limite de ${limits.maxPerHour} ações por hora atingido.", (oldest + 3_600_000L) - now)
        }
        val dayAgo = now - 86_400_000L
        val perDay = recent.count { it >= dayAgo }
        if (perDay >= limits.maxPerDay) {
            val oldest = recent.filter { it >= dayAgo }.minOrNull() ?: now
            return GuardDecision(false, "Limite de ${limits.maxPerDay} ações por dia atingido.", (oldest + 86_400_000L) - now)
        }
        return GuardDecision(true)
    }
}

object Recovery {
    /** Classifica o bloqueio a partir dos textos visíveis e do estado do app. */
    fun classify(
        texts: List<String>,
        accessibilityOn: Boolean,
        instagramInstalled: Boolean,
        attempts: Int,
        limits: Limits = Limits(),
    ): Blocker {
        val joined = texts.joinToString(" | ")
        if (!instagramInstalled) {
            return Blocker(BlockerKind.APP_MISSING, "O Instagram não está instalado neste aparelho.", false)
        }
        if (!accessibilityOn) {
            return Blocker(BlockerKind.ACCESSIBILITY_OFF, "Ative o serviço de acessibilidade do Smart Bot AI nas configurações do Android.", false)
        }
        if (VisionText.containsAny(joined, listOf("confirme que e voce", "confirm it's you", "verificacao de seguranca", "security check", "captcha"))) {
            return Blocker(BlockerKind.CHALLENGE, "O Instagram pediu verificação de segurança. Resolva manualmente no app.", false)
        }
        if (VisionText.containsAny(joined, listOf("entrar", "log in", "login", "senha", "password"))) {
            return Blocker(BlockerKind.LOGIN, "O Instagram está na tela de login. Entre manualmente no app oficial.", false)
        }
        if (VisionText.containsAny(joined, listOf("sem conexao", "no connection", "sem internet", "offline"))) {
            return Blocker(BlockerKind.NO_CONNECTION, "Sem conexão com a internet.", true)
        }
        if (VisionText.containsAny(joined, listOf("tente novamente mais tarde", "try again later", "muitas tentativas", "too many requests"))) {
            return Blocker(BlockerKind.RATE_LIMIT, "O Instagram pediu para aguardar antes de continuar.", true)
        }
        if (attempts > limits.maxAttempts) {
            return Blocker(BlockerKind.ELEMENT_MISSING, "Elemento esperado não encontrado após ${limits.maxAttempts} tentativas.", false)
        }
        return Blocker(BlockerKind.NONE, "", true)
    }

    /** Decide o que fazer diante de um bloqueio. Nunca contorna limites. */
    fun decide(blocker: Blocker, attempts: Int, limits: Limits = Limits()): RecoveryDecision = when (blocker.kind) {
        BlockerKind.NONE -> RecoveryDecision(RecoveryAction.RETRY, "Sem bloqueio.")
        BlockerKind.NO_CONNECTION -> RecoveryDecision(RecoveryAction.WAIT, blocker.detail, 5_000L)
        BlockerKind.RATE_LIMIT -> RecoveryDecision(RecoveryAction.WAIT, blocker.detail, 60_000L)
        BlockerKind.UNEXPECTED_SCREEN, BlockerKind.ELEMENT_MISSING ->
            if (attempts < limits.maxAttempts) RecoveryDecision(RecoveryAction.BACK, blocker.detail)
            else RecoveryDecision(RecoveryAction.STOP, blocker.detail)
        BlockerKind.LOGIN, BlockerKind.CHALLENGE, BlockerKind.APP_MISSING, BlockerKind.ACCESSIBILITY_OFF ->
            RecoveryDecision(RecoveryAction.ASK_USER, blocker.detail)
    }
}
