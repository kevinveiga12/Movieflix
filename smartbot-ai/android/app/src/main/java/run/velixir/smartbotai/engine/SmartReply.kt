package run.velixir.smartbotai.engine

/**
 * ── SMART REPLY AI — LÓGICA PURA ─────────────────────────────────────────────
 *
 * Assistente local de atendimento: classifica a mensagem recebida, consulta a
 * base de conhecimento editável pelo usuário e prepara uma resposta. Quando
 * não tem certeza ou detecta reclamação, pede intervenção humana em vez de
 * inventar uma resposta.
 */

enum class Intent(val label: String) {
    GREETING("Saudação"),
    PRICE("Preço/assinatura"),
    DOWNLOAD("Download/instalação"),
    FEATURES("Funcionalidades"),
    SUPPORT("Suporte"),
    COMPLAINT("Reclamação"),
    INTEREST("Interesse"),
    OTHER("Outro"),
}

data class KnowledgeBase(
    val appName: String = "MovieFlix",
    val features: String = "Filmes, séries, canais e conteúdo infantil.",
    val bioLink: String = "",
    val downloadLink: String = "",
    val installInstructions: String = "",
    val faq: List<Pair<String, String>> = emptyList(),
)

data class ReplySuggestion(
    val intent: Intent,
    val reply: String,
    val needsHuman: Boolean,
    val confidence: Int,
)

object SmartReplyEngine {

    private val GREETING = listOf("oi", "ola", "olá", "bom dia", "boa tarde", "boa noite", "hello", "hi")
    private val PRICE = listOf("preco", "preço", "valor", "quanto custa", "quanto e", "assinatura", "plano", "mensalidade", "pagamento")
    private val DOWNLOAD = listOf("baixar", "download", "instalar", "instalacao", "instalação", "apk", "aplicativo", "app", "link")
    private val FEATURES = listOf("filme", "filmes", "serie", "série", "series", "catalogo", "catálogo", "conteudo", "conteúdo", "tem o que", "funciona")
    private val SUPPORT = listOf("nao abre", "não abre", "erro", "problema", "nao funciona", "não funciona", "travando", "lento", "ajuda", "suporte")
    private val COMPLAINT = listOf("reclamacao", "reclamação", "cancelar", "reembolso", "golpe", "roubo", "procon", "advogado", "pessimo", "péssimo", "horrivel", "horrível")
    private val INTEREST = listOf("quero", "gostei", "interesse", "como assino", "como faço", "como faco", "me manda", "manda o link", "vou baixar")

    fun classify(text: String): Intent {
        val t = VisionText.norm(text)
        if (t.isBlank()) return Intent.OTHER
        if (VisionText.containsAny(t, COMPLAINT)) return Intent.COMPLAINT
        if (VisionText.containsAny(t, SUPPORT)) return Intent.SUPPORT
        if (VisionText.containsAny(t, PRICE)) return Intent.PRICE
        if (VisionText.containsAny(t, DOWNLOAD)) return Intent.DOWNLOAD
        if (VisionText.containsAny(t, FEATURES)) return Intent.FEATURES
        if (VisionText.containsAny(t, INTEREST)) return Intent.INTEREST
        if (VisionText.containsAny(t, GREETING)) return Intent.GREETING
        return Intent.OTHER
    }

    fun suggest(text: String, kb: KnowledgeBase): ReplySuggestion {
        val intent = classify(text)
        val name = kb.appName.ifBlank { "nosso app" }
        val reply = when (intent) {
            Intent.GREETING -> "Olá! 👋 Aqui é o atendimento do $name. Como posso ajudar?"
            Intent.PRICE -> {
                val faq = kb.faq.firstOrNull { VisionText.containsAny(it.first, listOf("preco", "preço", "valor", "plano")) }
                faq?.second ?: "Para valores e planos atualizados, confira no app ou no link da bio. Posso te ajudar com mais alguma coisa?"
            }
            Intent.DOWNLOAD -> buildString {
                append("Para instalar o $name: ")
                append(kb.installInstructions.ifBlank { "baixe pelo link oficial e siga as instruções na tela." })
                if (kb.downloadLink.isNotBlank()) append("\nLink: ${kb.downloadLink}")
                else if (kb.bioLink.isNotBlank()) append("\nLink na bio: ${kb.bioLink}")
            }
            Intent.FEATURES -> "O $name tem: ${kb.features.ifBlank { "filmes e séries" }}"
            Intent.SUPPORT -> "Vou te ajudar. Pode me dizer o que acontece exatamente (mensagem de erro, aparelho e versão do Android)?"
            Intent.COMPLAINT -> "Sinto muito pela experiência. Vou encaminhar seu caso para uma pessoa da equipe responder diretamente."
            Intent.INTEREST -> "Que bom! Para começar: ${kb.installInstructions.ifBlank { "acesse o link oficial e instale o app." }}" +
                (if (kb.downloadLink.isNotBlank()) "\nLink: ${kb.downloadLink}" else "")
            Intent.OTHER -> "Obrigado pela mensagem! Pode me contar um pouco mais para eu te ajudar da melhor forma?"
        }
        val needsHuman = intent == Intent.COMPLAINT || intent == Intent.OTHER
        val confidence = when (intent) {
            Intent.COMPLAINT, Intent.PRICE, Intent.DOWNLOAD -> 90
            Intent.FEATURES, Intent.SUPPORT, Intent.INTEREST -> 80
            Intent.GREETING -> 85
            Intent.OTHER -> 40
        }
        return ReplySuggestion(intent, reply, needsHuman, confidence)
    }

    /** Sugere hashtags a partir de um texto de legenda. */
    fun suggestHashtags(caption: String, extra: List<String> = emptyList()): List<String> {
        val base = listOf("#MovieFlix", "#Filmes", "#Series", "#Cinema", "#Reels")
        val words = caption.split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 4 }
            .map { "#" + it.replaceFirstChar { c -> c.uppercase() } }
        return (base + extra + words).distinct().take(15)
    }
}
