package run.velixir.reelsai.brain

/**
 * Camada de IA (LLM de visao/linguagem) do Reels IA — Kotlin puro, testavel na JVM.
 *
 * Responsabilidades:
 *  - montar o prompt com o objetivo, a tela observada (nos de acessibilidade) e o contexto;
 *  - interpretar a resposta JSON do modelo;
 *  - VALIDAR a decisao contra a tela real e as regras de seguranca.
 *
 * A IA nunca executa nada diretamente: ela apenas sugere uma acao, que e
 * validada aqui e executada pelo AutomationService. Sem modelo configurado
 * (ou em caso de erro/timeout), o ScreenBrain local assume.
 */
object AiBrain {

    /** Acoes que o modelo pode propor. */
    private val ALLOWED = setOf("tap", "type", "wait", "pause", "done", "back", "open_app")

    /**
     * Monta o prompt de sistema + usuario (formato Chat Completions).
     * Quando [imageBase64] e informado, envia a captura de tela como parte
     * multimodal (visao) junto com a arvore de acessibilidade.
     */
    fun buildMessages(
        s: ScreenSnapshot,
        ctx: BrainContext,
        stage: Stage,
        imageBase64: String? = null,
        history: List<String> = emptyList(),
    ): String {
        val nodes = s.nodes.take(120).mapIndexed { i, n ->
            val flags = buildString {
                if (n.clickable) append("clickable ")
                if (n.editable) append("editable ")
            }.trim()
            val label = n.label.replace("\"", "'").take(80)
            "{\"i\":$i,\"label\":\"$label\",\"id\":\"${n.viewId.take(60)}\",\"flags\":\"$flags\",\"x\":${n.centerX},\"y\":${n.centerY}}"
        }.joinToString(",")
        val caption = ctx.caption.replace("\"", "'").replace("\n", " ").take(300)
        val user = buildString {
            append("OBJETIVO: publicar um Reel no Instagram Android (perfil movieflixplaybr).\n")
            append("FLUXO_REAL: 1) Tela inicial do perfil -> tocar no botao + (canto superior esquerdo). ")
            append("2) Bottom sheet 'Criar' (Reel, Edits, Post, Story, Destaques, Serie, Live, Anuncio, Canal) -> tocar em Reel (NAO e postagem direta). ")
            append("3) Seletor de midia 'Novo reel' (abas Edits, Rascunhos, Modelos; Recentes; grade de videos com duracoes) -> selecionar o video alvo da fila pelo nome; rolar Recentes se necessario; NAO tocar em Rascunhos, Modelos, Edits ou Selecionar multiplo. ")
            append("4) Previa/Edicao (Audio, Texto, Voz, Legendas, Figurinhas; Editar video) -> tocar apenas no botao roxo Avancar ->. ")
            append("5) Tela final 'Novo reel' (Previa/Editar capa, campo 'Escreva uma legenda e adicione hashtags...', Hashtags/Enquete/Comando, marcar pessoas/produtos/localizacao, Salvar rascunho, botao roxo Compartilhar) -> focar o campo de legenda, digitar a LEGENDA salva e tocar em Compartilhar UMA vez. ")
            append("6) Aguardar o envio/processamento sair da tela final (nao clicar duas vezes); confirmar retorno ao perfil/feed ou mensagem de sucesso; so entao o proximo video comeca do Passo 1.\n")
            append("ETAPA_ATUAL: ${stage.name}\n")
            append("VIDEO_ATUAL: \"${ctx.videoName.replace("\"", "'").take(120)}\" (${ctx.queuePosition}/${ctx.queueTotal})\n")
            append("LEGENDA: \"$caption\"\n")
            append("LEGENDA_JA_DIGITADA: ${ctx.captionTyped}\n")
            append("COMPARTILHAR_JA_TOCADO: ${ctx.shareTapped}\n")
            append("TENTATIVAS: ${ctx.attempts}\n")
            append("PACOTE: ${s.packageName}\n")
            append("TELA: ${s.width}x${s.height}\n")
            append("ELEMENTOS: [$nodes]\n")
            if (history.isNotEmpty()) {
                append("HISTORICO_RECENTE: [")
                append(history.takeLast(8).joinToString(" | ") { it.replace("\"", "'").take(120) })
                append("]\n")
            }
            if (!imageBase64.isNullOrBlank()) {
                append("IMAGEM: a captura de tela atual foi anexada. Use-a para confirmar o contexto visual.\n")
            }
            append("Responda SOMENTE com JSON: {\"action\":\"tap|type|wait|pause|done|back|open_app\",\"i\":<indice>,\"text\":\"...\",\"ms\":<numero>,\"reason\":\"...\"}.\n")
            append("Use back para voltar uma tela e open_app para abrir o Instagram (com.instagram.android) se estiver em outro app. ")
            append("Se estiver no perfil e aparecer 'Compartilhar perfil', NAO toque: o objetivo e publicar um Reel. ")
            append("Se COMPARTILHAR_JA_TOCADO=true e a tela voltou ao perfil/feed ou mostra sucesso, responda done. ")
            append("Se a tela mostrar envio/processamento (Compartilhando/Enviando/Publicando), responda wait. ")
            append("Nunca toque em Salvar rascunho, Rascunhos, Modelos, Edits, Selecionar multiplo, Marcar pessoas, Adicionar localizacao, Enquete, Comando ou Hashtags.\n")
            append("Regras: nunca use ferramentas de legenda automatica, voz, transcricao, edicao, filtros ou audio; ")
            append("nunca contorne CAPTCHA/verificacao de seguranca (responda pause); ")
            append("nao toque em Compartilhar duas vezes; se a legenda estiver vazia, responda pause.")
        }
        val system = "Voce e o cerebro de automacao visual do Reels IA. Voce recebe a arvore de acessibilidade " +
            "da tela do Instagram e decide a proxima acao para concluir a publicacao de um Reel. " +
            "Voce nao tem acesso a senhas, tokens ou cookies. Responda apenas JSON valido."
        val userContent = if (imageBase64.isNullOrBlank()) {
            "\"${escape(user)}\""
        } else {
            "[{\"type\":\"text\",\"text\":\"${escape(user)}\"}," +
                "{\"type\":\"image_url\",\"image_url\":{\"url\":\"data:image/jpeg;base64,${escape(imageBase64)}\"}}]"
        }
        return "{\"model\":\"__MODEL__\",\"temperature\":0,\"messages\":[{\"role\":\"system\",\"content\":\"${escape(system)}\"},{\"role\":\"user\",\"content\":$userContent}]}"
    }

    private fun escape(v: String): String = v
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "")

    /** Extrai o conteudo textual da resposta Chat Completions. */
    fun extractContent(responseJson: String): String? {
        val marker = "\"content\""
        var idx = responseJson.indexOf(marker)
        while (idx >= 0) {
            val colon = responseJson.indexOf(':', idx + marker.length)
            if (colon < 0) return null
            var p = colon + 1
            while (p < responseJson.length && responseJson[p].isWhitespace()) p++
            if (p < responseJson.length && responseJson[p] == '"') {
                val sb = StringBuilder()
                p++
                while (p < responseJson.length) {
                    val c = responseJson[p]
                    if (c == '\\' && p + 1 < responseJson.length) {
                        val n = responseJson[p + 1]
                        when (n) {
                            'n' -> sb.append('\n')
                            't' -> sb.append('\t')
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            'u' -> {
                                if (p + 5 < responseJson.length) {
                                    val hex = responseJson.substring(p + 2, p + 6)
                                    hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                    p += 4
                                }
                            }
                            else -> sb.append(n)
                        }
                        p += 2
                    } else if (c == '"') {
                        return sb.toString()
                    } else {
                        sb.append(c); p++
                    }
                }
                return sb.toString()
            }
            idx = responseJson.indexOf(marker, idx + marker.length)
        }
        return null
    }

    private fun field(json: String, name: String): String? {
        val key = "\"$name\""
        val i = json.indexOf(key)
        if (i < 0) return null
        val colon = json.indexOf(':', i + key.length)
        if (colon < 0) return null
        var p = colon + 1
        while (p < json.length && json[p].isWhitespace()) p++
        if (p >= json.length) return null
        if (json[p] == '"') {
            val sb = StringBuilder(); p++
            while (p < json.length) {
                val c = json[p]
                if (c == '\\' && p + 1 < json.length) { sb.append(json[p + 1]); p += 2 }
                else if (c == '"') return sb.toString()
                else { sb.append(c); p++ }
            }
            return sb.toString()
        }
        val end = json.indexOfAny(charArrayOf(',', '}', '\n'), p)
        return json.substring(p, if (end < 0) json.length else end).trim()
    }

    /**
     * Converte a resposta do modelo em uma BrainAction VALIDADA.
     * Retorna null se a resposta for invalida ou violar as regras de seguranca
     * (nesse caso o chamador usa o cerebro local).
     */
    fun parseDecision(responseJson: String, s: ScreenSnapshot, ctx: BrainContext): BrainAction? {
        val content = extractContent(responseJson) ?: return null
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val obj = content.substring(start, end + 1)
        val action = field(obj, "action")?.lowercase() ?: return null
        if (action !in ALLOWED) return null
        val reason = field(obj, "reason") ?: "IA"
        return when (action) {
            "tap" -> {
                val i = field(obj, "i")?.toIntOrNull() ?: return null
                val node = s.nodes.getOrNull(i) ?: return null
                if (s.isForbidden(node)) return null
                if (s.hasText(*ScreenBrain.SECURITY_LABELS)) return null
                BrainAction.TapNode(node, "IA: $reason")
            }
            "type" -> {
                if (ctx.caption.isBlank()) return null
                val i = field(obj, "i")?.toIntOrNull()
                val node = (if (i != null) s.nodes.getOrNull(i) else null)
                    ?.takeIf { it.editable && !s.isForbidden(it) }
                    ?: s.findEditable() ?: return null
                BrainAction.TypeText(node, ctx.caption)
            }
            "wait" -> BrainAction.Wait(
                (field(obj, "ms")?.toLongOrNull() ?: 1200L).coerceIn(300L, 5000L),
                "IA: $reason",
            )
            "pause" -> BrainAction.Pause("IA: $reason")
            "done" -> BrainAction.Done("IA: $reason")
            "back" -> BrainAction.Back("IA: $reason")
            "open_app" -> BrainAction.OpenApp(ScreenBrain.IG_PACKAGE, "IA: $reason")
            else -> null
        }
    }
}