package run.velixir.reelsai.brain

/**
 * Cerebro do Reels IA — Kotlin puro (sem Android), testavel na JVM.
 *
 * Recebe um retrato da tela (nos de acessibilidade com texto, descricao,
 * id e limites) e decide a proxima acao. Nao usa coordenadas fixas como
 * metodo principal: procura elementos por texto/descricao/id e so usa
 * coordenadas do proprio no encontrado.
 */

data class NodeInfo(
    val text: String = "",
    val desc: String = "",
    val viewId: String = "",
    val className: String = "",
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
) {
    val label: String get() = (text.ifBlank { desc }).trim()
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

data class ScreenSnapshot(
    val packageName: String = "",
    val nodes: List<NodeInfo> = emptyList(),
    val width: Int = 1080,
    val height: Int = 2400,
) {
    fun labels(): List<String> = nodes.map { it.label }.filter { it.isNotBlank() }
    fun hasText(vararg needles: String): Boolean {
        val all = labels()
        return needles.any { n -> all.any { it.contains(n, ignoreCase = true) } }
    }
    fun find(vararg needles: String): NodeInfo? {
        for (n in needles) {
            nodes.firstOrNull { it.label.contains(n, ignoreCase = true) && it.clickable }?.let { return it }
        }
        for (n in needles) {
            nodes.firstOrNull { it.label.contains(n, ignoreCase = true) }?.let { return it }
        }
        return null
    }
    fun findId(fragment: String): NodeInfo? =
        nodes.firstOrNull { it.viewId.contains(fragment, ignoreCase = true) }
}

sealed class BrainAction {
    data class Tap(val x: Int, val y: Int, val reason: String) : BrainAction()
    data class TapNode(val node: NodeInfo, val reason: String) : BrainAction()
    data class TypeText(val node: NodeInfo, val text: String) : BrainAction()
    data class Swipe(val fromX: Int, val fromY: Int, val toX: Int, val toY: Int, val reason: String) : BrainAction()
    data class Wait(val ms: Long, val reason: String) : BrainAction()
    data class Pause(val reason: String) : BrainAction()
    data class Done(val reason: String) : BrainAction()
}

/** Etapas do fluxo de publicacao de um Reel. */
enum class Stage {
    OPEN_CREATE,
    PICK_MEDIA,
    EDIT_NEXT,
    CAPTION,
    SHARE,
    VERIFY,
    UNKNOWN,
}

data class BrainContext(
    val stage: Stage = Stage.OPEN_CREATE,
    val caption: String = "",
    val captionTyped: Boolean = false,
    val attempts: Int = 0,
    val strict: Boolean = false,
)

object ScreenBrain {

    const val IG_PACKAGE = "com.instagram.android"

    private val CREATE_LABELS = arrayOf("Criar", "Create", "Novo post", "New post", "+")
    private val REEL_LABELS = arrayOf("Reel", "Reels", "Vídeo", "Video")
    private val NEXT_LABELS = arrayOf("Avançar", "Next", "Próximo", "Proximo")
    private val CAPTION_LABELS = arrayOf("Legenda", "Caption", "Escreva uma legenda", "Adicionar legenda")
    private val SHARE_LABELS = arrayOf("Compartilhar", "Share", "Publicar", "Post")
    private val DONE_LABELS = arrayOf("Seu reel foi compartilhado", "Reel compartilhado", "Your reel has been shared", "Compartilhado", "Publicado")
    private val SECURITY_LABELS = arrayOf("Confirme que é você", "Verifique", "Verificação de segurança", "Security check", "CAPTCHA", "Desafio")
    private val ALLOW_LABELS = arrayOf("Permitir", "Allow", "Permitir acesso", "While using the app", "Durante o uso do app")

    /** Classifica a tela atual. */
    fun classify(s: ScreenSnapshot): Stage {
        if (s.packageName.isNotBlank() && s.packageName != IG_PACKAGE) {
            // Dialogo de permissao do Android por cima do Instagram
            if (s.find(*ALLOW_LABELS) != null) return Stage.UNKNOWN
            return Stage.UNKNOWN
        }
        if (s.hasText(*DONE_LABELS)) return Stage.VERIFY
        if (s.hasText(*SECURITY_LABELS)) return Stage.UNKNOWN
        if (s.hasText(*SHARE_LABELS) && (s.hasText("Legenda", "Caption") || s.hasText("Capa", "Cover"))) return Stage.SHARE
        if (s.hasText(*CAPTION_LABELS) && s.hasText(*NEXT_LABELS)) return Stage.CAPTION
        if (s.hasText(*NEXT_LABELS) && (s.hasText("Cortar", "Trim", "Capa", "Cover", "Editar", "Edit"))) return Stage.EDIT_NEXT
        if (s.hasText("Galeria", "Gallery", "Selecionar", "Select", "Álbuns", "Albums", "Recentes", "Recent")) return Stage.PICK_MEDIA
        if (s.hasText(*CREATE_LABELS) && s.hasText("Pesquisar", "Search", "Início", "Home", "Perfil", "Profile")) return Stage.OPEN_CREATE
        return Stage.UNKNOWN
    }

    /** Decide a proxima acao para a etapa informada. */
    fun decide(s: ScreenSnapshot, ctx: BrainContext): BrainAction {
        val stage = classify(s)

        // Dialogo de permissao do sistema: aceitar
        s.find(*ALLOW_LABELS)?.let { return BrainAction.TapNode(it, "permissao do sistema") }

        // Verificacao de seguranca: nunca contornar — pausar
        if (s.hasText(*SECURITY_LABELS)) {
            return BrainAction.Pause("Verificacao de seguranca do Instagram detectada — resolva manualmente e retome")
        }

        if (stage == Stage.UNKNOWN) {
            if (ctx.attempts >= 3) {
                return BrainAction.Pause("Tela nao reconhecida — abra o Instagram no seu perfil e retome")
            }
            return BrainAction.Wait(1200, "aguardando tela conhecida")
        }

        return when (stage) {
            Stage.OPEN_CREATE -> {
                val create = s.find(*CREATE_LABELS)
                    ?: return BrainAction.Pause("Botao de criar nao encontrado")
                BrainAction.TapNode(create, "abrir criacao")
            }
            Stage.PICK_MEDIA -> {
                // O seletor de midia e alimentado pelo app via intent; se a tela
                // de selecao do Instagram aparecer, avancar para o proximo.
                val next = s.find(*NEXT_LABELS)
                if (next != null) BrainAction.TapNode(next, "avancar selecao")
                else BrainAction.Wait(1000, "aguardando seletor de midia")
            }
            Stage.EDIT_NEXT -> {
                val next = s.find(*NEXT_LABELS)
                    ?: return BrainAction.Pause("Botao Avancar nao encontrado na edicao")
                BrainAction.TapNode(next, "avancar edicao")
            }
            Stage.CAPTION -> {
                if (!ctx.captionTyped) {
                    val field = s.find(*CAPTION_LABELS)
                        ?: return BrainAction.Pause("Campo de legenda nao encontrado")
                    BrainAction.TypeText(field, ctx.caption)
                } else {
                    val next = s.find(*NEXT_LABELS)
                        ?: return BrainAction.Pause("Botao Avancar nao encontrado na legenda")
                    BrainAction.TapNode(next, "avancar legenda")
                }
            }
            Stage.SHARE -> {
                val share = s.find(*SHARE_LABELS)
                    ?: return BrainAction.Pause("Botao Compartilhar nao encontrado")
                BrainAction.TapNode(share, "publicar reel")
            }
            Stage.VERIFY -> BrainAction.Done("publicacao confirmada na tela")
            Stage.UNKNOWN -> BrainAction.Wait(1000, "tela desconhecida")
        }
    }
}
