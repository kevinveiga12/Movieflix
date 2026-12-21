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
            nodes.firstOrNull { it.label.contains(n, ignoreCase = true) && it.clickable && !isForbidden(it) }?.let { return it }
        }
        for (n in needles) {
            nodes.firstOrNull { it.label.contains(n, ignoreCase = true) && !isForbidden(it) }?.let { return it }
        }
        return null
    }

    /** No proibido: ferramentas de legenda automatica, voz, transcricao ou edicao. */
    fun isForbidden(node: NodeInfo): Boolean {
        val l = node.label
        if (l.isBlank()) return false
        return ScreenBrain.FORBIDDEN_LABELS.any { l.contains(it, ignoreCase = true) }
    }

    fun hasEditable(): Boolean = nodes.any { it.editable && !isForbidden(it) }
    fun findId(fragment: String): NodeInfo? =
        nodes.firstOrNull { it.viewId.contains(fragment, ignoreCase = true) }

    /** Campo editavel (texto ou hint de legenda). */
    fun findEditable(vararg needles: String): NodeInfo? {
        nodes.firstOrNull { it.editable && !isForbidden(it) && (needles.isEmpty() || needles.any { n -> it.label.contains(n, ignoreCase = true) }) }?.let { return it }
        nodes.firstOrNull { it.editable && !isForbidden(it) }?.let { return it }
        return null
    }
}

sealed class BrainAction {
    data class Tap(val x: Int, val y: Int, val reason: String) : BrainAction()
    data class TapNode(val node: NodeInfo, val reason: String) : BrainAction()
    data class TypeText(val node: NodeInfo, val text: String) : BrainAction()
    data class Swipe(val fromX: Int, val fromY: Int, val toX: Int, val toY: Int, val reason: String) : BrainAction()
    data class Wait(val ms: Long, val reason: String) : BrainAction()
    data class Pause(val reason: String) : BrainAction()
    data class Done(val reason: String) : BrainAction()
    data class Back(val reason: String) : BrainAction()
    data class OpenApp(val packageName: String, val reason: String) : BrainAction()
}

/** Etapas do fluxo de publicacao de um Reel. */
enum class Stage {
    OPEN_IG,
    OPEN_CREATE,
    REEL_OPTION,
    PICK_MEDIA,
    EDIT_NEXT,
    CAPTION,
    SHARE,
    UPLOAD,
    VERIFY,
    UNKNOWN,
}

data class BrainContext(
    val stage: Stage = Stage.OPEN_CREATE,
    val caption: String = "",
    val captionTyped: Boolean = false,
    val shareTapped: Boolean = false,
    val attempts: Int = 0,
    val strict: Boolean = false,
    /** Nome do video atual da fila (para a IA escolher o video certo). */
    val videoName: String = "",
    /** Posicao na fila (1-based) e total. */
    val queuePosition: Int = 0,
    val queueTotal: Int = 0,
)

object ScreenBrain {

    const val IG_PACKAGE = "com.instagram.android"

    private val CREATE_LABELS = arrayOf("Criar", "Create", "Novo post", "New post", "+")
    private val REEL_LABELS = arrayOf("Reel", "Reels", "Vídeo", "Video")
    private val NEXT_LABELS = arrayOf("Avançar", "Avancar", "Next", "Próximo", "Proximo")
    private val CAPTION_LABELS = arrayOf("Legenda", "Caption", "Escreva uma legenda", "Adicionar legenda", "Escreva uma legenda...", "Escreva uma legenda e adicione hashtags")
    private val SHARE_LABELS = arrayOf("Compartilhar", "Share", "Publicar", "Post")
    private val DONE_LABELS = arrayOf(
        "Seu reel foi compartilhado", "Reel compartilhado", "Your reel has been shared",
        "Reel publicado", "Reel posted", "Publicado com sucesso", "Compartilhado com sucesso",
    )
    private val UPLOAD_LABELS = arrayOf(
        "Compartilhando", "Enviando", "Publicando", "Uploading", "Sharing", "Posting",
        "Preparando o reel", "Processando",
    )
    val SECURITY_LABELS = arrayOf(
        "Confirme que é você", "Confirme que e voce", "Verificação de segurança", "Verificacao de seguranca",
        "Security check", "CAPTCHA", "Desafio de segurança", "Desafio de seguranca",
    )
    private val ALLOW_LABELS = arrayOf("Permitir", "Allow", "Permitir acesso", "While using the app", "Durante o uso do app")
    private val EDIT_LABELS = arrayOf("Cortar", "Trim", "Capa", "Cover", "Editar", "Edit", "Filtro", "Filter", "Áudio", "Audio")
    /** Ferramentas que a automacao NUNCA deve tocar (legendas automaticas, voz, transcricao, edicao). */
    val FORBIDDEN_LABELS = arrayOf(
        "Legenda autom", "Legendas autom", "Auto caption", "Auto legend", "Captions",
        "Transcrever", "Transcri", "Reconhecimento de fala", "Speech", "Voz", "Voice",
        "Efeito de voz", "Efeitos de voz", "Texto para fala", "Text to speech",
        "Cortar", "Trim", "Capa", "Cover", "Editar", "Edit", "Filtro", "Filter",
        "\u00c1udio", "Audio", "Efeitos", "Effects", "Ferramentas", "Tools",
        // Nunca tocar: nao sao o objetivo do fluxo de publicacao
        "Compartilhar perfil", "Salvar rascunho", "Rascunhos", "Selecionar m\u00faltiplo", "Selecionar multiplo",
        "Modelos", "Edits", "Destaques", "S\u00e9rie", "Serie", "An\u00fancio", "Anuncio", "Canal",
        "Marcar pessoas", "Adicionar localiza\u00e7\u00e3o", "Adicionar localizacao", "Enquete", "Comando",
        "Hashtags", "Editar capa",
    )

    private val PICK_LABELS = arrayOf("Galeria", "Gallery", "Selecionar", "Select", "\u00c1lbuns", "Albums", "Recentes", "Recent", "V\u00eddeos", "Videos", "Novo reel", "New reel")
    private val REEL_OPTION_LABELS = arrayOf("Post", "Publica\u00e7\u00e3o", "Story", "Stories", "Ao vivo", "Live", "Publicar", "Edits", "Destaques", "S\u00e9rie", "Serie", "An\u00fancio", "Anuncio", "Canal")

    /** Classifica a tela atual. */
    fun classify(s: ScreenSnapshot): Stage {
        if (s.packageName.isNotBlank() && s.packageName != IG_PACKAGE) {
            return Stage.OPEN_IG
        }
        if (s.hasText(*DONE_LABELS)) return Stage.VERIFY
        if (s.hasText(*SECURITY_LABELS)) return Stage.UNKNOWN
        // Envio/processamento em andamento (sincronia apos Compartilhar)
        if (s.hasText(*UPLOAD_LABELS) && !s.hasText("Escreva uma legenda")) return Stage.UPLOAD
        // Seletor de midia "Novo reel": abas Edits/Rascunhos/Modelos, Recentes, grade de videos
        if (s.hasText("Novo reel", "New reel", "Recentes", "Rascunhos", "Modelos") && !s.hasText("Compartilhar", "Share")) {
            return Stage.PICK_MEDIA
        }
        // Bottom sheet "Criar": Reel, Edits, Post, Story, Destaques, Serie, Live, Anuncio, Canal
        if (s.hasText("Reel", "Reels") && s.hasText(*REEL_OPTION_LABELS) && !s.hasText("Novo reel", "New reel")) {
            return Stage.REEL_OPTION
        }
        // Tela final de publicacao: botao Compartilhar/Publicar + campo de legenda
        if (s.hasText(*SHARE_LABELS) && (s.hasEditable() || s.hasText(*CAPTION_LABELS))) {
            return Stage.SHARE
        }
        // Tela de edicao: Avancar + controles de edicao (inclusive o botao "Legendas" ferramenta)
        if (s.hasText(*NEXT_LABELS) && s.hasText(*EDIT_LABELS)) return Stage.EDIT_NEXT
        // Tela de legenda: campo editavel de legenda + Avancar (nao basta o botao "Legendas")
        if (s.hasText(*NEXT_LABELS) && s.hasEditable() && s.hasText(*CAPTION_LABELS)) return Stage.CAPTION
        // Tela de legenda com placeholder conhecido
        if (s.hasText(*NEXT_LABELS) && s.hasText("Escreva uma legenda", "Adicionar legenda", "Adicione uma legenda", "Escreva uma legenda...")) return Stage.CAPTION
        // Tela de edicao sem rotulos de edicao (apenas Avancar)
        if (s.hasText(*NEXT_LABELS) && !s.hasEditable()) return Stage.EDIT_NEXT
        // Menu de criacao: opcoes Reel / Post / Story
        if (s.hasText("Reel", "Reels") && s.hasText(*REEL_OPTION_LABELS)) return Stage.REEL_OPTION
        // Seletor de midia / camera de Reels
        if (s.hasText(*PICK_LABELS)) return Stage.PICK_MEDIA
        // Tela inicial do Instagram
        if (s.hasText(*CREATE_LABELS) && s.hasText("Pesquisar", "Search", "Início", "Inicio", "Home", "Perfil", "Profile")) {
            return Stage.OPEN_CREATE
        }
        return Stage.UNKNOWN
    }

    /** Decide a proxima acao para a etapa informada. */
    fun decide(s: ScreenSnapshot, ctx: BrainContext): BrainAction {
        val stage = classify(s)
        // Se a unica coisa parecida com "Legenda" for uma ferramenta proibida, pausar
        if (stage == Stage.CAPTION && s.nodes.none { it.editable && !s.isForbidden(it) } && !ctx.captionTyped) {
            return BrainAction.Pause("Campo de descricao nao encontrado \u2014 ferramenta de legenda automatica ignorada")
        }

        // Dialogo de permissao do sistema: aceitar
        s.find(*ALLOW_LABELS)?.let { return BrainAction.TapNode(it, "permissao do sistema") }

        // Nunca tocar em ferramentas de legenda automatica, voz, transcricao ou edicao
        if (s.hasText(*FORBIDDEN_LABELS) && stage == Stage.EDIT_NEXT) {
            // Na edicao, a unica acao permitida e o botao Avancar
            val next = s.find(*NEXT_LABELS)
                ?: return BrainAction.Pause("Botao Avancar nao encontrado na edicao")
            return BrainAction.TapNode(next, "avancar edicao")
        }

        // Verificacao de seguranca: nunca contornar — pausar
        if (s.hasText(*SECURITY_LABELS)) {
            return BrainAction.Pause("Verificacao de seguranca do Instagram detectada — resolva manualmente e retome")
        }

        // Ja tocamos em Compartilhar: se voltou ao perfil/feed, a publicacao foi concluida
        if (ctx.shareTapped && stage == Stage.OPEN_CREATE) {
            return BrainAction.Done("retornou ao perfil/feed apos Compartilhar")
        }

        if (stage == Stage.UNKNOWN) {
            if (ctx.attempts >= 3) {
                return BrainAction.Pause("Tela nao reconhecida — abra o Instagram no seu perfil e retome")
            }
            return BrainAction.Wait(1200, "aguardando tela conhecida")
        }

        return when (stage) {
            Stage.OPEN_IG -> BrainAction.OpenApp(IG_PACKAGE, "abrir Instagram")
            Stage.REEL_OPTION -> {
                val reel = s.find("Reel", "Reels")
                    ?: return BrainAction.Pause("Opcao Reel nao encontrada no menu de criacao")
                BrainAction.TapNode(reel, "escolher Reel")
            }
            Stage.OPEN_CREATE -> {
                val create = s.find(*CREATE_LABELS)
                    ?: return BrainAction.Pause("Botao de criar nao encontrado")
                BrainAction.TapNode(create, "abrir criacao")
            }
            Stage.PICK_MEDIA -> {
                val next = s.find(*NEXT_LABELS)
                if (next != null) BrainAction.TapNode(next, "avancar selecao")
                else {
                    val gallery = s.find("Galeria", "Gallery")
                    if (gallery != null) BrainAction.TapNode(gallery, "abrir galeria")
                    else {
                        // Seleciona o video atual da fila pelo nome (sem extensao)
                        val base = ctx.videoName.substringBeforeLast('.').trim()
                        val match = if (base.isNotBlank()) s.nodes.firstOrNull {
                            it.label.contains(base, ignoreCase = true) && !s.isForbidden(it)
                        } else null
                        if (match != null) BrainAction.TapNode(match, "selecionar video da fila")
                        else if (ctx.attempts in 1..4) {
                            // Rola a grade de Recentes para procurar o video da fila
                            BrainAction.Swipe(
                                s.width / 2, (s.height * 0.75).toInt(),
                                s.width / 2, (s.height * 0.30).toInt(),
                                "rolar Recentes procurando o video da fila",
                            )
                        } else BrainAction.Wait(1000, "aguardando selecao do video na galeria")
                    }
                }
            }
            Stage.EDIT_NEXT -> {
                val next = s.find(*NEXT_LABELS)
                    ?: return BrainAction.Pause("Botao Avancar nao encontrado na edicao")
                BrainAction.TapNode(next, "avancar edicao")
            }
            Stage.CAPTION -> {
                if (!ctx.captionTyped) {
                    if (ctx.caption.isBlank()) {
                        return BrainAction.Pause("Legenda vazia \u2014 configure a legenda do video no Reels IA antes de publicar")
                    }
                    val field = s.findEditable(*CAPTION_LABELS)
                        ?: return BrainAction.Pause("Campo de descricao nao encontrado \u2014 nao vou tocar em ferramentas de legenda")
                    BrainAction.TypeText(field, ctx.caption)
                } else {
                    val next = s.find(*NEXT_LABELS)
                        ?: return BrainAction.Pause("Botao Avancar nao encontrado na legenda")
                    BrainAction.TapNode(next, "avancar legenda")
                }
            }
            Stage.SHARE -> {
                if (ctx.shareTapped) {
                    // Ja tocamos em Compartilhar: nao repetir; aguardar confirmacao
                    return BrainAction.Wait(1500, "aguardando confirmacao da publicacao")
                }
                // Tela final: primeiro inserir a legenda salva no campo de descricao
                if (!ctx.captionTyped) {
                    if (ctx.caption.isBlank()) {
                        return BrainAction.Pause("Legenda vazia \u2014 configure a legenda do video no Reels IA antes de publicar")
                    }
                    val field = s.findEditable(*CAPTION_LABELS)
                        ?: return BrainAction.Pause("Campo de descricao nao encontrado \u2014 nao vou tocar em ferramentas de legenda")
                    return BrainAction.TypeText(field, ctx.caption)
                }
                val share = s.find(*SHARE_LABELS)
                    ?: return BrainAction.Pause("Botao Compartilhar nao encontrado")
                BrainAction.TapNode(share, "publicar reel")
            }
            Stage.UPLOAD -> BrainAction.Wait(1500, "aguardando envio/processamento do reel")
            Stage.VERIFY -> BrainAction.Done("publicacao confirmada na tela")
            Stage.UNKNOWN -> BrainAction.Wait(1000, "tela desconhecida")
        }
    }
}